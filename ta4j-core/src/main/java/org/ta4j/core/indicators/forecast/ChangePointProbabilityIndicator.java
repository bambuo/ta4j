/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.regime.StandardizedReturnIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 在过去几根 K 线中发生变化点的概率，基于贝叶斯在线变化点检测算法（Adams 和 MacKay）。
 *
 * <pre>
 * value[i] = P(run length at i &lt; recentRunLength | observations up to i)
 * </pre>
 *
 * <p>
 * 该过滤器使用恒定的风险水平 {@code 1 / expectedRunLength}，在 {@code maximumRunLength}
 * 期间保持运行长度不变，并且将每个运行用一个正态-逆伽马共轭先验和学生t 分布预测密度进行建模，这与
 * {@link OnlineChangePointForecastStateIndicator} 的递归方式相同。 前面的数据（平均值 0，平均精度
 * 1，形状 2，规模 1）假设标准化观测值具有大致单位方差，例如
 * {@link StandardizedReturnIndicator}，{@link BarSeries} 构造方法就使用这种数据来处理收盘价。
 * 默认情况下，预期的运行长度为 100 根 K 线，最大运行长度为 500 根 K 线，最近的时间窗口为 10 根 K 线。
 *
 * <p>
 * 在连续观察到 20 个有效观测值后，数值将变为 {@code NaN}（{@code observation warm-up + 19}K
 * 线）。未定义的观测值会重置过滤器，而 20 个观测值的预热过程将重新开始。
 *
 * <p>
 * 每根 K 线在连续读取时的成本为O({@code maximumRunLength})。 与
 * {@link OnlineChangePointForecastStateIndicator} 不同，后者会缓存每根 K
 * 线的完整后验分布，这个指标仅保留最新的后验分布以及每 256 根 K 线后的检查点，因此在长达 1 小时的历史数据中，每根 K 线的内存占用较小。
 * 从最近的检查点重新读取随机数据。 自过滤器上次重置以来，后验分布取决于每一个观测值。因此，在有界序列中，后验分布包含了自那时起已被移除的 K
 * 线所计算出的状态；需要移除重放时，过滤器会在第一个保留的 K 线处重新开始。
 *
 * <p>
 * 保留的后验与每个序列的观察结果所读取的历史修订相关联。 当已发布的 K 线变化达到某个索引时，该索引之前的过滤数据将被丢弃，并从更早的索引开始重新构建。
 * 如果源图表重新锚定在保留的窗口上，那么头部的上升趋势将继续保持，这会重新启动过滤器。 尾期的 K 线不会保留，因此对正在形成的 K
 * 线的更新最多只会重复一步。 重放过程中，如果已消耗的历史数据或保留的头部数据发生变化，会返回一个临时的 {@code NaN}，并且不会保留任何状态。
 *
 * @see <a href="https://arxiv.org/abs/0710.3742">Adams and MacKay, Bayesian
 *      在线变点检测</a>
 * @since 0.30.2
 */
@SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Fail-fast parameter validation is a documented constructor contract; subclassing remains supported.")
public class ChangePointProbabilityIndicator extends CachedIndicator<Num> {

    /** 默认的预期运行长度（恒定危险度的倒数）。 */
    public static final double DEFAULT_EXPECTED_RUN_LENGTH = 100d;

    /** 默认保留最大运行长度。 */
    public static final int DEFAULT_MAXIMUM_RUN_LENGTH = 500;

    /** “最近”变化点的默认独占运行长度限制。 */
    public static final int DEFAULT_RECENT_RUN_LENGTH = 10;

    /** 在数值发布之前，需要连续有效的观测数据。 */
    static final int MINIMUM_OBSERVATION_COUNT = 20;

    /** 保留的后验检查点之间的距离。 */
    static final int CHECKPOINT_INTERVAL = 256;

    private final Indicator<Num> observationIndicator;
    private final double expectedRunLength;
    private final int maximumRunLength;
    private final int recentRunLength;
    private final transient ChangePointPosterior posterior;
    private final transient Object filterLock = new Object();
    // 由 filterLock 保护。
    private final transient TreeMap<Integer, ChangePointPosterior.Frame> checkpoints = new TreeMap<>();
    private transient int cursorIndex = -1;
    private transient ChangePointPosterior.Frame cursorFrame;
    // 每个系列中的观测数据，都是该指标自身的第一个结果。
    private final transient BarSeries[] sourceSeries;
    // 由 filterLock 保护，每个源序列对应一个条目
    private final transient long[] sourceRevisions;
    private final transient int[] sourceBeginIndexes;
    private final transient int[] sourceEndIndexes;

