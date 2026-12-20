/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.builder;

import java.util.Objects;

import org.ta4j.core.BarSeries;

/**
 * 不可变上下文描述了图表定义及其共享元数据。
 *
 * @since 0.22.2
 */
public record ChartContext(ChartBuilder.ChartDefinition definition, ChartBuilder.ChartDefinitionMetadata metadata) {

    public ChartContext {
        Objects.requireNonNull(definition, "Chart definition cannot be null");
        Objects.requireNonNull(metadata, "Chart metadata cannot be null");
    }

    public static ChartContext from(ChartBuilder.ChartDefinition definition) {
        Objects.requireNonNull(definition, "Chart definition cannot be null");
        return new ChartContext(definition, definition.metadata());
    }

    public BarSeries domainSeries() {
        return metadata.domainSeries();
    }

    public String title() {
        return metadata.title();
    }

    public TimeAxisMode timeAxisMode() {
        return metadata.timeAxisMode();
    }
}
