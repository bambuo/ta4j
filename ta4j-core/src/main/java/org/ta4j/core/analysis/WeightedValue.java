/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 与有限数值权重相关的数值。
 *
 * <p>
 * 这个可重用的原语集中了在排名、目标评分和置信度聚合中使用的常见加权操作。
 * </p>
 *
 * @param <T>    值类型
 * @param value  加权值
 * @param weight 有限权重
 * @since 0.22.4
 */
public record WeightedValue<T>(T value, Num weight) {

    /**
     * 创建一个经过验证的加权值。
     *
     * @param value  加权值
     * @param weight 有限权重
     * @since 0.22.4
     */
    public WeightedValue {
        Objects.requireNonNull(value, "value");
        validateWeight(weight);
    }

    /**
     * 将权重标准化，使其总和恰好等于 {@code 1}。
     *
     * <p>
     * 在归一化之前，权重被转换为目标数值工厂。 转换为 BigDecimal 支持的工厂模式可以保持完全的精度。
     * 转换为基于双精度的工厂数值后，会达到双精度数的极限值，当无法表示某个有限权重时，会导致溢出到无穷大或下溢到零。
     * </p>
     *
     * @param weightedValues 加权值
     * @param numFactory     目标数值工厂
     * @param <T>            值类型
     * @return 保留顺序的归一化加权值。
     * @throws IllegalArgumentException 如果列表为空，总权重为零，或者某个权重无法在目标数值工厂中表示，则按此处理。
     * @since 0.22.4
     */
    public static <T> List<WeightedValue<T>> normalizeWeights(List<WeightedValue<T>> weightedValues,
            NumFactory numFactory) {
        Objects.requireNonNull(weightedValues, "weightedValues");
        Objects.requireNonNull(numFactory, "numFactory");
        if (weightedValues.isEmpty()) {
            throw new IllegalArgumentException("weightedValues must not be empty");
        }

        List<WeightedValue<T>> normalizedInput = new ArrayList<>(weightedValues.size());
        Num totalWeight = numFactory.zero();
        for (WeightedValue<T> weightedValue : weightedValues) {
            Objects.requireNonNull(weightedValue, "weightedValues must not contain null entries");
            Num normalizedWeight = normalize(weightedValue.weight(), numFactory);
            validateWeight(normalizedWeight);
            normalizedInput.add(new WeightedValue<>(weightedValue.value(), normalizedWeight));
            totalWeight = totalWeight.plus(normalizedWeight);
        }
        if (totalWeight.isZero()) {
            throw new IllegalArgumentException("sum of weights must be > 0");
        }

        List<WeightedValue<T>> normalizedValues = new ArrayList<>(normalizedInput.size());
        for (WeightedValue<T> weightedValue : normalizedInput) {
            Num normalizedWeight = weightedValue.weight().dividedBy(totalWeight);
            normalizedValues.add(new WeightedValue<>(weightedValue.value(), normalizedWeight));
        }
        return List.copyOf(normalizedValues);
    }

    /**
     * 计算已解析值的加权和。
     *
     * <p>
     * 那些缺少或无法解析的 NaN 值将被忽略。权重和解析值首先被转换为目标数字格式：基于 BigDecimal
     * 的目标会保持完整精度，而基于双精度的目标则会四舍五入到双精度（即原始边界），并且当无法表示某个有限值时，会触发溢出或下溢，而不是默默地忽略该值。
     * </p>
     *
     * @param weightedValues 加权值
     * @param valueResolver  为每个加权条目解析值
     * @param numFactory     目标数值工厂
     * @param <T>            值类型
     * @return 加权求和
     * @throws IllegalArgumentException 如果某个权重或解析值无法在目标数值工厂中表示出来
     * @since 0.22.4
     */
    public static <T> Num weightedSum(List<WeightedValue<T>> weightedValues, Function<T, Num> valueResolver,
            NumFactory numFactory) {
        Objects.requireNonNull(weightedValues, "weightedValues");
        Objects.requireNonNull(valueResolver, "valueResolver");
        Objects.requireNonNull(numFactory, "numFactory");

        Num sum = numFactory.zero();
        for (WeightedValue<T> weightedValue : weightedValues) {
            Objects.requireNonNull(weightedValue, "weightedValues must not contain null entries");
            Num normalizedWeight = normalize(weightedValue.weight(), numFactory);
            validateWeight(normalizedWeight);
            Num resolvedValue = normalize(valueResolver.apply(weightedValue.value()), numFactory);
            if (Num.isNaNOrNull(resolvedValue)) {
                continue;
            }
            sum = sum.plus(normalizedWeight.multipliedBy(resolvedValue));
        }
        return sum;
    }

    private static void validateWeight(Num weight) {
        Objects.requireNonNull(weight, "weight");
        if (!Num.isFinite(weight)) {
            throw new IllegalArgumentException("weight must be finite");
        }
    }

    private static Num normalize(Num value, NumFactory numFactory) {
        if (Num.isNaNOrNull(value)) {
            return NaN.NaN;
        }
        if (numFactory.produces(value)) {
            return value;
        }
        if (!Num.isFinite(value)) {
            throw new IllegalArgumentException(
                    "value " + value + " is not finite and cannot be converted to the target Num factory");
        }
        if (numFactory.one().getDelegate() instanceof BigDecimal) {
            // BigDecimal 支持的目标：通过 BigDecimal 进行转换，保留小数部分
            // 数值保持不变；不会将原始双精度数四舍五入。
            return numFactory.numOf(value.bigDecimalValue());
        }
        // 基于双精度数的目标：将数值转换为双精度数时，必然会遇到精度限制问题。对于无法用双精度数表示的数值，应拒绝处理，而不是默默忽略它们。
        double converted = value.doubleValue();
        if (Double.isInfinite(converted)) {
            throw new IllegalArgumentException("value " + value
                    + " overflows the double range of the target Num factory; convert via a BigDecimal-backed factory");
        }
        if (converted == 0.0d && !value.isZero()) {
            throw new IllegalArgumentException("value " + value
                    + " underflows to zero in the target double-based Num factory; convert via a BigDecimal-backed factory");
        }
        return numFactory.numOf(converted);
    }
}
