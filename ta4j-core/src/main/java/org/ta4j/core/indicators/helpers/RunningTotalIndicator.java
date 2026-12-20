/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import java.util.concurrent.locks.ReentrantLock;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.Num;

/**
 * 累计总和指标
 *
 * @see <a href=
 *      "https://en.wikipedia.org/wiki/Running_total">https://en.wikipedia.org/wiki/Running_total</a>
 */
public class RunningTotalIndicator extends CachedIndicator<Num> {
    private final Indicator<Num> indicator;
    private final int barCount;
    private transient volatile PartialSum previousPartialSum;

    private record PartialSum(int index, Num sum, BarSeries.BarSeriesChangeSnapshot snapshot) {
    }

    private final transient ReentrantLock rollingLock = new ReentrantLock();
    private transient volatile int rollingIndex = -1;
    private transient volatile int rollingStart = -1;
    private transient volatile long rollingRevision = -1;
    private transient Num rollingSum;
    private transient int rollingUpdates;

    public RunningTotalIndicator(Indicator<Num> indicator, int barCount) {
        super(indicator);
        this.indicator = indicator;
        this.barCount = barCount;
    }

    @Override
    protected Num calculate(int index) {
        Num zero = getBarSeries().numFactory().zero();
        if (barCount > 1 && (!(zero instanceof DecimalNum decimal) || decimal.getMathContext().getPrecision() >= 16)) {
            return calculateRolling(index);
        }
        final BarSeries series = getBarSeries();
        PartialSum partial = previousPartialSum;
        BarSeries.BarSeriesChangeSnapshot previous = partial == null ? series.getBarSeriesChangeSnapshot(-1L)
                : partial.snapshot();
        final BarSeries.BarSeriesChangeSnapshot snapshot = series.getBarSeriesChangeSnapshot(previous.revision());
        final boolean appendOnly = snapshot.endIndex() == previous.endIndex() + 1
                && snapshot.earliestChangedIndex() == snapshot.endIndex()
                && snapshot.removedThroughIndex() == previous.removedThroughIndex()
                && snapshot.maximumBarCount() == previous.maximumBarCount();
        // 仅通过修订平等性并不能捕捉窗口淘汰的情况：一个受限的序列可以在不破坏历史修订的情况下推进
        // removedThroughIndex/beginIndex，这样仍然可以保留包含被淘汰条目的部分总和。只有当完整的快照状态一致时，才将总和视为未改变。
        final boolean unchanged = snapshot.revision() == previous.revision()
                && snapshot.endIndex() == previous.endIndex()
                && snapshot.earliestChangedIndex() == previous.earliestChangedIndex()
                && snapshot.removedThroughIndex() == previous.removedThroughIndex()
                && snapshot.maximumBarCount() == previous.maximumBarCount();
        // 串行访问可以从之前的部分求和中受益，这大大节省了 CPU 的工作时间，尤其是在 barCounts 这么长的过程中。
        // 只要序列保持不变或仅进行了追加操作，部分和仍然有效，因为这两种变化都不会改变之前的值。
        final boolean partialSumUsable = partial != null && partial.index() == index - 1
                && partial.index() >= Math.max(0, series.getBeginIndex()) && (unchanged || appendOnly);
        if (partialSumUsable && Num.isFinite(partial.sum())) {
            return fastPath(index, partial.sum(), snapshot);
        }

        return slowPath(index, snapshot);
    }

    @SuppressFBWarnings(value = "AT_STALE_THREAD_WRITE_OF_PRIMITIVE", justification = "Rolling aggregate state is read and written only while holding rollingLock.")
    private Num calculateRolling(int index) {
        var series = getBarSeries();
        int begin = Math.max(0, series.getBeginIndex());
        int start = index < begin ? Math.max(0, index - barCount + 1) : Math.max(begin, index - barCount + 1);
        var snapshot = synchronizeCacheWithSeries(series);
        boolean terminal = index == snapshot.endIndex();
        if (terminal && index > start) {
            getValue(index - 1);
        }
        int checkpoint = rollingIndex;
        int previousStart = rollingStart;
        long revision = rollingRevision;
        if (checkpoint == index - 1 && previousStart >= begin && start >= previousStart && start <= previousStart + 1
                && isCached(checkpoint)) {
            var changes = series.getBarSeriesChangeSnapshot(revision);
            Num current = indicator.getValue(index);
            Num outgoing = start == previousStart ? null : indicator.getValue(previousStart);
            Num result = advance(checkpoint, previousStart, revision, changes, index, start, current, outgoing,
                    terminal);
            if (result != null) {
                return result;
            }
        }
        Num sum = series.numFactory().zero();
        for (int i = start; i <= index; i++) {
            sum = sum.plus(indicator.getValue(i));
            if (i == index) {
                break;
            }
        }
        if (!terminal && snapshot.revision() >= 0 && Num.isFinite(sum) && !isResultTransient()
                && rollingLock.tryLock()) {
            try {
                rollingSum = sum;
                rollingStart = start;
                rollingUpdates = 0;
                rollingIndex = index;
                rollingRevision = snapshot.revision();
            } finally {
                rollingLock.unlock();
            }
        }
        return sum;
    }

