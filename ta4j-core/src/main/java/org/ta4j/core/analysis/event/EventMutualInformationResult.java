/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.event;

import java.util.Objects;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 不可更改的 {@link EventMutualInformationEvaluator} 评估结果。
 *
 * <p>
 * 互信息和熵以自然对数（nats）表示。 {@link #normalizedMutualInformation()} 等于
 * {@code MI / H(Y)}：由离散化预测因子解释的目标不确定性比例，自然地，在 {@code [0, 1]}
 * 中受到数值公差的约束。当目标保持不变时，原始 MI 为零，而归一化 MI 为 {@code NaN}，因此无事件目标永远无法成为完美的优化得分。
 * </p>
 *
 * <p>
 * 当有效样本范围为空或预测样本为非有限值时，评估结果为<em>未定义</em>：此时度量值为
 * {@code NaN}，而诊断计数保持真实，因此候选样本计数不会无明显变化。
 * </p>
 *
 * @param mutualInformationNats       原始互信息，{@code NaN} 在未定义时
 * @param targetEntropyNats           目标熵，未定义时取 {@code NaN}
 * @param normalizedMutualInformation {@code MI / H(Y)}, {@code NaN}
 *                                    当目标保持不变或结果未定义时
 * @param sampleCount                 具有完全在内部范围内的目标窗口的预测样本
 * @param positiveTargetCount         目标窗口中至少包含一次事件的样本数
 * @param positiveTargetRate          事件发生率，{@code NaN} 当
 *                                    {@code sampleCount == 0} 时
 * @param requestedBinCount           配置的预测指标数量
 * @param effectiveBinCount           实际形成的 bins 数量小于要求的计数，当等频率的绑定合并或尾部等宽度的 bins
 *                                    保持为空时，或者当 {@code 0} 未定义时
 * @param binningStrategy             使用离散化
 * @param targetWindowStartBars       目标窗口的包含下限
 * @param targetWindowEndBars         目标窗口的包含上限
 * @since 0.24.2
 */
public record EventMutualInformationResult(Num mutualInformationNats, Num targetEntropyNats,
        Num normalizedMutualInformation, int sampleCount, int positiveTargetCount, Num positiveTargetRate,
        int requestedBinCount, int effectiveBinCount, BinningStrategy binningStrategy, int targetWindowStartBars,
        int targetWindowEndBars) {

    /**
     * 验证结果。
     *
     * @throws NullPointerException     如果数值或策略为空
     * @throws IllegalArgumentException 如果计数结果为负数，请求的 bin 计数低于 2 或高于
     *                                  {@link EventMutualInformationConfig#MAX_PREDICTOR_BIN_COUNT}，目标窗口偏移不一致，空样本范围包含定义的指标或非零的有效
     *                                  bin，未定义的结果（NaN 原始 MI 或熵）包含定义的规范化 MI 或形成的
     *                                  bin，非空样本范围包含非有限或计数不一致的
     *                                  {@code positiveTargetRate}，定义的结果包含非有限或零的原始指标或零的有效
     *                                  bin，恒定目标包含非零的原始指标或定义的规范化 MI，或非恒定目标包含非正熵，负的
     *                                  MI，规范化值超出 {@code [0, 1]}，或与
     *                                  {@code MI / H(Y)} 不一致的结果
     */
    public EventMutualInformationResult {
        Objects.requireNonNull(mutualInformationNats, "mutualInformationNats");
        Objects.requireNonNull(targetEntropyNats, "targetEntropyNats");
        Objects.requireNonNull(normalizedMutualInformation, "normalizedMutualInformation");
        Objects.requireNonNull(positiveTargetRate, "positiveTargetRate");
        Objects.requireNonNull(binningStrategy, "binningStrategy");
        if (sampleCount < 0 || positiveTargetCount < 0 || positiveTargetCount > sampleCount) {
            throw new IllegalArgumentException("sample counts are inconsistent");
        }
        if (requestedBinCount < 2 || requestedBinCount > EventMutualInformationConfig.MAX_PREDICTOR_BIN_COUNT
                || effectiveBinCount < 0 || effectiveBinCount > requestedBinCount) {
            // 评估器从不请求超过 MAX_PREDICTOR_BIN_COUNT 个分类器，因此直接构造或反序列化出的数值超过上限的配置会被评估器拒绝。
            throw new IllegalArgumentException("bin counts are inconsistent");
        }
        if (binningStrategy == BinningStrategy.EQUAL_FREQUENCY && effectiveBinCount > sampleCount) {
            // 等频分箱意味着每个非空样本组最多只能有一个分箱，因此评估器永远无法报告更高的效率。
            // 与样本相比，直接构造或反序列化的值具有这样的计数，这描述了一种不可能的诊断方式。等宽分箱则相反，它将值范围进行划分，因此超出样本数量的请求分箱仍然可以在该范围内表示。
            throw new IllegalArgumentException("bin counts are inconsistent");
        }
        if (targetWindowStartBars < 0 || targetWindowEndBars < targetWindowStartBars) {
            throw new IllegalArgumentException("target window offsets are inconsistent");
        }
        if (sampleCount == 0 && (!mutualInformationNats.isNaN() || !targetEntropyNats.isNaN()
                || !normalizedMutualInformation.isNaN() || !positiveTargetRate.isNaN() || effectiveBinCount != 0)) {
            throw new IllegalArgumentException(
                    "an empty sample range must produce an undefined result (NaN metrics, effectiveBinCount 0)");
        }
        if ((mutualInformationNats.isNaN() || targetEntropyNats.isNaN()) && (!mutualInformationNats.isNaN()
                || !targetEntropyNats.isNaN() || !normalizedMutualInformation.isNaN() || effectiveBinCount != 0)) {
            // 一个非有限预测样本会导致结果不确定
            // 诊断计数应保持准确性；一个部分定义的原始指标、形成的分组或定义的规范化值将与该状态相矛盾。
            throw new IllegalArgumentException("an undefined result must carry NaN metrics and effectiveBinCount 0");
        }
        if (sampleCount > 0) {
            // 记录中的实际发生率为 positiveTargetCount /
            // sampleCount；将比率与精确的十进制算术结果进行比较时，会拒绝任何其他值，包括经过四舍五入后 decimal
            // 比较可以接受的不一致的小数比率（例如，10 中的 5 对应 0.500009）。
            Num expectedRate = positiveTargetRate.getNumFactory()
                    .numOf(positiveTargetCount)
                    .dividedBy(positiveTargetRate.getNumFactory().numOf(sampleCount));
            if (!Double.isFinite(positiveTargetRate.doubleValue()) || positiveTargetRate.compareTo(expectedRate) != 0) {
                throw new IllegalArgumentException(
                        "a nonempty sample range must carry a finite positiveTargetRate consistent with the counts");
            }
        }
        if (sampleCount > 0 && !mutualInformationNats.isNaN() && !targetEntropyNats.isNaN()) {
            if (effectiveBinCount == 0) {
                // 评估器总是至少会形成一个非空的数据集
                // 有限样本范围；定义明确的指标与零形成的区间是一种矛盾的状态。
                throw new IllegalArgumentException("a defined result must carry at least one effective bin");
            }
            if (effectiveBinCount == 1 && !mutualInformationNats.isZero()) {
                // 单个有效 bin 包含每个预测样本，因此预测器是恒定的：它无法携带关于目标的信息，而原始互信息必须恰好为零。
                throw new IllegalArgumentException(
                        "a single effective bin is a constant predictor and must carry zero mutual information");
            }
            if (!Double.isFinite(mutualInformationNats.doubleValue())
                    || !Double.isFinite(targetEntropyNats.doubleValue())) {
                // 原始指标被记录为有限互信息
                // 并且熵；一个溢出的直方图总和不能作为定义明确的结果。
                throw new IllegalArgumentException(
                        "a defined result must carry finite raw mutual information and target entropy");
            }
            if (mutualInformationNats.isNegative() || targetEntropyNats.isNegative()) {
                throw new IllegalArgumentException("raw mutual information and target entropy cannot be negative");
            }
            // 一个固定的目标（0 个或 sampleCount 个正面样本）具有零目标熵和零原始互信息，因此评估者
            // 总是将其与 NaN 标准化互信息相结合；非恒定目标具有正熵，并且其标准化值在[0, 1]之间。
            // 任何其他配对都是矛盾的：要么是一个与零无关而标准化的零方差目标，要么是一个被默默放弃的既定比率，要么是一个从文档定义中永远无法得出的标准化值。
            boolean constantTarget = positiveTargetCount == 0 || positiveTargetCount == sampleCount;
            if (constantTarget) {
                if (!mutualInformationNats.isZero() || !targetEntropyNats.isZero()) {
                    throw new IllegalArgumentException(
                            "a constant target must carry zero raw mutual information and target entropy");
                }
                if (!normalizedMutualInformation.isNaN()) {
                    throw new IllegalArgumentException(
                            "a constant target must carry NaN normalized mutual information");
                }
            } else {
                if (!targetEntropyNats.isPositive()) {
                    throw new IllegalArgumentException("a non-constant target must carry positive target entropy");
                }
                // 二进制目标的熵完全由其正性决定
                // rate: H(Y) = -p ln p - (1 - p) ln(1 - p)
                // p = positiveTargetCount / sampleCount。重新计算后的值
                // 该表达式与 Metric 自己的 Num 算术结果一致
                // 评估位；超出四舍五入范围的噪声对于已记录的数据来说是无法用熵来表示的。
                NumFactory metricFactory = targetEntropyNats.getNumFactory();
                Num positiveProbability = metricFactory.numOf(positiveTargetCount)
                        .dividedBy(metricFactory.numOf(sampleCount));
                Num negativeProbability = metricFactory.one().minus(positiveProbability);
                Num expectedEntropy = positiveProbability.multipliedBy(positiveProbability.log())
                        .plus(negativeProbability.multipliedBy(negativeProbability.log()))
                        .negate();
                Num entropyTolerance = metricFactory.epsilon()
                        .multipliedBy(metricFactory.one().plus(expectedEntropy.abs()));
                if (expectedEntropy.minus(targetEntropyNats).abs().isGreaterThan(entropyTolerance)) {
                    throw new IllegalArgumentException(
                            "target entropy must match the binary entropy of positiveTargetCount / sampleCount");
                }
                double normalized = normalizedMutualInformation.doubleValue();
                // 评估器在构建结果之前，会对其自身的累积值进行舍入处理（将微小负数值归零，将目标熵值调整到熵值范围内）。因此，它生成的值始终处于数学范围内的有效值。该记录也是可以直接构建的，而对于这些值，其范围必须保持有意义：计算出的比率可能会超过……
                // 仅通过四舍五入的噪声来限制度量值的精度范围（例如，在 Double 类型中为 1 + 2e-16，在 Float 类型中为 1 +
                // 1e-7）。通过增加容差与区间数量的比例，可以让稀疏的等宽度表格能够包含远超出预期的值。
                // [0, 1]（一个 1,000,000-bin 的请求会接受 1.05 的容差），因此容差保持在工厂设定的 epsilon 值上。
                double roundingTolerance = normalizedMutualInformation.getNumFactory().epsilon().doubleValue();
                if (!Double.isFinite(normalized) || normalized < -roundingTolerance
                        || normalized > 1.0 + roundingTolerance) {
                    throw new IllegalArgumentException(
                            "a non-constant target must carry a finite normalized mutual information in [0, 1]");
                }
                NumFactory normalizedFactory = normalizedMutualInformation.getNumFactory();
                Num expectedNormalized = normalizedFactory.numOf(mutualInformationNats.getDelegate())
                        .dividedBy(normalizedFactory.numOf(targetEntropyNats.getDelegate()));
                if (!Num.isFinite(expectedNormalized)) {
                    throw new IllegalArgumentException(
                            "a non-constant target must carry normalized mutual information equal to MI / H(Y)");
                }
                // 重新计算后的比例会放大原始指标的舍入误差，其幅度为 1 /
                // H(Y)，而稀疏事件流导致的舍入误差可能非常大。因此，应将该容忍度乘以预期比例的大小，而不是与绝对的 epsilon 进行比较。
                Num normalizedDifference = normalizedMutualInformation.minus(expectedNormalized).abs();
                Num normalizedTolerance = normalizedFactory.epsilon()
                        .multipliedBy(normalizedFactory.one().plus(expectedNormalized.abs()));
                if (normalizedDifference.compareTo(normalizedTolerance) > 0) {
                    throw new IllegalArgumentException(
                            "a non-constant target must carry normalized mutual information equal to MI / H(Y)");
                }
            }
        }
    }
}
