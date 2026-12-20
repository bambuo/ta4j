/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator.Result;

/**
 * {@link EventSynchronizationExample} 的伴随回归检查
 *
 * <p>
 * 该工具通过其提供的 Coinbase BTC 日常数据集来运行演示，并验证两种工作流在判断动量穿越与因果 ZigZag
 * 确认事件之间的关系时的准确性：波段高工作流在 25 个确认事件中正确预测了 7 次，准确率为 7/16；波段低工作流在 24 个确认事件中正确预测了 8
 * 次，准确率为 1/2。所有预测结果都在配置的±12 公差范围内。
 */
@Tag("analysis-demo")
class EventSynchronizationExampleTest {

    @Test
    void demoScoresBothSwingDirections() {
        EventSynchronizationExample.DemoResult demo = EventSynchronizationExample.run();

        assertExact(demo.swingHighs(), 7, 25, 7, 7.0 / 16.0);
        assertExact(demo.swingLows(), 8, 24, 8, 0.5);
        for (Result result : new Result[] { demo.swingHighs(), demo.swingLows() }) {
            assertEquals(result.predictedCount(), result.matchedCount() + result.unmatchedPredictedIndexes().size());
            assertEquals(result.referenceCount(), result.matchedCount() + result.unmatchedReferenceIndexes().size());
            for (org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator.Result.Match match : result
                    .matches()) {
                assertTrue(match.offsetBars() >= -12 && match.offsetBars() <= 12,
                        "offset outside the demo tolerance window: " + match);
            }
        }
    }

    private static void assertExact(Result result, int predictedCount, int referenceCount, int matchedCount,
            double f1Score) {
        assertEquals(predictedCount, result.predictedCount());
        assertEquals(referenceCount, result.referenceCount());
        assertEquals(matchedCount, result.matchedCount());
        // 每个预测都完全匹配，因此精确度恰好为 1.0，而召回率则是匹配到的参考事件的比例。
        assertEquals(1.0, result.precision().doubleValue(), 1e-12);
        assertEquals((double) matchedCount / referenceCount, result.recall().doubleValue(), 1e-12);
        assertEquals(f1Score, result.f1Score().doubleValue(), 1e-12);
    }
}
