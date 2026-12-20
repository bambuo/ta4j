/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.ta4j.core.BarSeries;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 基于 {@link WalkForwardEngine} 构建的通用候选调谐器。
 *
 * <p>
 * 该评估工具会分批评估候选方案，应用可选的概率校准，使用可插件的目标对每个候选方案进行评分，并仅保留排名最高的k 个条目。
 *
 * @param <C> 候选上下文类型
 * @param <P> 预测结果载荷类型
 * @param <O> 实现的结果类型
 * @since 0.22.4
 */
public final class WalkForwardTuner<C, P, O> {

    private static final Logger log = LoggerFactory.getLogger(WalkForwardTuner.class);

    private final WalkForwardEngine<C, P, O> engine;
    private final WalkForwardObjective objective;
    private final int keepTopK;
    private final int batchSize;
    private final CalibrationMode calibrationMode;
    private final CalibrationGate calibrationGate;
    private final int calibrationRank;
    private final Function<O, Num> observedProbabilityExtractor;

    /**
     * 创建一个未启用校准的调谐器。
     *
     * @param engine    滚动前推引擎
     * @param objective 目标评分器
     * @param keepTopK  要保留的最高条目数量
     * @param batchSize 候选批量大小
     * @since 0.22.4
     */
    public WalkForwardTuner(WalkForwardEngine<C, P, O> engine, WalkForwardObjective objective, int keepTopK,
            int batchSize) {
        this(engine, objective, keepTopK, batchSize, CalibrationMode.NONE, CalibrationGate.defaultGate(), 1,
                ignored -> NaN.NaN);
    }

