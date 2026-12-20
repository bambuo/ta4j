/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.slf4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.serialization.ComponentDescriptor;
import org.ta4j.core.serialization.RuleSerialization;

/**
 * 为那些不得暴露可修改规则实例的访问器创建基于序列化的规则副本。
 *
 * @since 0.22.9
 */
public final class RuleCopies {

    private RuleCopies() {
    }

    /**
     * 当规则支持 ta4j 规则序列化时，返回 {@code rule} 的重构副本。不支持的自定义规则将保持不变，因此现有的策略仍然具有兼容性。
     *
     * @param rule 复制规则
     * @return 复制规则，或者当序列化不支持时，使用 {@code rule}
     * @since 0.22.9
     */
    public static Rule copy(Rule rule) {
        Rule source = Objects.requireNonNull(rule, "rule");
        try {
            ComponentDescriptor descriptor = RuleSerialization.describe(source);
            BarSeries series = findBarSeries(source).orElseGet(RuleCopies::emptySeries);
            // 描述符来自调用者已持有的实时规则，而非来自外部输入，因此自定义规则类型也会被重构。
            Rule copy = RuleSerialization.fromTrustedDescriptor(series, descriptor);
            return isFaithfulCopy(source, descriptor, copy) ? copy : source;
        } catch (RuntimeException ex) {
            return source;
        }
    }

    /**
     * 只有当副本与源文件具有完全相同的类型，并且能够描述相同的描述符时，才使用副本；否则，无谓的往返传输可能会默默地改变规则的行为。
     */
    private static boolean isFaithfulCopy(Rule source, ComponentDescriptor descriptor, Rule copy) {
        return copy != null && copy.getClass() == source.getClass()
                && descriptor.equals(RuleSerialization.describe(copy));
    }

    private static BarSeries emptySeries() {
        return new BaseBarSeriesBuilder().build();
    }

    /**
     * 返回从 {@code value} 开始可以到达的第一个 {@link BarSeries}，如果有的话。
     *
     * <p>
     * 复合规则使用这种方法将评估窗口固定在序列的 {@link BarSeries#getBeginIndex()} 位置，而不是实际的零点。
     *
     * @param value 用于扫描 K 线序列的值
     * @return 第一个可到达的 K 线序列，如果没有可到达的 K 线序列则为空。
     */
    static Optional<BarSeries> findBarSeries(Object value) {
        return findBarSeries(value, new IdentityHashMap<>());
    }

    private static Optional<BarSeries> findBarSeries(Object value, IdentityHashMap<Object, Boolean> visited) {
        // 记录员（例如 AbstractRule#log）从不拥有规则输入；执行此操作时会遍历记录后端在每一台机器上的 JVM 级注册表。
        if (value == null || value instanceof Logger || visited.containsKey(value)) {
            return Optional.empty();
        }
        visited.put(value, Boolean.TRUE);

        if (value instanceof BarSeries series) {
            return Optional.of(series);
        }
        if (value instanceof Indicator<?> indicator) {
            BarSeries series = indicator.getBarSeries();
            return series == null ? Optional.empty() : Optional.of(series);
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object element : iterable) {
                Optional<BarSeries> series = findBarSeries(element, visited);
                if (series.isPresent()) {
                    return series;
                }
            }
            return Optional.empty();
        }
        if (value instanceof Map<?, ?> map) {
            Optional<BarSeries> keySeries = findBarSeries(map.keySet(), visited);
            if (keySeries.isPresent()) {
                return keySeries;
            }
            return findBarSeries(map.values(), visited);
        }

        Class<?> valueType = value.getClass();
        if (valueType.isArray()) {
            int length = Array.getLength(value);
            for (int i = 0; i < length; i++) {
                Optional<BarSeries> series = findBarSeries(Array.get(value, i), visited);
                if (series.isPresent()) {
                    return series;
                }
            }
            return Optional.empty();
        }

        return findBarSeriesInFields(value, valueType, visited);
    }

    private static Optional<BarSeries> findBarSeriesInFields(Object value, Class<?> valueType,
            IdentityHashMap<Object, Boolean> visited) {
        Class<?> currentType = valueType;
        while (currentType != null && currentType != Object.class) {
            Package currentPackage = currentType.getPackage();
            if (currentPackage != null && currentPackage.getName().startsWith("java.")) {
                return Optional.empty();
            }
            for (Field field : currentType.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                Optional<BarSeries> series = findBarSeriesInField(value, field, visited);
                if (series.isPresent()) {
                    return series;
                }
            }
            currentType = currentType.getSuperclass();
        }
        return Optional.empty();
    }

    private static Optional<BarSeries> findBarSeriesInField(Object value, Field field,
            IdentityHashMap<Object, Boolean> visited) {
        try {
            field.setAccessible(true);
            return findBarSeries(field.get(value), visited);
        } catch (IllegalAccessException | RuntimeException ex) {
            return Optional.empty();
        }
    }
}
