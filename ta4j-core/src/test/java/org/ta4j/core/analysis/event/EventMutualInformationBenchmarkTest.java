/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.event;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.analysis.AnalysisContext;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;

/**
 * CF-454 事件的回归分析工具——基线性能测试：在 10,000 和 100,000 根 K 线中，事件发生率分别接近 1%、5%和 20%，在
 * 8、16 和 32 个预测区间下，采用两种分箱策略进行测试。
 *
 * <p>
 * 这并非一种简单的时钟断言：它能够在大规模情况下验证结果的正确性，并记录日志的评估时间。通过 {@code benchmark}
 * 标签，该功能被排除在默认和完全启用功能之外。
 * </p>
 */
@Tag("benchmark")
class EventMutualInformationBenchmarkTest {

    private static final Logger LOG = LogManager.getLogger(EventMutualInformationBenchmarkTest.class);

    @Test
    void evaluatesEventMutualInformationAcrossSizesAndPrevalences() {
        for (int bars : new int[] { 10_000, 100_000 }) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                    .withData(closes(bars))
                    .build();
            Indicator<Num> predictor = new ClosePriceIndicator(series);
            for (double prevalence : new double[] { 0.01, 0.05, 0.20 }) {
                int stride = (int) Math.round(1.0 / prevalence);
                Indicator<Boolean> target = new CachedIndicator<Boolean>(series) {
                    @Override
                    protected Boolean calculate(int index) {
                        return index % stride == 0;
                    }

                    @Override
                    public int getCountOfUnstableBars() {
                        return 0;
                    }
                };
                for (int bins : new int[] { 8, 16, 32 }) {
                    for (BinningStrategy strategy : BinningStrategy.values()) {
                        long start = System.nanoTime();
                        EventMutualInformationResult result = new EventMutualInformationEvaluator().evaluate(predictor,
                                target, 0, bars - 1, new EventMutualInformationConfig(0, 3, bins, strategy,
                                        AnalysisContext.MissingHistoryPolicy.CLAMP));
                        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
                        assertFalse(result.mutualInformationNats().isNaN(),
                                "expected a defined MI at " + bars + " bars");
                        LOG.info(
                                "event-mi benchmark: {} bars, prevalence {}, {} bins, {} -> {} ms, {} samples, "
                                        + "{} positives, effective bins {}",
                                bars, prevalence, bins, strategy, elapsedMs, result.sampleCount(),
                                result.positiveTargetCount(), result.effectiveBinCount());
                    }
                }
            }
        }
    }

    private static double[] closes(int bars) {
        double[] closes = new double[bars];
        for (int i = 0; i < bars; i++) {
            closes[i] = 1000.0 + 100.0 * Math.sin(i / 97.0);
        }
        return closes;
    }
}
