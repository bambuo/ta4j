/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.event;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.analysis.AnalysisContext;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 在指定的当前/未来 K 线窗口内，评估连续预测指标与稀疏布尔事件目标之间的互信息。
 *
 * <p>
 * 当在索引 {@code i} 的预测样本中至少有一个目标事件在
 * {@code [i + targetWindowStartBars, i + targetWindowEndBars]} 中发生时，该样本被标记为阳性。
 * 每个目标索引必须位于所提供的分析分区内：那些目标窗口会跨越
 * {@code endIndex}（验证边界）的样本将被排除，因此训练评估永远无法处理属于后续验证分区的事件。
 * </p>
 *
 * <p>
 * 结果以自然对数（nats）表示，同时还包括目标熵、标准化 MI、事件发生率以及分组诊断信息。
 * 等频分箱不会分割相同的预测值，因此实际的分箱数量可能比要求的要少。
 * 如果非有限预测样本、有效范围为空、目标窗口跨度过大无法在内存中存储，或者样本范围超出实际工作集的边界，则会导致评估结果无法定义（指标
 * {@code NaN}），而不是默默地丢弃样本或截断窗口。
 * </p>
 *
 * @since 0.24.2
 */
public final class EventMutualInformationEvaluator {

    /**
     * 最大的 {@code int[]} 是 JVM 可以结构性分配的最大值。HotSpot 的最大可用 {@code int[]} 长度比
     * {@link Integer#MAX_VALUE}
     * 少几个字（在这里观察到：{@code MAX_VALUE - 2}），并且超出该边界时会导致“请求的数组大小超过虚拟机限制”的错误，而不是抛出
     * {@link OutOfMemoryError}；{@code MAX_VALUE - 8} 则保守地涵盖了每个 HotSpot 的头部布局。
     */
    private static final int MAX_PREFIX_ARRAY_LENGTH = Integer.MAX_VALUE - 8;

    /**
     * 在实践中，最大的目标窗口跨度可能包含前缀数组：{@code 10,000,000} 索引的跨度已经是 40 MB 的
     * {@code int[]}，再加上每个样本评估状态（其本身受 {@code MAX_PRACTICAL_SAMPLE_COUNT}
     * 限制），因此超出此范围的跨度会被报告为未定义的未解决问题，而不是在典型的堆上引发 {@code OutOfMemoryError} 风险。
     */
    private static final long MAX_PRACTICAL_PREFIX_SPAN = 10_000_000L;

    /**
     * 在实践中，评估可能遇到的有效样本范围最大。 每个收集的样本在等频率路径上需要大约 44
     * 字节的临时状态数据（在两个样本列表各有一个引用，在排序顺序中有一个盒状索引和一个引用槽位，以及一个二进制条目），此外还需要每个覆盖的窗口栏一个前缀数组整数，这些数据都位于临时二进制计数数组之前。在这个上限下，整个工作集仍然保持在与上述实际前缀绑定相同的约
     * 150 MB 类别中，因此超出这个范围的数值会被报告为未定义的结果，而不是在典型的堆上引发 {@code OutOfMemoryError} 错误。
     */
    private static final long MAX_PRACTICAL_SAMPLE_COUNT = 2_000_000L;

    /**
     * 创建评估器。
     *
     * @since 0.24.2
     */
    public EventMutualInformationEvaluator() {
    }

