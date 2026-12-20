/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.indicators.helpers.CloseLocationValueIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 累积分布指标。
 *
 * <p>
 * 实时实例通过保留的头部进展来承载累积的资金流动，包括单根 K 线窗口。如果没有缓存的前一个数据，则从保留的 K 线资金流动开始；索引零则保持其零基线。
 * </p>
 *
 * <p>
 * 若资金流量或累计值非有限，或当前 {@code MathContext} 无法表示该值（例如
 * {@code RoundingMode.UNNECESSARY} 需要舍入时），则返回 {@code NaN}。后续值依赖该结果，因此也保持为
 * {@code NaN}。
 * </p>
 */
public class AccumulationDistributionIndicator extends RecursiveCachedIndicator<Num> {

    private final transient CloseLocationValueIndicator clvIndicator;

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public AccumulationDistributionIndicator(BarSeries series) {
        this(new CloseLocationValueIndicator(series));
    }

    private AccumulationDistributionIndicator(CloseLocationValueIndicator clvIndicator) {
        super(clvIndicator);
        this.clvIndicator = clvIndicator;
    }

    @Override
    protected Num calculate(int index) {
        if (index == 0) {
            return getBarSeries().numFactory().zero();
        }

        // 计算资金流量乘数
        Num moneyFlowMultiplier = clvIndicator.getValue(index);
        Num previous = index == getBarSeries().getBeginIndex() ? getCachedValueOrNull(index - 1) : getValue(index - 1);

        try {
            // 计算资金流量
            Num moneyFlowVolume = moneyFlowMultiplier.multipliedBy(getBarSeries().getBar(index).getVolume());
            Num ad = moneyFlowVolume.plus(previous == null ? getBarSeries().numFactory().zero() : previous);
            return Num.isFinite(ad) ? ad : NaN.NaN;
        } catch (ArithmeticException unrepresentable) {
            // 活跃的 MathContext 无法表示资金流量或总额，例如，一个由 RoundingMode 产生的产品或总额。不必要的部分会被四舍五入。
            return NaN.NaN;
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }

}
