/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Rule;
import org.ta4j.core.serialization.ComponentDescriptor;
import org.ta4j.core.serialization.ComponentSerialization;
import org.ta4j.core.serialization.RuleSerialization;
import org.ta4j.core.serialization.RuleSerializationException;

/**
 * 用于断言规则序列化/反序列化过程的共享辅助工具。
 * <p>
 * 这个工具类提供了方法，用于验证规则能否正确地序列化为 {@link ComponentDescriptor}
 * 对象，并且能够在反序列化过程中恢复相同的规则。它会对描述符进行深度比较，以确保在往返过程中所有属性、参数以及嵌套组件都得到保留。
 * <p>
 * 序列化或反序列化失败被视为测试失败，因此往返测试覆盖不能默默地回归到被跳过测试的环节。
 *
 * @since 0.19
 */
final class RuleSerializationRoundTripTestSupport {

    private RuleSerializationRoundTripTestSupport() {
    }

    /**
     * 断言一条规则可以在不丢失信息的情况下被序列化和反序列化。
     * <p>
     * 此方法执行以下步骤：
     * <ol>
     * <li>将给定规则序列化为 {@link ComponentDescriptor} 格式</li>
     * <li>将描述符反序列化为 {@link Rule} 格式</li>
     * <li>将恢复的规则序列化到另一个描述符中</li>
     * <li>比较原始描述符与恢复后的描述符是否相等</li>
     * </ol>
     * <p>
     *
     * @param series 用于规则反序列化的 K 线序列
     * @param rule   用于测试往返序列化规则的规则
     * @return 反序列化后恢复的规则
     */
    static Rule assertRuleRoundTrips(BarSeries series, Rule rule) {
        return assertRuleRoundTrips(series, rule, RoundTripFlavor.DESCRIPTOR);
    }

    /**
     * 断言一条规则可以序列化为 JSON 格式，从 JSON 反序列化为描述符，并重新构建为原始规则。
     *
     * @param series 用于规则反序列化的 K 线序列
     * @param rule   用于测试往返序列化规则的规则
     * @return 反序列化后的恢复规则，或者如果序列化/反序列化功能不支持，则使用原始规则
     */
    static Rule assertRuleJsonRoundTrips(BarSeries series, Rule rule) {
        return assertRuleRoundTrips(series, rule, RoundTripFlavor.JSON);
    }

    private enum RoundTripFlavor {
        DESCRIPTOR, JSON
    }

    private static Rule assertRuleRoundTrips(BarSeries series, Rule rule, RoundTripFlavor flavor) {
        ComponentDescriptor descriptor;
        try {
            descriptor = RuleSerialization.describe(rule);
        } catch (RuntimeException ex) {
            throw new AssertionError("Rule serialization must be supported for " + rule.getClass().getSimpleName(), ex);
        }

        ComponentDescriptor descriptorForDeserialization = descriptor;
        String expectedJson = canonicalize(descriptor);

        if (flavor == RoundTripFlavor.JSON) {
            String serializedJson = ComponentSerialization.toJson(descriptor);
            ComponentDescriptor parsedDescriptor = ComponentSerialization.parse(serializedJson);
            assertThat(parsedDescriptor)
                    .as("ComponentSerialization.parse should rebuild descriptor from JSON\njson: %s", serializedJson)
                    .isNotNull();
            descriptorForDeserialization = parsedDescriptor;
            String parsedJson = canonicalize(parsedDescriptor);
            assertThat(parsedJson)
                    .as("JSON serialization mismatch\noriginal: %s\nparsed:   %s", expectedJson, parsedJson)
                    .isEqualTo(expectedJson);
        }

        Rule restored;
        try {
            restored = RuleSerialization.fromDescriptor(series, descriptorForDeserialization);
        } catch (RuntimeException ex) {
            throw new AssertionError("Rule deserialization must be supported for " + rule.getClass().getSimpleName(),
                    ex);
        }

        ComponentDescriptor restoredDescriptor = RuleSerialization.describe(restored);
        String actualJson = canonicalize(restoredDescriptor);
        assertThat(actualJson)
                .as("Round-trip descriptor mismatch (%s)\nexpected: %s\nactual:   %s", flavor, expectedJson, actualJson)
                .isEqualTo(expectedJson);
        return restored;
    }