    /**
     * 创建具有默认设置的标准化收盘价-价格收益率的变点概率。
     *
     * @param series K 线序列
     * @since 0.30.2
     */
    public ChangePointProbabilityIndicator(BarSeries series) {
        this(new StandardizedReturnIndicator(series));
    }

    /**
     * 以默认设置创建标准化观测值的变化点概率。
     *
     * @param observationIndicator 具有大致单位方差的观测值
     * @since 0.30.2
     */
    public ChangePointProbabilityIndicator(Indicator<Num> observationIndicator) {
        this(observationIndicator, DEFAULT_EXPECTED_RUN_LENGTH, DEFAULT_MAXIMUM_RUN_LENGTH, DEFAULT_RECENT_RUN_LENGTH);
    }

    /**
     * 创建标准化观测值的变点概率。
     *
     * @param observationIndicator 具有大致单位方差的观测值
     * @param expectedRunLength    变化点之间的预期 K 线（有限，大于 1）
     * @param maximumRunLength     最大的保留长度（以 {@code [recentRunLength, 10000]} 为单位）
     * @param recentRunLength      独立运行长度限制被视为最近的变化点（至少 1 次）。
     * @since 0.30.2
     */
    public ChangePointProbabilityIndicator(Indicator<Num> observationIndicator, double expectedRunLength,
            int maximumRunLength, int recentRunLength) {
        super(Objects.requireNonNull(observationIndicator, "observationIndicator must not be null"));
        if (!Double.isFinite(expectedRunLength) || expectedRunLength <= 1d) {
            throw new IllegalArgumentException("expectedRunLength must be finite and > 1");
        }
        if (recentRunLength < 1) {
            throw new IllegalArgumentException("recentRunLength must be >= 1");
        }
        if (maximumRunLength < recentRunLength
                || maximumRunLength > OnlineChangePointForecastStateIndicator.MAX_RUN_LENGTH) {
            throw new IllegalArgumentException("maximumRunLength must be in [recentRunLength, "
                    + OnlineChangePointForecastStateIndicator.MAX_RUN_LENGTH + "]");
        }
        try {
            Math.addExact(observationIndicator.getCountOfUnstableBars(), MINIMUM_OBSERVATION_COUNT - 1);
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("combined unstable bar count exceeds Integer.MAX_VALUE", exception);
        }
        this.observationIndicator = observationIndicator;
        this.expectedRunLength = expectedRunLength;
        this.maximumRunLength = maximumRunLength;
        this.recentRunLength = recentRunLength;
        this.posterior = new ChangePointPosterior(expectedRunLength, maximumRunLength, 0d, 1d, 2d, 1d);
        this.sourceSeries = seriesOf(this, observationIndicator);
        this.sourceRevisions = new long[sourceSeries.length];
        this.sourceBeginIndexes = new int[sourceSeries.length];
        this.sourceEndIndexes = new int[sourceSeries.length];
        Arrays.fill(sourceRevisions, -1L);
        Arrays.fill(sourceBeginIndexes, -1);
        Arrays.fill(sourceEndIndexes, -1);
    }

    private static BarSeries[] seriesOf(Indicator<?> indicator, Indicator<?> source) {
        Set<BarSeries> series = Collections.newSetFromMap(new IdentityHashMap<>());
        List<BarSeries> ordered = new ArrayList<>();
        if (indicator.getBarSeries() != null && series.add(indicator.getBarSeries())) {
            ordered.add(indicator.getBarSeries());
        }
        Set<Indicator<?>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Indicator<?>> pending = new ArrayDeque<>();
        pending.add(source);
        while (!pending.isEmpty()) {
            Indicator<?> current = pending.removeLast();
            if (!visited.add(current)) {
                continue;
            }
            BarSeries currentSeries = current.getBarSeries();
            if (currentSeries != null && series.add(currentSeries)) {
                ordered.add(currentSeries);
            }
            pending.addAll(current.getDependencies());
        }
        return ordered.toArray(new BarSeries[0]);
    }

