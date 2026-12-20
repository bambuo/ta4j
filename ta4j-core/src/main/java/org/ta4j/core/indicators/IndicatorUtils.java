/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

/**
 * 用于验证指标组合合约的实用方法。
 *
 * @since 0.22.3
 */
public final class IndicatorUtils {

    private IndicatorUtils() {
    }

    /**
     * 确保所有指标都引用同一个 {@link BarSeries} 实例。
     *
     * @param firstIndicator       第一个用于验证的指标
     * @param secondIndicator      用于验证的第二个指标
     * @param additionalIndicators 额外的指标用于验证
     * @return 共享的 K 线序列实例
     * @throws NullPointerException     如果任何指标的值为 {@code null}，或者没有引用某根 K 线序列
     * @throws IllegalArgumentException 如果指标使用不同的系列实例
     * @since 0.22.3
     */
    public static BarSeries requireSameSeries(Indicator<?> firstIndicator, Indicator<?> secondIndicator,
            Indicator<?>... additionalIndicators) {
        Indicator<?> validatedFirst = Objects.requireNonNull(firstIndicator, "firstIndicator must not be null");
        Indicator<?> validatedSecond = Objects.requireNonNull(secondIndicator, "secondIndicator must not be null");
        Indicator<?>[] validatedAdditional = Objects.requireNonNull(additionalIndicators,
                "additionalIndicators must not be null");

        BarSeries sharedSeries = requireSeries(validatedFirst, "firstIndicator");
        ensureSameSeries(sharedSeries, validatedSecond, "secondIndicator");

        for (int i = 0; i < validatedAdditional.length; i++) {
            ensureSameSeries(sharedSeries, validatedAdditional[i], "additionalIndicators[" + i + "]");
        }

        return AbstractIndicator.unwrapBarSeries(sharedSeries);
    }

    /**
     * 返回两根 K 线引用是否显示相同的底层序列。 指标访问器可能返回只读视图，因此在验证组合指标时，调用者应使用此辅助方法，而不是使用原始的引用相等性。
     *
     * @param firstSeries  第一个系列参考
     * @param secondSeries 第二系列参考
     * @return {@code true} 当两个参考指标使用相同的基准序列时
     * @since 0.22.9
     */
    public static boolean isSameSeries(BarSeries firstSeries, BarSeries secondSeries) {
        return AbstractIndicator.unwrapBarSeries(firstSeries) == AbstractIndicator.unwrapBarSeries(secondSeries);
    }

    /**
     * 确保存在指标参考。
     *
     * @param indicator    指标参考
     * @param argumentName 用于错误消息显示的参数名称
     * @param <T>          指标值类型
     * @return 验证过的指标
     * @throws IllegalArgumentException 如果 {@code indicator} 等于 {@code null}
     * @since 0.22.3
     */
    public static <T> Indicator<T> requireIndicator(Indicator<T> indicator, String argumentName) {
        if (indicator == null) {
            throw new IllegalArgumentException(argumentName + " must not be null");
        }
        return indicator;
    }

    /**
     * 返回所提供的数字是否为空、为 NaN，或者由原始无限 {@link Double}/{@link Float} 委托函实现。
     * <p>
     * 这种兼容性辅助函数由 {@link Num#isFinite(Num)} 负责实现。
     *
     * @param value 用于验证的数值
     * @return {@code true} 当无效时，否则为 {@code false}
     * @deprecated 直接使用 {@link Num#isFinite(Num)}
     * @since 0.22.3
     */
    @Deprecated(since = "0.22.9", forRemoval = true)
    public static boolean isInvalid(Num value) {
        return !Num.isFinite(value);
    }

    private static BarSeries requireSeries(Indicator<?> indicator, String argumentName) {
        return Objects.requireNonNull(indicator.getBarSeries(), argumentName + " must reference a bar series");
    }

    private static void ensureSameSeries(BarSeries expectedSeries, Indicator<?> indicator, String argumentName) {
        Indicator<?> validatedIndicator = Objects.requireNonNull(indicator, argumentName + " must not be null");
        BarSeries actualSeries = requireSeries(validatedIndicator, argumentName);
        if (!isSameSeries(expectedSeries, actualSeries)) {
            throw new IllegalArgumentException("Indicators must share the same bar series instance");
        }
    }
}
