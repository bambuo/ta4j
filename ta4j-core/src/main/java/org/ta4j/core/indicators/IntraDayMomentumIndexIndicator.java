/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.OpenPriceIndicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.indicators.numeric.UnaryOperationIndicator;
import org.ta4j.core.num.Num;

/**
 * IntraDay 动量指数指标。
 * <p>
 * IntraDay 动量指数是衡量证券趋势强度的指标。 它利用每根 K 线的开盘价与收盘价的差值来计算动量。更多详细信息，请参考：<a href=
 * "https://library.tradingtechnologies.com/trade/chrt-ti-intraday-momentum-index.html"></a>
 * </p>
 */
public class IntraDayMomentumIndexIndicator extends CachedIndicator<Num> {
    private final transient SMAIndicator averageCloseOpenDiff;
    private final transient SMAIndicator averageOpenCloseDiff;

    private final int barCount;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     */
    public IntraDayMomentumIndexIndicator(final BarSeries series, final int barCount) {
        super(series);

        // 计算 K 线的实体部分（收盘价 - 开盘价）
        final BinaryOperationIndicator realBody = BinaryOperationIndicator.difference(new ClosePriceIndicator(series),
                new OpenPriceIndicator(series));

        // 将实体转换为收盘-开盘和开盘-收盘的差异
        final var closeOpenDiff = BinaryOperationIndicator.max(realBody, 0);
        final var openCloseDiff = UnaryOperationIndicator.abs(BinaryOperationIndicator.min(realBody, 0));

        // 计算差异的 SMA
        this.averageCloseOpenDiff = new SMAIndicator(closeOpenDiff, barCount);
        this.averageOpenCloseDiff = new SMAIndicator(openCloseDiff, barCount);

        this.barCount = barCount;
    }

    @Override
    protected Num calculate(int index) {
        // 返回 NaN 用于不稳定的 K 线
        if (index < this.getCountOfUnstableBars()) {
            return NaN;
        }

        // 计算差异的平均值
        Num avgCloseOpenValue = this.averageCloseOpenDiff.getValue(index);
        Num avgOpenCloseValue = this.averageOpenCloseDiff.getValue(index);

        // 计算动量指数
        return avgCloseOpenValue.dividedBy((avgCloseOpenValue.plus(avgOpenCloseValue)))
                .multipliedBy(getBarSeries().numFactory().hundred());
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(averageCloseOpenDiff.getCountOfUnstableBars(), averageOpenCloseDiff.getCountOfUnstableBars());
    }
}
