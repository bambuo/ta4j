/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.pivotpoints;

import static org.ta4j.core.num.NaN.NaN;

import java.util.List;

import org.ta4j.core.Bar;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 斐波那契反转指标
 *
 * @see <a href=
 *      "https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-overlays/pivot-points">
 *      https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-overlays/pivot-points</a>
 */
public class FibonacciReversalIndicator extends RecursiveCachedIndicator<Num> {

    private final PivotPointIndicator pivotPointIndicator;
    private final FibReversalTyp fibReversalTyp;
    private final Num fibonacciFactor;

    public enum FibReversalTyp {
        SUPPORT, RESISTANCE
    }

    /**
     * 标准斐波那契因子
     */
    public enum FibonacciFactor {
        FACTOR_1(0.382), FACTOR_2(0.618), FACTOR_3(1);

        private final double factor;

        FibonacciFactor(double factor) {
            this.factor = factor;
        }

        public double getFactor() {
            return this.factor;
        }

    }

    /**
     * 构造方法。
     *
     * 计算斐波那契式的反转点
     *
     * @param pivotPointIndicator 此次反转的 {@link PivotPointIndicator}
     * @param fibonacciFactor     此反转的斐波那契因子
     * @param fibReversalTyp      反转的 FibonacciReversalIndicator.FibReversalTyp
     *                            点（支撑位，阻力位）
     */
    public FibonacciReversalIndicator(PivotPointIndicator pivotPointIndicator, double fibonacciFactor,
            FibReversalTyp fibReversalTyp) {
        super(pivotPointIndicator.copy());
        this.pivotPointIndicator = pivotPointIndicator.copy();
        this.fibonacciFactor = getBarSeries().numFactory().numOf(fibonacciFactor);
        this.fibReversalTyp = fibReversalTyp;
    }

    /**
     * 构造方法。
     *
     * 计算斐波那契式的反转点
     *
     * @param pivotPointIndicator 此次反转的 {@link PivotPointIndicator}
     * @param fibonacciFactor     此次反转的 {@link FibonacciFactor} 因子
     * @param fibReversalTyp      反转的 FibonacciReversalIndicator.FibReversalTyp
     *                            点（支撑位，阻力位）
     */
    public FibonacciReversalIndicator(PivotPointIndicator pivotPointIndicator, FibonacciFactor fibonacciFactor,
            FibReversalTyp fibReversalTyp) {
        this(pivotPointIndicator, fibonacciFactor.getFactor(), fibReversalTyp);
    }

    @Override
    protected Num calculate(int index) {
        List<Integer> barsOfPreviousPeriod = pivotPointIndicator.getBarsOfPreviousPeriod(index);
        if (barsOfPreviousPeriod.isEmpty())
            return NaN;
        Bar bar = getBarSeries().getBar(barsOfPreviousPeriod.get(0));
        Num high = bar.getHighPrice();
        Num low = bar.getLowPrice();
        for (int i : barsOfPreviousPeriod) {
            Bar iBar = getBarSeries().getBar(i);
            high = iBar.getHighPrice().max(high);
            low = iBar.getLowPrice().min(low);
        }

        Num pivotPointValue = pivotPointIndicator.getValue(index);
        Num fibValue = fibonacciFactor.multipliedBy(high.minus(low));

        return fibReversalTyp == FibReversalTyp.RESISTANCE ? pivotPointValue.plus(fibValue)
                : pivotPointValue.minus(fibValue);
    }

    /**
     * 反转水平指的是相同的索引枢轴值，并且它们本身没有历史依赖性，因此递归默认设置被禁用。
     *
     * @return {@code false}
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return false;
    }

    /**
     * 基础 pivottable 的回放范围涵盖了无限多根 K 线，因此零稳定计数会保留那些仍然依赖于被移除的 K 线的反转值：
     * 在窗口起点前移时，整个缓存会被丢弃，因此每个保留的索引都需要从剩余的 K
     * 线中重新计算。通过明确的政策声明，还可以重置递归消费者，这些消费者无法在重新基准化的数值上继续延续链条。
     *
     * @return {@code true}
     */
    @Override
    protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
        return true;
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}
