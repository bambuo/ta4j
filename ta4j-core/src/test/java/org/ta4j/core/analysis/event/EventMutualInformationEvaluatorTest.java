/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.analysis.AnalysisContext;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.statistics.SinglePrecisionNumFactory;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class EventMutualInformationEvaluatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    public EventMutualInformationEvaluatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    private static final double LN_2 = 0.6931471805599453;

    @Test
    public void perfectBinaryDependenceEqualsTargetEntropy() {
        BarSeries series = series(20);
        boolean[] events = alternatingEvents(20, 2);
        Indicator<Num> predictor = indicator(series, binaryValues(events));
        Indicator<Boolean> target = eventSignal(series, 0, events);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 19,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH));

        assertEquals(20, result.sampleCount());
        assertEquals(10, result.positiveTargetCount());
        assertNumEquals(numFactory.numOf(LN_2), result.targetEntropyNats(), 1.0e-9);
        assertNumEquals(numFactory.numOf(LN_2), result.mutualInformationNats(), 1.0e-9);
        assertNumEquals(numFactory.numOf(1), result.normalizedMutualInformation(), 1.0e-9);
    }

    @Test
    public void independentPredictorAndTargetProduceZero() {
        BarSeries series = series(20);
        // 预测器是 K 线索引；目标每隔两根 K 线出现一次，因此连续四根 K 线的每个等宽区间恰好包含两个目标。
        // 事件：p(event | bin) == p(event)，且混合信息量测（MI）恰好为零。
        Indicator<Num> predictor = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18,
                19);
        Indicator<Boolean> target = eventSignal(series, 0, index -> (index / 2) % 2 == 0);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 19,
                new EventMutualInformationConfig(0, 0, 5, BinningStrategy.EQUAL_WIDTH));

        assertNumEquals(numFactory.numOf(0), result.mutualInformationNats(), 1.0e-9);
        assertNumEquals(numFactory.numOf(LN_2), result.targetEntropyNats(), 1.0e-9);
        assertNumEquals(numFactory.numOf(0), result.normalizedMutualInformation(), 1.0e-9);
        assertEquals(10, result.positiveTargetCount());
    }

    @Test
    public void independentContingencyRoundingDoesNotRejectZeroMutualInformation() {
        // 回顾回归分析：在 DoubleNum 的情况下，一个完全独立的列联表通过四舍五入后，互信息的数值会变为一个非常小的负数（例如，(1, 3)和(4,
        // 12)计数类别的互信息为-1.7e-16）。
        // 结果构造方法拒绝了这些结果；四舍五入后的负数必须规范化为零，而不是在有效的独立数据上产生错误。
        BarSeries series = series(20);
        Indicator<Num> predictor = indicator(series, 0, 0, 0, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index < 3 || (index >= 4 && index < 16));

        EventMutualInformationResult result = evaluate(predictor, target, 0, 19,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH));

        assertEquals(20, result.sampleCount());
        assertEquals(15, result.positiveTargetCount());
        // 该夹具将舍入后的负数归一到工厂设定的零值，因此结果必须严格为零，而不是仅仅在公差范围内。
        assertTrue(result.mutualInformationNats().isZero());
        assertTrue(result.normalizedMutualInformation().isZero());
    }

    @Test
    public void futureWindowLabelsOnlySamplesWhoseWindowHoldsAnEvent() {
        BarSeries series = series(10);
        Indicator<Num> predictor = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9);
        // 在索引 5 处有一个单一事件；窗口[i+1, i+3]正好包含它。
        // samples i 在{2, 3, 4}中。
        Indicator<Boolean> target = eventSignal(series, 0, index -> index == 5);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 9,
                new EventMutualInformationConfig(1, 3, 2, BinningStrategy.EQUAL_FREQUENCY));

        assertEquals(7, result.sampleCount());
        assertEquals(3, result.positiveTargetCount());
        assertNumEquals(numFactory.numOf(3.0 / 7.0), result.positiveTargetRate(), 1.0e-9);
    }

    @Test
    public void currentBarWindowLabelsTheCurrentBar() {
        BarSeries series = series(20);
        boolean[] events = alternatingEvents(20, 3);
        Indicator<Num> predictor = indicator(series, binaryValues(events));
        Indicator<Boolean> target = eventSignal(series, 0, events);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 19,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH));

        assertEquals(20, result.sampleCount());
        assertNumEquals(numFactory.numOf(1), result.normalizedMutualInformation(), 1.0e-9);
    }

    @Test
    public void targetWindowsNeverCrossThePartitionBoundary() {
        BarSeries series = series(10);
        Indicator<Num> predictor = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9);
        // 事件在索引 8 处；使用窗口[i, i+2]，最后一个可接受的样本是
        // i = 6，因此该事件只被消费一次，最后两个样本是
        // 从训练中排除
        Indicator<Boolean> target = eventSignal(series, 0, index -> index == 8);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 8,
                new EventMutualInformationConfig(0, 2, 2, BinningStrategy.EQUAL_WIDTH));

        assertEquals(7, result.sampleCount());
        assertEquals(1, result.positiveTargetCount());
    }

    @Test
    public void noEventAndAllEventTargetsHaveZeroRawMi() {
        BarSeries series = series(20);
        Indicator<Num> predictor = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18,
                19);

        EventMutualInformationResult noEvents = evaluate(predictor, eventSignal(series, 0, index -> false), 0, 19,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH));
        assertNumEquals(numFactory.numOf(0), noEvents.mutualInformationNats(), 1.0e-9);
        assertNumEquals(numFactory.numOf(0), noEvents.targetEntropyNats(), 1.0e-9);
        assertTrue(noEvents.normalizedMutualInformation().isNaN());
        assertEquals(20, noEvents.sampleCount());

        EventMutualInformationResult allEvents = evaluate(predictor, eventSignal(series, 0, index -> true), 0, 19,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH));
        assertNumEquals(numFactory.numOf(0), allEvents.mutualInformationNats(), 1.0e-9);
        assertTrue(allEvents.normalizedMutualInformation().isNaN());
    }

    @Test
    public void equalFrequencyBinningNeverSplitsTiedValues() {
        BarSeries series = series(10);
        Indicator<Num> predictor = indicator(series, 0, 0, 0, 1, 1, 2, 2, 2, 3, 3);
        // 10 个样本，要求分为 4 个区间：区间的大小由剩余的样本和剩余的区间决定（3, 3, 2, 2），并且无法处理平局的情况
        // 分割后，应用的划分结果分别为 {0,0,0}、{1,1,2,2,2} 和 {3,3}。
        Indicator<Boolean> target = eventSignal(series, 0, index -> index % 2 == 0);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 9,
                new EventMutualInformationConfig(0, 0, 4, BinningStrategy.EQUAL_FREQUENCY));

        assertEquals(4, result.requestedBinCount());
        assertEquals(3, result.effectiveBinCount());
        assertFalse(result.mutualInformationNats().isNaN());
        assertTrue(!result.mutualInformationNats().isNegative());
    }

    @Test
    public void equalFrequencyBinningHonorsRequestedCountWhenSamplesAreNotDivisible() {
        // 5 个样本，包含 4 个要求的分类区间：具有固定的期望大小
        // ceil(5/4) = 2，尾部将缩并成 3 个区间；对每个区间进行划分
        // 从剩余的样本和剩余的区间中，获得的大小为 2,1,1,1。
        BarSeries series = series(5);
        Indicator<Num> predictor = indicator(series, 0, 1, 2, 3, 4);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index % 2 == 0);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 4,
                new EventMutualInformationConfig(0, 0, 4, BinningStrategy.EQUAL_FREQUENCY));

        assertEquals(4, result.requestedBinCount());
        assertEquals(4, result.effectiveBinCount());
        assertFalse(result.mutualInformationNats().isNaN());
        assertTrue(!result.mutualInformationNats().isNegative());
    }

    @Test
    public void equalFrequencyMiMatchesTheReportedPartition() {
        BarSeries series = series(10);
        Indicator<Num> predictor = indicator(series, 0, 0, 0, 1, 1, 2, 2, 2, 3, 3);
        // 连接在一起的条带无法分割，因此所应用的分区是
        // 确切的分割方式为：{0,0,0}，{1,1,2,2,2}，{3,3}（3 个区间）。所报告的分割结果如下
        // effectiveBinCount 和 MI 必须都来自那个分区。
        Indicator<Boolean> target = eventSignal(series, 0, index -> index % 3 == 0);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 9,
                new EventMutualInformationConfig(0, 0, 4, BinningStrategy.EQUAL_FREQUENCY));

        assertEquals(3, result.effectiveBinCount());
        assertNumEquals(
                numFactory.numOf(expectedMiForPartition(new int[][] { { 0, 1, 2 }, { 3, 4, 5, 6, 7 }, { 8, 9 } },
                        new boolean[] { true, false, false, true, false, false, true, false, false, true })),
                result.mutualInformationNats(), 1.0e-9);
    }

    @Test
    public void signedZeroPredictorValuesStayInOneEqualFrequencyBin() {
        BarSeries series = series(8);
        List<Num> values = new ArrayList<>();
        // DoubleNum.compareTo 的排名在-0.0 到+0.0
        // 之间，但它们在数值上是相等的：必须不能将表示两个符号的常量预测因子划分为两个完全相关的标签区间。
        for (int i = 0; i < 8; i++) {
            values.add(numFactory.numOf(i % 2 == 0 ? 0.0 : -0.0));
        }
        Indicator<Num> predictor = new MockIndicator(series, values);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index % 2 == 0);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 7,
                new EventMutualInformationConfig(0, 0, 4, BinningStrategy.EQUAL_FREQUENCY));

        // 单个箱能够容纳每一个样本：没有预测因子的不确定性，因此尽管标签与符号交替，原始 MI 仍为零。
        assertEquals(1, result.effectiveBinCount());
        assertNumEquals(numFactory.numOf(0), result.mutualInformationNats(), 1.0e-9);
    }

    @Test
    public void skewedPredictorUsesMoreEffectiveBinsWithEqualFrequency() {
        BarSeries series = series(10);
        Indicator<Num> predictor = indicator(series, 0, 0, 0, 0, 0, 0, 0, 0, 5, 100);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index % 2 == 0);

        EventMutualInformationResult equalFrequency = evaluate(predictor, target, 0, 9,
                new EventMutualInformationConfig(0, 0, 4, BinningStrategy.EQUAL_FREQUENCY));
        EventMutualInformationResult equalWidth = evaluate(predictor, target, 0, 9,
                new EventMutualInformationConfig(0, 0, 4, BinningStrategy.EQUAL_WIDTH));

        // 八个零字合并为一个等频区间；剩下的两个样本则分别分配到一个区间（1, 1），因此
        // 每个不同的数值都有其对应的类别；等宽分配则保持四个类别，但将样本集中在第一个类别中。
        assertEquals(3, equalFrequency.effectiveBinCount());
        assertEquals(4, equalWidth.effectiveBinCount());
        assertFalse(equalFrequency.mutualInformationNats().isNaN());
        assertFalse(equalFrequency.mutualInformationNats().isNegative());
        assertFalse(equalWidth.mutualInformationNats().isNaN());
        assertFalse(equalWidth.mutualInformationNats().isNegative());
    }

    @Test
    public void equalWidthBinsHonorRequestedCountBeyondSampleCount() {
        BarSeries series = series(3);
        Indicator<Num> predictor = indicator(series, 0.0, 0.1, 1.0);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index == 0);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 2,
                new EventMutualInformationConfig(0, 0, 10, BinningStrategy.EQUAL_WIDTH));

        // 边界来自请求的 10 个区间（宽度范围/10），所以
        // 样本被分配到 0、1 和 9 这几个类别中；尽管只有三个样本，但整个区域涵盖了所有十个类别。
        assertEquals(10, result.requestedBinCount());
        assertEquals(10, result.effectiveBinCount());
        assertFalse(result.mutualInformationNats().isNaN());
    }

    @Test
    public void constantPredictorWithEqualWidthFormsOneBin() {
        BarSeries series = series(10);
        Indicator<Num> predictor = indicator(series, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index % 2 == 0);

        // 以前，零跨度预测器会将 0/0 划分到 NaN 箱中。
        // 在 intValue()中设置 width 和 throw 参数，它应该只产生一个有效的 bin，并且零互信息。
        EventMutualInformationResult result = evaluate(predictor, target, 0, 9,
                new EventMutualInformationConfig(0, 0, 4, BinningStrategy.EQUAL_WIDTH));

        assertEquals(4, result.requestedBinCount());
        assertEquals(1, result.effectiveBinCount());
        assertNumEquals(numFactory.numOf(0), result.mutualInformationNats(), 1.0e-9);
    }

    @Test
    public void nonFinitePredictorSampleUndefinesMetricsButKeepsFullDiagnostics() {
        BarSeries series = series(10);
        List<Num> values = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            values.add(numFactory.numOf(i));
        }
        values.set(5, NaN.NaN);
        Indicator<Num> predictor = new MockIndicator(series, values);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index % 2 == 0);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 9,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH));

        assertTrue(result.mutualInformationNats().isNaN());
        assertTrue(result.targetEntropyNats().isNaN());
        assertTrue(result.normalizedMutualInformation().isNaN());
        // 诊断功能会覆盖每一个符合条件的样本，因此候选样本的数量不会无明显变化。
        assertEquals(10, result.sampleCount());
        assertEquals(5, result.positiveTargetCount());
        assertNumEquals(numFactory.numOf(0.5), result.positiveTargetRate(), 1.0e-9);
        assertEquals(0, result.effectiveBinCount());
    }

    @Test
    public void strictPolicyRejectsUnavailableHistory() {
        BarSeries series = series(20);
        Indicator<Num> predictor = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18,
                19);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index % 3 == 0);
        Indicator<Boolean> unstableTarget = eventSignal(series, 5, index -> index % 3 == 0);

        // startIndex 低于目标价格的不稳定区间。
        assertThrows(IllegalArgumentException.class,
                () -> evaluate(predictor, unstableTarget, 0, 19, new EventMutualInformationConfig(0, 0, 2,
                        BinningStrategy.EQUAL_WIDTH, AnalysisContext.MissingHistoryPolicy.STRICT)));
        // endIndex 超出序列末尾。
        assertThrows(IllegalArgumentException.class,
                () -> evaluate(predictor, target, 0, 20, new EventMutualInformationConfig(0, 0, 2,
                        BinningStrategy.EQUAL_WIDTH, AnalysisContext.MissingHistoryPolicy.STRICT)));
        // 该分区无法容纳一个完整的目标窗口。
        assertThrows(IllegalArgumentException.class,
                () -> evaluate(predictor, target, 10, 10, new EventMutualInformationConfig(0, 3, 2,
                        BinningStrategy.EQUAL_WIDTH, AnalysisContext.MissingHistoryPolicy.STRICT)));
        // startIndex 超过 endIndex。
        assertThrows(IllegalArgumentException.class, () -> evaluate(predictor, target, 5, 4,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH)));
    }

    @Test
    public void strictPolicyAllowsSamplesWhoseTargetWindowStartsAtStableTargetIndexes() {
        BarSeries series = series(20);
        Indicator<Num> predictor = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18,
                19);
        // 在索引 5 以下时，目标值不稳定；从 3 根 K 线中开始的一个窗口期内，索引 2 的样本仅显示稳定的目标索引。
        Indicator<Boolean> unstableTarget = eventSignal(series, 5, index -> index % 3 == 0);

        EventMutualInformationResult result = evaluate(predictor, unstableTarget, 2, 19,
                new EventMutualInformationConfig(3, 3, 2, BinningStrategy.EQUAL_WIDTH,
                        AnalysisContext.MissingHistoryPolicy.STRICT));

        assertEquals(15, result.sampleCount());
        assertFalse(result.mutualInformationNats().isNaN());
        assertTrue(!result.mutualInformationNats().isNegative());

        // 索引 2 以下的样本将被视为不稳定目标索引：STRICT 会拒绝这些样本。
        assertThrows(IllegalArgumentException.class,
                () -> evaluate(predictor, unstableTarget, 1, 19, new EventMutualInformationConfig(3, 3, 2,
                        BinningStrategy.EQUAL_WIDTH, AnalysisContext.MissingHistoryPolicy.STRICT)));
    }

    @Test
    public void clampPolicyIntersectsTheAvailableRange() {
        BarSeries series = series(20);
        Indicator<Num> predictor = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18,
                19);
        Indicator<Boolean> unstableTarget = eventSignal(series, 5, index -> index % 3 == 0);

        EventMutualInformationResult clamped = evaluate(predictor, unstableTarget, 0, 19,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH,
                        AnalysisContext.MissingHistoryPolicy.CLAMP));
        assertEquals(15, clamped.sampleCount());
        assertFalse(clamped.mutualInformationNats().isNaN());
        assertTrue(!clamped.mutualInformationNats().isNegative());

        // 如果范围固定在空值，则会产生未定义的结果，而非错误。
        EventMutualInformationResult empty = evaluate(predictor, unstableTarget, 0, 2, new EventMutualInformationConfig(
                0, 5, 2, BinningStrategy.EQUAL_WIDTH, AnalysisContext.MissingHistoryPolicy.CLAMP));
        assertEquals(0, empty.sampleCount());
        assertTrue(empty.mutualInformationNats().isNaN());
        assertTrue(empty.positiveTargetRate().isNaN());
    }

    @Test
    public void clampPolicyTreatsPredictorWarmUpAsRelativeToTheSeriesBeginIndex() {
        BarSeries series = series(20);
        // 删除头部后，保留的起始索引为 10。
        series.setMaximumBarCount(10);
        // NaN 在 5 根 K 线窗口结束前：仅处于稳定状态
        // beginIndex + 5 = 15 及以上，类似于 DTW 风格的指标。
        List<Num> values = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            values.add(NaN.NaN);
        }
        for (int i = 15; i < 20; i++) {
            values.add(numFactory.numOf(i));
        }
        Indicator<Num> predictor = new MockIndicator(series, 5, values);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index % 2 == 0);

        EventMutualInformationResult clamped = evaluate(predictor, target, 10, 19, new EventMutualInformationConfig(0,
                0, 2, BinningStrategy.EQUAL_WIDTH, AnalysisContext.MissingHistoryPolicy.CLAMP));

        // 样本 10 到 14 将读取 NaN；只有 15 到 19 是可用部分，因此评估从索引起始位置的预热区间开始。
        assertEquals(5, clamped.sampleCount());
        assertFalse(clamped.mutualInformationNats().isNaN());
        assertTrue(!clamped.mutualInformationNats().isNegative());

        // STRICT 具有相同的边界：在其下方开始的分割会被拒绝。
        assertThrows(IllegalArgumentException.class,
                () -> evaluate(predictor, target, 12, 19, new EventMutualInformationConfig(0, 0, 2,
                        BinningStrategy.EQUAL_WIDTH, AnalysisContext.MissingHistoryPolicy.STRICT)));
    }

    @Test
    public void clampPolicyTreatsTargetWarmUpAsRelativeToTheSeriesBeginIndex() {
        BarSeries series = series(20);
        // 删除头部后，保留的起始索引为 10。
        series.setMaximumBarCount(10);
        Indicator<Num> predictor = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18,
                19);
        // 目标在 beginIndex + 2 = 12 以下不稳定。
        Indicator<Boolean> unstableTarget = eventSignal(series, 2, index -> index % 2 == 0);

        EventMutualInformationResult clamped = evaluate(predictor, unstableTarget, 10, 19,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH,
                        AnalysisContext.MissingHistoryPolicy.CLAMP));

        // 样本 10 和 11 的目标索引低于其稳定边界，并且
        // 必须被限制住；评估范围涵盖 12..19。
        assertEquals(8, clamped.sampleCount());
        assertFalse(clamped.mutualInformationNats().isNaN());
        assertTrue(!clamped.mutualInformationNats().isNegative());
    }

    @Test
    public void equalWidthBinningWithOverflowingSpanFormsEndpointBins() {
        // 对于有限样本，最大值-最小值溢出至无穷大
        // 双区间的相反两端；具有溢出保护的特性，这些 affine 位置仍需将两端点分别归入相应的区间，而不是进行未定义的评估。DoubleNum
        // 采用缩放分箱方法；DecimalNum 确保区间跨度固定，并通过常规路径将数据分配到相同的区间中。
        BarSeries series = series(2);
        Indicator<Num> predictor = indicator(series, -Double.MAX_VALUE, Double.MAX_VALUE);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index == 1);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 1,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH));

        assertEquals(2, result.sampleCount());
        assertEquals(1, result.positiveTargetCount());
        assertEquals(2, result.effectiveBinCount());
        // 每个端点 bin 有一个样本，标签相反：这些 bin 能够完全解释目标变量，因此 MI 就是目标变量的熵，即 ln(2)。
        assertNumEquals(numFactory.numOf(Math.log(2)), result.mutualInformationNats(), 1.0e-12);
    }

    @Test
    public void equalWidthBinningSurvivesUnderflowedBinWidth() {
        // 正子正常跨度（1e-320）与百万区间相结合
        // 在双精度计算中，将箱子宽度归零；箱子位置必须转换为一个不导致除以零并引发异常的、安全的比例形式。十进制计算则保持宽度可表示性，并让相同的箱子得到相同的划分。
        BarSeries series = series(3);
        Indicator<Num> predictor = indicator(series, 0, 5e-321, 1e-320);
        Indicator<Boolean> target = eventSignal(series, 0, new boolean[] { true, false, true });

        EventMutualInformationResult result = evaluate(predictor, target, 0, 2,
                new EventMutualInformationConfig(0, 0, 1_000_000, BinningStrategy.EQUAL_WIDTH));

        assertEquals(3, result.sampleCount());
        assertEquals(1_000_000, result.effectiveBinCount());
        assertFalse(result.mutualInformationNats().isNaN());
        assertTrue(result.mutualInformationNats().isPositive());
    }

    @Test
    public void equalWidthBinningSurvivesRoundedSubnormalBinWidth() {
        // 一个次正态区间，其除以区间计数后得到的错误非零次正态值（5 * 双精度数 MIN_VALUE/4 四舍五入后从 1.25 * 双精度数 MIN_VALUE
        // 到双精度数 MIN_VALUE）不得将样本在区间之间移动：相同的值在正态范围内缩放后落在区间[0, 1, 2, 3]中，并能够完美地确定目标，因此
        // 次正规尺度评估必须报告相同的互信息和归一化互信息，其值必须为 1。
        boolean[] labels = { false, false, true, false };
        EventMutualInformationConfig config = new EventMutualInformationConfig(0, 0, 4, BinningStrategy.EQUAL_WIDTH);
        BarSeries subnormalSeries = series(4);
        Indicator<Num> subnormalPredictor = indicator(subnormalSeries, 0, 2 * Double.MIN_VALUE, 3 * Double.MIN_VALUE,
                5 * Double.MIN_VALUE);
        Indicator<Boolean> subnormalTarget = eventSignal(subnormalSeries, 0, labels);
        BarSeries scaledSeries = series(4);
        Indicator<Num> scaledPredictor = indicator(scaledSeries, 0, 2e300, 3e300, 5e300);
        Indicator<Boolean> scaledTarget = eventSignal(scaledSeries, 0, labels);

        EventMutualInformationResult subnormal = evaluate(subnormalPredictor, subnormalTarget, 0, 3, config);
        EventMutualInformationResult scaled = evaluate(scaledPredictor, scaledTarget, 0, 3, config);

        assertEquals(4, subnormal.effectiveBinCount());
        assertEquals(4, scaled.effectiveBinCount());
        assertNumEquals(scaled.mutualInformationNats(), subnormal.mutualInformationNats(), 1.0e-9);
        assertNumEquals(numFactory.one(), subnormal.normalizedMutualInformation(), 1.0e-9);
    }

    @Test
    public void unstableBoundaryAboveIntRangeStaysUnavailable() {
        // beginIndex + Integer.MAX_VALUE 会将第一个稳定索引推入整数范围之外，因此没有任何可表示的索引是稳定的：STRICT
        // 必须拒绝该范围，而 CLAMP 则必须报告一个空的、未定义的评估结果，而不是默默接受 Integer.MAX_VALUE。
        BarSeries series = series(20);
        // 删除头部后，保留的起始索引为 10。
        series.setMaximumBarCount(10);
        List<Num> values = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            values.add(numFactory.numOf(0));
        }
        Indicator<Num> predictor = new MockIndicator(series, Integer.MAX_VALUE, values);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index % 2 == 0);

        assertThrows(IllegalArgumentException.class,
                () -> evaluate(predictor, target, 10, 19, new EventMutualInformationConfig(0, 0, 2,
                        BinningStrategy.EQUAL_WIDTH, AnalysisContext.MissingHistoryPolicy.STRICT)));

        EventMutualInformationResult clamped = evaluate(predictor, target, 10, 19, new EventMutualInformationConfig(0,
                0, 2, BinningStrategy.EQUAL_WIDTH, AnalysisContext.MissingHistoryPolicy.CLAMP));
        assertEquals(0, clamped.sampleCount());
        assertTrue(clamped.mutualInformationNats().isNaN());
    }

    @Test
    public void proxySeriesEndingAtIntegerMaxValueReturnsUndefinedResult() {
        // 一个序列，其末尾的索引为整数 MAX_VALUE 时，所覆盖的目标窗口跨度会超过整数
        // MAX_VALUE（在内存中无法表示）：此时评估结果必须被定义为未定义，并且必须终止，而不是循环遍历样本或前缀循环超出整数范围。
        BaseBarSeries built = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(new double[] { 1, 2, 3 })
                .build();
        BaseBarSeries proxy = new BaseBarSeries(built.getName(), built.getBarData()) {
            @Override
            public int getEndIndex() {
                return Integer.MAX_VALUE;
            }
        };
        List<Num> predictorValues = new ArrayList<>();
        predictorValues.add(numFactory.numOf(1));
        Indicator<Num> predictor = new MockIndicator(proxy, predictorValues);
        Indicator<Boolean> target = eventSignal(proxy, 0, index -> false);

        EventMutualInformationResult result = evaluate(predictor, target, 0, Integer.MAX_VALUE,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH));

        assertTrue(result.mutualInformationNats().isNaN());
        assertTrue(result.targetEntropyNats().isNaN());
        assertTrue(result.normalizedMutualInformation().isNaN());
        assertEquals(0, result.sampleCount());
        assertEquals(0, result.effectiveBinCount());
    }

    @Test
    public void clampPolicyReturnsEmptyUndefinedForDisjointNegativeExtremeRange() {
        BarSeries series = series(20);
        Indicator<Num> predictor = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18,
                19);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index % 3 == 0);

        // 在系列开始前请求的分割（负数整数极值）绝不能超出 maxSampleIndex 的减除范围，且得分历史记录必须完整：否则结果将为空且无法定义。
        EventMutualInformationResult result = evaluate(predictor, target, Integer.MIN_VALUE, Integer.MIN_VALUE,
                new EventMutualInformationConfig(0, 1, 2, BinningStrategy.EQUAL_WIDTH,
                        AnalysisContext.MissingHistoryPolicy.CLAMP));

        assertEquals(0, result.sampleCount());
        assertTrue(result.mutualInformationNats().isNaN());
        assertTrue(result.targetEntropyNats().isNaN());
        assertTrue(result.normalizedMutualInformation().isNaN());
        assertTrue(result.positiveTargetRate().isNaN());
        assertEquals(0, result.effectiveBinCount());
    }

    @Test
    public void rejectsInvalidConfigurationAndSeries() {
        BarSeries series = series(20);
        BarSeries otherSeries = series(20);
        Indicator<Num> predictor = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18,
                19);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index % 3 == 0);

        assertThrows(NullPointerException.class, () -> evaluate(null, target, 0, 19,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH)));
        assertThrows(NullPointerException.class, () -> evaluate(predictor, null, 0, 19,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH)));
        assertThrows(NullPointerException.class, () -> evaluate(predictor, target, 0, 19, null));
        assertThrows(IllegalArgumentException.class,
                () -> evaluate(predictor, eventSignal(otherSeries, 0, index -> false), 0, 19,
                        new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH)));
    }

    @Test
    public void proxySeriesWithSpanExactlyIntegerMaxValueReturnsUndefinedResult() {
        // 覆盖的目标窗口跨度恰好为整数 MAX_VALUE，通过`> Integer.MAX_VALUE`检查后失败，并提示“请求的数组大小”
        // 超过 JVM 限制”（JVM 可用的 int[]上限比 MAX_VALUE 少几个字）：必须定义该评估，而不是尝试进行分配。
        BaseBarSeries built = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(new double[] { 1, 2, 3 })
                .build();
        BaseBarSeries proxy = new BaseBarSeries(built.getName(), built.getBarData()) {
            @Override
            public int getEndIndex() {
                return Integer.MAX_VALUE - 2;
            }
        };
        List<Num> predictorValues = new ArrayList<>();
        predictorValues.add(numFactory.numOf(1));
        Indicator<Num> predictor = new MockIndicator(proxy, predictorValues);
        Indicator<Boolean> target = eventSignal(proxy, 0, index -> false);

        EventMutualInformationResult result = evaluate(predictor, target, 0, Integer.MAX_VALUE - 2,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH));

        assertTrue(result.mutualInformationNats().isNaN());
        assertTrue(result.targetEntropyNats().isNaN());
        assertTrue(result.normalizedMutualInformation().isNaN());
        assertEquals(0, result.sampleCount());
        assertEquals(0, result.effectiveBinCount());
    }

    @Test
    public void floatBackedDeterministicContingencyRoundsToFloatBound() {
        // 回顾回归：在单精度报告中计算出的确定性列联表，归一化的 MI 大于 1 的 ULP 为 1.0000001192092896（在 16 个样本上，10
        // 个等频率区间的情况）
        // 其前半部分包含了事件信息）；结果生成器之前会将其与一个双精度类型的 1e-12
        // 界限进行比较，并拒绝进行该计算。这些界限必须与度量单位的精度相匹配（SinglePrecisionNumFactory 中的 epsilon 为
        // 1e-5）。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory)
                .withData(new double[] { 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15 })
                .build();
        List<Num> values = new ArrayList<>(16);
        for (int i = 0; i < 16; i++) {
            values.add(floatFactory.numOf(i));
        }
        Indicator<Num> predictor = new MockIndicator(series, values);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index < 8);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 15,
                new EventMutualInformationConfig(0, 0, 10, BinningStrategy.EQUAL_FREQUENCY));
        Num normalized = result.normalizedMutualInformation();
        assertFalse(normalized.isNaN());
        // 浮点数的比例落在数学界限的 1 个 ULP 以内。
        // 完美的确定性表格；评估器会将任何计算出的多余部分压缩到熵中，因此归一化后的数值保持在范围内
        // [1 - 1e-5, 1] 而不是被结果生成器拒绝。
        assertTrue(normalized.isLessThanOrEqual(floatFactory.one()));
        assertTrue(floatFactory.one().minus(normalized).isLessThanOrEqual(floatFactory.numOf(1.0e-5)));
    }

    @Test
    public void floatBackedPerfectContingencyClampsAccumulationNoiseToTheEntropy() {
        // 回顾回归：一个包含 10,000 个类别的浮点型变量，每个类别对应一个样本，能够完美确定一个平衡目标。该模型在 10,000
        // 个已填充的单元格中累积互信息，结果四舍五入后为 0.6931911。因此，互信息与H(Y)的比值约为 1.0000634：从数学上讲，这个比值正好等于
        // 1，但远高于工厂预设的 epsilon 值。互信息永远不可能超过目标值。
        // 熵，因此评估器将计算出的超额值限制在H(Y)的范围内；
        // 如果没有夹具，结果构造方法将拒绝有效的高基数评估。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        int sampleCount = 10_000;
        double[] data = new double[sampleCount];
        for (int i = 0; i < sampleCount; i++) {
            data[i] = i;
        }
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory).withData(data).build();
        List<Num> values = new ArrayList<>(sampleCount);
        for (int i = 0; i < sampleCount; i++) {
            values.add(floatFactory.numOf(i));
        }
        Indicator<Num> predictor = new MockIndicator(series, values);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index < sampleCount / 2);

        EventMutualInformationResult result = evaluate(predictor, target, 0, sampleCount - 1,
                new EventMutualInformationConfig(0, 0, sampleCount, BinningStrategy.EQUAL_FREQUENCY));

        // 累积的超额被限制为熵，因此原始的 MI 是
        // H(Y) = ln 2，由此得出的归一化值恰好等于 1。
        assertNumEquals(floatFactory.numOf(Math.log(2.0)), result.mutualInformationNats(), 1.0e-6);
        assertNumEquals(floatFactory.one(), result.normalizedMutualInformation(), 0);
    }

    @Test
    public void floatBackedIndependentContingencyReportsExactlyZero() {
        // 回顾回归：一个真正独立的关联会在每个被填充的联合单元格中累积一个四舍五入的值，因此原始总和可能会略微出现负值。根据定义，互信息是非负的，因此评估者必须将累积值的负偏移精确缩放到零，而不是输出一个微不足道的零值。
        // 负值。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        int sampleCount = 10_000;
        int binCount = 1_000;
        double[] data = new double[sampleCount];
        for (int i = 0; i < sampleCount; i++) {
            data[i] = i % binCount;
        }
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory).withData(data).build();
        List<Num> values = new ArrayList<>(sampleCount);
        for (int i = 0; i < sampleCount; i++) {
            values.add(floatFactory.numOf(i % binCount));
        }
        Indicator<Num> predictor = new MockIndicator(series, values);
        Indicator<Boolean> target = eventSignal(series, 0, index -> index / 1_000 % 2 == 0);

        EventMutualInformationResult result = evaluate(predictor, target, 0, sampleCount - 1,
                new EventMutualInformationConfig(0, 0, binCount, BinningStrategy.EQUAL_FREQUENCY));

        // 每个被填充的仓位都包含五个 positives 和五个 negatives，所以
        // 表格完全独立：MI = 0 且 MI / H(Y) = 0。
        assertTrue(result.mutualInformationNats().isZero());
        assertTrue(result.normalizedMutualInformation().isZero());
    }

    @Test
    public void proxySeriesWithImpracticalSpanReturnsUndefinedResult() {
        // 在内存中实际可使用的范围内，超过所定义的覆盖目标窗口跨度（此处为 10,000,002 个整数，约 40
        // MB）的情况必须被定义为未定义，并且必须在不分配前缀数组或遍历范围的情况下终止。
        BaseBarSeries built = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(new double[] { 1, 2, 3 })
                .build();
        BaseBarSeries proxy = new BaseBarSeries(built.getName(), built.getBarData()) {
            @Override
            public int getEndIndex() {
                return 10_000_000 + 2;
            }
        };
        List<Num> predictorValues = new ArrayList<>();
        predictorValues.add(numFactory.numOf(1));
        Indicator<Num> predictor = new MockIndicator(proxy, predictorValues);
        Indicator<Boolean> target = eventSignal(proxy, 0, index -> false);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 10_000_000,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH));

        assertTrue(result.mutualInformationNats().isNaN());
        assertTrue(result.targetEntropyNats().isNaN());
        assertTrue(result.normalizedMutualInformation().isNaN());
        assertEquals(0, result.sampleCount());
        assertEquals(0, result.effectiveBinCount());
    }

    @Test
    public void proxySeriesWithImpracticalSampleCountReturnsUndefinedResult() {
        // 在实践工作集边界（此处为 2,000,000
        // 个样本）之上的有效样本范围必须被定义为未定义，并且必须在不遍历该范围或分配样本列表以及固定排序顺序的情况下终止。
        BaseBarSeries built = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(new double[] { 1, 2, 3 })
                .build();
        BaseBarSeries proxy = new BaseBarSeries(built.getName(), built.getBarData()) {
            @Override
            public int getEndIndex() {
                return 2_000_000 + 2;
            }
        };
        List<Num> predictorValues = new ArrayList<>();
        predictorValues.add(numFactory.numOf(1));
        Indicator<Num> predictor = new MockIndicator(proxy, predictorValues);
        Indicator<Boolean> target = eventSignal(proxy, 0, index -> false);

        EventMutualInformationResult result = evaluate(predictor, target, 0, 2_000_000,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_FREQUENCY));

        assertTrue(result.mutualInformationNats().isNaN());
        assertTrue(result.targetEntropyNats().isNaN());
        assertTrue(result.normalizedMutualInformation().isNaN());
        assertEquals(0, result.sampleCount());
        assertEquals(0, result.effectiveBinCount());
    }

    @Test
    public void emptySeriesNaturalBoundsYieldUndefinedResultUnderClamp() {
        // 空序列具有自然边界(-1, -1)，这些边界通过
        // 进行可用性检查，并且之前在读取 getValue(-1)时出现了崩溃
        // 默认的 CLAMP 策略必须产生已记录的未定义结果。
        BarSeries empty = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[0]).build();
        Indicator<Num> predictor = new MockIndicator(empty, new ArrayList<>());
        Indicator<Boolean> target = eventSignal(empty, 0, index -> false);

        EventMutualInformationResult result = evaluate(predictor, target, -1, -1,
                new EventMutualInformationConfig(0, 0, 2, BinningStrategy.EQUAL_WIDTH));

        assertTrue(result.mutualInformationNats().isNaN());
        assertTrue(result.targetEntropyNats().isNaN());
        assertTrue(result.normalizedMutualInformation().isNaN());
        assertTrue(result.positiveTargetRate().isNaN());
        assertEquals(0, result.sampleCount());
        assertEquals(0, result.effectiveBinCount());
    }

    @Test
    public void emptySeriesStillRejectsEveryRangeUnderStrict() {
        // STRICT 在空序列上拒绝任何请求的范围：它无法容纳完整的目标窗口，因此自然边界会像显式范围一样被抛出，而不是读取 getValue(-1)。
        BarSeries empty = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[0]).build();
        Indicator<Num> predictor = new MockIndicator(empty, new ArrayList<>());
        Indicator<Boolean> target = eventSignal(empty, 0, index -> false);

        assertThrows(IllegalArgumentException.class,
                () -> evaluate(predictor, target, -1, -1, new EventMutualInformationConfig(0, 0, 2,
                        BinningStrategy.EQUAL_WIDTH, AnalysisContext.MissingHistoryPolicy.STRICT)));
        assertThrows(IllegalArgumentException.class,
                () -> evaluate(predictor, target, 0, 0, new EventMutualInformationConfig(0, 0, 2,
                        BinningStrategy.EQUAL_WIDTH, AnalysisContext.MissingHistoryPolicy.STRICT)));
    }

    private EventMutualInformationResult evaluate(Indicator<Num> predictor, Indicator<Boolean> target, int startIndex,
            int endIndex, EventMutualInformationConfig config) {
        return new EventMutualInformationEvaluator().evaluate(predictor, target, startIndex, endIndex, config);
    }

    private BarSeries series(int barCount) {
        double[] raw = new double[barCount];
        for (int i = 0; i < barCount; i++) {
            raw[i] = i;
        }
        return new MockBarSeriesBuilder().withNumFactory(numFactory).withData(raw).build();
    }

    private Indicator<Num> indicator(BarSeries series, double... values) {
        List<Num> nums = new ArrayList<>(values.length);
        for (double value : values) {
            nums.add(numFactory.numOf(value));
        }
        return new MockIndicator(series, nums);
    }

    private static Indicator<Boolean> eventSignal(BarSeries series, int unstableBars,
            java.util.function.IntPredicate predicate) {
        return new CachedIndicator<Boolean>(series) {
            @Override
            protected Boolean calculate(int index) {
                return predicate.test(index);
            }

            @Override
            public int getCountOfUnstableBars() {
                return unstableBars;
            }
        };
    }

    private static Indicator<Boolean> eventSignal(BarSeries series, int unstableBars, boolean[] events) {
        return eventSignal(series, unstableBars, index -> index < events.length && events[index]);
    }

    /**
     * 在样本索引的明确划分上计算互信息，这与评估器的分箱实现无关。
     */
    private static double expectedMiForPartition(int[][] partition, boolean[] labels) {
        int sampleCount = labels.length;
        int positiveCount = 0;
        for (boolean label : labels) {
            if (label) {
                positiveCount++;
            }
        }
        double positiveRate = (double) positiveCount / sampleCount;
        double negativeRate = 1.0 - positiveRate;
        double mi = 0.0;
        for (int[] bin : partition) {
            int positives = 0;
            for (int index : bin) {
                if (labels[index]) {
                    positives++;
                }
            }
            double binRate = (double) bin.length / sampleCount;
            double positiveInBin = (double) positives / bin.length;
            double negativeInBin = 1.0 - positiveInBin;
            mi += binRate * (positiveInBin * Math.log(positiveInBin / positiveRate)
                    + negativeInBin * Math.log(negativeInBin / negativeRate));
        }
        return mi;
    }

    private static boolean[] alternatingEvents(int barCount, int stride) {
        boolean[] events = new boolean[barCount];
        for (int i = 0; i < barCount; i++) {
            events[i] = i % stride == 0;
        }
        return events;
    }

    private static double[] binaryValues(boolean[] events) {
        double[] values = new double[events.length];
        for (int i = 0; i < events.length; i++) {
            values[i] = events[i] ? 1 : 0;
        }
        return values;
    }
}
