/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.bollinger.BollingerBandFacade;
import org.ta4j.core.indicators.donchian.DonchianChannelFacade;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.PercentRankIndicator;
import org.ta4j.core.indicators.helpers.SumIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.num.Num;

/**
 * 由 ATR、布林带宽度和达文尼宽度构成的复合收缩得分。
 *
 * <p>
 * 每个组成部分都被转换为滚动百分比等级，然后取倒数，这样较高的分数意味着市场管制更为严格。最终的指标返回一个 {@code 0-100}
 * 等级的分数，其中接近 {@code 100} 的数值表示市场管制更为严格。
 * </p>
 *
 * @since 0.22.7
 */
public class CompressionIndicator extends CachedIndicator<Num> {

    private static final Number DEFAULT_BOLLINGER_K = 2;

    private final Indicator<Num> atrPercentIndicator;
    private final Indicator<Num> bollingerWidthIndicator;
    private final Indicator<Num> donchianWidthIndicator;
    private final transient Indicator<Num> atrCompressionIndicator;
    private final transient Indicator<Num> bollingerCompressionIndicator;
    private final transient Indicator<Num> donchianCompressionIndicator;
    private final transient Indicator<Num> compositeIndicator;
    private final int barCount;
    private final int percentileBarCount;

    /**
     * 使用与基础窗口相同的 K 线计数和百分比区间回测，创建一个压缩评分。
     *
     * @param series   K 线序列
     * @param barCount 指标和百分位窗口大小。
     * @since 0.22.7
     */
    public CompressionIndicator(BarSeries series, int barCount) {
        this(validatedConfig(series, barCount, barCount));
    }

    /**
     * 从价格衍生的波动率输入中创建压缩分数。
     *
     * @param series             K 线序列
     * @param barCount           用于 ATR/布林指标/狄克森指标的窗口。
     * @param percentileBarCount 用于百分比排名的滚动回顾时间
     * @since 0.22.7
     */
    public CompressionIndicator(BarSeries series, int barCount, int percentileBarCount) {
        this(validatedConfig(series, barCount, percentileBarCount));
    }

    /**
     * 从明确的成分指标中计算出压缩得分。
     *
     * @param atrPercentIndicator     以价格百分比表示的 ATR
     * @param bollingerWidthIndicator 布林格带宽指标
     * @param donchianWidthIndicator  唐奇宽度指标
     * @param barCount                基础指标所使用的窗口
     * @param percentileBarCount      用于百分比排名的滚动回顾时间
     * @since 0.22.7
     */
    public CompressionIndicator(Indicator<Num> atrPercentIndicator, Indicator<Num> bollingerWidthIndicator,
            Indicator<Num> donchianWidthIndicator, int barCount, int percentileBarCount) {
        this(validatedConfig(atrPercentIndicator, bollingerWidthIndicator, donchianWidthIndicator, barCount,
                percentileBarCount));
    }

    private CompressionIndicator(Config config) {
        super(config.compositeIndicator());
        this.barCount = config.barCount();
        this.percentileBarCount = config.percentileBarCount();
        this.atrPercentIndicator = config.atrPercentIndicator();
        this.bollingerWidthIndicator = config.bollingerWidthIndicator();
        this.donchianWidthIndicator = config.donchianWidthIndicator();
        this.atrCompressionIndicator = config.atrCompressionIndicator();
        this.bollingerCompressionIndicator = config.bollingerCompressionIndicator();
        this.donchianCompressionIndicator = config.donchianCompressionIndicator();
        this.compositeIndicator = config.compositeIndicator();
    }

    private static Config validatedConfig(BarSeries series, int barCount, int percentileBarCount) {
        return validatedConfig(buildAtrPercent(series, barCount), buildBollingerWidth(series, barCount),
                buildDonchianWidth(series, barCount), barCount, percentileBarCount);
    }