    @Override
    protected Num calculate(int index) {
        ChangePointPosterior.Frame frame;
        synchronized (filterLock) {
            frame = advanceTo(index);
        }
        if (frame == null) {
            markResultTransient();
            return NaN.NaN;
        }
        if (!frame.isAvailable() || frame.observationCount < MINIMUM_OBSERVATION_COUNT) {
            return NaN.NaN;
        }
        double probability = 0d;
        int lastRecentRunLength = Math.min(recentRunLength, frame.size()) - 1;
        for (int runLength = 0; runLength <= lastRecentRunLength; runLength++) {
            probability += Math.exp(frame.logProbabilities[runLength]);
        }
        // 后验分布位于原始对数空间中；Num 没有对数-和-指数运算。
        Num value;
        try {
            value = getBarSeries().numFactory().numOf(Math.max(0d, Math.min(1d, probability)));
        } catch (ArithmeticException exception) {
            // 一个由于四舍五入方式导致结果不精确的生产厂无法代表此检测器。
            return NaN.NaN;
        }
        return Num.isFinite(value) ? value : NaN.NaN;
    }

    /**
     * 将过滤器向前滚动至 {@code index}，从最新的可用保留的后部（光标或检查点）或第一个保留的 K 线开始。
     *
     * @return 在 {@code index} 之后，或者在 {@code null} 之后，当一次性的观察或同时发生的历史变化停止了重放过程。
     */
    private ChangePointPosterior.Frame advanceTo(int index) {
        BarSeries series = getBarSeries();
        boolean reanchored = false;
        for (int i = 0; i < sourceSeries.length; i++) {
            // 依赖系列与这个系列共享绝对索引。
            BarSeries.BarSeriesChangeSnapshot change = sourceSeries[i].getBarSeriesChangeSnapshot(sourceRevisions[i]);
            discardChangedState(change.earliestChangedIndex(), sourceEndIndexes[i]);
            sourceEndIndexes[i] = sourceSeries[i].getEndIndex();
            sourceRevisions[i] = change.revision();
            int sourceBeginIndex = sourceSeries[i].getBeginIndex();
            if (sourceBeginIndexes[i] >= 0 && sourceBeginIndex != sourceBeginIndexes[i]) {
                reanchored |= requiresFullResetAfterHeadAdvanceOf(sourceSeries[i]);
            }
            sourceBeginIndexes[i] = sourceBeginIndex;
        }
        int beginIndex = series.getBeginIndex();
        int replayBeginIndex = beginIndex;
        for (int sourceBeginIndex : sourceBeginIndexes) {
            replayBeginIndex = Math.max(replayBeginIndex, sourceBeginIndex);
        }
        if (reanchored) {
            // 一个源被重新固定在保留的窗口中，从而打破了链条。
            checkpoints.clear();
            cursorFrame = null;
            cursorIndex = -1;
        }
        int endIndex = series.getEndIndex();
        // 修剪后的索引会读取第一个保留的 K 线
        int target = Math.max(index, beginIndex);
        checkpoints.headMap(beginIndex - 1).clear();
        if (cursorFrame != null && cursorIndex + 1 < beginIndex) {
            cursorFrame = null;
            cursorIndex = -1;
        }
        if (cursorFrame != null && cursorIndex == target) {
            return cursorFrame;
        }

        ChangePointPosterior.Frame frame = ChangePointPosterior.Frame.unavailable();
        int from = replayBeginIndex;
        Map.Entry<Integer, ChangePointPosterior.Frame> checkpoint = checkpoints.floorEntry(target);
        if (checkpoint != null && checkpoint.getKey() == target) {
            return checkpoint.getValue();
        }
        if (checkpoint != null && checkpoint.getKey() + 1 >= replayBeginIndex) {
            frame = checkpoint.getValue();
            from = checkpoint.getKey() + 1;
        }
        if (cursorFrame != null && cursorIndex < target && cursorIndex + 1 >= replayBeginIndex
                && cursorIndex + 1 >= from) {
            frame = cursorFrame;
            from = cursorIndex + 1;
        }

        // 终端栏可以在不进行修订的情况下进行更改，因此只有每个源系列终端栏以下的框架才会被保留。
        int retainableEnd = endIndex - 1;
        for (BarSeries source : sourceSeries) {
            retainableEnd = Math.min(retainableEnd, source.getEndIndex() - 1);
        }
        int sourceUnstableBars = observationIndicator.getCountOfUnstableBars();
        List<Map.Entry<Integer, ChangePointPosterior.Frame>> newCheckpoints = new ArrayList<>();
        int newCursorIndex = -1;
        ChangePointPosterior.Frame newCursorFrame = null;
        for (int step = from; step <= target; step++) {
            if (!frame.isAvailable() && step - replayBeginIndex < sourceUnstableBars) {
                // 一个新的种子在等待源代码的预热，但不读取它。
                frame = ChangePointPosterior.Frame.unavailable();
            } else {
                Num value;
                try {
                    value = readNonTransient(observationIndicator::getValue, step);
                } catch (TransientValueException exception) {
                    return null;
                }
                double observation = ChangePointPosterior.finitePrimitive(value);
                frame = Double.isFinite(observation)
                        ? posterior.advance(frame.isAvailable() ? frame : posterior.initial(), observation)
                        : ChangePointPosterior.Frame.unavailable();
            }
            if (step <= retainableEnd) {
                if (step % CHECKPOINT_INTERVAL == 0) {
                    newCheckpoints.add(Map.entry(step, frame));
                }
                newCursorIndex = step;
                newCursorFrame = frame;
            }
            if (step == target) {
                break;
            }
        }

        for (int i = 0; i < sourceSeries.length; i++) {
            if (sourceSeries[i].getBeginIndex() != sourceBeginIndexes[i]) {
                // 在回放过程中，头部发生了移动，因此经过修剪后的读取结果可能会返回到较晚的 K 线。
                return null;
            }
            if (sourceRevisions[i] >= 0L) {
                int changed = sourceSeries[i].getBarSeriesChangeSnapshot(sourceRevisions[i]).earliestChangedIndex();
                if (changed >= 0 && changed <= target) {
                    return null;
                }
            }
        }
        for (Map.Entry<Integer, ChangePointPosterior.Frame> entry : newCheckpoints) {
            checkpoints.put(entry.getKey(), entry.getValue());
        }
        if (newCursorFrame != null && (cursorFrame == null || newCursorIndex > cursorIndex)) {
            cursorIndex = newCursorIndex;
            cursorFrame = newCursorFrame;
        }
        return frame;
    }

