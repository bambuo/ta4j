/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.serialization;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonSerializationContext;
import com.google.gson.JsonSerializer;
import com.google.gson.JsonSyntaxException;
import com.google.gson.reflect.TypeToken;

/**
 * 使用 Gson 库对 {@link ComponentDescriptor} 实例进行序列化和反序列化操作的工具类。
 *
 * @since 0.19
 */
public final class ComponentSerialization {

    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(ComponentDescriptor.class, new ComponentDescriptorAdapter())
            .create();

    private static final Type MAP_TYPE = new TypeToken<Map<String, Object>>() {
    }.getType();

    private ComponentSerialization() {
        // 实用类
    }

    /**
     * 将描述符序列化为 JSON 文档
     *
     * @param descriptor 组件描述符
     * @return JSON 负载
     */
    public static String toJson(ComponentDescriptor descriptor) {
        return GSON.toJson(descriptor);
    }

    /**
     * 将 JSON 数据解析为描述符。纯文本输入将被解释为标签值。
     *
     * @param json JSON 负载
     * @return 描述符实例或 {@code null}
     */
    public static ComponentDescriptor parse(String json) {
        if (json == null) {
            return null;
        }
        String trimmed = json.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return GSON.fromJson(trimmed, ComponentDescriptor.class);
        } catch (JsonSyntaxException ex) {
            if (looksLikeJson(trimmed)) {
                throw ex;
            }
            return ComponentDescriptor.labelOnly(json);
        }
    }

    private static boolean looksLikeJson(String value) {
        char first = value.charAt(0);
        return first == '{' || first == '[' || first == '"' || first == '-' || Character.isDigit(first)
                || "true".equals(value) || "false".equals(value) || "null".equals(value);
    }

    private static final class ComponentDescriptorAdapter
            implements JsonSerializer<ComponentDescriptor>, JsonDeserializer<ComponentDescriptor> {

        private static final String FIELD_TYPE = "type";
        private static final String FIELD_LABEL = "label";
        private static final String FIELD_PARAMETERS = "parameters";
        private static final String FIELD_RULES = "rules";
        private static final String FIELD_COMPONENTS = "components";

        /**
         * 根据组件类型确定组件的字段名称。
         * <p>
         * 首先进行强类型检查：尝试将类型解析为 {@link Class}，并检查该类型是否可以从
         * {@link Strategy}、{@link Indicator} 或 {@link Rule} 接口中进行赋值。如果类解析失败，则回退到使用
         * {@code endsWith}（库的命名规范）进行命名规范检查。
         * <ul>
         * <li>以“Strategy”结尾的类型 → “rules”</li>
         * <li>以“Indicator”或“Rule”结尾的类型 → “组件”</li>
         * </ul>
         * 如果类型未知或无法确定，则默认为“组件”。
         *
         * @param descriptor 组件描述符
         * @return 组件字段名称（策略中的“规则”称为“组件”，指标/规则中的“组件”称为“组件”）
         */
        private static String getComponentsFieldName(ComponentDescriptor descriptor) {
            // 首先尝试进行严格的类型检查。
            Class<?> typeClass = descriptor.getTypeClass();
            if (typeClass != null) {
                if (org.ta4j.core.Strategy.class.isAssignableFrom(typeClass)) {
                    return FIELD_RULES;
                } else if (org.ta4j.core.Indicator.class.isAssignableFrom(typeClass)
                        || org.ta4j.core.Rule.class.isAssignableFrom(typeClass)) {
                    return FIELD_COMPONENTS;
                }
            }

            // 遵循命名规范（按照每个库的习惯，endsWith 为命名规范）
            String type = descriptor.getType();
            if (type != null) {
                if (type.endsWith("Strategy")) {
                    return FIELD_RULES;
                } else if (type.endsWith("Indicator") || type.endsWith("Rule")) {
                    return FIELD_COMPONENTS;
                }
            }
            // 如果类型未知，则默认为“组件”
            return FIELD_COMPONENTS;
        }

        /**
         * 确定描述符是否代表一个指标（用于标签序列化）。 即使指标标签嵌套在规则中，也不应序列化标签。
         * <p>
         * 首先进行强类型检查：尝试将类型解析为 {@link Class}，并判断该类型是否可以从 {@link Indicator} 赋值给
         * {@link Rule}。如果类解析失败，则回退到使用 {@code endsWith}（库的命名规范）进行命名规范检查。
         * <ul>
         * <li>以“规则”结尾的类型 → 不是指标</li>
         * <li>以“Indicator”结尾的类型 → 是一个指标</li>
         * </ul>
         *
         * @param descriptor 组件描述符
         * @return {@code true} 如果描述符代表一个指标
         */
        private static boolean isIndicator(ComponentDescriptor descriptor) {
            // 首先尝试进行严格的类型检查。
            Class<?> typeClass = descriptor.getTypeClass();
            if (typeClass != null) {
                // 如果是一个规则，那么它不是一种指标。
                if (org.ta4j.core.Rule.class.isAssignableFrom(typeClass)) {
                    return false;
                }
                // 如果它是一个指标，那么它就是一个指标
                return org.ta4j.core.Indicator.class.isAssignableFrom(typeClass);
            }

            // 遵循命名规范（按照每个库的习惯，endsWith 为命名规范）
            String type = descriptor.getType();
            if (type == null) {
                return false;
            }
            // 规则以“Rule”结尾，因此如果以“Rule”结尾，则不属于指标
            if (type.endsWith("Rule")) {
                return false;
            }
            // 如果以“Indicator”结尾，则表示为指标。
            return type.endsWith("Indicator");
        }

        @Override
        public JsonElement serialize(ComponentDescriptor src, Type typeOfSrc, JsonSerializationContext context) {
            if (src == null) {
                return JsonNull.INSTANCE;
            }
            JsonObject object = new JsonObject();
            if (src.getType() != null) {
                object.addProperty(FIELD_TYPE, src.getType());
            }
            // 在类型之后序列化标签（以实现一致的 JSON 排序格式）。仅适用于规则/策略，不适用于指标。
            // 指标（即使带有标签以便匹配）在 JSON 中不会序列化标签。
            // 在反序列化过程中，使用基于位置的匹配方式来处理指标。
            if (src.getLabel() != null && !isIndicator(src)) {
                object.addProperty(FIELD_LABEL, src.getLabel());
            }
            if (!src.getParameters().isEmpty()) {
                object.add(FIELD_PARAMETERS, context.serialize(src.getParameters(), MAP_TYPE));
            }
            if (!src.getComponents().isEmpty()) {
                JsonArray array = new JsonArray();
                for (ComponentDescriptor component : src.getComponents()) {
                    if (component == null) {
                        array.add(JsonNull.INSTANCE);
                    } else {
                        array.add(serialize(component, typeOfSrc, context));
                    }
                }
                // 根据组件类型确定字段名称（指标/规则 → “组件”，策略 → “规则”）
                String componentsFieldName = getComponentsFieldName(src);
                object.add(componentsFieldName, array);
            }
            return object;
        }

        @Override
        public ComponentDescriptor deserialize(JsonElement json, Type typeOfT, JsonDeserializationContext context)
                throws JsonParseException {
            if (json == null || json.isJsonNull()) {
                return null;
            }
            if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isString()) {
                return ComponentDescriptor.labelOnly(json.getAsString());
            }
            if (!json.isJsonObject()) {
                throw new JsonParseException("Unsupported component descriptor payload: " + json);
            }
            JsonObject object = json.getAsJsonObject();
            ComponentDescriptor.Builder builder = ComponentDescriptor.builder();
            if (object.has(FIELD_TYPE) && !object.get(FIELD_TYPE).isJsonNull()) {
                builder.withType(object.get(FIELD_TYPE).getAsString());
            }
            if (object.has(FIELD_LABEL) && !object.get(FIELD_LABEL).isJsonNull()) {
                builder.withLabel(object.get(FIELD_LABEL).getAsString());
            }
            JsonElement paramsElement = object.get(FIELD_PARAMETERS);
            if (paramsElement != null && !paramsElement.isJsonNull()) {
                Map<String, Object> parameters = context.deserialize(paramsElement, MAP_TYPE);
                builder.withParameters(parameters);
            }
            JsonElement rulesElement = resolveRulesElement(object);
            if (rulesElement != null && rulesElement.isJsonArray()) {
                JsonArray array = rulesElement.getAsJsonArray();
                List<ComponentDescriptor> components = new ArrayList<>(array.size());
                for (JsonElement element : array) {
                    ComponentDescriptor component = deserialize(element, typeOfT, context);
                    components.add(component);
                }
                for (ComponentDescriptor component : components) {
                    builder.addComponent(component);
                }
            }
            return builder.build();
        }

        /**
         * 在反序列化过程中，需要确定哪个 JSON 数组包含子组件。
         * <p>
         * 当 {@code rules} 和 {@code components} 同时存在时（混合负载），采用基于类型的优先级：策略类型优先选择
         * {@code rules}；指标/规则类型优先选择 {@code components}。这样可以确保包含这两个字段的迁移或手动编辑负载能够正确路由。
         * <p>
         * 当没有规范字段时，Legacy 字段 {@code children} 和 {@code baseIndicators} 是受支持的。
         *
         * @param object 正在反序列化的 JSON 对象
         * @return 如果没有找到子数组元素，则设置为 null。
         */
        private JsonElement resolveRulesElement(JsonObject object) {
            String type = object.has(FIELD_TYPE) && !object.get(FIELD_TYPE).isJsonNull()
                    ? object.get(FIELD_TYPE).getAsString()
                    : null;

            // 对于混合负载，基于类型的优先级（规则和组件同时存在）
            if (type != null) {
                if (type.endsWith("Strategy")) {
                    if (object.has(FIELD_RULES)) {
                        return object.get(FIELD_RULES);
                    }
                    if (object.has(FIELD_COMPONENTS)) {
                        return object.get(FIELD_COMPONENTS);
                    }
                } else if (type.endsWith("Indicator") || type.endsWith("Rule")) {
                    if (object.has(FIELD_COMPONENTS)) {
                        return object.get(FIELD_COMPONENTS);
                    }
                    if (object.has(FIELD_RULES)) {
                        return object.get(FIELD_RULES);
                    }
                }
            }

            // 如果类型未知或没有类型特定的匹配项，则采用规范顺序。
            if (object.has(FIELD_RULES)) {
                return object.get(FIELD_RULES);
            }
            if (object.has(FIELD_COMPONENTS)) {
                return object.get(FIELD_COMPONENTS);
            }
            // 为“children”和“baseIndicators”提供传统支持
            if (object.has("children")) {
                return object.get("children");
            }
            if (object.has("baseIndicators")) {
                return object.get("baseIndicators");
            }
            return null;
        }
    }
}