    private Num advance(int expected, int previousStart, long expectedRevision,
            BarSeries.BarSeriesChangeSnapshot changes, int target, int start, Num current, Num outgoing,
            boolean terminal) {
        if (expectedRevision < 0 || changes.revision() < 0 || !Num.isFinite(current)
                || (outgoing != null && !Num.isFinite(outgoing)) || !rollingLock.tryLock()) {
            return null;
        }
        try {
            if (rollingIndex != expected || rollingStart != previousStart || rollingRevision != expectedRevision
                    || target != expected + 1 || rollingUpdates >= barCount
                    || (changes.earliestChangedIndex() >= 0 && changes.earliestChangedIndex() <= expected)
                    || changes.removedThroughIndex() >= previousStart) {
                return null;
            }
            Num retained = outgoing == null ? rollingSum : rollingSum.minus(outgoing);
            Num sum = retained.plus(current);
            if (!Num.isFinite(sum)) {
                return null;
            }
            if (outgoing != null && losesPrecision(getBarSeries(), rollingSum, outgoing, retained, current, sum)) {
                return null;
            }
            if (!terminal && !isResultTransient()) {
                rollingSum = sum;
                rollingStart = start;
                rollingUpdates++;
                rollingIndex = target;
            }
            rollingRevision = changes.revision();
            return sum;
        } catch (ArithmeticException e) {
            return null;
        } finally {
            rollingLock.unlock();
        }
    }

    static boolean losesPrecision(BarSeries series, Num previous, Num outgoing, Num retained, Num current, Num sum) {
        Num outgoingMagnitude = outgoing.abs();
        Num previousMagnitude = previous.abs();
        Num retainedMagnitude = retained.abs();
        Num currentMagnitude = current.abs();
        Num removalScale = outgoingMagnitude.isGreaterThan(previousMagnitude) ? outgoingMagnitude : previousMagnitude;
        Num additionScale = currentMagnitude.isGreaterThan(retainedMagnitude) ? currentMagnitude : retainedMagnitude;
        Num divisor = series.numFactory().numOf(100000000);
        return retainedMagnitude.isLessThan(removalScale.dividedBy(divisor))
                || sum.abs().isLessThan(additionScale.dividedBy(divisor));
    }

    private Num fastPath(final int index, final Num previousSum, final BarSeries.BarSeriesChangeSnapshot snapshot) {
        Num newSum = partialSum(index, previousSum);
        updatePartialSum(index, newSum, snapshot);
        return newSum;
    }

    private Num slowPath(final int index, final BarSeries.BarSeriesChangeSnapshot snapshot) {
        final BarSeries series = getBarSeries();
        Num sum = series.numFactory().zero();
        final int beginIndex = series.getBeginIndex();
        // 在 beginIndex 以下，序列的锁定范围一直持续到第一个剩余的 K 线，因此保留了传统的以 0 为基准的窗口结构（现有合约）。
        // 在 beginIndex 窗口中，该窗口被固定在 beginIndex 位置，使得 getValue（beginIndex）等于前导栏的值，而不是
        // barCount 倍的那个数值。
        final int firstInWindow = index < beginIndex ? Math.max(0, index - barCount + 1)
                : Math.max(Math.max(0, beginIndex), index - barCount + 1);
        for (int i = firstInWindow; i <= index; i++) {
            sum = sum.plus(indicator.getValue(i));
            if (i == index) {
                break;
            }
        }

        updatePartialSum(index, sum, snapshot);
        return sum;
    }

    private void updatePartialSum(final int index, final Num sum, final BarSeries.BarSeriesChangeSnapshot snapshot) {
        if (isResultTransient()) {
            return;
        }
        previousPartialSum = new PartialSum(index, sum, snapshot);
    }

    private Num partialSum(int index, Num previousSum) {
        Num sum = previousSum.plus(indicator.getValue(index));

        final int firstInWindow = index - barCount + 1;
        if (firstInWindow > Math.max(0, getBarSeries().getBeginIndex())) {
            return sum.minus(indicator.getValue(index - barCount));
        }

        return sum;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + barCount - 1;
    }
}