    private static Config validatedConfig(Indicator<Num> atrPercentIndicator, Indicator<Num> bollingerWidthIndicator,
            Indicator<Num> donchianWidthIndicator, int barCount, int percentileBarCount) {
        BarSeries series = IndicatorUtils.requireSameSeries(atrPercentIndicator, bollingerWidthIndicator,
                donchianWidthIndicator);
        if (barCount < 1) {
            throw new IllegalArgumentException("barCount must be greater than zero");
        }
        if (percentileBarCount < 1) {
            throw new IllegalArgumentException("percentileBarCount must be greater than zero");
        }
        Indicator<Num> atrCompressionIndicator = invertedPercentRank(atrPercentIndicator, percentileBarCount);
        Indicator<Num> bollingerCompressionIndicator = invertedPercentRank(bollingerWidthIndicator, percentileBarCount);
        Indicator<Num> donchianCompressionIndicator = invertedPercentRank(donchianWidthIndicator, percentileBarCount);
        Indicator<Num> compositeIndicator = NumericIndicator
                .of(new SumIndicator(atrCompressionIndicator, bollingerCompressionIndicator,
                        donchianCompressionIndicator))
                .dividedBy(3);
        return new Config(series, atrPercentIndicator, bollingerWidthIndicator, donchianWidthIndicator,
                atrCompressionIndicator, bollingerCompressionIndicator, donchianCompressionIndicator,
                compositeIndicator, barCount, percentileBarCount);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.7
     */
    @Override
    protected Num calculate(int index) {
        return compositeIndicator.getValue(index);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.7
     */
    @Override
    public int getCountOfUnstableBars() {
        return compositeIndicator.getCountOfUnstableBars();
    }

    /**
     * @return 基于 ATR 的压缩子分数
     * @since 0.22.7
     */
    public Indicator<Num> getAtrCompressionIndicator() {
        return atrCompressionIndicator;
    }

    /**
     * @return 布林带宽度压缩子分数
     * @since 0.22.7
     */
    public Indicator<Num> getBollingerCompressionIndicator() {
        return bollingerCompressionIndicator;
    }

    /**
     * @return 唐吉诃德宽度压缩子分数
     * @since 0.22.7
     */
    public Indicator<Num> getDonchianCompressionIndicator() {
        return donchianCompressionIndicator;
    }

    /**
     * @return 构建组件输入时用于计算度量值的 K 线数量
     * @since 0.22.7
     */
    public int getBarCount() {
        return barCount;
    }

    /**
     * @return 用于标准化成分输入的百分位回溯方法
     * @since 0.22.7
     */
    public int getPercentileBarCount() {
        return percentileBarCount;
    }

    private static Indicator<Num> buildAtrPercent(BarSeries series, int barCount) {
        Indicator<Num> close = new ClosePriceIndicator(series);
        return NumericIndicator.of(new ATRIndicator(series, barCount)).dividedBy(close).multipliedBy(100);
    }

    private static Indicator<Num> buildBollingerWidth(BarSeries series, int barCount) {
        return new BollingerBandFacade(series, barCount, DEFAULT_BOLLINGER_K).bandwidth();
    }

    private static Indicator<Num> buildDonchianWidth(BarSeries series, int barCount) {
        DonchianChannelFacade donchian = new DonchianChannelFacade(series, barCount);
        return donchian.upper().minus(donchian.lower()).dividedBy(donchian.middle()).multipliedBy(100);
    }

    private static Indicator<Num> invertedPercentRank(Indicator<Num> indicator, int percentileBarCount) {
        return NumericIndicator.of(new PercentRankIndicator(indicator, percentileBarCount)).multipliedBy(-1).plus(100);
    }

    private record Config(BarSeries series, Indicator<Num> atrPercentIndicator, Indicator<Num> bollingerWidthIndicator,
            Indicator<Num> donchianWidthIndicator, Indicator<Num> atrCompressionIndicator,
            Indicator<Num> bollingerCompressionIndicator, Indicator<Num> donchianCompressionIndicator,
            Indicator<Num> compositeIndicator, int barCount, int percentileBarCount) {
    }
}
