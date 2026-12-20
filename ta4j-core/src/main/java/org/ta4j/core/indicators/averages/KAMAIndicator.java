/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.indicators.helpers.RunningTotalIndicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.Num;

/**
 * Kaufman 的自适应移动平均线（KAMA）指标。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:kaufman_s_adaptive_moving_average">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:kaufman_s_adaptive_moving_average</a>
 */
public class KAMAIndicator extends RecursiveCachedIndicator<Num> {

    private final Indicator<Num> price;
    private final transient RunningTotalIndicator volatilityTotal;
    private final int barCountEffectiveRatio;
    private final Num fastest;
    private final Num slowest;
    private final int unstableBars;

    /**
     * 构造方法。
     *
     * @param price                  价格
     * @param barCountEffectiveRatio 有效比率的时间周期（通常为 10）
     * @param barCountFast           时间帧快（通常为 2）
     * @param barCountSlow           时间周期较慢（通常为 30）
     */
    public KAMAIndicator(Indicator<Num> price, int barCountEffectiveRatio, int barCountFast, int barCountSlow) {
        super(price);
        this.price = price;
        this.volatilityTotal = new RunningTotalIndicator(new CachedIndicator<Num>(price) {
            @Override
            protected Num calculate(int index) {
                return index == 0 ? getBarSeries().numFactory().zero()
                        : price.getValue(index).minus(price.getValue(index - 1)).abs();
            }

            @Override
            public int getCountOfUnstableBars() {
                return price.getCountOfUnstableBars() + 1;
            }
        }, barCountEffectiveRatio);
        this.barCountEffectiveRatio = barCountEffectiveRatio;
        final var numFactory = getBarSeries().numFactory();
        final var two = numFactory.two();
        this.fastest = two.dividedBy(numFactory.numOf(barCountFast + 1));
        this.slowest = two.dividedBy(numFactory.numOf(barCountSlow + 1));
        this.unstableBars = price.getCountOfUnstableBars() + barCountEffectiveRatio;
    }

    /**
     * 使用以下默认参数构造指标：
     *
     * <ul>
     * <li>{@code barCountEffectiveRatio} = 10
     * <li>{@code barCountFast} = 2
     * <li>{@code barCountSlow} = 30
     * </ul>
     *
     * @param price 价格指标
     */
    public KAMAIndicator(Indicator<Num> price) {
        this(price, 10, 2, 30);
    }

    @Override
    protected Num calculate(int index) {
        Num currentPrice = price.getValue(index);
        if (index < barCountEffectiveRatio) {
            return currentPrice;
        }
        /*
         * 效率比（ER）= 变动幅度 / 波动总量。变动幅度 = ABS(收盘价 - 10 个周期前的收盘价)。波动总量 = Sum10(ABS(收盘价 -
         * 前收盘价))，即最近十次价格变动绝对值之和。
         */
        int startChangeIndex = Math.max(0, index - barCountEffectiveRatio);
        Num change = currentPrice.minus(price.getValue(startChangeIndex)).abs();
        Num volatility;
        if (barCountEffectiveRatio > 1 && startChangeIndex >= getBarSeries().getBeginIndex()
                && (!(getBarSeries().numFactory().zero() instanceof DecimalNum decimal)
                        || decimal.getMathContext().getPrecision() >= 16)) {
            volatility = volatilityTotal.getValue(index);
        } else {
            volatility = getBarSeries().numFactory().zero();
            for (int i = startChangeIndex; i < index; i++) {
                volatility = volatility.plus(price.getValue(i + 1).minus(price.getValue(i)).abs());
            }
        }
        Num er = change.dividedBy(volatility);
        /*
         * 平滑常数（SC）= [ER × (最快 SC - 最慢 SC) + 最慢 SC]² = [ER × (2/(2+1) - 2/(30+1)) +
         * 2/(30+1)]²
         */
        Num sc = er.multipliedBy(fastest.minus(slowest)).plus(slowest).pow(2);
        /*
         * KAMA 当前 KAMA = 之前 KAMA + SC x (价格 - 之前 KAMA)
         */
        Num priorKAMA = getValue(index - 1);
        return priorKAMA.plus(sc.multipliedBy(currentPrice.minus(priorKAMA)));
    }

    @Override
    public int getCountOfUnstableBars() {
        return unstableBars;
    }

}
