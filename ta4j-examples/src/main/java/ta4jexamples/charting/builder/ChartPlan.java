/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.builder;

import org.ta4j.core.BarSeries;

import ta4jexamples.charting.builder.ChartBuilder.ChartDefinitionMetadata;

/**
 * 不可更改的计划，描述了图表结构以及共享的元数据。
 */
public final class ChartPlan {

    private final ChartContext context;

    ChartPlan(ChartBuilder.ChartDefinition definition) {
        this.context = ChartContext.from(definition);
    }

    public ChartBuilder.ChartDefinition definition() {
        return context.definition();
    }

    /**
     * 返回此图表计划的元数据。
     *
     * @return 图表元数据
     * @since 0.22.2
     */
    public ChartDefinitionMetadata metadata() {
        return context.metadata();
    }

    /**
     * 返回包含定义和元数据的图表上下文。
     *
     * @return 图表上下文
     * @since 0.22.2
     */
    public ChartContext context() {
        return context;
    }

    /**
     * 返回此图表计划的主要领域系列。
     *
     * @return 主要系列
     */
    public BarSeries primarySeries() {
        return context.domainSeries();
    }
}
