/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.walkforward;

import java.util.Map;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.analysis.SeriesSelector;
import org.ta4j.core.indicators.elliott.ElliottWaveAnalysisRunner;

/**
 * Elliott 滚动前推预测提供器使用的上下文。
 *
 * @param runner         配置好的艾略特分析运行程序
 * @param seriesSelector 用于为每个决策指标提供分析序列的选择器
 * @param maxPredictions 每个决策指数应保留最高排名的预测结果。
 * @param metadata       可选的运行元数据
 * @since 0.22.4
 */
public record ElliottWaveWalkForwardContext(ElliottWaveAnalysisRunner runner, SeriesSelector<Integer> seriesSelector,
        int maxPredictions, Map<String, String> metadata) {

    /**
     * 创建经过验证的上下文。
     */
    public ElliottWaveWalkForwardContext {
        runner = Objects.requireNonNull(runner, "runner").copy();
        seriesSelector = seriesSelector == null ? defaultPrefixSelector() : seriesSelector;
        if (maxPredictions <= 0) {
            throw new IllegalArgumentException("maxPredictions must be > 0");
        }
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    @Override
    public ElliottWaveAnalysisRunner runner() {
        return runner.copy();
    }

    /**
     * 通过默认的前缀选择器来创建上下文。
     *
     * @param runner         配置好的艾略特分析运行程序
     * @param maxPredictions 保留的最大预测数
     * @return 上下文
     * @since 0.22.4
     */
    public static ElliottWaveWalkForwardContext of(ElliottWaveAnalysisRunner runner, int maxPredictions) {
        return new ElliottWaveWalkForwardContext(runner, defaultPrefixSelector(), maxPredictions, Map.of());
    }

    private static SeriesSelector<Integer> defaultPrefixSelector() {
        return (series, decisionIndex) -> {
            Objects.requireNonNull(series, "series");
            if (decisionIndex < series.getBeginIndex() || decisionIndex > series.getEndIndex()) {
                throw new IllegalArgumentException("decisionIndex out of range");
            }
            return series.getSubSeries(series.getBeginIndex(), decisionIndex + 1);
        };
    }

    /**
     * 选择用于决策指数的系列
     *
     * @param series        根序列
     * @param decisionIndex 决策索引
     * @return 选定的系列
     * @since 0.22.4
     */
    public BarSeries selectSeries(BarSeries series, int decisionIndex) {
        return seriesSelector.select(series, decisionIndex);
    }
}
