/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.state;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.ta4j.core.criteria.ReturnRepresentation;

/**
 * 特征向量的稳定身份、顺序、单位和表示形式。
 *
 * @param id             持久性模式标识符
 * @param version        正模式版本
 * @param representation 来源收益率表示方式
 * @param features       有序的特征描述符
 * @since 0.23.1
 */
public record ForecastFeatureSchema(String id, int version, ReturnRepresentation representation,
        List<Feature> features) {

    /**
     * 创建经过验证的防御性架构。
     *
     * @since 0.23.1
     */
    public ForecastFeatureSchema {
        id = requireNonblank(id, "id");
        if (version <= 0) {
            throw new IllegalArgumentException("version must be > 0");
        }
        representation = Objects.requireNonNull(representation, "representation must not be null");
        features = List.copyOf(Objects.requireNonNull(features, "features must not be null"));
        if (features.isEmpty()) {
            throw new IllegalArgumentException("features must not be empty");
        }
        Set<String> names = new HashSet<>();
        for (Feature feature : features) {
            Feature value = Objects.requireNonNull(feature, "feature must not be null");
            if (!names.add(value.name())) {
                throw new IllegalArgumentException("feature names must be unique");
            }
        }
    }

    /**
     * @return 固定特征向量维度
     * @since 0.23.1
     */
    public int dimension() {
        return features.size();
    }

    private static String requireNonblank(String value, String fieldName) {
        String normalized = Objects.requireNonNull(value, fieldName + " must not be null").trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return normalized;
    }

    /**
     * 一个有序特征描述符
     *
     * @param name 稳定的功能名称
     * @param unit 面向操作员的原始数据
     * @since 0.23.1
     */
    public record Feature(String name, String unit) {

        /**
         * 创建特征描述符。
         *
         * @since 0.23.1
         */
        public Feature {
            name = requireNonblank(name, "name");
            unit = requireNonblank(unit, "unit");
        }
    }
}
