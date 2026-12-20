/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 围绕中间值计算出的通用上或下带指标。
 *
 * <p>
 * 该带的计算方式如下：
 * <ul>
 * <li>{@code UPPER}: {@code middle + multiplier * width}</li>
 * <li>{@code LOWER}: {@code middle - multiplier * width}</li>
 * </ul>
 *
 * <p>
 * 当提供中间值和宽度指标时，这对于构建诸如布林式、VWAP 或其他自定义区间等指标 envelopes 非常有用。
 *
 * @since 0.22.3
 */
public class BandIndicator extends CachedIndicator<Num> {

    /**
     * 与中间点相对的波段方向。
     *
     * @since 0.22.3
     */
    public enum BandType {
        UPPER, LOWER
    }

    private final Indicator<Num> middleIndicator;
    private final Indicator<Num> widthIndicator;
    private final Num multiplier;
    private final BandType bandType;

    /**
     * 构造方法。
     *
     * @param middleIndicator 中间指标（例如移动平均线）
     * @param widthIndicator  宽度指标（例如标准差）。
     * @param multiplier      应用于宽度的大小因子
     * @param bandType        是否需要计算上界或下界
     * @since 0.22.3
     */
    public BandIndicator(Indicator<Num> middleIndicator, Indicator<Num> widthIndicator, Number multiplier,
            BandType bandType) {
        this(validatedConfig(middleIndicator, widthIndicator, multiplier, bandType));
    }

    private BandIndicator(Config config) {
        super(config.middleIndicator(), config.widthIndicator());
        this.middleIndicator = config.middleIndicator();
        this.widthIndicator = config.widthIndicator();
        this.bandType = config.bandType();
        this.multiplier = config.multiplier();
    }

    private static Config validatedConfig(Indicator<Num> middleIndicator, Indicator<Num> widthIndicator,
            Number multiplier, BandType bandType) {
        BarSeries series = requireSameSeries(middleIndicator, widthIndicator);
        Indicator<Num> validatedMiddleIndicator = Objects.requireNonNull(middleIndicator,
                "middleIndicator must not be null");
        Indicator<Num> validatedWidthIndicator = Objects.requireNonNull(widthIndicator,
                "widthIndicator must not be null");
        BandType validatedBandType = Objects.requireNonNull(bandType, "bandType must not be null");
        Num validatedMultiplier = series.numFactory()
                .numOf(Objects.requireNonNull(multiplier, "multiplier must not be null"));
        if (Num.isNaNOrNull(validatedMultiplier)) {
            throw new IllegalArgumentException("multiplier must be a valid number");
        }
        return new Config(series, validatedMiddleIndicator, validatedWidthIndicator, validatedMultiplier,
                validatedBandType);
    }

    /**
     * 在请求的索引处计算指标值。
     */
    @Override
    protected Num calculate(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num middle = middleIndicator.getValue(index);
        Num width = widthIndicator.getValue(index);
        if (Num.isNaNOrNull(middle) || Num.isNaNOrNull(width)) {
            return NaN.NaN;
        }
        Num offset = width.multipliedBy(multiplier);
        return bandType == BandType.UPPER ? middle.plus(offset) : middle.minus(offset);
    }

    /**
     * 返回在数值变得可靠之前所需的不稳定 K 线的数量。
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(middleIndicator.getCountOfUnstableBars(), widthIndicator.getCountOfUnstableBars());
    }

    /**
     * 返回此组件的字符串表示形式。
     */
    @Override
    public String toString() {
        return getClass().getSimpleName() + " bandType: " + bandType;
    }

    /**
     * 验证后返回相同的序列。
     */
    private static BarSeries requireSameSeries(Indicator<?> middleIndicator, Indicator<?> widthIndicator) {
        Objects.requireNonNull(middleIndicator, "middleIndicator must not be null");
        Objects.requireNonNull(widthIndicator, "widthIndicator must not be null");
        BarSeries series = Objects.requireNonNull(middleIndicator.getBarSeries(),
                "middleIndicator must reference a bar series");
        if (!Objects.equals(series, widthIndicator.getBarSeries())) {
            throw new IllegalArgumentException("Indicators must share the same bar series");
        }
        return series;
    }

    private record Config(BarSeries series, Indicator<Num> middleIndicator, Indicator<Num> widthIndicator,
            Num multiplier, BandType bandType) {
    }
}