    /**
     * 保留那些在索引点或之后改变历史的后期数据。
     */
    private void discardChangedState(int earliestChangedIndex, int previousEndIndex) {
        if (earliestChangedIndex < 0) {
            return;
        }
        boolean retainsState = cursorFrame != null || !checkpoints.isEmpty();
        if (retainsState && earliestChangedIndex <= previousEndIndex
                && !sourceCanReconstructInputAt(earliestChangedIndex)) {
            // 来自编辑的重放会将截断的源值与完整的历史前缀混合在一起，因此后验值会在保留的头部重新开始。
            checkpoints.clear();
            cursorFrame = null;
            cursorIndex = -1;
            return;
        }
        checkpoints.tailMap(earliestChangedIndex, true).clear();
        if (cursorFrame != null && cursorIndex >= earliestChangedIndex) {
            cursorFrame = null;
            cursorIndex = -1;
        }
    }

    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.30.2
     */
    @Override
    public int getCountOfUnstableBars() {
        return observationIndicator.getCountOfUnstableBars() + MINIMUM_OBSERVATION_COUNT - 1;
    }

    /**
     * @return 观测源
     * @since 0.30.2
     */
    public Indicator<Num> getObservationIndicator() {
        return observationIndicator;
    }

    /**
     * @return 变化点之间的预期 K 线
     * @since 0.30.2
     */
    public double getExpectedRunLength() {
        return expectedRunLength;
    }

    /**
     * @return 最大的保留长度
     * @since 0.30.2
     */
    public int getMaximumRunLength() {
        return maximumRunLength;
    }

    /**
     * @return exclusive run-length bound 被视为最近的变化点
     * @since 0.30.2
     */
    public int getRecentRunLength() {
        return recentRunLength;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " expectedRunLength: " + expectedRunLength + " maximumRunLength: "
                + maximumRunLength + " recentRunLength: " + recentRunLength;
    }
}
