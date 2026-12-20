/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.serialization;

import java.io.Serializable;
import java.util.*;

/**
 * 描述了一种用于结构化 JSON 序列化的 TA4J 组件（规则、指标、策略等）。
 *
 * @since 0.19
 */
public final class ComponentDescriptor {

    private final String type;
    private final String label;
    private final Map<String, Object> parameters;
    private final List<ComponentDescriptor> components;

    private ComponentDescriptor(Builder builder) {
        this.type = builder.type;
        this.label = builder.label;
        if (builder.parameters == null || builder.parameters.isEmpty()) {
            this.parameters = Collections.emptyMap();
        } else {
            this.parameters = Collections.unmodifiableMap(new LinkedHashMap<>(builder.parameters));
        }
        if (builder.components == null || builder.components.isEmpty()) {
            this.components = Collections.emptyList();
        } else {
            this.components = Collections.unmodifiableList(new ArrayList<>(builder.components));
        }
    }

    /**
     * 则创建一个仅填充类型的描述符。
     *
     * @param type 组件类型
     * @return 描述符实例
     */
    public static ComponentDescriptor typeOnly(String type) {
        return builder().withType(type).build();
    }

    /**
     * 仅填充标签后创建描述符。
     *
     * @param label 组件标签
     * @return 描述符实例
     */
    public static ComponentDescriptor labelOnly(String label) {
        return builder().withLabel(label).build();
    }

    /**
     * @return 新的构建实例
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return 组件类型（如果已提供）
     */
    public String getType() {
        return type;
    }

    /**
     * 尝试将类型字符串解析为 {@link Class} 格式。该类型可以是标准包中的类的简单类名，也可以是完全限定的类名。
     *
     * @return 已解析的类别，如果类型未设置或无法解析，则表示为 {@code null}
     */
    public Class<?> getTypeClass() {
        if (type == null || type.isBlank()) {
            return null;
        }
        return resolveSubtype(type, Object.class, "org.ta4j.core.rules", "org.ta4j.core.indicators", "org.ta4j.core");
    }

    /**
     * 解决了一个不受信任的描述符类型名称，同时不运行任何类初始化器。首先尝试直接使用该名称，然后依次尝试与每个回退包相关的方式；只有可分配给
     * {@code expectedType} 的候选名称才会被接受。
     * <p>
     * 类被加载时带有 {@code initialize=false}
     * 标志，因此对于任意可访问类路径中的静态初始化器，在解析过程中都不会执行；调用者在实例化该类型时才会初始化其返回类型。因为缺少类或类型错误都会导致
     * {@code null} 错误，调用者只会报告一个错误消息，因此无法用作类路径探测的触发器。
     *
     * @param typeName         完全合格的或简单的类名称
     * @param expectedType     必需的超类型
     * @param fallbackPackages 按顺序排列的尝试过的包
     * @param <T>              必需的超类型
     * @return 已解析的、未初始化的子类型，或者当没有候选类型可以分配给 {@code expectedType} 时，即 {@code null}
     */
    static <T> Class<? extends T> resolveSubtype(String typeName, Class<T> expectedType, String... fallbackPackages) {
        Class<? extends T> resolved = loadSubtype(typeName, expectedType);
        for (int i = 0; resolved == null && i < fallbackPackages.length; i++) {
            resolved = loadSubtype(fallbackPackages[i] + '.' + typeName, expectedType);
        }
        return resolved;
    }

    private static <T> Class<? extends T> loadSubtype(String className, Class<T> expectedType) {
        try {
            Class<?> candidate = Class.forName(className, false, ComponentDescriptor.class.getClassLoader());
            return expectedType.isAssignableFrom(candidate) ? candidate.asSubclass(expectedType) : null;
        } catch (ClassNotFoundException | LinkageError ex) {
            return null;
        }
    }

    /**
     * @return 如果提供了组件，则为其指定显示标签。
     */
    public String getLabel() {
        return label;
    }

