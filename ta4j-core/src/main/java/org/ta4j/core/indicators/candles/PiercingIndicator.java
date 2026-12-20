/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.trend.DownTrendIndicator;
import org.ta4j.core.num.Num;

/**
 * 穿透 K 线图指标。
 *
 * <p>
 * <strong>Deprecated.</strong> 请改用 {@link PiercingLineIndicator}。
 * 这个模型采用了一种用于向后兼容的差异化公式：它用前一个<em>close</em>与当前价格的差值来衡量差距（而不是使用前一个低点），并以固定百分比的开盘价来分类两个区间（而不是使用共享的适应性长区间基线），并在之前的下降趋势中触发信号。
 * 迁移到 {@link PiercingLineIndicator}
 * 意味着采用那种行为——以先前的低点作为支撑进行突破，采用自适应长体形态，不采用趋势门控策略——而不是将其委托给其他系统。
 *
 * @see <a href="https://www.investopedia.com/terms/piercing-pattern.asp">
 *      https://www.investopedia.com/terms/piercing-pattern.asp</a>
 * @since 0.22.2
 * @deprecated 用 {@link PiercingLineIndicator} 代替
 */
@Deprecated
public class PiercingIndicator extends CachedIndicator<Boolean> {

    private final DownTrendIndicator trendIndicator;
    private final CandleBodyIndicator bodyIndicator;
    private final Num bigBodyThresholdPercentage;

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public PiercingIndicator(final BarSeries series) {
        this(series, series.numFactory().numOf(0.03));
    }

    /**
     * 构造方法。
     *
     * @param series                     K 线序列
     * @param bigBodyThresholdPercentage 百分比用于判断一根 K 线是否有较大的实体
     */
    public PiercingIndicator(final BarSeries series, final Num bigBodyThresholdPercentage) {
        super(series);
        this.trendIndicator = new DownTrendIndicator(series);
        this.bodyIndicator = new CandleBodyIndicator(series);
        this.bigBodyThresholdPercentage = bigBodyThresholdPercentage;
    }

    @Override
    protected Boolean calculate(int index) {
        // 确认状态在每根 K 线上都会上升，而不仅仅是当模式匹配时。
        boolean downTrend = trendIndicator.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return false;
        }

        Bar firstBar = getBarSeries().getBar(index - 1);
        Bar secondBar = getBarSeries().getBar(index);
        Num firstBarPercentage = this.bodyIndicator.getValue(index - 1).dividedBy(firstBar.getOpenPrice());
        Num secondBarPercentage = this.bodyIndicator.getValue(index).dividedBy(secondBar.getOpenPrice());
        Num firstBarMiddlePoint = firstBar.getOpenPrice()
                .minus(firstBar.getClosePrice())
                .dividedBy(getBarSeries().numFactory().numOf(2))
                .plus(firstBar.getClosePrice());

        return firstBar.isBearish() && firstBarPercentage.isGreaterThanOrEqual(bigBodyThresholdPercentage)
                && secondBar.isBullish() && secondBarPercentage.isGreaterThanOrEqual(bigBodyThresholdPercentage)
                && secondBar.getOpenPrice().isLessThan(firstBar.getClosePrice())
                && secondBar.getClosePrice().isGreaterThan(firstBarMiddlePoint) && downTrend;
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(1, trendIndicator.getCountOfUnstableBars());
    }
}
