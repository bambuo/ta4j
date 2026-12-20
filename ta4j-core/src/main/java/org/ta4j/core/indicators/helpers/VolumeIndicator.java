/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 成交量指标。
 *
 * <p>
 * 返回该 K 线序列中总成交量的总和。
 *
 * <h2>算法和复杂性</h2>
 * <p>
 * 一根 K
 * 线窗口会显示当前成交量。较长的窗口通常会在O(1)时间内更新之前的总量，方法是先移除已成交的成交量，然后再加上当前的成交量。当之前的总量无法准确反映已保留的成交贡献时，指标会在O(barCount)时间内重新计算保留窗口的成交量。
 * 无法表示的窗口总数返回 NaN
 */
public class VolumeIndicator extends RecursiveCachedIndicator<Num> {

    // 对于具有非常遥远的十进制指数的输入，边界刻度对齐方式有所不同。
    private static final MathContext EXACT_RESCAN_CONTEXT = new MathContext(100_000, RoundingMode.UNNECESSARY);

    private final int barCount;

    /**
     * {@code barCount} 为 1 的构造方法。
     *
     * @param series K 线序列
     */
    public VolumeIndicator(BarSeries series) {
        this(series, 1);
    }

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     */
    public VolumeIndicator(BarSeries series, int barCount) {
        super(series);
        this.barCount = barCount;
    }

    /**
     * 滚动窗口仅读取已保留的 K 线，因此每次缓存值在窗口起点前移后都可以从保留的窗口中重新计算：此时采用不稳定区间的底部作为边界，而不是保留每个缓存值。
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return false;
    }

    @Override
    protected Num calculate(int index) {
        BarSeries series = getBarSeries();
        int beginIndex = series.getBeginIndex();
        Num current = series.getBar(index).getVolume();
        if (!Num.isFinite(current)) {
            return NaN.NaN;
        }
        if (barCount == 1 || index <= beginIndex) {
            return current;
        }

        Num previous = getValue(index - 1);
        if (isResultTransient()) {
            return NaN.NaN;
        }
        int dropIndex = index - barCount;
        if (Num.isFinite(previous)) {
            try {
                if (dropIndex < beginIndex) {
                    Num sum = previous.plus(current);
                    return Num.isFinite(sum) ? sum : NaN.NaN;
                }
                // 低精度可能会导致即使是在较小的移除情况下，保留的 K 线也会被抹去。
                if (!(previous instanceof DecimalNum decimal) || decimal.getMathContext().getPrecision() == 0
                        || decimal.getMathContext().getPrecision() >= 16) {
                    Num outgoing = series.getBar(dropIndex).getVolume();
                    Num retained = previous.minus(outgoing);
                    Num sum = retained.plus(current);
                    if (Num.isFinite(sum) && !RunningTotalIndicator.losesPrecision(series, previous, outgoing, retained,
                            current, sum)) {
                        return sum;
                    }
                }
            } catch (ArithmeticException ignored) {
                // 即使窗口可以表示，滚动步骤仍可能需要进行四舍五入。
            }
        }

        int start = Math.max(beginIndex, dropIndex + 1);
        try {
            Num sum = series.numFactory().zero();
            for (int i = start; i <= index; i++) {
                sum = sum.plus(series.getBar(i).getVolume());
                if (i == index) {
                    break;
                }
            }
            return Num.isFinite(sum) ? sum : NaN.NaN;
        } catch (ArithmeticException e) {
            if (series.numFactory().zero() instanceof DecimalNum zero
                    && zero.getMathContext().getRoundingMode() == RoundingMode.UNNECESSARY) {
                return strictWindowTotal(series, start, index, zero.getMathContext());
            }
            return NaN.NaN;
        }
    }

    private static Num strictWindowTotal(BarSeries series, int start, int end, MathContext context) {
        // 前缀可能需要的数字比整个窗口中的数字还要多，例如 9 + 2 + 9。
        try {
            BigDecimal total = BigDecimal.ZERO;
            for (int i = start; i <= end; i++) {
                Num volume = series.getBar(i).getVolume();
                if (!(volume instanceof DecimalNum decimal) || !context.equals(decimal.getMathContext())) {
                    return NaN.NaN;
                }
                total = total.add(decimal.bigDecimalValue(), EXACT_RESCAN_CONTEXT);
                if (i == end) {
                    break;
                }
            }
            return DecimalNum.valueOf(total.round(context), context);
        } catch (ArithmeticException e) {
            return NaN.NaN;
        }
    }

    /** @return {@link #barCount} */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(0, barCount - 1);
    }
}
