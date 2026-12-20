/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.analysis.Returns;

import java.util.Objects;
import java.util.Optional;

/**
 * 保存了在 Ta4j 分析指标中使用全局默认 {@link ReturnRepresentation} 值。
 * <p>
 * 默认设置可以在运行时进行更改，以在各项分析指标和回测中保持输出的一致性：
 *
 * <pre>
 * ReturnRepresentationPolicy.setDefaultRepresentation(ReturnRepresentation.DECIMAL);
 * </pre>
 * <p>
 * 还支持通过系统属性 {@value #SYSTEM_PROPERTY} 进行 JVM 范围内的覆盖。允许的值与
 * {@link ReturnRepresentation} 的名称相匹配。
 * <p>
 * <b>使用说明：</b>
 * <ul>
 * <li><b>基于收益率的分析指标</b>（例如
 * {@link org.ta4j.core.criteria.pnl.NetReturnCriterion}）将其作为默认表示方式。
 * <li><b>产生比率的分析指标</b>（例如
 * {@link VersusEnterAndHoldCriterion}、{@link org.ta4j.core.criteria.drawdown.ReturnOverMaxDrawdownCriterion}）通常默认采用
 * {@link ReturnRepresentation#DECIMAL}
 * 的表示方式，无论此政策如何规定，因为比率通常以小数形式表示。不过，您可以通过构造方法来覆盖每个分析指标的表示方式。
 * </ul>
 * <p>
 * 当没有提供明确的表示时，此策略由 {@link Returns} 和各种分析指标类别使用。
 *
 * @see ReturnRepresentation
 * @see Returns
 * @see VersusEnterAndHoldCriterion
 */
public final class ReturnRepresentationPolicy {

    /** 系统属性，用于选择默认的表示方法。 */
    public static final String SYSTEM_PROPERTY = "ta4j.returns.representation";

    private static volatile ReturnRepresentation defaultRepresentation = Optional
            .ofNullable(System.getProperty(SYSTEM_PROPERTY))
            .map(ReturnRepresentation::parse)
            .orElse(ReturnRepresentation.MULTIPLICATIVE);

    private ReturnRepresentationPolicy() {
    }

    /**
     * @return 当前配置的默认表示形式。
     */
    public static ReturnRepresentation getDefaultRepresentation() {
        return defaultRepresentation;
    }

    /**
     * 设置 Ta4j 分析指标中所使用的默认收益率表示方式方法。
     *
     * @param representation 将收益率表示方式设置为默认值，或将其重置为 NULL 以恢复到 MULTIPLICATIVE 状态
     */
    public static void setDefaultRepresentation(ReturnRepresentation representation) {
        defaultRepresentation = Objects.requireNonNullElse(representation, ReturnRepresentation.MULTIPLICATIVE);
    }
}