    /**
     * @return 组件参数，切勿使用 {@code null}
     */
    public Map<String, Object> getParameters() {
        return parameters;
    }

    /**
     * @return 组件描述符（该组件使用的指标/规则），永远不要为 {@code null}。条目本身可能在调用者故意插入占位符时变为
     *         {@code null}（例如，org.ta4j.core.rules.AbstractRule 复合命名辅助工具会保留
     *         {@code null} 个槽位，因此子名称会保持原有的位置）。
     */
    public List<ComponentDescriptor> getComponents() {
        return components;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ComponentDescriptor)) {
            return false;
        }
        ComponentDescriptor that = (ComponentDescriptor) o;
        return Objects.equals(type, that.type) && Objects.equals(label, that.label)
                && Objects.equals(parameters, that.parameters) && Objects.equals(components, that.components);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, label, parameters, components);
    }

    @Override
    public String toString() {
        return ComponentSerialization.toJson(this);
    }

    /**
     * {@link ComponentDescriptor} 实例的构建器。
     */
    public static final class Builder {

        private String type;
        private String label;
        private Map<String, Object> parameters;
        private List<ComponentDescriptor> components;

        private Builder() {
        }

        /**
         * 设置组件类型。
         *
         * @param type 组件类型
         * @return 建造者
         */
        public Builder withType(String type) {
            this.type = type;
            return this;
        }

        /**
         * 设置组件标签
         *
         * @param label 组件标签
         * @return 建造者
         */
        public Builder withLabel(String label) {
            this.label = label;
            return this;
        }

        /**
         * 添加或替换组件参数。
         * <p>
         * 参数值必须可序列化。支持的类型包括：
         * <ul>
         * <li>原始类型及其包装类（如 Integer、Long、Double 等）</li>
         * <li>字符串</li>
         * <li>数字及其子类</li>
         * <li>布尔值</li>
         * <li>枚举类型</li>
         * <li>任何实现 {@link java.io.Serializable} 的类型</li>
         * <li>空（允许）</li>
         * </ul>
         * 当描述符被转换为 JSON 或其他格式时，非可序列化的值可能会导致序列化失败。
         *
         * @param parameters 参数映射
         * @return 建造者
         * @throws IllegalArgumentException 如果任何参数值不为空且不是 {@link java.io.Serializable}
         *                                  的实例
         */
        public Builder withParameters(Map<String, Object> parameters) {
            if (parameters == null || parameters.isEmpty()) {
                this.parameters = null;
            } else {
                // 在复制之前验证所有值，以保持构建器状态的一致性。
                for (Map.Entry<String, Object> entry : parameters.entrySet()) {
                    Object value = entry.getValue();
                    if (value != null && !(value instanceof Serializable)) {
                        throw new IllegalArgumentException(String.format(
                                "Parameter '%s' has unsupported type '%s'. "
                                        + "Parameter values must be null or implement java.io.Serializable.",
                                entry.getKey(), value.getClass().getName()));
                    }
                }
                this.parameters = new LinkedHashMap<>(parameters);
            }
            return this;
        }

        /**
         * 添加组件描述符。
         * <p>
         * 故意通过 {@code null} 创建一个占位符条目，该条目将由 {@link ComponentSerialization} 序列化为
         * {@code null}。这是通过规则名称辅助工具（例如，org.ta4j.core.rules.AbstractRule
         * 复合命名辅助工具）来使用的，用于在子规则的显示名称不可用时保留持仓信息。
         *
         * @param component 成分描述符（或 {@code null} 占位符）
         * @return 建造者
         */
        public Builder addComponent(ComponentDescriptor component) {
            if (components == null) {
                components = new ArrayList<>();
            }
            components.add(component);
            return this;
        }

        /**
         * 构建描述符
         *
         * @return 描述符实例
         */
        public ComponentDescriptor build() {
            return new ComponentDescriptor(this);
        }
    }
}
