/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 指数移动平均线（EDMA）
 *
 * 指数位移移动平均线（EDMA）是传统指数移动平均线的一种变体，其计算出的平均值会按照指定的周期数在时间上发生位移。这种位移方式能够增强趋势的可视化效果，并为交易者提供对价格走势的更精确理解，无论是预测未来的价格走势还是分析过去的趋势。
 *
 */
public class EDMAIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;
    private final int displacement;
    private final transient EMAIndicator ema;
    private final transient int unstableBars;

    /**
     * 构造方法。
     *
     * @param indicator    指标
     * @param barCount     指数移动平均时间周期。
     * @param displacement 指数移动平均线的位移
     */
    public EDMAIndicator(Indicator<Num> indicator, int barCount, int displacement) {
        this(indicator, barCount, displacement, new EMAIndicator(indicator, barCount));
    }

    private EDMAIndicator(Indicator<Num> indicator, int barCount, int displacement, EMAIndicator ema) {
        super(ema);
        this.indicator = indicator;
        this.barCount = barCount;
        this.displacement = displacement;
        this.ema = ema;
        int emaUnstableBars = indicator.getCountOfUnstableBars() + barCount;
        this.unstableBars = Math.max(0, emaUnstableBars + displacement);
    }

    @Override
    protected Num calculate(int index) {
        ema.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        int displacedIndex = index - displacement;
        if (index <= displacement) {
            return ema.getValue(0);
        }
        return ema.getValue(displacedIndex);
    }

    @Override
    public int getCountOfUnstableBars() {
        return unstableBars;
    }

    /**
     * @return {@code true}，因为位移的 EMA 保留了完整的历史状态
     * @since 0.27.1
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount + " displacement: " + displacement;
    }
}