    /**
     * 创建完全配置好的调谐器
     *
     * @param engine                       滚动前推引擎
     * @param objective                    目标评分器
     * @param keepTopK                     要保留的最高条目数量
     * @param batchSize                    候选批量大小
     * @param calibrationMode              校准策略
     * @param calibrationGate              等渗挑战者门
     * @param calibrationRank              用于校准的预测等级
     * @param observedProbabilityExtractor {@code [0,1]} 中的结果-概率提取器
     * @since 0.22.4
     */
    public WalkForwardTuner(WalkForwardEngine<C, P, O> engine, WalkForwardObjective objective, int keepTopK,
            int batchSize, CalibrationMode calibrationMode, CalibrationGate calibrationGate, int calibrationRank,
            Function<O, Num> observedProbabilityExtractor) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.objective = Objects.requireNonNull(objective, "objective");
        if (keepTopK <= 0) {
            throw new IllegalArgumentException("keepTopK must be > 0");
        }
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be > 0");
        }
        if (calibrationRank <= 0) {
            throw new IllegalArgumentException("calibrationRank must be > 0");
        }
        this.keepTopK = keepTopK;
        this.batchSize = batchSize;
        this.calibrationMode = Objects.requireNonNull(calibrationMode, "calibrationMode");
        this.calibrationGate = Objects.requireNonNull(calibrationGate, "calibrationGate");
        this.calibrationRank = calibrationRank;
        this.observedProbabilityExtractor = Objects.requireNonNull(observedProbabilityExtractor,
                "observedProbabilityExtractor");
    }

    /**
     * 对候选项进行筛选和排序。
     *
     * @param series     输入序列
     * @param candidates 候选列表
     * @param config     运行配置
     * @return 排名靠前的排行榜
     * @since 0.22.4
     */
    public WalkForwardLeaderboard<C> tune(BarSeries series, List<WalkForwardCandidate<C>> candidates,
            WalkForwardConfig config) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(candidates, "candidates");
        Objects.requireNonNull(config, "config");

        if (candidates.isEmpty()) {
            return new WalkForwardLeaderboard<>(List.of(), 0, 0, config.primaryHorizonBars());
        }

        Comparator<WalkForwardLeaderboard.Entry<C>> comparator = (left,
                right) -> compareScores(left.objectiveScore().totalScore(), right.objectiveScore().totalScore());
        Comparator<WalkForwardLeaderboard.Entry<C>> descending = comparator.reversed();

        PriorityQueue<WalkForwardLeaderboard.Entry<C>> topEntries = new PriorityQueue<>(keepTopK + 1, comparator);

        int evaluated = 0;
        int failed = 0;
        for (int batchStart = 0; batchStart < candidates.size(); batchStart += batchSize) {
            int batchEnd = Math.min(batchStart + batchSize, candidates.size());
            for (int i = batchStart; i < batchEnd; i++) {
                WalkForwardCandidate<C> candidate = candidates.get(i);
                try {
                    WalkForwardRunResult<P, O> runResult = engine.run(series, candidate.context(), config,
                            candidate.id(), Map.of("batchIndex", String.valueOf(batchStart / batchSize)));

                    if (!runResult.foldFailures().isEmpty()) {
                        // 仅对存活下来的部分进行评分，这样就能根据历史数据的一个有利子集来评价候选项表现，因此任何失败的部分都会被排除在外。
                        log.warn("Candidate {} failed during walk-forward tuning: {} of {} folds failed",
                                candidate.id(), runResult.foldFailures().size(), runResult.splits().size());
                        failed++;
                        continue;
                    }

                    MetricBundle metricBundle = selectMetrics(runResult, config.primaryHorizonBars());
                    CalibrationSelection calibrationSelection = applyCalibrationIfEnabled(runResult,
                            config.primaryHorizonBars(), metricBundle.globalMetrics, metricBundle.foldMetrics);

                    WalkForwardObjective.Score objectiveScore = objective.evaluate(metricBundle.globalMetrics,
                            metricBundle.foldMetrics);

                    WalkForwardLeaderboard.Entry<C> entry = new WalkForwardLeaderboard.Entry<>(candidate,
                            objectiveScore, metricBundle.globalMetrics, calibrationSelection, runResult);
                    topEntries.offer(entry);
                    if (topEntries.size() > keepTopK) {
                        topEntries.poll();
                    }
                    evaluated++;
                } catch (RuntimeException e) {
                    if (WalkForwardEngine.isProgressCallbackFailure(e)) {
                        // 进度回调失败由调用方负责处理：直接重新抛出异常，而不是将其归类为潜在失败，因为后者会导致排行榜数据被静默截断。
                        throw e;
                    }
                    log.warn("Candidate {} failed during walk-forward tuning: {}", candidate.id(), e.toString());
                    failed++;
                }
            }
        }

        List<WalkForwardLeaderboard.Entry<C>> ranked = new ArrayList<>(topEntries);
        ranked.sort(descending);
        return new WalkForwardLeaderboard<>(ranked, evaluated, ranked.size(), config.primaryHorizonBars(), failed);
    }

    private static int compareScores(Num left, Num right) {
        double leftValue = left == null ? Double.NaN : left.doubleValue();
        double rightValue = right == null ? Double.NaN : right.doubleValue();
        boolean leftNaN = Double.isNaN(leftValue);
        boolean rightNaN = Double.isNaN(rightValue);
        if (leftNaN && rightNaN) {
            return 0;
        }
        if (leftNaN) {
            return -1;
        }
        if (rightNaN) {
            return 1;
        }
        return Double.compare(leftValue, rightValue);
    }

    private MetricBundle selectMetrics(WalkForwardRunResult<P, O> runResult, int primaryHorizonBars) {
        Map<String, Num> global = new HashMap<>(runResult.globalMetricsForHorizon(primaryHorizonBars));
        Map<String, Map<String, Num>> fold = new HashMap<>();
        for (Map.Entry<String, Map<String, Num>> entry : runResult.foldMetricsForHorizon(primaryHorizonBars)
                .entrySet()) {
            fold.put(entry.getKey(), new HashMap<>(entry.getValue()));
        }
        return new MetricBundle(global, fold);
    }

    private CalibrationSelection applyCalibrationIfEnabled(WalkForwardRunResult<P, O> runResult, int primaryHorizonBars,
            Map<String, Num> globalMetrics, Map<String, Map<String, Num>> foldMetrics) {
        if (calibrationMode == CalibrationMode.NONE) {
            return CalibrationSelection.none();
        }

        List<WalkForwardObservation<P, O>> rows = runResult.observationsByHorizon()
                .getOrDefault(primaryHorizonBars, List.of());
        NumFactory factory = resolveFactory(runResult, rows);

        List<Num> predicted = new ArrayList<>();
        List<Num> observed = new ArrayList<>();
        Map<String, List<Num>> foldPredicted = new HashMap<>();
        Map<String, List<Num>> foldObserved = new HashMap<>();

        for (WalkForwardObservation<P, O> row : rows) {
            if (row.prediction().rank() != calibrationRank) {
                continue;
            }
            Num p = WalkForwardMetric.normalizeAndClamp01(row.prediction().probability(), factory);
            Num y = WalkForwardMetric.normalizeAndClamp01(observedProbabilityExtractor.apply(row.realizedOutcome()),
                    factory);
            predicted.add(p);
            observed.add(y);
            foldPredicted.computeIfAbsent(row.foldId(), ignored -> new ArrayList<>()).add(p);
            foldObserved.computeIfAbsent(row.foldId(), ignored -> new ArrayList<>()).add(y);
        }

        if (predicted.isEmpty()) {
            return new CalibrationSelection("none", 0, NaN.NaN, NaN.NaN, NaN.NaN,
                    "no rank-" + calibrationRank + " samples available");
        }

        CalibrationScores rawScores = CalibrationScores.from(predicted, observed, foldPredicted, foldObserved, null,
                factory);

        ProbabilityCalibrator platt = new PlattCalibrator(factory);
        platt.fit(predicted, observed);
        CalibrationScores plattScores = CalibrationScores.from(predicted, observed, foldPredicted, foldObserved,
                platt::calibrate, factory);

        CalibrationScores chosen = plattScores;
        String chosenName = "platt";
        String reason = "Platt calibration selected by default";
        Num isotonicEce = NaN.NaN;

        if (calibrationMode == CalibrationMode.PLATT_WITH_ISOTONIC_CHALLENGER
                && predicted.size() >= calibrationGate.minimumSamples()) {
            ProbabilityCalibrator isotonic = new IsotonicCalibrator(factory);
            isotonic.fit(predicted, observed);
            CalibrationScores isotonicScores = CalibrationScores.from(predicted, observed, foldPredicted, foldObserved,
                    isotonic::calibrate, factory);
            isotonicEce = isotonicScores.ece;

            Num minimumEceImprovement = WalkForwardMetric.normalize(calibrationGate.minimumEceImprovement(), factory);
            Num maximumVarianceIncrease = WalkForwardMetric.normalize(calibrationGate.maximumVarianceIncrease(),
                    factory);

            boolean eceImproved = plattScores.ece.minus(isotonicScores.ece).isGreaterThanOrEqual(minimumEceImprovement);
            boolean varianceAllowed = isotonicScores.foldEceVariance.minus(plattScores.foldEceVariance)
                    .isLessThanOrEqual(maximumVarianceIncrease);
            if (eceImproved && varianceAllowed) {
                chosen = isotonicScores;
                chosenName = "isotonic";
                reason = "isotonic passed ECE and fold-variance gates";
            } else {
                reason = "isotonic rejected by gate";
            }
        }

        patchCalibrationMetrics(globalMetrics, chosen.brier, chosen.logLoss, chosen.ece);
        for (Map<String, Num> foldMetricMap : foldMetrics.values()) {
            patchCalibrationMetrics(foldMetricMap, chosen.brier, chosen.logLoss, chosen.ece);
        }

        return new CalibrationSelection(chosenName, predicted.size(), rawScores.ece, plattScores.ece, isotonicEce,
                reason);
    }

    private static NumFactory resolveFactory(WalkForwardRunResult<?, ?> runResult,
            List<? extends WalkForwardObservation<?, ?>> rows) {
        if (rows != null && !rows.isEmpty()) {
            Num probability = rows.getFirst().prediction().probability();
            if (!Num.isNaNOrNull(probability)) {
                return probability.getNumFactory();
            }
        }
        for (Map<String, Num> metricMap : runResult.globalMetricsByHorizon().values()) {
            for (Num metric : metricMap.values()) {
                if (!Num.isNaNOrNull(metric)) {
                    return metric.getNumFactory();
                }
            }
        }
        return DoubleNumFactory.getInstance();
    }

    static void patchCalibrationMetrics(Map<String, Num> metricMap, Num brier, Num logLoss, Num ece) {
        for (Map.Entry<String, Num> entry : metricMap.entrySet()) {
            String normalized = entry.getKey().toLowerCase(Locale.ROOT);
            if (normalized.contains("brier")) {
                entry.setValue(brier);
            } else if (normalized.contains("logloss") || normalized.contains("log_loss")
                    || normalized.contains("log-loss")) {
                entry.setValue(logLoss);
            } else if (normalized.contains("ece")) {
                entry.setValue(ece);
            }
        }
    }

    private record MetricBundle(Map<String, Num> globalMetrics, Map<String, Map<String, Num>> foldMetrics) {
    }

    private record CalibrationScores(Num brier, Num logLoss, Num ece, Num foldEceVariance) {

        static CalibrationScores from(List<Num> predicted, List<Num> observed, Map<String, List<Num>> foldPred,
                Map<String, List<Num>> foldObs, Function<Num, Num> transformer, NumFactory factory) {
            Num brier = factory.zero();
            Num logLoss = factory.zero();
            Num ece = expectedCalibrationError(predicted, observed, transformer, factory);

            for (int i = 0; i < predicted.size(); i++) {
                Num rawPrediction = transformer == null ? predicted.get(i) : transformer.apply(predicted.get(i));
                Num p = WalkForwardMetric.clampOpen01(WalkForwardMetric.normalizeAndClamp01(rawPrediction, factory));
                Num y = WalkForwardMetric.normalizeAndClamp01(observed.get(i), factory);
                Num error = p.minus(y);
                brier = brier.plus(error.multipliedBy(error));
                Num one = factory.one();
                logLoss = logLoss
                        .plus(y.multipliedBy(p.log()).plus(one.minus(y).multipliedBy(one.minus(p).log())).negate());
            }
            brier = brier.dividedBy(factory.numOf(predicted.size()));
            logLoss = logLoss.dividedBy(factory.numOf(predicted.size()));

            List<Num> foldEces = new ArrayList<>();
            for (Map.Entry<String, List<Num>> foldEntry : foldPred.entrySet()) {
                List<Num> foldPredictions = foldEntry.getValue();
                List<Num> foldObserved = foldObs.getOrDefault(foldEntry.getKey(), List.of());
                if (foldPredictions == null || foldObserved == null || foldPredictions.isEmpty()
                        || foldPredictions.size() != foldObserved.size()) {
                    continue;
                }
                foldEces.add(expectedCalibrationError(foldPredictions, foldObserved, transformer, factory));
            }

            Num variance = factory.zero();
            if (!foldEces.isEmpty()) {
                Num mean = factory.zero();
                for (Num foldEce : foldEces) {
                    mean = mean.plus(foldEce);
                }
                mean = mean.dividedBy(factory.numOf(foldEces.size()));
                for (Num foldEce : foldEces) {
                    Num delta = foldEce.minus(mean);
                    variance = variance.plus(delta.multipliedBy(delta));
                }
                variance = variance.dividedBy(factory.numOf(foldEces.size()));
            }

            return new CalibrationScores(brier, logLoss, ece, variance);
        }

        private static Num expectedCalibrationError(List<Num> predicted, List<Num> observed,
                Function<Num, Num> transformer, NumFactory factory) {
            int bins = 10;
            double[] predSums = new double[bins];
            double[] obsSums = new double[bins];
            int[] counts = new int[bins];

            for (int i = 0; i < predicted.size(); i++) {
                Num rawPrediction = transformer == null ? predicted.get(i) : transformer.apply(predicted.get(i));
                Num p = WalkForwardMetric.normalizeAndClamp01(rawPrediction, factory);
                Num y = WalkForwardMetric.normalizeAndClamp01(observed.get(i), factory);
                int index = Math.min(bins - 1, (int) Math.floor(p.doubleValue() * bins));
                predSums[index] += p.doubleValue();
                obsSums[index] += y.doubleValue();
                counts[index]++;
            }

            double ece = 0.0;
            for (int i = 0; i < bins; i++) {
                if (counts[i] == 0) {
                    continue;
                }
                double meanPred = predSums[i] / counts[i];
                double meanObs = obsSums[i] / counts[i];
                ece += (Math.abs(meanPred - meanObs) * counts[i]) / predicted.size();
            }
            return factory.numOf(ece);
        }
    }

    /**
     * 用于调优评估的校准模式
     *
     * @since 0.22.4
     */
    public enum CalibrationMode {
        /** 在调优过程中不进行概率校准。 */
        NONE,
        /** 仅进行 Platt 校准的拟合与应用。 */
        PLATT,
        /** 拟合 Platt 并评估等渗性，作为一种门控挑战者方法。 */
        PLATT_WITH_ISOTONIC_CHALLENGER
    }

    /**
     * 在 Platt 校准基础上，选择等渗校准的门限阈值。
     *
     * @param minimumSamples          评估等渗性所需的最小样本数
     * @param minimumEceImprovement   转换为等渗状态所需的最低 ECE 改进程度
     * @param maximumVarianceIncrease 最大允许的折中方差增长与 Platt 的关系
     * @since 0.22.4
     */
    public record CalibrationGate(int minimumSamples, Num minimumEceImprovement, Num maximumVarianceIncrease) {

        /**
         * 创建经过验证的校准门控。
         */
        public CalibrationGate {
            if (minimumSamples <= 0) {
                throw new IllegalArgumentException("minimumSamples must be > 0");
            }
            Objects.requireNonNull(minimumEceImprovement, "minimumEceImprovement");
            Objects.requireNonNull(maximumVarianceIncrease, "maximumVarianceIncrease");
            if (minimumEceImprovement.isNegative() || minimumEceImprovement.isNaN()) {
                throw new IllegalArgumentException("minimumEceImprovement must be >= 0.0");
            }
            if (maximumVarianceIncrease.isNegative() || maximumVarianceIncrease.isNaN()) {
                throw new IllegalArgumentException("maximumVarianceIncrease must be >= 0.0");
            }
        }

        /**
         * @return 默认门值
         * @since 0.22.4
         */
        public static CalibrationGate defaultGate() {
            NumFactory factory = DoubleNumFactory.getInstance();
            return new CalibrationGate(150, factory.numOf(0.005), factory.numOf(0.01));
        }
    }

    /**
     * 对一个候选评估的校准选择摘要。
     *
     * @param selected    选定的校准器 ID（{@code none}、{@code platt}、{@code isotonic}）
     * @param sampleCount 用于拟合/评估校准的样本数量
     * @param rawEce      原始预期校准误差
     * @param plattEce    经过 Platt 校准的预期校准误差
     * @param isotonicEce 等渗校准后的预期校准误差
     * @param reason      选择理由
     * @since 0.22.4
     */
    public record CalibrationSelection(String selected, int sampleCount, Num rawEce, Num plattEce, Num isotonicEce,
            String reason) {

        /**
         * 创建一个经过验证的校准选项。
         */
        public CalibrationSelection {
            Objects.requireNonNull(selected, "selected");
            Objects.requireNonNull(rawEce, "rawEce");
            Objects.requireNonNull(plattEce, "plattEce");
            Objects.requireNonNull(isotonicEce, "isotonicEce");
            Objects.requireNonNull(reason, "reason");
        }

        /**
         * @return 选择无校准模式
         * @since 0.22.4
         */
        public static CalibrationSelection none() {
            return new CalibrationSelection("none", 0, NaN.NaN, NaN.NaN, NaN.NaN, "calibration disabled");
        }
    }

    private interface ProbabilityCalibrator {

        void fit(List<Num> predictedProbabilities, List<Num> observedProbabilities);

        Num calibrate(Num rawProbability);
    }

    private static final class PlattCalibrator implements ProbabilityCalibrator {

        private final NumFactory factory;
        private final double epsilon;
        private double a;
        private double b;

        private PlattCalibrator(NumFactory factory) {
            this.factory = factory;
            this.epsilon = factory.epsilon().doubleValue();
            this.a = 1.0;
            this.b = 0.0;
        }

        @Override
        public void fit(List<Num> predictedProbabilities, List<Num> observedProbabilities) {
            if (predictedProbabilities == null || observedProbabilities == null
                    || predictedProbabilities.size() != observedProbabilities.size()
                    || predictedProbabilities.isEmpty()) {
                return;
            }

            double learningRate = 0.05;
            int iterations = 200;

            for (int iteration = 0; iteration < iterations; iteration++) {
                double gradientA = 0.0;
                double gradientB = 0.0;

                for (int i = 0; i < predictedProbabilities.size(); i++) {
                    double raw = clampAsDouble(predictedProbabilities.get(i));
                    double observed = clampAsDouble(observedProbabilities.get(i));
                    double logit = Math.log(raw / Math.max(epsilon, 1.0 - raw));
                    double probability = sigmoid((a * logit) + b);
                    double error = probability - observed;
                    gradientA += error * logit;
                    gradientB += error;
                }

                gradientA /= predictedProbabilities.size();
                gradientB /= predictedProbabilities.size();
                a -= learningRate * gradientA;
                b -= learningRate * gradientB;
            }
        }

        @Override
        public Num calibrate(Num rawProbability) {
            double raw = clampAsDouble(rawProbability);
            double logit = Math.log(raw / Math.max(epsilon, 1.0 - raw));
            return factory.numOf(clampAsDouble(factory.numOf(sigmoid((a * logit) + b))));
        }

        private double clampAsDouble(Num value) {
            Num normalized = WalkForwardMetric.normalizeAndClamp01(value, factory);
            double primitive = normalized.doubleValue();
            return Math.max(epsilon, Math.min(1.0 - epsilon, primitive));
        }

        private static double sigmoid(double value) {
            return 1.0 / (1.0 + Math.exp(-value));
        }
    }

    private static final class IsotonicCalibrator implements ProbabilityCalibrator {

        private final NumFactory factory;
        private List<Double> thresholds = List.of(0.0, 1.0);
        private List<Double> values = List.of(0.0, 1.0);

        private IsotonicCalibrator(NumFactory factory) {
            this.factory = factory;
        }

        @Override
        public void fit(List<Num> predictedProbabilities, List<Num> observedProbabilities) {
            if (predictedProbabilities == null || observedProbabilities == null
                    || predictedProbabilities.size() != observedProbabilities.size()
                    || predictedProbabilities.isEmpty()) {
                return;
            }

            List<CalibrationPoint> points = new ArrayList<>(predictedProbabilities.size());
            for (int i = 0; i < predictedProbabilities.size(); i++) {
                points.add(new CalibrationPoint(clamp(predictedProbabilities.get(i)),
                        clamp(observedProbabilities.get(i))));
            }
            points.sort(Comparator.comparingDouble(CalibrationPoint::predicted));

            List<Block> blocks = new ArrayList<>();
            for (CalibrationPoint point : points) {
                blocks.add(new Block(point.predicted(), point.predicted(), point.observed(), 1));
                while (blocks.size() >= 2) {
                    Block right = blocks.get(blocks.size() - 1);
                    Block left = blocks.get(blocks.size() - 2);
                    if (left.mean() <= right.mean()) {
                        break;
                    }
                    Block merged = left.merge(right);
                    blocks.remove(blocks.size() - 1);
                    blocks.remove(blocks.size() - 1);
                    blocks.add(merged);
                }
            }

            List<Double> newThresholds = new ArrayList<>();
            List<Double> newValues = new ArrayList<>();
            for (Block block : blocks) {
                newThresholds.add(block.maxPredicted());
                newValues.add(clamp(block.mean()));
            }

            if (!newThresholds.isEmpty()) {
                this.thresholds = List.copyOf(newThresholds);
                this.values = List.copyOf(newValues);
            }
        }

        @Override
        public Num calibrate(Num rawProbability) {
            double p = clamp(rawProbability);
            for (int i = 0; i < thresholds.size(); i++) {
                if (p <= thresholds.get(i)) {
                    return factory.numOf(values.get(i));
                }
            }
            return factory.numOf(values.get(values.size() - 1));
        }

        private double clamp(Num value) {
            return WalkForwardMetric.normalizeAndClamp01(value, factory).doubleValue();
        }

        private double clamp(double value) {
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                return 0.5;
            }
            if (value < 0.0) {
                return 0.0;
            }
            if (value > 1.0) {
                return 1.0;
            }
            return value;
        }

        private record CalibrationPoint(double predicted, double observed) {
        }

        private record Block(double minPredicted, double maxPredicted, double observedSum, int weight) {

            double mean() {
                return observedSum / weight;
            }

            Block merge(Block other) {
                return new Block(Math.min(minPredicted, other.minPredicted), Math.max(maxPredicted, other.maxPredicted),
                        observedSum + other.observedSum, weight + other.weight);
            }
        }
    }
}
