/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.indicators.ReturnIndicator;
import org.ta4j.core.indicators.forecast.state.OnlineChangePointForecastState;
import org.ta4j.core.indicators.forecast.state.ReturnForecastStateIndicator;
import org.ta4j.core.indicators.forecast.state.ReturnMoments;
import org.ta4j.core.indicators.forecast.state.RunLengthPosterior;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 采用贝叶斯在线变点检测技术，估计对数收益率各状态的统计矩和游程长度的不确定性。
 *
 * <p>
 * 最短的操作路径使用 100 个观测值的预期长度，保留到 252 个观测值的运行长度，报告前五个假设，并在连续 20 个有效观测值后保持稳定：
 *
 * <pre>{@code
 * OnlineChangePointForecastStateIndicator states = new OnlineChangePointForecastStateIndicator(logReturns);
 * }</pre>
 *
 * <p>
 * 高级构造方式明确指定了假设条件：
 *
 * <pre>{@code
 * OnlineChangePointForecastStateIndicator states = OnlineChangePointForecastStateIndicator.builder(logReturns)
 *         .expectedRunLength(150)
 *         .maximumRunLength(500)
 *         .topRunLengthCount(8)
 *         .minimumObservationCount(30)
 *         .recentChangeWindow(10)
 *         .build();
 * }</pre>
 *
 * <p>
 * 该过滤器采用了恒定风险、正常-逆伽马共轭模型、学生t
 * 分布预测密度以及对数空间归一化方法。在未截断的恒定风险过滤器中，零运行长度的后验概率等于该风险。硬尾截断和重新归一化可以略微提高这一概率，但它仍然不是响应性变化的信号。
 * 因此，{@link OnlineChangePointForecastState#recentChangeProbability()}
 * 报告了在配置的最新窗口期间，超过零运行长度的后期质量。非有限输入会重置过滤器，需要再次进行完整的有效运行预热。
 *
 * <p>
 * 根据 Adams-MacKay
 * 的索引约定，空运行长具有预先确定的统计信息，并且有一个空的关联运行。当前观测值仅被纳入增长组件中；这样可以使组件参数与递归过程中使用的预测概率保持一致。
 *
 * <p>
 * 每个被评估的 K 线的后验概率被缓存，每个保留的运行长度对应一个组件，因此内存需求随着被评估的 K 线数量与
 * {@code maximumRunLength + 1} 的乘积而增长。因此，运行长度被限制为 10,000。 使用
 * {@code maximumBarCount} 系列来限制缓存的 K 线在长周期或实时历史数据中的数量。
 *
 * @since 0.23.1
 */
public final class OnlineChangePointForecastStateIndicator extends AbstractIndicator<OnlineChangePointForecastState>
        implements ReturnForecastStateIndicator<OnlineChangePointForecastState> {

    /** 最大接受的 {@code maximumRunLength} */
    static final int MAX_RUN_LENGTH = 10_000;

    private final ReturnIndicator returnIndicator;
    private final double expectedRunLength;
    private final int maximumRunLength;
    private final int topRunLengthCount;
    private final int minimumObservationCount;
    private final int recentChangeWindow;
    private final double priorMean;
    private final double priorMeanPrecision;
    private final double priorShape;
    private final double priorScale;
    private final transient int unstableBarCount;
    private transient volatile PosteriorModel posteriorModel;

    /**
     * 采用默认操作符，创建在线变点状态。
     *
     * @param returnIndicator 对数收益率数据源
     * @since 0.23.1
     */
    public OnlineChangePointForecastStateIndicator(ReturnIndicator returnIndicator) {
        this(builder(returnIndicator));
    }

    OnlineChangePointForecastStateIndicator(ReturnIndicator returnIndicator, double expectedRunLength,
            int maximumRunLength, int topRunLengthCount, int minimumObservationCount, int recentChangeWindow,
            double priorMean, double priorMeanPrecision, double priorShape, double priorScale) {
        this(builder(returnIndicator).expectedRunLength(expectedRunLength)
                .maximumRunLength(maximumRunLength)
                .topRunLengthCount(topRunLengthCount)
                .minimumObservationCount(minimumObservationCount)
                .recentChangeWindow(recentChangeWindow)
                .priorMean(priorMean)
                .priorMeanPrecision(priorMeanPrecision)
                .priorShape(priorShape)
                .priorScale(priorScale));
    }

    private OnlineChangePointForecastStateIndicator(Builder builder) {
        super(validatedReturnIndicator(builder).getBarSeries());
        this.returnIndicator = builder.returnIndicator;
        this.expectedRunLength = builder.expectedRunLength;
        this.maximumRunLength = builder.maximumRunLength;
        this.topRunLengthCount = builder.topRunLengthCount;
        this.minimumObservationCount = builder.minimumObservationCount;
        this.recentChangeWindow = builder.recentChangeWindow;
        this.priorMean = builder.priorMean;
        this.priorMeanPrecision = builder.priorMeanPrecision;
        this.priorShape = builder.priorShape;
        this.priorScale = builder.priorScale;
        this.unstableBarCount = Math.addExact(returnIndicator.getCountOfUnstableBars(), minimumObservationCount - 1);
        int historyStart = getBarSeries().getRemovedBarsCount();
        this.posteriorModel = new PosteriorModel(historyStart, newPosteriorIndicator(historyStart));
    }

    /**
     * 启动一个高级的在线变点构建器。
     *
     * @param returnIndicator 对数收益率数据源
     * @return 具有操作符默认值的构建器
     * @since 0.23.1
     */
    public static Builder builder(ReturnIndicator returnIndicator) {
        return new Builder(returnIndicator);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public ReturnIndicator getReturnIndicator() {
        return returnIndicator;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public ReturnRepresentation getReturnRepresentation() {
        return ReturnRepresentation.LOG;
    }

    /**
     * 返回每个状态的最新变化概率所代表的包含性运行长度边界。
     *
     * @return 配置最近变化窗口
     * @since 0.23.1
     */
    public int getRecentChangeWindow() {
        return recentChangeWindow;
    }

    /**
     * 返回最大的保留长度，该长度决定了每次评估步骤分配的后验状态范围。
     *
     * @return 最大保留运行长度
     * @since 0.29.1
     */
    public int getMaximumRunLength() {
        return maximumRunLength;
    }

    /**
     * 返回请求源索引处的状态。
     *
     * @param index 来源索引
     * @return 在有效运行预热和数值检查通过时进入稳定状态； 否则无法获取的状态
     * @since 0.23.1
     */
    @Override
    public OnlineChangePointForecastState getValue(int index) {
        for (int attempt = 0; attempt < 2; attempt++) {
            int historyStart = getBarSeries().getRemovedBarsCount();
            if (index < historyStart) {
                return OnlineChangePointForecastState.unstable(index, 0, recentChangeWindow);
            }
            ChangePointPosterior.Frame frame = posteriorModel(historyStart).getValue(index);
            if (getBarSeries().getRemovedBarsCount() == historyStart) {
                return toState(index, frame);
            }
        }
        return OnlineChangePointForecastState.unstable(index, 0, recentChangeWindow);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public int getCountOfUnstableBars() {
        return unstableBarCount;
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * 每当序列的头部向前移动时，后验分布就会从保留的窗口中重新构建，因此之前已发布的状态会发生变化，必须重新计算相关的预测值。
     *
     * @since 0.24.2
     */
    @Override
    public boolean restartsAfterHeadAdvance() {
        return true;
    }

    private OnlineChangePointForecastState toState(int index, ChangePointPosterior.Frame frame) {
        if (!frame.isAvailable() || frame.observationCount < minimumObservationCount) {
            return OnlineChangePointForecastState.unstable(index, frame.observationCount, recentChangeWindow);
        }
        try {
            NumFactory numFactory = getBarSeries().numFactory();
            List<Integer> orderedRunLengths = new ArrayList<>(frame.size());
            for (int runLength = 0; runLength < frame.size(); runLength++) {
                orderedRunLengths.add(runLength);
            }
            orderedRunLengths.sort((left, right) -> {
                int probabilityOrder = Double.compare(frame.logProbabilities[right], frame.logProbabilities[left]);
                return probabilityOrder != 0 ? probabilityOrder : Integer.compare(left, right);
            });
            int publishedCount = Math.min(topRunLengthCount, orderedRunLengths.size());
            List<RunLengthPosterior> candidates = new ArrayList<>(publishedCount);
            for (int position = 0; position < publishedCount; position++) {
                int runLength = orderedRunLengths.get(position);
                double probability = Math.exp(frame.logProbabilities[runLength]);
                if (probability == 0d && Double.isFinite(frame.logProbabilities[runLength])) {
                    throw new ArithmeticException("posterior probability underflowed primitive precision");
                }
                double variance = frame.scales[runLength] / (frame.shapes[runLength] - 1d);
                if (variance == 0d && frame.scales[runLength] > 0d) {
                    throw new ArithmeticException("posterior variance underflowed primitive precision");
                }
                RunLengthPosterior posterior = new RunLengthPosterior(runLength,
                        normalizedNum(probability, numFactory, "posterior probability"),
                        normalizedNum(frame.means[runLength], numFactory, "posterior mean"),
                        normalizedNum(variance, numFactory, "posterior variance"));
                candidates.add(posterior);
            }
            candidates.sort(OnlineChangePointForecastStateIndicator::comparePosteriors);
            List<RunLengthPosterior> topRunLengths = List.copyOf(candidates);
            RunLengthPosterior mostLikely = topRunLengths.get(0);

            double recentProbability = 0d;
            int lastRecentRunLength = Math.min(recentChangeWindow, frame.size() - 1);
            for (int runLength = 0; runLength <= lastRecentRunLength; runLength++) {
                recentProbability += Math.exp(frame.logProbabilities[runLength]);
            }
            recentProbability = Math.max(0d, Math.min(1d, recentProbability));
            Num recentChangeProbability = normalizedNum(recentProbability, numFactory, "recent change probability");
            ReturnMoments moments = ReturnMoments.stable(index, frame.observationCount, ReturnRepresentation.LOG,
                    mostLikely.mean(), mostLikely.mean(), mostLikely.variance());
            return OnlineChangePointForecastState.stable(moments, recentChangeWindow, recentChangeProbability,
                    mostLikely.runLength(), topRunLengths);
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return OnlineChangePointForecastState.unstable(index, frame.observationCount, recentChangeWindow);
        }
    }

    private PosteriorFrameIndicator posteriorModel(int historyStart) {
        PosteriorModel current = posteriorModel;
        if (current != null && current.historyStart() == historyStart) {
            return current.indicator();
        }
        synchronized (this) {
            current = posteriorModel;
            if (current == null || current.historyStart() != historyStart) {
                current = new PosteriorModel(historyStart, newPosteriorIndicator(historyStart));
                posteriorModel = current;
            }
            return current.indicator();
        }
    }

    private PosteriorFrameIndicator newPosteriorIndicator(int historyStart) {
        return new PosteriorFrameIndicator(returnIndicator, historyStart, expectedRunLength, maximumRunLength,
                priorMean, priorMeanPrecision, priorShape, priorScale);
    }

    private static int comparePosteriors(RunLengthPosterior left, RunLengthPosterior right) {
        if (left.probability().isGreaterThan(right.probability())) {
            return -1;
        }
        if (left.probability().isLessThan(right.probability())) {
            return 1;
        }
        return Integer.compare(left.runLength(), right.runLength());
    }

    private static Num normalizedNum(double value, NumFactory numFactory, String fieldName) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(fieldName + " must be finite");
        }
        Num normalized = numFactory.numOf(value);
        if (!Num.isFinite(normalized) || (normalized.isZero() && value != 0d)) {
            throw new IllegalArgumentException(fieldName + " cannot be represented by the series factory");
        }
        return normalized;
    }

    private static ReturnIndicator validatedReturnIndicator(Builder builder) {
        builder.validate();
        return builder.returnIndicator;
    }

    /**
     * 用于高级在线变点假设的构建器。
     *
     * @since 0.23.1
     */
    public static final class Builder {

        private final ReturnIndicator returnIndicator;
        private double expectedRunLength = 100d;
        private int maximumRunLength = 252;
        private int topRunLengthCount = 5;
        private int minimumObservationCount = 20;
        private int recentChangeWindow = 5;
        private double priorMean;
        private double priorMeanPrecision = 1e-4d;
        private double priorShape = 2d;
        private double priorScale = 1e-4d;

        private Builder(ReturnIndicator returnIndicator) {
            this.returnIndicator = Objects.requireNonNull(returnIndicator, "returnIndicator must not be null");
        }

        /**
         * 设置恒定风险预期模式的长度。
         *
         * @param value 有限的预期观测值大于一
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder expectedRunLength(double value) {
            expectedRunLength = value;
            return this;
        }

        /**
         * 设置最大保留长度。
         *
         * @param value 正保留运行长度，最多为 10,000
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder maximumRunLength(int value) {
            maximumRunLength = value;
            return this;
        }

        /**
         * 设置在稳定状态下暴露的后验摘要的数量。
         *
         * @param value 正值不超过完整的后验形状
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder topRunLengthCount(int value) {
            topRunLengthCount = value;
            return this;
        }

        /**
         * 设定稳定状态所需的连续有效观测值。
         *
         * @param value 与源预热时间组合符合 {@code int} 的积极预热次数
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder minimumObservationCount(int value) {
            minimumObservationCount = value;
            return this;
        }

        /**
         * 设定了最近变化概率所使用的包含性运行长度边界。
         *
         * @param value 正值边界不超过最大运行长度。
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder recentChangeWindow(int value) {
            recentChangeWindow = value;
            return this;
        }

        /**
         * 设置 Normal-Inverse-Gamma 先验均值的参数。
         *
         * @param value 有限的先验均值
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder priorMean(double value) {
            priorMean = value;
            return this;
        }

        /**
         * 设定均值的正先验精度。
         *
         * @param value 有限的精确性
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder priorMeanPrecision(double value) {
            priorMeanPrecision = value;
            return this;
        }

        /**
         * 设置逆伽马形状。
         *
         * @param value 大于一且能产生可表示的预测密度的有限形状
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder priorShape(double value) {
            priorShape = value;
            return this;
        }

        /**
         * 设置正向逆伽马尺度。
         *
         * @param value 具有可表示的先验方差和预测密度的有限正规模
         * @return 当前构建器
         * @since 0.23.1
         */
        public Builder priorScale(double value) {
            priorScale = value;
            return this;
        }

        /**
         * 构建配置好的状态估计器。
         *
         * @return 在线变化点指标
         * @since 0.23.1
         */
        public OnlineChangePointForecastStateIndicator build() {
            return new OnlineChangePointForecastStateIndicator(this);
        }

        private void validate() {
            if (returnIndicator.getReturnRepresentation() != ReturnRepresentation.LOG) {
                throw new IllegalArgumentException("returnIndicator must use ReturnRepresentation.LOG");
            }
            if (!Double.isFinite(expectedRunLength) || expectedRunLength <= 1d) {
                throw new IllegalArgumentException("expectedRunLength must be finite and > 1");
            }
            if (maximumRunLength < 1 || maximumRunLength > MAX_RUN_LENGTH) {
                throw new IllegalArgumentException("maximumRunLength must be in [1, " + MAX_RUN_LENGTH + "]");
            }
            if (topRunLengthCount < 1 || topRunLengthCount > maximumRunLength + 1) {
                throw new IllegalArgumentException("topRunLengthCount must be in [1, maximumRunLength + 1]");
            }
            if (minimumObservationCount < 1) {
                throw new IllegalArgumentException("minimumObservationCount must be >= 1");
            }
            int sourceUnstableBars = returnIndicator.getCountOfUnstableBars();
            if (sourceUnstableBars < 0) {
                throw new IllegalArgumentException("returnIndicator unstable bar count must be >= 0");
            }
            try {
                Math.addExact(sourceUnstableBars, minimumObservationCount - 1);
            } catch (ArithmeticException exception) {
                throw new IllegalArgumentException("combined unstable bar count exceeds Integer.MAX_VALUE", exception);
            }
            if (recentChangeWindow < 1 || recentChangeWindow > maximumRunLength) {
                throw new IllegalArgumentException("recentChangeWindow must be in [1, maximumRunLength]");
            }
            if (!Double.isFinite(priorMean)) {
                throw new IllegalArgumentException("priorMean must be finite");
            }
            if (!Double.isFinite(priorMeanPrecision) || priorMeanPrecision <= 0d) {
                throw new IllegalArgumentException("priorMeanPrecision must be finite and > 0");
            }
            if (!Double.isFinite(priorShape) || priorShape <= 1d) {
                throw new IllegalArgumentException("priorShape must be finite and > 1");
            }
            if (!Double.isFinite(priorScale) || priorScale <= 0d) {
                throw new IllegalArgumentException("priorScale must be finite and > 0");
            }
            double priorVariance = priorScale / (priorShape - 1d);
            double priorPredictiveLogDensity = ChangePointPosterior.studentTLogDensity(priorMean, priorMean,
                    priorMeanPrecision, priorShape, priorScale);
            if (!Double.isFinite(priorVariance) || priorVariance <= 0d || !Double.isFinite(priorPredictiveLogDensity)) {
                throw new IllegalArgumentException(
                        "prior parameters must produce representable variance and predictive density");
            }
        }
    }

    private static final class PosteriorFrameIndicator extends RecursiveCachedIndicator<ChangePointPosterior.Frame> {

        private final ReturnIndicator source;
        private final int historyStart;
        private final ChangePointPosterior posterior;

        private PosteriorFrameIndicator(ReturnIndicator source, int historyStart, double expectedRunLength,
                int maximumRunLength, double priorMean, double priorMeanPrecision, double priorShape,
                double priorScale) {
            super(source);
            this.source = source;
            this.historyStart = historyStart;
            this.posterior = new ChangePointPosterior(expectedRunLength, maximumRunLength, priorMean,
                    priorMeanPrecision, priorShape, priorScale);
        }

        @Override
        protected ChangePointPosterior.Frame calculate(int index) {
            Num value = source.getValue(index);
            double observation = ChangePointPosterior.finitePrimitive(value);
            int sourceUnstableBars = source.getCountOfUnstableBars();
            if (index < historyStart || index - historyStart < sourceUnstableBars || !Double.isFinite(observation)) {
                return ChangePointPosterior.Frame.unavailable();
            }
            ChangePointPosterior.Frame previous = index == historyStart ? posterior.initial() : getValue(index - 1);
            if (!previous.isAvailable()) {
                previous = posterior.initial();
            }
            return posterior.advance(previous, observation);
        }

        @Override
        public int getCountOfUnstableBars() {
            return source.getCountOfUnstableBars();
        }
    }

    private record PosteriorModel(int historyStart, PosteriorFrameIndicator indicator) {
    }
}
