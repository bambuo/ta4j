/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CMOIndicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * Chande 的变量指数动态移动平均线（VIDYA）指标
 *
 * Chande 的变量指数动态移动平均线（VIDYA）是由 Tushar Chande 开发的一种复杂的移动平均算法。 与传统的移动平均线不同，VIDYA
 * 通过结合 Chande 动量振荡器（CMO）来动态调整其平滑因子，从而适应市场波动。 这产生了一个响应迅速且稳定的移动平均线，在动态市场条件下特别有用。
 *
 * <pre>
 * VIDYA = VIDYA(prev) + alpha * |CMO| / 100 * (price - VIDYA(prev))
 * alpha = 2 / (vidyaPeriod + 1)
 * </pre>
 *
 * @see <a href=
 *      "https://www.metatrader5.com/en/terminal/help/indicators/trend_indicators/vida">
 *      MetaTrader 5：变动指数动态平均线</a>
 */
public class VIDYAIndicator extends RecursiveCachedIndicator<Num> {

    private final Indicator<Num> indicator; // 输入价格（例如，收盘价）
    private final int cmoPeriod; // cmoPeriod 的回溯期
    private final int vidyaPeriod; // VIDYA 的回顾周期
    private final transient CMOIndicator cmoIndicator;
    private final transient Num alpha;

    /**
     * 构造方法。
     *
     * @param indicator   输入价格指标（例如，ClosePriceIndicator）。
     * @param cmoPeriod   Chande 动量振荡器的观察周期。
     * @param vidyaPeriod VIDYA 的查看周期。
     * @throws IllegalArgumentException 如果 {@code vidyaPeriod < 1}
     */
    public VIDYAIndicator(Indicator<Num> indicator, int cmoPeriod, int vidyaPeriod) {
        super(validatedSource(indicator, vidyaPeriod));

        this.indicator = indicator;
        this.cmoPeriod = cmoPeriod;
        this.vidyaPeriod = vidyaPeriod;
        this.cmoIndicator = new CMOIndicator(indicator, cmoPeriod);
        NumFactory numFactory = getBarSeries().numFactory();
        Num factor;
        try {
            factor = numFactory.two().dividedBy(numFactory.numOf(vidyaPeriod).plus(numFactory.one()));
        } catch (ArithmeticException exception) {
            // 数字上下文无法表示 2 / (vidyaPeriod + 1)，需要进行四舍五入处理。
            factor = NaN.NaN;
        }
        this.alpha = factor;
    }

    @Override
    protected Num calculate(int index) {
        if (index <= getBarSeries().getBeginIndex()) {
            // 用第一个保留的价格初始化 VIDYA
            return indicator.getValue(index);
        }

        Num currentPrice = indicator.getValue(index);
        if (!Num.isFinite(currentPrice) || !Num.isFinite(alpha)) {
            return NaN.NaN;
        }
        Num previousVIDYA = getValue(index - 1);
        if (!Num.isFinite(previousVIDYA)) {
            // 在没有任何数值的 K 线之后，从当前价格重新开始交易，就像 EMA 那样
            return currentPrice;
        }
        try {
            // 计算 Chande 动量振荡器（CMO）；其计算结果可能需要四舍五入，因为数字上下文不允许出现过多的小数位。
            Num cmo = cmoIndicator.getValue(index);

            // 将 VIDYA 时期的 EMA 因子乘以标准化后的|CMO|
            Num smoothingConstant = cmo.abs()
                    .dividedBy(indicator.getBarSeries().numFactory().hundred())
                    .multipliedBy(alpha);

            // 使用平滑常数计算 VIDYA
            Num vidya = previousVIDYA.plus(smoothingConstant.multipliedBy(currentPrice.minus(previousVIDYA)));
            return Num.isFinite(vidya) ? vidya : NaN.NaN;
        } catch (ArithmeticException exception) {
            // 数字上下文在四舍五入后无法表示结果
            return NaN.NaN;
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        return cmoIndicator.getCountOfUnstableBars();
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " cmoPeriod: " + cmoPeriod + " vidyaPeriod: " + vidyaPeriod;
    }

    private static Indicator<Num> validatedSource(Indicator<Num> indicator, int vidyaPeriod) {
        if (vidyaPeriod < 1) {
            throw new IllegalArgumentException("vidyaPeriod must be >= 1");
        }
        return indicator;
    }
}
