/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.Indicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 变化率（ROCIndicator）指标（也称为“动量”指标）。
 *
 * <p>
 * ROC 指标的计算是将当前值与“n”个周期前的价值进行比较。
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/p/pricerateofchange.asp">https://www.investopedia.com/terms/p/pricerateofchange.asp</a>
 */
public class ROCIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param barCount  时间周期（不能为负数）。
     * @throws IllegalArgumentException 如果 {@code barCount} 是负数
     */
    public ROCIndicator(Indicator<Num> indicator, int barCount) {
        super(validatedSource(indicator, barCount));
        this.indicator = indicator;
        this.barCount = barCount;
    }

    private static Indicator<Num> validatedSource(Indicator<Num> indicator, int barCount) {
        // 负的回顾时间会将每根 K 线与后面的一个进行比较。
        if (barCount < 0) {
            throw new IllegalArgumentException("barCount must not be negative");
        }
        return indicator;
    }

    @Override
    protected Num calculate(int index) {
        int nIndex = Math.max(index - barCount, 0);
        Num nPeriodsAgoValue = indicator.getValue(nIndex);
        Num currentValue = indicator.getValue(index);
        try {
            Num roc = currentValue.minus(nPeriodsAgoValue)
                    .dividedBy(nPeriodsAgoValue)
                    .multipliedBy(getBarSeries().numFactory().hundred());
            return Num.isFinite(roc) ? roc : NaN.NaN;
        } catch (ArithmeticException unrepresentable) {
            // 活跃的 MathContext 无法表示变化或比例，例如，具有无限精度但非终止的商
            return NaN.NaN;
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + barCount;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
