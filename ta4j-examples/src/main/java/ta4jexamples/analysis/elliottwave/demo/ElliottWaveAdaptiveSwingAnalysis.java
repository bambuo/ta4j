/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis.elliottwave.demo;

import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.elliott.ElliottAnalysisResult;
import org.ta4j.core.indicators.elliott.ElliottDegree;
import org.ta4j.core.indicators.elliott.ElliottScenario;
import org.ta4j.core.indicators.elliott.ElliottWaveAnalysisRunner;
import org.ta4j.core.indicators.elliott.ElliottWaveAnalysisResult;
import org.ta4j.core.indicators.elliott.confidence.ConfidenceFactorResult;
import org.ta4j.core.indicators.elliott.confidence.ElliottConfidenceBreakdown;
import org.ta4j.core.analysis.elliott.swing.AdaptiveZigZagConfig;
import org.ta4j.core.analysis.elliott.swing.CompositeSwingDetector;
import org.ta4j.core.analysis.elliott.swing.MinMagnitudeSwingFilter;
import org.ta4j.core.analysis.elliott.swing.SwingDetector;
import org.ta4j.core.analysis.elliott.swing.SwingDetectors;

import ta4jexamples.analysis.elliottwave.support.OssifiedElliottWaveSeriesLoader;

/**
 * 演示了用于艾略特波浪分析的自适应 ZigZag 和复合波段检测功能。
 *
 * @since 0.22.2
 */
public class ElliottWaveAdaptiveSwingAnalysis {

    private static final Logger LOG = LogManager.getLogger(ElliottWaveAdaptiveSwingAnalysis.class);
    private static final String DEFAULT_OHLCV_RESOURCE = "Coinbase-BTC-USD-PT1D-20230616_20231011.json";

    /**
     * 运行自适应波动分析演示。
     *
     * @param args 命令行参数（未使用）
     */
    public static void main(String[] args) {
        BarSeries series = loadSeries();
        if (series == null || series.isEmpty()) {
            LOG.error("No data available for adaptive swing analysis");
            return;
        }

        ElliottDegree baseDegree = ElliottWaveDemoSupport.autoSelectDegree(series);

        AdaptiveZigZagConfig config = AdaptiveZigZagConfig.defaults();
        SwingDetector detector = SwingDetectors.composite(CompositeSwingDetector.Policy.OR, SwingDetectors.fractal(5),
                SwingDetectors.adaptiveZigZag(config));

        ElliottWaveAnalysisRunner analyzer = ElliottWaveAnalysisRunner.builder()
                .degree(baseDegree)
                .higherDegrees(1)
                .lowerDegrees(1)
                .swingDetector(detector)
                .swingFilter(new MinMagnitudeSwingFilter(0.2))
                .build();

        ElliottWaveAnalysisResult analysisResult = analyzer.analyze(series);
        ElliottAnalysisResult result = analysisResult.analysisFor(baseDegree).orElseThrow().analysis();
        LOG.info("Adaptive swing analysis complete. Trend bias: {}", result.trendBias().direction());
        result.scenarios().base().ifPresent(base -> logScenario("BASE", base, result));
        List<ElliottScenario> alternatives = result.scenarios().alternatives();
        for (int i = 0; i < Math.min(2, alternatives.size()); i++) {
            logScenario("ALT " + (i + 1), alternatives.get(i), result);
        }
    }

    /**
     * 记录场景级别的信心分解细节。
     *
     * @param label    场景标签
     * @param scenario 要记录的场景
     * @param result   包含因素分解的分析结果
     */
    private static void logScenario(String label, ElliottScenario scenario, ElliottAnalysisResult result) {
        LOG.info("{} SCENARIO: {} ({}) - confidence={}%%", label, scenario.currentPhase(), scenario.type(),
                String.format("%.1f", scenario.confidence().asPercentage()));
        ElliottConfidenceBreakdown breakdown = result.breakdownFor(scenario).orElse(null);
        if (breakdown == null) {
            return;
        }
        for (ConfidenceFactorResult factor : breakdown.factors()) {
            LOG.info("  Factor: {} score={} weight={} diagnostics={}", factor.name(),
                    String.format("%.2f", factor.score().doubleValue()), String.format("%.2f", factor.weight()),
                    factor.diagnostics());
        }
    }

    /**
     * 从类路径资源中加载了固化的 BTC-USD 数据集。
     *
     * @return 加载的 K 线序列，如果不可用则使用 {@code null}
     */
    private static BarSeries loadSeries() {
        return OssifiedElliottWaveSeriesLoader.loadSeries(ElliottWaveAdaptiveSwingAnalysis.class,
                DEFAULT_OHLCV_RESOURCE, "BTC-USD_PT1D@Coinbase (ossified)", LOG);
    }
}
