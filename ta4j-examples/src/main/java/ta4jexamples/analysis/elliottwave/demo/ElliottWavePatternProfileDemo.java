/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis.elliottwave.demo;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.elliott.ElliottAnalysisResult;
import org.ta4j.core.indicators.elliott.ElliottDegree;
import org.ta4j.core.indicators.elliott.ElliottScenario;
import org.ta4j.core.indicators.elliott.ElliottWaveAnalysisRunner;
import org.ta4j.core.indicators.elliott.ElliottWaveAnalysisResult;
import org.ta4j.core.indicators.elliott.confidence.ConfidenceProfiles;
import org.ta4j.core.analysis.elliott.swing.SwingDetectors;

import ta4jexamples.analysis.elliottwave.support.OssifiedElliottWaveSeriesLoader;

/**
 * 展示了特定模式下的置信度特征如何影响情景排名。
 *
 * @since 0.22.2
 */
public class ElliottWavePatternProfileDemo {

    private static final Logger LOG = LogManager.getLogger(ElliottWavePatternProfileDemo.class);
    private static final String DEFAULT_OHLCV_RESOURCE = "Coinbase-BTC-USD-PT1D-20230616_20231011.json";

    /**
     * 运行模式轮廓比较演示。
     *
     * @param args 命令行参数（未使用）
     */
    public static void main(String[] args) {
        BarSeries series = loadSeries();
        if (series == null || series.isEmpty()) {
            LOG.error("No data available for pattern profile demo");
            return;
        }

        ElliottDegree baseDegree = ElliottWaveDemoSupport.autoSelectDegree(series);

        ElliottWaveAnalysisRunner defaultAnalyzer = ElliottWaveAnalysisRunner.builder()
                .degree(baseDegree)
                .higherDegrees(1)
                .lowerDegrees(1)
                .swingDetector(SwingDetectors.fractal(5))
                .confidenceModelFactory(ConfidenceProfiles::defaultModel)
                .build();

        ElliottWaveAnalysisRunner patternAwareAnalyzer = ElliottWaveAnalysisRunner.builder()
                .degree(baseDegree)
                .higherDegrees(1)
                .lowerDegrees(1)
                .swingDetector(SwingDetectors.fractal(5))
                .confidenceModelFactory(ConfidenceProfiles::patternAwareModel)
                .build();

        ElliottWaveAnalysisResult defaultSnapshot = defaultAnalyzer.analyze(series);
        ElliottWaveAnalysisResult patternSnapshot = patternAwareAnalyzer.analyze(series);

        ElliottAnalysisResult defaultResult = defaultSnapshot.analysisFor(baseDegree)
                .orElseThrow(() -> new IllegalStateException("No base-degree analysis in default snapshot"))
                .analysis();
        ElliottAnalysisResult patternResult = patternSnapshot.analysisFor(baseDegree)
                .orElseThrow(() -> new IllegalStateException("No base-degree analysis in pattern-aware snapshot"))
                .analysis();

        logBaseScenario("Default profile", defaultResult);
        logBaseScenario("Pattern-aware profile", patternResult);
    }

    /**
     * 记录了所提供的分析结果的基础场景。
     *
     * @param label  输出的标签
     * @param result 分析结果以进行检查
     */
    private static void logBaseScenario(String label, ElliottAnalysisResult result) {
        ElliottScenario base = result.scenarios().base().orElse(null);
        if (base == null) {
            LOG.info("{}: No scenarios available", label);
            return;
        }
        LOG.info("{}: {} ({}) confidence={}%%", label, base.currentPhase(), base.type(),
                String.format("%.1f", base.confidence().asPercentage()));
    }

    /**
     * 从类路径资源中加载了固化的 BTC-USD 数据集。
     *
     * @return 加载的 K 线序列，如果不可用则使用 {@code null}
     */
    private static BarSeries loadSeries() {
        return OssifiedElliottWaveSeriesLoader.loadSeries(ElliottWavePatternProfileDemo.class, DEFAULT_OHLCV_RESOURCE,
                "BTC-USD_PT1D@Coinbase (ossified)", LOG);
    }
}
