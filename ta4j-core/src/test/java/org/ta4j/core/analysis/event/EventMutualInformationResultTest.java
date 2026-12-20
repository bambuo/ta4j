/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.event;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.statistics.SinglePrecisionNumFactory;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class EventMutualInformationResultTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    public EventMutualInformationResultTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void emptyRangeResultMustBeUndefined() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[20]).build();
        NumFactory factory = series.numFactory();
        // 一个空的样本范围，即使具有定义的指标或形成的分类区间，也属于不一致的状态，必须被拒绝。
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.zero(),
                factory.zero(), factory.zero(), 0, 0, NaN.NaN, 8, 0, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(NaN.NaN, NaN.NaN, NaN.NaN,
                0, 0, NaN.NaN, 8, 2, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(NaN.NaN, NaN.NaN, NaN.NaN,
                0, 0, factory.one(), 8, 0, BinningStrategy.EQUAL_WIDTH, 0, 3));
        // 未定义的空结果是规范有效的形式。
        new EventMutualInformationResult(NaN.NaN, NaN.NaN, NaN.NaN, 0, 0, NaN.NaN, 8, 0, BinningStrategy.EQUAL_WIDTH, 0,
                3);
    }

    @Test
    public void nonemptyUndefinedResultMustCarryNanMetricsAndNoBins() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[20]).build();
        NumFactory factory = series.numFactory();
        // 一个非有限预测样本会保留计数结果，但指标无法定义：如果定义了标准化的 MI 或形成的区间，则必须拒绝该样本。
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(NaN.NaN, factory.one(),
                NaN.NaN, 8, 2, factory.numOf(0.25), 8, 3, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(NaN.NaN, NaN.NaN,
                factory.one(), 8, 2, factory.numOf(0.25), 8, 0, BinningStrategy.EQUAL_WIDTH, 0, 3));
        // 要么原始指标 NaN 处于未定义状态：要么另一个原始指标也必须是 NaN，即使存在零形成的分组。
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(NaN.NaN, factory.one(),
                NaN.NaN, 8, 2, factory.numOf(0.25), 8, 0, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.one(), NaN.NaN,
                NaN.NaN, 8, 2, factory.numOf(0.25), 8, 0, BinningStrategy.EQUAL_WIDTH, 0, 3));
        // 规范的非空未定义结果会保留事实计数和比率。
        new EventMutualInformationResult(NaN.NaN, NaN.NaN, NaN.NaN, 8, 2, factory.numOf(0.25), 8, 0,
                BinningStrategy.EQUAL_WIDTH, 0, 3);
    }

    @Test
    public void nonemptyResultMustCarryCountConsistentFiniteRate() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[20]).build();
        NumFactory factory = series.numFactory();
        // 记录中的实际发生率为 positiveTargetCount /
        // sampleCount; NaN、超出范围或矛盾的数据率会导致误导性的诊断结果，必须予以排除。
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.one(),
                factory.one(), NaN.NaN, 10, 5, NaN.NaN, 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.one(),
                factory.one(), NaN.NaN, 10, 5, factory.numOf(0.9), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.one(),
                factory.one(), NaN.NaN, 10, 5, factory.numOf(1.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        // 那些四舍五入到预期数值但并非精确比例的数据（例如 5/10 中的 0.54）仍然具有矛盾性，必须予以排除。
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.one(),
                factory.one(), NaN.NaN, 10, 5, factory.numOf(0.54), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        // 如果某个比率在四舍五入的容忍范围内（例如 5 个中的 10 个时为 0.500009），则该比率也应被拒绝；只有精确的数值比例才与实际计数一致。
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.one(),
                factory.one(), NaN.NaN, 10, 5, factory.numOf(0.500009), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        // 规范有效形式：与计数结果一致的速率，5-10 阳性率的二进制熵 ln 2，对于非恒定目标，一个定义明确的归一化 MI 等于 MI / H(Y)。
        new EventMutualInformationResult(factory.numOf(0.5), factory.numOf(Math.log(2)),
                factory.numOf(0.5 / Math.log(2)), 10, 5, factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3);
    }

    @Test
    public void normalizedMutualInformationStateMustMatchTargetConstancy() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[20]).build();
        NumFactory factory = series.numFactory();
        // 一个恒定的目标值（0 或 sampleCount 个正样本）则没有目标值。
        // 熵，因此评估者将其与 NaN 标准化的 MI
        // 配对；非恒量的目标具有定义好的标准化值。任何其他配对都是矛盾的：要么定义好的比率被无声地放弃，要么没有基于任何标准进行标准化。
        assertThrows(IllegalArgumentException.class,
                () -> new EventMutualInformationResult(factory.one(), factory.numOf(Math.log(2)), NaN.NaN, 10, 5,
                        factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.one(),
                factory.one(), factory.one(), 10, 10, factory.one(), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.one(),
                factory.one(), factory.one(), 10, 0, factory.zero(), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        // 一个恒定的目标具有零的原始互信息和熵，因此规范形式在 NaN 归一化的互信息下具有零的原始指标。
        // 并且是一个实际速率；在恒定目标上的非零原始指标与零方差状态相矛盾，必须被排除。
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.one(),
                factory.one(), NaN.NaN, 10, 10, factory.one(), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.one(),
                factory.one(), NaN.NaN, 10, 0, factory.zero(), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.zero(),
                factory.one(), NaN.NaN, 10, 10, factory.one(), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        new EventMutualInformationResult(factory.zero(), factory.zero(), NaN.NaN, 10, 0, factory.zero(), 8, 4,
                BinningStrategy.EQUAL_WIDTH, 0, 3);
        new EventMutualInformationResult(factory.zero(), factory.zero(), NaN.NaN, 10, 10, factory.one(), 8, 4,
                BinningStrategy.EQUAL_WIDTH, 0, 3);
        // 以及具有定义的标准化值的非恒定规范形式。
        new EventMutualInformationResult(factory.numOf(0.5), factory.numOf(Math.log(2)),
                factory.numOf(0.5 / Math.log(2)), 10, 5, factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3);
    }

    @Test
    public void nonconstantNormalizedMutualInformationMustMatchRawRatio() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[20]).build();
        NumFactory factory = series.numFactory();

        assertThrows(IllegalArgumentException.class,
                () -> new EventMutualInformationResult(factory.numOf(0.1), factory.numOf(Math.log(2)),
                        factory.numOf(0.9), 10, 5, factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));

        assertThrows(IllegalArgumentException.class,
                () -> new EventMutualInformationResult(factory.numOf(-1), factory.numOf(-2), factory.numOf(0.5), 10, 5,
                        factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        new EventMutualInformationResult(factory.numOf(0.1), factory.numOf(Math.log(2)),
                factory.numOf(0.1 / Math.log(2)), 10, 5, factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3);
    }

    @Test
    public void definedResultRejectsInfiniteRawMetrics() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[20]).build();
        NumFactory factory = series.numFactory();
        // 定义结果的原始指标被记录为有限的相互关系
        // 信息量和熵；超过限制的直方图总和不能作为定义明确的结果。DoubleNum 无限探测在任何数值工厂中都能正常工作，反映了 NaN.NaN
        // 探测未定义状态的情况。
        Num positiveInfinity = DoubleNum.valueOf(Double.POSITIVE_INFINITY);
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(positiveInfinity,
                factory.one(), factory.one(), 10, 5, factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.one(),
                positiveInfinity, factory.one(), 10, 5, factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(positiveInfinity,
                positiveInfinity, factory.one(), 10, 5, factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        // 非恒量的目标的归一化值必须是有限的，并且位于……范围内。
        // [0, 1]：仅允许与边界的接近程度有偏差。
        assertThrows(IllegalArgumentException.class,
                () -> new EventMutualInformationResult(factory.one(), factory.numOf(Math.log(2)), positiveInfinity, 10,
                        5, factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class,
                () -> new EventMutualInformationResult(factory.one(), factory.numOf(Math.log(2)), factory.numOf(1.5),
                        10, 5, factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class,
                () -> new EventMutualInformationResult(factory.one(), factory.numOf(Math.log(2)), factory.numOf(-0.5),
                        10, 5, factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        // 超出范围的波动仍然被接受。
        new EventMutualInformationResult(factory.numOf(0.5), factory.numOf(Math.log(2)),
                factory.numOf(0.5 / Math.log(2) + 1.0e-13), 10, 5, factory.numOf(0.5), 8, 4,
                BinningStrategy.EQUAL_WIDTH, 0, 3);
    }

    @Test
    public void definedResultMustCarryAtLeastOneEffectiveBin() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[20]).build();
        NumFactory factory = series.numFactory();
        // 评估者总是会从一个非空有限样本范围内至少选择一个分组。因此，如果定义指标与零个有效分组同时存在，则是一种矛盾的情况：无论是恒定目标形式（零原始指标，NaN
        // 标准化的 MI）还是非恒定形式，都必須被排除。
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.zero(),
                factory.zero(), NaN.NaN, 10, 0, factory.zero(), 8, 0, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(factory.one(),
                factory.one(), factory.one(), 10, 5, factory.numOf(0.5), 8, 0, BinningStrategy.EQUAL_WIDTH, 0, 3));
    }

    @Test
    public void targetEntropyMustMatchTheBinaryEntropyOfTheCounts() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[20]).build();
        NumFactory factory = series.numFactory();
        // 回顾回归：1 对 2 的二元熵的文档记录
        // 正率等于 ln 2；0.1 纳特的信息熵与实际计数相矛盾，必须予以拒绝，而不是默默扭曲标准化的 MI。
        assertThrows(IllegalArgumentException.class,
                () -> new EventMutualInformationResult(factory.numOf(0.1), factory.numOf(0.1), factory.numOf(0.2), 2, 1,
                        factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class,
                () -> new EventMutualInformationResult(factory.numOf(0.1), factory.numOf(0.7), factory.numOf(0.2), 2, 1,
                        factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3));
        // 使用这个工厂重新计算熵，基于相同的计数结果，因此精确的二进制熵以及与之相关的舍入偏差仍然可以被接受。
        Num entropy = factory.numOf(Math.log(2));
        new EventMutualInformationResult(factory.numOf(0.2).multipliedBy(entropy), entropy, factory.numOf(0.2), 2, 1,
                factory.numOf(0.5), 8, 4, BinningStrategy.EQUAL_WIDTH, 0, 3);
    }

    @Test
    public void singleEffectiveBinMustCarryZeroMutualInformation() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[20]).build();
        NumFactory factory = series.numFactory();
        // 回归检验：如果所有预测变量样本都落在同一个箱中，那么预测变量是恒定的，原始互信息必须恰好为零。对于恒定和非恒定的目标，位于一个箱中的正互信息得分是不允许的，必须予以排除。
        assertThrows(IllegalArgumentException.class,
                () -> new EventMutualInformationResult(factory.numOf(0.1), factory.numOf(Math.log(2)),
                        factory.numOf(0.2), 2, 1, factory.numOf(0.5), 8, 1, BinningStrategy.EQUAL_WIDTH, 0, 3));
        // 零 MI 与单一 bin 一起，是常量和常数目标的规范形式。
        new EventMutualInformationResult(factory.zero(), factory.numOf(Math.log(2)), factory.zero(), 2, 1,
                factory.numOf(0.5), 8, 1, BinningStrategy.EQUAL_WIDTH, 0, 3);
        new EventMutualInformationResult(factory.zero(), factory.zero(), NaN.NaN, 2, 0, factory.zero(), 8, 1,
                BinningStrategy.EQUAL_WIDTH, 0, 3);
        new EventMutualInformationResult(factory.zero(), factory.zero(), NaN.NaN, 2, 2, factory.one(), 8, 1,
                BinningStrategy.EQUAL_WIDTH, 0, 3);
    }

    @Test
    public void effectiveBinCountCannotExceedTheSampleCount() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[20]).build();
        NumFactory factory = series.numFactory();
        // 回顾回归分析：等频率分箱最多为每个非空样本组创建一个箱子，因此如果某个直接构造或反序列化的值具有比样本更多的有效箱子（例如，两个样本需要十个有效箱子，但实际上只有十个有效箱子），则报告结果是不可能的，必须予以拒绝。
        assertThrows(IllegalArgumentException.class,
                () -> new EventMutualInformationResult(factory.numOf(0.5), factory.numOf(Math.log(2)),
                        factory.numOf(0.5 / Math.log(2)), 2, 1, factory.numOf(0.5), 10, 10,
                        BinningStrategy.EQUAL_FREQUENCY, 0, 3));
        // 对于未定义的结果，同样的条件仍然适用：NaN 指标中，如果形成的区间比样本多，则结果仍然不一致。
        assertThrows(IllegalArgumentException.class, () -> new EventMutualInformationResult(NaN.NaN, NaN.NaN, NaN.NaN,
                2, 1, factory.numOf(0.5), 10, 3, BinningStrategy.EQUAL_FREQUENCY, 0, 3));
        // 等宽分箱则是对数值范围进行划分，因此，超出样本数量的请求区间仍然可以被表示，评估者报告的诊断结果也将被原样接受。
        new EventMutualInformationResult(factory.numOf(0.5), factory.numOf(Math.log(2)),
                factory.numOf(0.5 / Math.log(2)), 2, 1, factory.numOf(0.5), 10, 10, BinningStrategy.EQUAL_WIDTH, 0, 3);
        // 一个定义明确的等频结果，其有效区间的数量永远不应多于样本数量：采用单一有效区间的规范双样本形式始终适用。
        new EventMutualInformationResult(factory.zero(), factory.numOf(Math.log(2)), factory.zero(), 2, 1,
                factory.numOf(0.5), 10, 1, BinningStrategy.EQUAL_FREQUENCY, 0, 3);
    }

    @Test
    public void requestedBinCountCannotExceedTheEvaluatorCeiling() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[20]).build();
        NumFactory factory = series.numFactory();
        // 审核回归：没有评估器的配置可以请求的区间数超过 MAX_PREDICTOR_BIN_COUNT 个，因此直接构造或反序列化出的数值超过上限（例如
        // 1,000,001）则属于评估器拒绝的类型，同样需要在此处拒绝，无论是定义结果还是未定义结果都是如此。
        assertThrows(IllegalArgumentException.class,
                () -> new EventMutualInformationResult(factory.zero(), factory.numOf(Math.log(2)), factory.zero(), 2, 1,
                        factory.numOf(0.5), EventMutualInformationConfig.MAX_PREDICTOR_BIN_COUNT + 1, 1,
                        BinningStrategy.EQUAL_WIDTH, 0, 3));
        assertThrows(IllegalArgumentException.class,
                () -> new EventMutualInformationResult(NaN.NaN, NaN.NaN, NaN.NaN, 2, 1, factory.numOf(0.5),
                        EventMutualInformationConfig.MAX_PREDICTOR_BIN_COUNT + 1, 0, BinningStrategy.EQUAL_WIDTH, 0,
                        3));
        // 上限值本身仍然被接受。
        new EventMutualInformationResult(factory.zero(), factory.numOf(Math.log(2)), factory.zero(), 2, 1,
                factory.numOf(0.5), EventMutualInformationConfig.MAX_PREDICTOR_BIN_COUNT, 1,
                BinningStrategy.EQUAL_WIDTH, 0, 3);
    }

    @Test
    public void normalizedBoundStaysAtMetricPrecisionRegardlessOfBinCount() {
        // 回顾回归：归一化界限不得随箱数变化而变化，或者一个稀疏的等宽度表格（在 1,000,000 个箱的请求中两个端点样本）会使容差超出任何有意义的范围
        // 范围和直接构建的结果可以声称 MI = 1.05 * H(Y)，
        // 尽管互信息永远不可能超过目标熵。
        // 只有评估者的累积比例可以进行调整；
        // 公开结果限制保持在工厂的 epsilon 值。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        Num half = floatFactory.numOf(0.5);
        Num entropy = half.multipliedBy(half.log()).plus(half.multipliedBy(half.log())).negate();
        Num mutualInformation = entropy.multipliedBy(floatFactory.numOf(1.05));
        assertThrows(IllegalArgumentException.class,
                () -> new EventMutualInformationResult(mutualInformation, entropy, floatFactory.numOf(1.05), 2, 1, half,
                        EventMutualInformationConfig.MAX_PREDICTOR_BIN_COUNT,
                        EventMutualInformationConfig.MAX_PREDICTOR_BIN_COUNT, BinningStrategy.EQUAL_WIDTH, 0, 0));
    }
}