    /**
     * 将预测因子与未来的布尔事件目标进行比对。
     *
     * <p>
     * 目标是一个普通的 {@code Indicator<Boolean>}：只有 {@link Boolean#TRUE}
     * 才被视为事件，并且会遵守目标自身的不稳定边界。
     *
     * @param predictor  连续预测指标
     * @param target     稀疏布尔事件目标指标
     * @param startIndex 分析分区的包含性起始点
     * @param endIndex   分析分区的包含端；目标窗口永远不会跨越它
     * @param config     目标窗口、分箱法以及历史数据政策
     * @return 不可修改的评估结果
     * @throws IllegalArgumentException 如果 {@code startIndex > endIndex} 和
     *                                  {@code startIndex} 低于可用的历史数据，或者
     *                                  {@code endIndex} 超出在 {@code STRICT}
     *                                  历史数据下的系列范围，那么分区在 {@code STRICT}
     *                                  下无法容纳一个完整的目标窗口，或者预测器和目标使用不同的系列
     * @throws NullPointerException     如果参数为空
     * @since 0.24.2
     */
    public EventMutualInformationResult evaluate(Indicator<Num> predictor, Indicator<Boolean> target, int startIndex,
            int endIndex, EventMutualInformationConfig config) {
        Objects.requireNonNull(predictor, "predictor");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(config, "config");
        if (startIndex > endIndex) {
            throw new IllegalArgumentException("startIndex must be <= endIndex");
        }
        IndicatorUtils.requireSameSeries(predictor, target);
        BarSeries series = predictor.getBarSeries();
        NumFactory numFactory = series.numFactory();

        if (series.isEmpty()) {
            // 一个空序列具有自然边界（-1，-1），这些边界通过了以下可用性检查，并且 evaluateInRange 会被视为
            // getValue（即-1）。STRICT 模式会拒绝该范围（因为它无法容纳更多元素）。
            // 在完整的目标窗口中；默认的 CLAMP 策略在无效的有效范围内会产生文档中定义的未定义结果。
            if (config.historyPolicy() == AnalysisContext.MissingHistoryPolicy.STRICT) {
                throw new IllegalArgumentException(
                        "requested evaluation range includes unavailable history or cannot hold a complete target window");
            }
            return evaluateInRange(predictor, target, numFactory, 0, -1, config);
        }

        // 不稳定条计数是相对于系列保留的头部而言的，因此，在丢弃了历史数据后（beginIndex > 0），第一个稳定索引为
        // beginIndex + unstableBars，而不是 unstableBars。样本读取的最早目标索引为 i +
        // targetWindowStartBars，因此，只要样本的第一个目标索引位于或高于该值，样本可以从目标索引以下开始。长算术运算可以避免数值的循环，并且能够使超出整数范围的边界与饱和值区分开来：
        // 当无法确定的索引是稳定的时，该范围将保持不可用状态，而不是默默地接受整数 MAX_VALUE。
        long predictorBoundary = (long) series.getBeginIndex() + predictor.getCountOfUnstableBars();
        long targetBoundary = (long) series.getBeginIndex() + target.getCountOfUnstableBars()
                - (long) config.targetWindowStartBars();
        long availableStartValue = Math.max(predictorBoundary, targetBoundary);
        int availableEnd = series.getEndIndex();
        // 长算术运算会保留 int 范围的窗口偏移极值，避免出现 endIndex - targetWindowEndBars
        // 这样的极端情况，否则会导致一个巨大的正值，并允许出现目标窗口为空的样本。
        long maxSampleIndex = (long) endIndex - config.targetWindowEndBars();
        long availableMaxSample = (long) availableEnd - config.targetWindowEndBars();

        if (config.historyPolicy() == AnalysisContext.MissingHistoryPolicy.STRICT) {
            if ((long) startIndex < availableStartValue || endIndex > availableEnd || maxSampleIndex < startIndex) {
                throw new IllegalArgumentException(
                        "requested evaluation range includes unavailable history or cannot hold a complete target window");
            }
            // STRICT 保证 maxSampleIndex >= startIndex >= availableStartValue，
            // 因此，稳定边界可以表示为一个整数。
            return evaluateInRange(predictor, target, numFactory, startIndex, (int) maxSampleIndex, config);
        }
        long effectiveStartValue = Math.max((long) startIndex, availableStartValue);
        long effectiveEndValue = Math.min(maxSampleIndex, availableMaxSample);
        int effectiveStart = effectiveStartValue > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) effectiveStartValue;
        int effectiveEnd = effectiveEndValue < effectiveStartValue ? -1
                : (int) Math.min(effectiveEndValue, Integer.MAX_VALUE);
        return evaluateInRange(predictor, target, numFactory, effectiveStart, effectiveEnd, config);
    }

    private EventMutualInformationResult evaluateInRange(Indicator<Num> predictor, Indicator<Boolean> target,
            NumFactory numFactory, int effectiveStart, int effectiveEnd, EventMutualInformationConfig config) {
        // 有效范围在分配之前的样本维度内是有界的：walkingMAX_PRACTICAL_SAMPLE_COUNT
        // 样本已经包含了已记录的工作集，因此更大的范围是不存在的，并且永远无法到达前缀数组或集合循环。
        boolean infeasibleSamples = effectiveStart <= effectiveEnd
                && (long) effectiveEnd - effectiveStart + 1L > MAX_PRACTICAL_SAMPLE_COUNT;
        // 当所覆盖的目标窗口跨度过大，无法在内存中表示时（结构或实际限制）：这样的评估是未定义的，永远不会被静默截断，也永远不会遍历（极其庞大的）有效范围。在这种情况下，eventPrefix
        // 为 null。
        int[] eventPrefix = effectiveStart <= effectiveEnd && !infeasibleSamples
                ? eventPrefix(target, effectiveStart, effectiveEnd, config)
                : new int[0];
        boolean infeasibleWindow = effectiveStart <= effectiveEnd && !infeasibleSamples && eventPrefix == null;
        List<Num> predictorValues = new ArrayList<>();
        List<Boolean> labels = new ArrayList<>();
        int positiveTargetCount = 0;
        boolean undefined = effectiveStart > effectiveEnd || infeasibleWindow || infeasibleSamples;
        if (effectiveStart <= effectiveEnd && !infeasibleWindow && !infeasibleSamples) {
            // while-true 循环形式可以防止在 effectiveEnd 为 Integer.MAX_VALUE 时，i 的值超出 MIN_VALUE。
            int i = effectiveStart;
            while (true) {
                Num predictorValue = predictor.getValue(i);
                if (!Num.isFinite(predictorValue)) {
                    // 没有定义具体的指标，但诊断计数始终会覆盖每一个符合条件的样本，因此候选样本的计数不会明显变化。
                    undefined = true;
                }
                predictorValues.add(predictorValue);
                // 只有当目标窗口的跨度可以被表示时，才会进入循环，因此这里的前缀数组始终为实数。
                boolean positive = targetWindowHasEvent(eventPrefix, i, effectiveStart, config);
                labels.add(positive);
                if (positive) {
                    positiveTargetCount++;
                }
                if (i == effectiveEnd) {
                    break;
                }
                i++;
            }
        }

        int sampleCount = predictorValues.size();
        Num positiveTargetRate = sampleCount == 0 ? NaN.NaN
                : numFactory.numOf(positiveTargetCount).dividedBy(numFactory.numOf(sampleCount));
        if (undefined || sampleCount == 0) {
            return new EventMutualInformationResult(NaN.NaN, NaN.NaN, NaN.NaN, sampleCount, positiveTargetCount,
                    positiveTargetRate, config.predictorBinCount(), 0, config.binningStrategy(),
                    config.targetWindowStartBars(), config.targetWindowEndBars());
        }

        int[] bins;
        int effectiveBinCount;
        if (config.binningStrategy() == BinningStrategy.EQUAL_FREQUENCY) {
            // 一个划分过程决定了划分方式及其大小，因此所报告的 effectiveBinCount 总是描述了 MI 的计算基础。
            bins = equalFrequencyBins(predictorValues, config.predictorBinCount());
            int maxBin = 0;
            for (int assignedBin : bins) {
                maxBin = Math.max(maxBin, assignedBin);
            }
            effectiveBinCount = maxBin + 1;
        } else {
            Num minimum = predictorValues.get(0);
            Num maximum = predictorValues.get(0);
            for (Num value : predictorValues) {
                minimum = minimum.min(value);
                maximum = maximum.max(value);
            }
            // 等宽边界必须遵循所要求的分箱数量，即使该数量超过样本数量：在计算宽度之前限制数量，会无形中使所需的离散化过程变得粗糙（三个样本在 0、0.1、1 处，10
            // 个箱子必须分别落在箱子 0、1、9 中，而不是 0、0、2 中）。存储方式遵循填充原则。
            // 范围（最大分配的分区数+1），因此末尾的空分区不会被分配。
            // 最大值与最小值的差距可以无限扩大，适用于极端的时间跨度
            // （例如，位于双范围两端的样本）；在有限的跨度内，箱子宽度将为 NaN，并且每个样本都会落在箱子 0
            // 中。有限的极端值在可溢出缩放的坐标系中被分类，仿射箱子位置具有尺度不变性，因此双范围两端的样本仍然可以分开
            // 他们的终点类别；只有真正非有限样本才会导致评估结果不确定。零跨度（常数预测因子）则相反：所有样本都属于第 0 个类别，从而得出一个结果。
            // 有效的二值与零互信息；直接计算二值位置会将 0/0 除以零，导致结果无效
            // {@code intValue()} 出现在生成的 NaN 上。
            Num span = maximum.minus(minimum);
            if (span.isZero()) {
                bins = new int[sampleCount];
            } else if (!Num.isFinite(span)) {
                if (Num.isFinite(minimum) && Num.isFinite(maximum)) {
                    bins = equalWidthBinsScaled(predictorValues, minimum, maximum, config.predictorBinCount());
                } else {
                    return new EventMutualInformationResult(NaN.NaN, NaN.NaN, NaN.NaN, sampleCount, positiveTargetCount,
                            positiveTargetRate, config.predictorBinCount(), 0, config.binningStrategy(),
                            config.targetWindowStartBars(), config.targetWindowEndBars());
                }
            } else {
                bins = equalWidthBins(predictorValues, minimum, span, config.predictorBinCount());
            }
            int maxBin = 0;
            for (int assignedBin : bins) {
                maxBin = Math.max(maxBin, assignedBin);
            }
            effectiveBinCount = maxBin + 1;
        }
        if (positiveTargetCount == 0 || positiveTargetCount == sampleCount) {
            // 恒定目标：无需解释，因此原始 MI 为零
            // 归一化的 MI 是未定义的；一个无事件目标永远不可能成为完美的优化得分。
            return new EventMutualInformationResult(numFactory.zero(), numFactory.zero(), NaN.NaN, sampleCount,
                    positiveTargetCount, positiveTargetRate, config.predictorBinCount(), effectiveBinCount,
                    config.binningStrategy(), config.targetWindowStartBars(), config.targetWindowEndBars());
        }

        int[] jointCounts = new int[effectiveBinCount * 2];
        int[] predictorCounts = new int[effectiveBinCount];
        for (int k = 0; k < sampleCount; k++) {
            int label = labels.get(k) ? 1 : 0;
            jointCounts[(bins[k] * 2) + label]++;
            predictorCounts[bins[k]]++;
        }

        Num sampleCountNum = numFactory.numOf(sampleCount);
        Num mutualInformation = numFactory.zero();
        int populatedCells = 0;
        for (int bin = 0; bin < effectiveBinCount; bin++) {
            for (int label = 0; label < 2; label++) {
                int jointCount = jointCounts[(bin * 2) + label];
                if (jointCount == 0) {
                    continue;
                }
                populatedCells++;
                Num jointProbability = numFactory.numOf(jointCount).dividedBy(sampleCountNum);
                Num predictorProbability = numFactory.numOf(predictorCounts[bin]).dividedBy(sampleCountNum);
                Num targetProbability = numFactory
                        .numOf(label == 1 ? positiveTargetCount : sampleCount - positiveTargetCount)
                        .dividedBy(sampleCountNum);
                Num ratio = jointProbability.dividedBy(predictorProbability.multipliedBy(targetProbability));
                mutualInformation = mutualInformation.plus(jointProbability.multipliedBy(ratio.log()));
            }
        }

        // 一个完全独立的列联表，仅通过四舍五入就能得出一个非常小的负值（例如 -1.7e-16，对应 DoubleNum）
        // 以及位于(1, 3)和(4, 12)计数点上的
        // bins；根据定义，互信息是非负的，因此在结果构造方法验证指标之前，将舍入后的负数规范化为零。总和中每个被填充的联合单元格对应一项，因此需要对噪声进行四舍五入处理。
        // 随着填充单元格的数量增加，夹紧窗口会随着该累积大小的增加而扩大，因此独立的高基数表永远不会出现虚假的负值。空 bin
        // 索引不会造成累积误差，因此稀疏的等宽度表不会使窗口膨胀。
        Num clampTolerance = numFactory.epsilon().multipliedBy(numFactory.numOf(1.0 + populatedCells));
        if (mutualInformation.isNegative() && mutualInformation.abs().compareTo(clampTolerance) <= 0) {
            mutualInformation = numFactory.zero();
        }

        Num positiveProbability = numFactory.numOf(positiveTargetCount).dividedBy(sampleCountNum);
        Num negativeProbability = numFactory.one().minus(positiveProbability);
        Num targetEntropy = positiveProbability.multipliedBy(positiveProbability.log())
                .plus(negativeProbability.multipliedBy(negativeProbability.log()))
                .negate();
        // 互信息永远不会超过目标熵，因此计算出的多余部分就是跨越数学界限的累积噪声。将其限制在熵范围内，这样得到的归一化值就能保持在[0,
        // 1]之间，而不会拒绝一个合理的高基数浮点表（一个 10,000 个分量的浮点型表的总和约为
        // 1.0000634 * H(Y)) 在结果构造方法中，其标准化界限有意保持在工厂定义的 epsilon 范围内。
        if (targetEntropy.isPositive() && mutualInformation.isGreaterThan(targetEntropy)) {
            mutualInformation = targetEntropy;
        }
        Num normalized = targetEntropy.isPositive() ? mutualInformation.dividedBy(targetEntropy) : NaN.NaN;
        return new EventMutualInformationResult(mutualInformation, targetEntropy, normalized, sampleCount,
                positiveTargetCount, positiveTargetRate, config.predictorBinCount(), effectiveBinCount,
                config.binningStrategy(), config.targetWindowStartBars(), config.targetWindowEndBars());
    }

    /**
     * @return 有效样本范围内的目标事件前缀数组，或者在内存中无法表示所覆盖的目标窗口跨度时，使用 {@code null}
     */
    private static int[] eventPrefix(Indicator<Boolean> target, int effectiveStart, int effectiveEnd,
            EventMutualInformationConfig config) {
        long targetStart = (long) effectiveStart + config.targetWindowStartBars();
        long targetEnd = (long) effectiveEnd + config.targetWindowEndBars();
        long span = targetEnd - targetStart + 2L;
        if (span > MAX_PREFIX_ARRAY_LENGTH || span > MAX_PRACTICAL_PREFIX_SPAN) {
            // 一个恰好为 Integer.MAX_VALUE 的跨度会通过 `> Integer.MAX_VALUE` 的检查，然后以“请求的数组”失败。
            // 规模超过 VM 限制，以及仅仅是结构性的跨度
            // 100,000,000 个对象将通过并尝试分配大约 400 MB 的内存；将每个大于或等于 JVM 可用的 int[]
            // 上限或实际内存限制范围内的跨度视为无法表示。
            return null;
        }
        int[] prefix = new int[(int) span];
        long j = targetStart;
        int k = 1;
        while (true) {
            prefix[k] = prefix[k - 1] + (Boolean.TRUE.equals(target.getValue((int) j)) ? 1 : 0);
            if (j == targetEnd) {
                break;
            }
            j++;
            k++;
        }
        return prefix;
    }

    private static boolean targetWindowHasEvent(int[] eventPrefix, int sampleIndex, int effectiveStart,
            EventMutualInformationConfig config) {
        int offset = sampleIndex - effectiveStart;
        // 前缀[k] 统计的是在 [targetStart, targetStart + k) 区间内的事件，因此窗口 [i + start, i + end]
        // 对应的是 (offset, offset + end - start)。
        // 这里的索引运算不会溢出：eventPrefix 的构建仅适用于整个目标窗口范围能够容纳在一个 int 数组中的情况，而
        // 偏移量 + windowLength + 1 <= 跨度 - 1。
        return eventPrefix[offset + config.targetWindowEndBars() - config.targetWindowStartBars() + 1]
                - eventPrefix[offset] > 0;
    }

    private static int[] equalFrequencyBins(List<Num> values, int requestedBinCount) {
        int sampleCount = values.size();
        Integer[] order = new Integer[sampleCount];
        for (int i = 0; i < sampleCount; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (left, right) -> compareCanonical(values.get(left), values.get(right)));
        int[] bins = new int[sampleCount];
        int bin = 0;
        int index = 0;
        while (index < sampleCount) {
            // 从剩余的样本和剩余的所需分组中分配每个分组的大小，这样即使样本数量无法整除，仍然能形成每个所需的分组（5 个不同的样本，分为 4 个分组 -> 大小分别为
            // 2、1、1、1）。
            // 将尾部划分为更少的区间。
            int remaining = sampleCount - index;
            int remainingBins = requestedBinCount - bin;
            int end = index + (int) ((remaining + (long) remainingBins - 1L) / remainingBins);
            while (end < sampleCount && compareCanonical(values.get(order[end]), values.get(order[end - 1])) == 0) {
                end++;
            }
            for (int k = index; k < end; k++) {
                bins[order[k]] = bin;
            }
            bin++;
            index = end;
        }
        return bins;
    }

    /**
     * 比较两个预测值，进行等频率分箱。 {@link Num#compareTo} 可以将数值上相等的值视为不同的项（DoubleNum 的
     * {@code Double.compare} 等级低于 {@code -0.0}，而 {@code +0.0}
     * 则更低），这样可以将连续的零值分配到不同的区间中；规范化处理则会将此类重复项集中到一个区间内。
     */
    private static int compareCanonical(Num left, Num right) {
        if (left.isZero() && right.isZero()) {
            return 0;
        }
        return left.compareTo(right);
    }

    private static int[] equalWidthBins(List<Num> values, Num minimum, Num span, int binCount) {
        int sampleCount = values.size();
        if (binCount == 1) {
            return new int[sampleCount];
        }
        // 跨度是有限的（由调用者验证），因此每个值 delta 都是有限的：在有限的小数点内进行正确舍入的减法运算
        // [最小值，最小值 + 跨度] 不能超过双范围。
        // 二进制位置的计算方式应为 delta / span * binCount，而非 delta / (span /
        // binCount）：对于正的次正态跨度，四舍五入后的宽度会不准确（例如 5 * Double.MIN_VALUE / 4 四舍五入后从 1.25 *
        // Double.MIN_VALUE 变为 Double.MIN_VALUE，导致最后的样本被错误地分配到错误的类别中），而对于较大的类别数量则情况更为复杂。
        // 宽度可能会完全变为零，这将导致除以为零的错误。
        // 在 {@code intValue()} 位置将零值抛入 NaN 内部。
        // 在两种情况下，比率形式都得到了良好的处理：delta / span 的值在 (0, 1] 范围内，而 binCount
        // 是一个整数，因此乘积既不会低于也不会超过某个限制。
        int[] bins = new int[sampleCount];
        for (int i = 0; i < sampleCount; i++) {
            Num position = values.get(i).minus(minimum);
            position = position.dividedBy(span).multipliedBy(minimum.getNumFactory().numOf(binCount));
            int bin = position.intValue();
            if (bin < 0) {
                bin = 0;
            }
            if (bin >= binCount) {
                bin = binCount - 1;
            }
            bins[i] = bin;
        }
        return bins;
    }

    /**
     * 在可溢出安全的比例尺坐标中计算出的等宽区间。
     *
     * <p>
     * 当原始跨度 {@code maximum - minimum} 在原始算术中无限延伸，而两端都是有限值时（例如位于
     * {@code -Double.MAX_VALUE} 和 {@code Double.MAX_VALUE} 的样本），使用此选项。 仿射变换后的分箱位置
     * {@code (value - minimum) / (maximum - minimum)} 在非零比例下是不变的，因此每个值首先会乘以一个相同的 2
     * 的幂，这个 2 的幂可以将较大的绝对极值映射到 {@code [1, 2)} 中。然后，缩放后的跨度就可以表示出来，并且位置可以像在
     * {@link #equalWidthBins} 中那样精确计算，包括相同的比例形式和限制条件。
     * </p>
     */
    private static int[] equalWidthBinsScaled(List<Num> values, Num minimum, Num maximum, int binCount) {
        int sampleCount = values.size();
        if (binCount == 1) {
            return new int[sampleCount];
        }
        double maxAbs = Math.max(Math.abs(minimum.doubleValue()), Math.abs(maximum.doubleValue()));
        double scale = Math.scalb(1.0, -Math.getExponent(maxAbs));
        NumFactory numFactory = minimum.getNumFactory();
        Num scaleNum = numFactory.numOf(scale);
        Num scaledMinimum = minimum.multipliedBy(scaleNum);
        Num scaledSpan = maximum.multipliedBy(scaleNum).minus(scaledMinimum);
        int[] bins = new int[sampleCount];
        for (int i = 0; i < sampleCount; i++) {
            Num position = values.get(i).multipliedBy(scaleNum).minus(scaledMinimum);
            position = position.dividedBy(scaledSpan).multipliedBy(numFactory.numOf(binCount));
            int bin = position.intValue();
            if (bin < 0) {
                bin = 0;
            }
            if (bin >= binCount) {
                bin = binCount - 1;
            }
            bins[i] = bin;
        }
        return bins;
    }

}
