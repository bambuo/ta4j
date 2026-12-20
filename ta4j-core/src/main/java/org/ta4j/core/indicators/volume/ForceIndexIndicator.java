/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.DifferenceIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.num.Num;

/**
 * 强制索引指标
 *
 * <p>
 * 力量指标结合了价格动能和成交量：
 *
 * <pre>
 * rawForce(i) = (close(i) - close(i - 1)) * volume(i)
 * FI(i)       = EMA(rawForce, N)
 * </pre>
 *
 * <p>
 * 正值表示买入压力，负值表示卖出压力。
 *
 * @see <a href=
 *      "https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-indicators/force-index">StockCharts:
 *      力量指数</a>
 * @see <a href=
 *      "https://www.investopedia.com/terms/f/force-index.asp">Investopedia:
 *      力量指数</a>
 * @since 0.22.4
 */
public class ForceIndexIndicator extends CachedIndicator<Num> {

    /** 默认 EMA 周期。 */
    public static final int DEFAULT_BAR_COUNT = 13;

    private final int barCount;

    @SuppressWarnings("unused")
    private final Indicator<Num> closePriceIndicator;

    @SuppressWarnings("unused")
    private final Indicator<Num> volumeIndicator;

    private final transient DifferenceIndicator closePriceDifferenceIndicator;
    private final transient Indicator<Num> rawForceIndexIndicator;
    private final transient EMAIndicator smoothedForceIndexIndicator;

    /**
     * Constructor 使用标准的 13 期平滑算法。
     *
     * @param series K 线序列
     * @since 0.22.4
     */
    public ForceIndexIndicator(final BarSeries series) {
        this(validatedConfig(series, DEFAULT_BAR_COUNT));
    }

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 平滑期（必须大于 0）
     * @since 0.22.4
     */
    public ForceIndexIndicator(final BarSeries series, final int barCount) {
        this(validatedConfig(series, barCount));
    }

    /**
     * Constructor 使用标准的 13 期平滑算法。
     *
     * @param closePriceIndicator 关闭价格指标
     * @param volumeIndicator     成交量指标
     * @since 0.22.4
     */
    public ForceIndexIndicator(final Indicator<Num> closePriceIndicator, final Indicator<Num> volumeIndicator) {
        this(validatedConfig(closePriceIndicator, volumeIndicator, DEFAULT_BAR_COUNT));
    }

    /**
     * 构造方法。
     *
     * @param closePriceIndicator 关闭价格指标
     * @param volumeIndicator     成交量指标
     * @param barCount            平滑期（必须大于 0）
     * @since 0.22.4
     */
    public ForceIndexIndicator(final Indicator<Num> closePriceIndicator, final Indicator<Num> volumeIndicator,
            final int barCount) {
        this(validatedConfig(closePriceIndicator, volumeIndicator, barCount));
    }

    private ForceIndexIndicator(Config config) {
        super(config.smoothedForceIndexIndicator());
        this.barCount = config.barCount();
        this.closePriceIndicator = config.closePriceIndicator();
        this.volumeIndicator = config.volumeIndicator();
        this.closePriceDifferenceIndicator = config.closePriceDifferenceIndicator();
        this.rawForceIndexIndicator = config.rawForceIndexIndicator();
        this.smoothedForceIndexIndicator = config.smoothedForceIndexIndicator();
    }

    private static Config validatedConfig(final BarSeries series, final int barCount) {
        return validatedConfig(new ClosePriceIndicator(series), new VolumeIndicator(series), barCount);
    }

    private static Config validatedConfig(final Indicator<Num> closePriceIndicator,
            final Indicator<Num> volumeIndicator, final int barCount) {
        BarSeries series = IndicatorUtils.requireSameSeries(closePriceIndicator, volumeIndicator);
        validateBarCount(barCount);
        DifferenceIndicator closePriceDifferenceIndicator = new DifferenceIndicator(closePriceIndicator);
        Indicator<Num> rawForceIndexIndicator = BinaryOperationIndicator.product(closePriceDifferenceIndicator,
                volumeIndicator);
        EMAIndicator smoothedForceIndexIndicator = new EMAIndicator(rawForceIndexIndicator, barCount);
        return new Config(series, closePriceIndicator, volumeIndicator, barCount, closePriceDifferenceIndicator,
                rawForceIndexIndicator, smoothedForceIndexIndicator);
    }

    @Override
    protected Num calculate(final int index) {
        final Num forceIndexValue = smoothedForceIndexIndicator.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        if (Num.isNaNOrNull(forceIndexValue)) {
            return NaN;
        }

        return forceIndexValue;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    /**
     * 返回 Force Index 值的第一个稳定索引。
     *
     * @return 不稳定期的 K 线数量
     */
    @Override
    public int getCountOfUnstableBars() {
        final int rawUnstableBars = Math.max(closePriceDifferenceIndicator.getCountOfUnstableBars(),
                volumeIndicator.getCountOfUnstableBars());
        return rawUnstableBars + smoothedForceIndexIndicator.getCountOfUnstableBars();
    }

    /**
     * 返回包括已配置周期在内的指标标签
     *
     * @return 字符串表示
     */
    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

    private static void validateBarCount(final int barCount) {
        if (barCount <= 0) {
            throw new IllegalArgumentException("Force Index barCount must be greater than 0");
        }
    }

    private record Config(BarSeries series, Indicator<Num> closePriceIndicator, Indicator<Num> volumeIndicator,
            int barCount, DifferenceIndicator closePriceDifferenceIndicator, Indicator<Num> rawForceIndexIndicator,
            EMAIndicator smoothedForceIndexIndicator) {
    }
}
