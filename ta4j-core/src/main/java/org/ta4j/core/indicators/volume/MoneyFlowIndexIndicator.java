/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.PreviousValueIndicator;
import org.ta4j.core.indicators.helpers.RunningTotalIndicator;
import org.ta4j.core.indicators.helpers.TypicalPriceIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.Num;

/**
 * 资金流量指数（MFI）指标
 * <p>
 * MFI 是 RSI 的成交量加权版本，能够显示买卖压力的变化。它同时使用价格和成交量来衡量买卖压力。更多详细信息，请参考@see: <a href=
 * "https://school.stockcharts.com/doku.php?id=technical_indicators:money_flow_index_mfi"></a>。
 * </p>
 */
public class MoneyFlowIndexIndicator extends CachedIndicator<Num> {

    private final PreviousValueIndicator previousTypicalPrice;
    private final TypicalPriceIndicator typicalPrice;
    private final VolumeIndicator volume;
    private final transient RunningTotalIndicator positiveTotal;
    private final transient RunningTotalIndicator negativeTotal;
    private final int barCount;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     */
    public MoneyFlowIndexIndicator(BarSeries series, int barCount) {
        super(series);

        // 为该序列计算典型价格和成交量
        this.typicalPrice = new TypicalPriceIndicator(series);
        this.previousTypicalPrice = new PreviousValueIndicator(this.typicalPrice);
        this.volume = new VolumeIndicator(series);
        this.barCount = barCount;
        this.positiveTotal = new RunningTotalIndicator(moneyFlow(series, true), barCount);
        this.negativeTotal = new RunningTotalIndicator(moneyFlow(series, false), barCount);
    }

    @Override
    protected Num calculate(int index) {
        // 返回 NaN 用于不稳定的 K 线
        if (index < this.getCountOfUnstableBars()) {
            return NaN;
        }

        final var numFactory = getBarSeries().numFactory();
        Num sumOfPositiveMoneyFlowVolume;
        Num sumOfNegativeMoneyFlowVolume;

        // 从第一根 K 线或窗口的起始位置开始
        int startIndex = Math.max(0, index - barCount + 1);
        if (barCount > 1 && startIndex >= getBarSeries().getBeginIndex()
                && (!(numFactory.zero() instanceof DecimalNum decimal)
                        || decimal.getMathContext().getPrecision() >= 16)) {
            sumOfPositiveMoneyFlowVolume = positiveTotal.getValue(index);
            sumOfNegativeMoneyFlowVolume = negativeTotal.getValue(index);
        } else {
            sumOfPositiveMoneyFlowVolume = numFactory.zero();
            sumOfNegativeMoneyFlowVolume = numFactory.zero();
            for (int i = startIndex; i <= index; i++) {
                Num currentTypicalPriceValue = typicalPrice.getValue(i);
                Num previousTypicalPriceValue = previousTypicalPrice.getValue(i);
                Num currentVolume = volume.getValue(i);

                Num rawMoneyFlowValue = currentTypicalPriceValue.multipliedBy(currentVolume);
                if (currentTypicalPriceValue.isGreaterThan(previousTypicalPriceValue)) {
                    sumOfPositiveMoneyFlowVolume = sumOfPositiveMoneyFlowVolume.plus(rawMoneyFlowValue);
                } else if (currentTypicalPriceValue.isLessThan(previousTypicalPriceValue)) {
                    sumOfNegativeMoneyFlowVolume = sumOfNegativeMoneyFlowVolume.plus(rawMoneyFlowValue);
                }
            }
        }

        // 计算资金流量比率和指数。
        Num moneyFlowRatio = sumOfPositiveMoneyFlowVolume.max(numFactory.one())
                .dividedBy(sumOfNegativeMoneyFlowVolume.max(numFactory.one()));

        // 计算 MFI。使用 max 函数以防止除以零的情况发生。
        return numFactory.hundred().minus((numFactory.hundred().dividedBy((numFactory.one().plus(moneyFlowRatio)))));
    }

    private Indicator<Num> moneyFlow(BarSeries series, boolean positive) {
        return new CachedIndicator<Num>(series) {
            @Override
            protected Num calculate(int index) {
                Num current = typicalPrice.getValue(index);
                Num previous = previousTypicalPrice.getValue(index);
                Num raw = current.multipliedBy(volume.getValue(index));
                boolean matches = positive ? current.isGreaterThan(previous) : current.isLessThan(previous);
                return matches ? raw : getBarSeries().numFactory().zero();
            }

            @Override
            public int getCountOfUnstableBars() {
                return previousTypicalPrice.getCountOfUnstableBars();
            }
        };
    }

    @Override
    public int getCountOfUnstableBars() {
        return previousTypicalPrice.getCountOfUnstableBars() + barCount - 1;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
