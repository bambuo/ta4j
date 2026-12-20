/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.trend.UpTrendIndicator;
import org.ta4j.core.num.Num;

/**
 * 暗云 K 线指标
 *
 * <p>
 * <strong>Deprecated.</strong> 请改用 {@link DarkCloudCoverIndicator}。
 * 这个模型采用了一种用于向后兼容的差异化公式：它用前一个<em>close</em>与当前价格之间的差距来衡量波动，用固定比例的开盘价来分类两个交易体（而不是使用共享的适应性长体基线），并在之前的上涨趋势中触发信号。
 * 迁移到 {@link DarkCloudCoverIndicator}
 * 意味着采用那种行为——突破前期高点，采取自适应长阳形态，没有趋势门控——不将其委托给其他系统。
 *
 * @see <a href="https://www.investopedia.com/terms/d/darkcloud.asp">
 *      https://www.investopedia.com/terms/d/darkcloud.asp</a>
 * @since 0.22.2
 * @deprecated 用 {@link DarkCloudCoverIndicator} 代替
 */
@Deprecated
public class DarkCloudIndicator extends CachedIndicator<Boolean> {

    private final UpTrendIndicator trendIndicator;
    private final CandleBodyIndicator bodyIndicator;
    private final Num bigBodyThresholdPercentage;

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public DarkCloudIndicator(final BarSeries series) {
        this(series, series.numFactory().numOf(0.03));
    }

    /**
     * 构造方法。
     *
     * @param series                     K 线序列
     * @param bigBodyThresholdPercentage 百分比用于判断一根 K 线是否有较大的实体
     */
    public DarkCloudIndicator(final BarSeries series, final Num bigBodyThresholdPercentage) {
        super(series);
        this.trendIndicator = new UpTrendIndicator(series);
        this.bodyIndicator = new CandleBodyIndicator(series);
        this.bigBodyThresholdPercentage = bigBodyThresholdPercentage;
    }

    @Override
    protected Boolean calculate(int index) {
        // 确认状态在每根 K 线上都会上升，而不仅仅是当模式匹配时。
        boolean upTrend = trendIndicator.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return false;
        }

        Bar firstBar = getBarSeries().getBar(index - 1);
        Bar secondBar = getBarSeries().getBar(index);
        Num firstBarPercentage = this.bodyIndicator.getValue(index - 1).dividedBy(firstBar.getOpenPrice());
        Num secondBarPercentage = this.bodyIndicator.getValue(index).dividedBy(secondBar.getOpenPrice());
        Num firstBarMiddlePoint = firstBar.getClosePrice()
                .minus(firstBar.getOpenPrice())
                .dividedBy(getBarSeries().numFactory().numOf(2))
                .plus(firstBar.getOpenPrice());

        return firstBar.isBullish() && firstBarPercentage.isGreaterThanOrEqual(bigBodyThresholdPercentage)
                && secondBar.isBearish() && secondBarPercentage.isGreaterThanOrEqual(bigBodyThresholdPercentage)
                && secondBar.getOpenPrice().isGreaterThan(firstBar.getClosePrice())
                && secondBar.getClosePrice().isLessThan(firstBarMiddlePoint) && upTrend;
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(1, trendIndicator.getCountOfUnstableBars());
    }
}
