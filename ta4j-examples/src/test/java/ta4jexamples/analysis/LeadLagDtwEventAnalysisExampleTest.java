/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.OptionalInt;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ta4j.core.analysis.event.EventMutualInformationResult;

/**
 * {@link LeadLagDtwEventAnalysisExample} 的伴随回归检查
 *
 * <p>
 * 在其已承诺的 Coinbase BTC 每日数据集中运行确定性演示，并对所有三个功能进行烟雾测试：TLCC 轮廓覆盖整个
 * {@code [-20, 20]} 延迟范围，最佳延迟为 0，DTW z 分数形状距离已定义，且事件-MI 评估得分在 {@code [0, 1]}
 * 范围内，样本数量达到 110，目标比率为正，归一化互信息也满足要求。 精确的数值一致性保持在拥有指标和评估器单元测试中。
 * </p>
 */
@Tag("analysis-demo")
class LeadLagDtwEventAnalysisExampleTest {

    @Test
    void exampleReportsAllThreeCapabilities() {
        LeadLagDtwEventAnalysisExample.DemoResult demo = LeadLagDtwEventAnalysisExample.run();

        assertEquals(41, demo.profile().points().size());
        assertEquals(41, demo.profile().points().stream().filter(point -> point.isDefined()).count());
        assertEquals(java.util.List.of(0), demo.profile().bestLags());
        assertEquals(OptionalInt.of(0), demo.profile().selectedLag());
        assertTrue(!demo.profile().selectedCorrelation().isNaN());

        assertTrue(!demo.dtwDistance().isNaN());
        assertTrue(demo.dtwDistance().isPositive());

        assertScored(demo.swingHighMi(), 84);
        assertScored(demo.swingLowMi(), 82);
    }

    private static void assertScored(EventMutualInformationResult result, int positives) {
        assertEquals(110, result.sampleCount());
        assertEquals(positives, result.positiveTargetCount());
        assertTrue(result.positiveTargetRate().doubleValue() > 0.0);
        assertTrue(!result.mutualInformationNats().isNaN());
        assertTrue(!result.targetEntropyNats().isNaN());
        double normalized = result.normalizedMutualInformation().doubleValue();
        assertTrue(normalized >= 0.0 && normalized <= 1.0);
    }
}
