/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.helpers.BandIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.serialization.ComponentDescriptor;
import org.ta4j.core.serialization.ComponentSerialization;

/**
 * 基于 VWAP 的带价区间，计算方式为 VWAP 加上乘数再乘以标准差。
 * <p>
 * 这些带状图遵循了 Bollinger Bands 在 VWAP 和锚定 VWAP
 * 案例中的语义，能够快速了解价值区间、波动范围以及潜在的平均回归趋势。其使用的 VWAP 窗口/锚定定义与所提供的其他指标一致。
 *
 * @since 0.19
 */
public class VWAPBandIndicator extends CachedIndicator<Num> {

    /**
     * 计算支撑带的方向，以 VWAP 为基准
     *
     * @since 0.19
     */
    public enum BandType {
        UPPER, LOWER
    }

    private final AbstractVWAPIndicator vwapIndicator;
    private final Indicator<Num> standardDeviationIndicator;
    private final Num multiplier;
    private final transient BandIndicator band;
    private final BandType bandType;

    /**
     * 构造方法。
     *
     * @param vwapIndicator              VWAP 指标
     * @param standardDeviationIndicator VWAP 标准差指标
     * @param multiplier                 偏移的标准差数量
     * @param bandType                   上轨或下轨选择
     *
     * @since 0.19
     */
    public VWAPBandIndicator(AbstractVWAPIndicator vwapIndicator, Indicator<Num> standardDeviationIndicator,
            Number multiplier, BandType bandType) {
        this(validatedConfig(vwapIndicator, standardDeviationIndicator, multiplier, bandType));
    }

    private VWAPBandIndicator(Config config) {
        super(config.band());
        this.vwapIndicator = config.vwapIndicator();
        this.standardDeviationIndicator = config.standardDeviationIndicator();
        this.bandType = config.bandType();
        this.multiplier = config.multiplier();
        this.band = config.band();
    }

    private static Config validatedConfig(AbstractVWAPIndicator vwapIndicator,
            Indicator<Num> standardDeviationIndicator, Number multiplier, BandType bandType) {
        BarSeries series = IndicatorUtils.requireSameSeries(vwapIndicator, standardDeviationIndicator);
        AbstractVWAPIndicator ownedVwapIndicator = vwapIndicator.copy();
        Indicator<Num> ownedStandardDeviationIndicator = copyIfVwapIndicator(standardDeviationIndicator);
        IndicatorUtils.requireSameSeries(ownedVwapIndicator, ownedStandardDeviationIndicator);
        BandType validatedBandType = Objects.requireNonNull(bandType, "bandType must not be null");
        Num validatedMultiplier = series.numFactory()
                .numOf(Objects.requireNonNull(multiplier, "multiplier must not be null"));
        if (Num.isNaNOrNull(validatedMultiplier)) {
            throw new IllegalArgumentException("multiplier must be a valid number");
        }
        BandIndicator band = new BandIndicator(ownedVwapIndicator, ownedStandardDeviationIndicator,
                validatedMultiplier.getDelegate(), BandIndicator.BandType.valueOf(validatedBandType.name()));
        return new Config(series, ownedVwapIndicator, ownedStandardDeviationIndicator, validatedMultiplier, band,
                validatedBandType);
    }

    private static Indicator<Num> copyIfVwapIndicator(Indicator<Num> indicator) {
        if (indicator instanceof AbstractVWAPIndicator vwapIndicator) {
            return vwapIndicator.copy();
        }
        return indicator;
    }

    /**
     * 使用 {@link VWAPStandardDeviationIndicator} 的便利构造方法，根据提供的 VWAP 定义进行处理。
     *
     * @param vwapIndicator VWAP 指标
     * @param multiplier    偏移的标准差数量
     * @param bandType      上轨或下轨选择
     * @since 0.22.3
     */
    public VWAPBandIndicator(AbstractVWAPIndicator vwapIndicator, Number multiplier, BandType bandType) {
        this(validatedConfig(vwapIndicator, multiplier, bandType));
    }

    private static Config validatedConfig(AbstractVWAPIndicator vwapIndicator, Number multiplier, BandType bandType) {
        return validatedConfig(vwapIndicator, new VWAPStandardDeviationIndicator(vwapIndicator), multiplier, bandType);
    }

    /**
     * 在请求的索引处计算指标值。
     */
    @Override
    protected Num calculate(int index) {
        return band.getValue(index);
    }

    /**
     * 返回在数值变得可靠之前所需的不稳定 K 线的数量。
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(vwapIndicator.getCountOfUnstableBars(), standardDeviationIndicator.getCountOfUnstableBars());
    }

    /**
     * 实现到描述符。
     */
    @Override
    public ComponentDescriptor toDescriptor() {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("multiplier", normalizeMultiplier(multiplier));
        parameters.put("bandType", bandType.name());
        return ComponentDescriptor.builder()
                .withType(getClass().getSimpleName())
                .withParameters(parameters)
                .addComponent(vwapIndicator.toDescriptor())
                .addComponent(standardDeviationIndicator.toDescriptor())
                .build();
    }

    /**
     * 返回此组件的 JSON 表示形式。
     */
    @Override
    public String toJson() {
        return ComponentSerialization.toJson(toDescriptor());
    }

    /**
     * 返回此组件的字符串表示形式。
     */
    @Override
    public String toString() {
        return getClass().getSimpleName() + " bandType: " + bandType;
    }

    /**
     * 采用标准化乘数。
     */
    private static String normalizeMultiplier(Num value) {
        if (value == null) {
            return null;
        }
        String raw = value.getDelegate().toString();
        try {
            BigDecimal decimal = new BigDecimal(raw).stripTrailingZeros();
            if (Math.abs((long) decimal.scale()) > 1_000) {
                // 避免将紧凑的指数扩展为数百万个普通数字。
                return decimal.toString();
            }
            if (decimal.scale() < 0) {
                decimal = decimal.setScale(0);
            }
            return decimal.toPlainString();
        } catch (NumberFormatException | ArithmeticException ex) {
            return raw;
        }
    }

    private record Config(BarSeries series, AbstractVWAPIndicator vwapIndicator,
            Indicator<Num> standardDeviationIndicator, Num multiplier, BandIndicator band, BandType bandType) {
    }
}
