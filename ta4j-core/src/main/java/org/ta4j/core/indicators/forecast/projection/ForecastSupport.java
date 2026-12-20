/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.projection;

import java.util.Objects;

/**
 * 描述了预测分布的表现方式。
 *
 * <p>
 * 经验性预测总结了有限集合的模拟路径、自助抽样、邻居关系或其他表示的值。分析性预测则描述了一个命名的拟合分布，并不假想该分布包含样本集合。对于不稳定的预测，则预留了不可用的支持。
 *
 * @since 0.23.1
 */
public sealed interface ForecastSupport
        permits ForecastSupport.Unavailable, ForecastSupport.Empirical, ForecastSupport.Analytic {

    /**
     * 返回不稳定预测所使用的支撑位。
     *
     * @return 不可用支持
     * @since 0.23.1
     */
    static ForecastSupport unavailable() {
        return Unavailable.INSTANCE;
    }

    /**
     * 为所代表的数值集合创建实证支持。
     *
     * @param count 正值表示的数量
     * @return 经验支持
     * @since 0.23.1
     */
    static ForecastSupport empirical(int count) {
        return new Empirical(count);
    }

    /**
     * 为命名的分布假设创建分析支持。
     *
     * @param assumption 非空白分布假设
     * @return 分析支持
     * @since 0.23.1
     */
    static ForecastSupport analytic(String assumption) {
        return new Analytic(assumption);
    }

    /**
     * 对不稳定预测的支持。
     *
     * @since 0.23.1
     */
    enum Unavailable implements ForecastSupport {
        /** 单例不可用支持。 */
        INSTANCE
    }

    /**
     * 经验分布支持
     *
     * @param count 表示的分布值计数。
     * @since 0.23.1
     */
    record Empirical(int count) implements ForecastSupport {

        /** 创建经验性支撑。 */
        public Empirical {
            if (count <= 0) {
                throw new IllegalArgumentException("count must be > 0");
            }
        }
    }

    /**
     * 解析分布支持。
     *
     * @param assumption 分布假设标识符
     * @since 0.23.1
     */
    record Analytic(String assumption) implements ForecastSupport {

        /** 创建分析支持。 */
        public Analytic {
            assumption = Objects.requireNonNull(assumption, "assumption must not be null").trim();
            if (assumption.isEmpty()) {
                throw new IllegalArgumentException("assumption must not be blank");
            }
        }
    }
}