    private static String canonicalize(ComponentDescriptor descriptor) {
        ComponentDescriptor normalized = normalizeDescriptor(descriptor);
        return ComponentSerialization.toJson(normalized);
    }

    private static ComponentDescriptor normalizeDescriptor(ComponentDescriptor descriptor) {
        ComponentDescriptor.Builder builder = ComponentDescriptor.builder()
                .withType(descriptor.getType())
                .withLabel(descriptor.getLabel());
        if (!descriptor.getParameters().isEmpty()) {
            builder.withParameters(normalizeParameters(descriptor.getParameters()));
        }
        List<ComponentDescriptor> children = new ArrayList<>(descriptor.getComponents().size());
        for (ComponentDescriptor component : descriptor.getComponents()) {
            children.add(normalizeDescriptor(component));
        }
        children.sort(ComponentDescriptorComparator.INSTANCE);
        for (ComponentDescriptor child : children) {
            builder.addComponent(child);
        }
        return builder.build();
    }

    private static final class ComponentDescriptorComparator implements Comparator<ComponentDescriptor> {

        private static final ComponentDescriptorComparator INSTANCE = new ComponentDescriptorComparator();

        @Override
        public int compare(ComponentDescriptor left, ComponentDescriptor right) {
            String leftJson = ComponentSerialization.toJson(left);
            String rightJson = ComponentSerialization.toJson(right);
            return leftJson.compareTo(rightJson);
        }
    }

    private static Map<String, Object> normalizeParameters(Map<String, Object> parameters) {
        if (parameters.isEmpty()) {
            return parameters;
        }
        List<Entry<String, Object>> entries = new ArrayList<>(parameters.entrySet());
        entries.sort(Entry.comparingByKey());
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (Entry<String, Object> entry : entries) {
            normalized.put(entry.getKey(), normalizeValue(entry.getValue()));
        }
        return normalized;
    }

    private static Object normalizeValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return normalizeParameters(convertToStringObjectMap(map));
        }
        if (value instanceof List<?> list) {
            List<Object> normalized = new ArrayList<>(list.size());
            for (Object element : list) {
                normalized.add(normalizeValue(element));
            }
            return normalized;
        }
        if (value instanceof Number number) {
            return normalizeNumericValue(number);
        }
        if (value instanceof String str) {
            return normalizeNumericString(str);
        }
        return value;
    }

    private static String normalizeNumericString(String value) {
        try {
            return new BigDecimal(value).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException ex) {
            return value;
        }
    }

    private static Number normalizeNumericValue(Number value) {
        if (value instanceof BigDecimal decimal) {
            return decimal.stripTrailingZeros();
        }
        try {
            return new BigDecimal(value.toString()).stripTrailingZeros();
        } catch (NumberFormatException ex) {
            return value;
        }
    }

    /**
     * 通过将所有键转换为字符串，并构建一个新的具有正确类型的映射，安全地将 Map<?, ?> 转换为 Map<String,
     * Object>。这样可以避免未检查的类型转换警告。
     *
     * @param map 要转换的地图
     * @return 一个新的 Map<String, Object>，具有相同的条目
     */
    private static Map<String, Object> convertToStringObjectMap(Map<?, ?> map) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Entry<?, ?> entry : map.entrySet()) {
            Object key = entry.getKey();
            if (!(key instanceof String)) {
                throw new IllegalArgumentException(
                        "Expected all map keys to be Strings, but found: " + key.getClass().getName());
            }
            result.put((String) key, entry.getValue());
        }
        return result;
    }
}
