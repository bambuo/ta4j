/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 验证并缩放动态卡尔曼噪声方差输入。
 *
 * <p>
 * 卡尔曼过程和测量噪声值必须是有限的且严格为正。该指标在应用时不会默默地应用绝对值或替换任意的
 * epsilon。如果调用者需要获取幅度、平方或向下取整的值，应在构建此指标之前进行相应的转换。
 *
 * <p>
 * 该包装器验证的是数字形状，而非领域单位。一个正值的价格或成交量序列并不自动构成有意义的方差估计。
 *
 * @since 0.23.1
 */
public final class KalmanNoiseIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final Num scalingFactor;

    /**
     * 创建一个未缩放的动态噪声指标。
     *
     * @param indicator 正向变化源
     * @since 0.23.1
     */
    public KalmanNoiseIndicator(Indicator<Num> indicator) {
        this(indicator, 1);
    }

    /**
     * 创建一个比例化的动态噪声指标。
     *
     * @param indicator     正向变化源
     * @param scalingFactor 有限、严格正的刻度
     * @since 0.23.1
     */
    public KalmanNoiseIndicator(Indicator<Num> indicator, Number scalingFactor) {
        super(Objects.requireNonNull(indicator, "indicator must not be null"));
        this.indicator = indicator;
        this.scalingFactor = requirePositive(
                indicator.getBarSeries()
                        .numFactory()
                        .numOf(Objects.requireNonNull(scalingFactor, "scalingFactor must not be null")),
                "scalingFactor");
    }

    /**
     * 在 K 线序列上创建一个恒定的噪声指标。
     *
     * @param series 正噪声序列
     * @param value  有限且严格正的方差
     * @return 经过验证的恒定噪声指标
     * @since 0.23.1
     */
    public static KalmanNoiseIndicator constant(BarSeries series, Number value) {
        BarSeries validatedSeries = Objects.requireNonNull(series, "series must not be null");
        NumFactory numFactory = validatedSeries.numFactory();
        Num noise = requirePositive(numFactory.numOf(Objects.requireNonNull(value, "value must not be null")), "value");
        return new KalmanNoiseIndicator(new ConstantIndicator<>(validatedSeries, noise));
    }

    @Override
    protected Num calculate(int index) {
        Num value = normalize(indicator.getValue(index));
        if (value == null || !value.isPositive()) {
            return NaN.NaN;
        }
        Num scaled = value.multipliedBy(scalingFactor);
        return Num.isFinite(scaled) && scaled.isPositive() ? scaled : NaN.NaN;
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars();
    }

    private Num normalize(Num value) {
        if (!Num.isFinite(value)) {
            return null;
        }
        Num normalized = getBarSeries().numFactory().numOf(value.bigDecimalValue());
        if (!Num.isFinite(normalized) || normalized.isZero() && !value.isZero()) {
            return null;
        }
        return normalized;
    }

    private static Num requirePositive(Num value, String fieldName) {
        if (!Num.isFinite(value) || !value.isPositive()) {
            throw new IllegalArgumentException(fieldName + " must be finite and > 0");
        }
        return value;
    }
}
