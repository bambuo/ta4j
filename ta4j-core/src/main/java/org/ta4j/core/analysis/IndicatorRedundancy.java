/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.CachedIndicator.TransientValueException;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.Num;

/**
 * 找出一根 K 线序列中哪些指标携带了相同的信息，并且有一组参数值可以代表参数扫描。
 *
 * <p>
 * 指标之间的比较基于它们的值的 {@link View}，默认情况下，通过比较 K 线之间的变化：跟随价格的指标与价格趋势一致，因此它们的水平在 1
 * 附近，无论它们测量的是什么。共享方差是两个视图的皮尔逊相关系数平方（R²）；联合共享方差是一个视图在多个视图上进行的最小二乘拟合的R²。
 *
 * <pre>{@code
 * IndicatorRedundancy.Report report = IndicatorRedundancy.of(series)
 *         .add("sma20", new SMAIndicator(close, 20))
 *         .add("stochK14", new StochasticOscillatorKIndicator(series, 14))
 *         .add("willR14", new WilliamsRIndicator(series, 14))
 *         .analyze();
 * report.dropped(); // [willR14]
 *
 * IndicatorRedundancy.SweepReport<Integer> sweep = IndicatorRedundancy.of(series)
 *         .sweep(n -> new SMAIndicator(close, n), IntStream.rangeClosed(2, 100).boxed().toList())
 *         .analyze();
 * sweep.representatives();
 * }</pre>
 *
 * <p>
 * 每次运行都会对系列中一个保留范围内所有的指标进行一次读取，从第一根 K 线开始，直到所有指标都稳定的时候停止，而在任何视图都不明确的 K 线处则停止读取。
 * 数值在 {@code double} 中进行了转换：结果是统计估计值，而拟合运算是在原始数组上进行的。
 * 如果系列的历史记录，或者指标所依赖的另一个系列的历史记录，在读取数值时发生变化，则运行将重试 {@value #MAX_READ_ATTEMPTS}
 * 次，之后会抛出 {@link ConcurrentModificationException} 错误。
 * 一个不跟踪历史修订值（{@link BarSeries#getBarHistoryRevision()} 返回
 * {@code -1}）的序列只能检查其追加和移除操作，因此在不进行运行读取时，它不得替换 K 线、指标、索引和持仓。 在运行期间对 K 线进行编辑（例如
 * {@code Bar#addPrice}）在系列发布新版本之前不会显示，因此这种编辑行为属于超出此保证范围的情况。
 *
 * <p>
 * 实例是一次性使用的构建器，不具备线程安全性；报告是不可更改的。
 *
 * @since 0.30.2
 */
public final class IndicatorRedundancy {

    /** {@link #analyze()} 可以接受的指标数量上限。 */
    public static final int MAX_INDICATORS = 128;

    /** 一次扫描可以接受的最大参数值数量。 */
    public static final int MAX_SWEEP_VALUES = 512;

    /** 默认共享方差阈值，超过此阈值后，指标将变得多余。 */
    public static final double DEFAULT_THRESHOLD = 0.90;

    /** 每个判断结果必须持续相同的默认周期长度。 */
    public static final int DEFAULT_BLOCKS = 4;

    /**
     * 最大数量的周期；每个周期都保存了每对指标之间的相关矩阵。
     */
    public static final int MAX_BLOCKS = 64;

    /** 默认情况下，一个 sweep 的信息必须由其代表者覆盖。 */
    public static final double DEFAULT_COVERAGE = 0.90;

    /**
     * 在得出判决结果之前，一个周期需要保留的最少样本数；较短的周期会导致所有统计数据无法定义，且不会遗漏任何数据。
     */
    public static final int MIN_SAMPLES_PER_BLOCK = 30;

    static final int MAX_READ_ATTEMPTS = 3;

    private static final double PIVOT_TOLERANCE = 1e-12;
    private static final double EXPLANATION_SLACK = 0.01;

    private final BarSeries series;
    private final Map<String, Source> sources = new LinkedHashMap<>();
    private double threshold = DEFAULT_THRESHOLD;
    private int blocks = DEFAULT_BLOCKS;

    private IndicatorRedundancy(BarSeries series) {
        this.series = Objects.requireNonNull(series, "series must not be null");
    }

    /**
     * 开始对基于 {@code series} 构建的指标进行分析。
     *
     * @param series 每个指标所读取的 K 线序列
     * @return 新构建器
     * @throws NullPointerException 如果 {@code series} 为空
     * @since 0.30.2
     */
    public static IndicatorRedundancy of(BarSeries series) {
        return new IndicatorRedundancy(series);
    }

    /**
     * 在 K 线之间的变化上添加指标。优先保留早期添加的指标：如果两个冗余指标，则保留较早的那个。
     *
     * @param name      在报告中使用的唯一、非空白名称
     * @param indicator 基于此分析系列构建的指标。
     * @return 当前构建器
     * @throws NullPointerException     如果参数为空
     * @throws IllegalArgumentException 如果名称为空或已被使用，则指标会读取另一系列数据，或者会添加超过
     *                                  {@value #MAX_INDICATORS} 个指标
     * @since 0.30.2
     */
    public IndicatorRedundancy add(String name, Indicator<Num> indicator) {
        return add(name, indicator, View.CHANGE);
    }

    /**
     * 在给定视图中添加一个指标。
     *
     * @param name      在报告中使用的唯一、非空白名称
     * @param indicator 基于此分析系列构建的指标。
     * @param view      如何比较指标的值
     * @return 当前构建器
     * @throws NullPointerException     如果参数为空
     * @throws IllegalArgumentException 如果名称为空或已被使用，则指标会读取另一系列数据，或者会添加超过
     *                                  {@value #MAX_INDICATORS} 个指标
     * @since 0.30.2
     */
    public IndicatorRedundancy add(String name, Indicator<Num> indicator, View view) {
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(indicator, "indicator must not be null");
        Objects.requireNonNull(view, "view must not be null");
        if (name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (sources.containsKey(name)) {
            throw new IllegalArgumentException("Indicator name already added: " + name);
        }
        requireSameSeries(series, indicator, name);
        if (sources.size() == MAX_INDICATORS) {
            throw new IllegalArgumentException("At most " + MAX_INDICATORS + " indicators can be analyzed at once");
        }
        sources.put(name, new Source(indicator, view));
        return this;
    }

    /**
     * 设置共享方差（R²）的阈值，当该阈值或高于此值时，指标被视为冗余。默认值为 {@value #DEFAULT_THRESHOLD}。
     *
     * @param threshold {@code (0, 1]} 中的值
     * @return 当前构建器
     * @throws IllegalArgumentException 如果 {@code threshold} 不在 {@code (0, 1]} 之外
     * @since 0.30.2
     */
    public IndicatorRedundancy threshold(double threshold) {
        this.threshold = requireShare(threshold, "threshold");
        return this;
    }

    /**
     * 设置样本被划分为多少个连续的周期；只有当阈值在每个周期中都保持不变时，指标才具有冗余性。默认值为 {@value #DEFAULT_BLOCKS}。
     *
     * @param blocks 周期数量，从 1 到 {@value #MAX_BLOCKS}
     * @return 当前构建器
     * @throws IllegalArgumentException 如果 {@code blocks} 超出了该范围
     * @since 0.30.2
     */
    public IndicatorRedundancy blocks(int blocks) {
        if (blocks < 1 || blocks > MAX_BLOCKS) {
            throw new IllegalArgumentException("blocks must be between 1 and " + MAX_BLOCKS);
        }
        this.blocks = blocks;
        return this;
    }

    /**
     * 决定按照指标添加的顺序，哪些指标需要保留：当之前保留的指标在每期至少能解释其方差的阈值时，该指标将被保留。
     *
     * @return 不可更改的报告
     * @throws IllegalStateException           如果没有添加指标
     * @throws ConcurrentModificationException 如果在每次读取过程中系列历史发生变化
     * @since 0.30.2
     */
    public Report analyze() {
        if (sources.isEmpty()) {
            throw new IllegalStateException("Add at least one indicator before analyzing");
        }
        List<String> names = List.copyOf(sources.keySet());
        List<Source> sourceList = List.copyOf(sources.values());
        Samples samples = Samples.read(series, sourceList);
        int count = names.size();
        double[][] whole = samples.correlation(0, samples.size());
        double[][][] periods = samples.periodCorrelations(blocks);
        int[] periodSizes = periods == null ? null : samples.periodSizes(blocks);

        Map<String, Verdict> verdicts = new LinkedHashMap<>();
        List<Integer> kept = new ArrayList<>();
        for (int candidate = 0; candidate < count; candidate++) {
            double shared = jointShare(whole, candidate, kept);
            double worst = worstJointShare(periods, periodSizes, candidate, kept);
            int target = candidate;
            ToDoubleFunction<List<Integer>> periodShare = chosen -> worstJointShare(periods, periodSizes, target,
                    chosen);
            List<Integer> pair = List.of();
            if (Double.isNaN(worst) && periods != null) {
                // 保留的集会饱和一个周期；由于子集搜索会导致过拟合，因此只重新尝试单个预测因子。
                for (int option : kept) {
                    double pairShare = periodShare.applyAsDouble(List.of(option));
                    if (pairShare >= threshold && !(pairShare <= worst)) {
                        worst = pairShare;
                        pair = List.of(option);
                    }
                }
            }
            boolean redundant = !kept.isEmpty() && worst >= threshold;
            List<Integer> explaining = !pair.isEmpty() ? pair
                    : redundant ? explanation(kept, periodShare, threshold)
                            : Double.isNaN(shared) ? List.of()
                                    : explanation(kept, chosen -> jointShare(whole, target, chosen),
                                            shared - EXPLANATION_SLACK);
            List<String> explainedBy = explaining.stream().map(names::get).toList();
            List<Integer> others = new ArrayList<>(count - 1);
            for (int other = 0; other < count; other++) {
                if (other != candidate) {
                    others.add(other);
                }
            }
            double unique = 1d - jointShare(whole, candidate, others);
            verdicts.put(names.get(candidate),
                    new Verdict(names.get(candidate), redundant, shared, worst, explainedBy, unique));
            if (!redundant) {
                kept.add(candidate);
            }
        }

        List<Pair> pairs = new ArrayList<>(count * (count - 1) / 2);
        for (int first = 0; first < count; first++) {
            for (int second = first + 1; second < count; second++) {
                double correlation = whole[first][second];
                double worst = periods == null ? Double.NaN : Double.POSITIVE_INFINITY;
                if (periods != null) {
                    for (double[][] period : periods) {
                        worst = Math.min(worst, square(period[first][second]));
                    }
                }
                pairs.add(new Pair(names.get(first), names.get(second), correlation, square(correlation),
                        Double.isInfinite(worst) ? Double.NaN : worst));
            }
        }
        return new Report(samples.startIndex(), samples.endIndex(), samples.size(), threshold, blocks, verdicts, pairs);
    }

    /**
     * 开始参数扫描：每个值对应一个指标，由 {@code factory} 构建，简化为几个代表其余值的指标。由 {@link #add}
     * 添加的指标不属于参数扫描的一部分。
     *
     * @param factory 为这个系列构建一个参数值的指标。
     * @param values  形成不同的参数值，按顺序排列
     * @param <T>     参数类型，例如 {@code Integer} 或多个参数的记录。
     * @return 扫描构建器
     * @throws NullPointerException     如果参数、值或内置指标为 null
     * @throws IllegalArgumentException 如果 {@code values} 为空、存在重复项或条目数量超过
     *                                  {@value #MAX_SWEEP_VALUES}，或者指标显示的是其他系列，则执行此操作。
     * @since 0.30.2
     */
    public <T> Sweep<T> sweep(Function<? super T, ? extends Indicator<Num>> factory, List<T> values) {
        Objects.requireNonNull(factory, "factory must not be null");
        Objects.requireNonNull(values, "values must not be null");
        if (values.isEmpty()) {
            throw new IllegalArgumentException("values must not be empty");
        }
        if (values.size() > MAX_SWEEP_VALUES) {
            throw new IllegalArgumentException("At most " + MAX_SWEEP_VALUES + " values can be swept at once");
        }
        List<T> copy = List.copyOf(values);
        if (new HashSet<>(copy).size() != copy.size()) {
            throw new IllegalArgumentException("values must be distinct");
        }
        List<Indicator<Num>> indicators = new ArrayList<>(copy.size());
        for (T value : copy) {
            Indicator<Num> indicator = Objects.requireNonNull(factory.apply(value),
                    () -> "factory returned null for " + value);
            requireSameSeries(series, indicator, String.valueOf(value));
            indicators.add(indicator);
        }
        return new Sweep<>(series, copy, indicators);
    }

    private static void requireSameSeries(BarSeries series, Indicator<Num> indicator, String name) {
        if (!IndicatorUtils.isSameSeries(indicator.getBarSeries(), series)) {
            throw new IllegalArgumentException("Indicator " + name + " must be built on the analyzed series");
        }
    }

    private static double requireShare(double value, String label) {
        if (!(value > 0d && value <= 1d)) {
            throw new IllegalArgumentException(label + " must be in (0, 1]");
        }
        return value;
    }

    private static double change(Num current, Num previous) {
        if (!Num.isFinite(current) || !Num.isFinite(previous)) {
            return Double.NaN;
        }
        try {
            return current.minus(previous).doubleValue();
        } catch (ArithmeticException | ClassCastException notRepresentable) {
            try {
                return current.bigDecimalValue().subtract(previous.bigDecimalValue()).doubleValue();
            } catch (ArithmeticException scaleOverflow) {
                return Double.NaN;
            }
        }
    }

    private static double logChange(Num current, Num previous) {
        if (!Num.isFinite(current) || !Num.isFinite(previous) || !current.isPositive() || !previous.isPositive()) {
            return Double.NaN;
        }
        double relative;
        if (current instanceof DecimalNum || previous instanceof DecimalNum) {
            // 由于系列上下文的处理方式可能过于粗糙，因此难以区分较大的波动。
            BigDecimal base = previous.bigDecimalValue();
            try {
                relative = current.bigDecimalValue()
                        .subtract(base, MathContext.DECIMAL128)
                        .divide(base, MathContext.DECIMAL64)
                        .doubleValue();
            } catch (ArithmeticException scaleOverflow) {
                return logRatio(current, previous);
            }
        } else {
            double base = previous.doubleValue();
            relative = (current.doubleValue() - base) / base;
        }
        if (Double.isFinite(relative) && relative > -0.5d && relative < 1d) {
            return Math.log1p(relative);
        }
        return logRatio(current, previous);
    }

    private static double logRatio(Num current, Num previous) {
        if (current instanceof DecimalNum || previous instanceof DecimalNum) {
            BigDecimal numerator = current.bigDecimalValue();
            BigDecimal denominator = previous.bigDecimalValue();
            int numeratorPrecision = numerator.precision();
            int denominatorPrecision = denominator.precision();
            long numeratorExponent = (long) numeratorPrecision - numerator.scale();
            long denominatorExponent = (long) denominatorPrecision - denominator.scale();
            double numeratorMantissa = new BigDecimal(numerator.unscaledValue(), numeratorPrecision).doubleValue();
            double denominatorMantissa = new BigDecimal(denominator.unscaledValue(), denominatorPrecision)
                    .doubleValue();
            return Math.log(numeratorMantissa / denominatorMantissa)
                    + (numeratorExponent - denominatorExponent) * Math.log(10d);
        }
        double numerator = current.doubleValue();
        double denominator = previous.doubleValue();
        double ratio = numerator / denominator;
        return Double.isFinite(ratio) && ratio > 0d ? Math.log(ratio) : Math.log(numerator) - Math.log(denominator);
    }

    private static double square(double value) {
        return value * value;
    }

    // 调整后的R²值：在许多预测因子上拟合的短期数据能够解释噪声。
    private static double worstJointShare(double[][][] periods, int[] periodSizes, int target,
            List<Integer> predictors) {
        if (periods == null) {
            return Double.NaN;
        }
        double worst = Double.POSITIVE_INFINITY;
        for (int period = 0; period < periods.length; period++) {
            Fit fit = fit(periods[period], target, predictors);
            int residualFreedom = periodSizes[period] - fit.rank() - 1;
            if (Double.isNaN(fit.share()) || residualFreedom < 1) {
                return Double.NaN;
            }
            double adjusted = 1d - (1d - fit.share()) * (periodSizes[period] - 1) / residualFreedom;
            worst = Math.min(worst, adjusted);
        }
        return worst;
    }

    private static List<Integer> explanation(List<Integer> kept, ToDoubleFunction<List<Integer>> share, double goal) {
        List<Integer> chosen = new ArrayList<>();
        List<Integer> remaining = new ArrayList<>(kept);
        double reached = 0d;
        while (!remaining.isEmpty() && reached < goal) {
            int best = remaining.get(0);
            double bestShare = Double.NEGATIVE_INFINITY;
            for (int option : remaining) {
                chosen.add(option);
                double candidate = share.applyAsDouble(chosen);
                chosen.remove(chosen.size() - 1);
                if (candidate > bestShare) {
                    best = option;
                    bestShare = candidate;
                }
            }
            chosen.add(best);
            remaining.remove(Integer.valueOf(best));
            reached = bestShare;
        }
        return chosen;
    }

    static double jointShare(double[][] correlation, int target, List<Integer> predictors) {
        return fit(correlation, target, predictors).share();
    }

    private record Fit(double share, int rank) {
    }

    private static Fit fit(double[][] correlation, int target, List<Integer> predictors) {
        if (Double.isNaN(correlation[target][target])) {
            return new Fit(Double.NaN, 0);
        }
        List<Integer> usable = new ArrayList<>(predictors.size());
        for (int predictor : predictors) {
            if (!Double.isNaN(correlation[predictor][predictor])) {
                usable.add(predictor);
            }
        }
        int size = usable.size();
        if (size == 0) {
            return new Fit(0d, 0);
        }
        double[][] system = new double[size][size + 1];
        for (int row = 0; row < size; row++) {
            for (int column = 0; column < size; column++) {
                system[row][column] = correlation[usable.get(row)][usable.get(column)];
            }
            system[row][size] = correlation[usable.get(row)][target];
        }
        Solution solution = solve(system);
        double share = 0d;
        for (int row = 0; row < size; row++) {
            share += solution.coefficients()[row] * correlation[usable.get(row)][target];
        }
        return new Fit(Math.min(1d, Math.max(0d, share)), solution.rank());
    }

    private record Solution(double[] coefficients, int rank) {
    }

    // 共线的预测因子会得到一个零系数：其他因素已经涵盖了它们。
    private static Solution solve(double[][] system) {
        int size = system.length;
        int[] pivotColumnOfRow = new int[size];
        Arrays.fill(pivotColumnOfRow, -1);
        int row = 0;
        for (int column = 0; column < size && row < size; column++) {
            int pivot = row;
            for (int candidate = row + 1; candidate < size; candidate++) {
                if (Math.abs(system[candidate][column]) > Math.abs(system[pivot][column])) {
                    pivot = candidate;
                }
            }
            if (Math.abs(system[pivot][column]) < PIVOT_TOLERANCE) {
                continue;
            }
            double[] swap = system[pivot];
            system[pivot] = system[row];
            system[row] = swap;
            for (int other = 0; other < size; other++) {
                if (other != row && system[other][column] != 0d) {
                    double factor = system[other][column] / system[row][column];
                    for (int k = column; k <= size; k++) {
                        system[other][k] -= factor * system[row][k];
                    }
                }
            }
            pivotColumnOfRow[row] = column;
            row++;
        }
        double[] coefficients = new double[size];
        for (int r = 0; r < row; r++) {
            int column = pivotColumnOfRow[r];
            coefficients[column] = system[r][size] / system[r][column];
        }
        return new Solution(coefficients, row);
    }

    /**
     * 如何对比指标的值。
     *
     * @since 0.30.2
     */
    public enum View {
        /** 相邻两根 K 线上的指标值之差。这是默认方式，适用于任意指标。 */
        CHANGE,
        /**
         * K 线之间的自然对数比率，包括 {@code double} 范围之外的有限正小数值。对于非正值，该指标未定义。
         */
        LOG_CHANGE,
        /** 这些值本身；仅对没有趋势的指标有意义。 */
        LEVEL
    }

    /**
     * 某个指标的评估结果
     *
     * @param name                      指标名称
     * @param redundant                 这些指标在每一个时期是否至少能够解释出该阈值
     * @param sharedVariance            整个样本中的R²值，由之前保留的指标所解释；当未定义时，取值为 {@code NaN}
     * @param worstPeriodSharedVariance 它们每周期最低的解释比率，根据保留的指标数量进行调整； {@code NaN}
     *                                  当未定义或某个时期样本数量不足以满足多个指标的需求时
     * @param explainedBy               之前保留了指标，首先进行大量解释，并热情地补充：对于那些在每个周期都未能达到阈值的冗余指标，则继续保留它们，否则则将其几乎全部替换为
     *                                  {@code sharedVariance}
     * @param uniqueShare               其波动率的占比是其他分析指标无法解释的；{@code NaN} 在未定义时
     * @since 0.30.2
     */
    public record Verdict(String name, boolean redundant, double sharedVariance, double worstPeriodSharedVariance,
            List<String> explainedBy, double uniqueShare) {

        /**
         * 规范构造方法
         */
        public Verdict {
            Objects.requireNonNull(name, "name must not be null");
            explainedBy = List.copyOf(explainedBy);
        }
    }

    /**
     * 两个指标之间的共享比例是多少。
     *
     * @param first                     第一个指标的名称
     * @param second                    第二个指标的名称
     * @param correlation               他们观点的整体样本皮尔森相关系数
     * @param sharedVariance            {@code correlation} 的平方
     * @param worstPeriodSharedVariance 每周期最低的共享方差
     * @since 0.30.2
     */
    public record Pair(String first, String second, double correlation, double sharedVariance,
            double worstPeriodSharedVariance) {
    }

    /**
     * {@link IndicatorRedundancy#analyze()} 的结果
     *
     * @since 0.30.2
     */
    public static final class Report {

        private final int startIndex;
        private final int endIndex;
        private final int sampleCount;
        private final double threshold;
        private final int blocks;
        private final Map<String, Verdict> verdicts;
        private final List<Pair> pairs;

        private Report(int startIndex, int endIndex, int sampleCount, double threshold, int blocks,
                Map<String, Verdict> verdicts, List<Pair> pairs) {
            this.startIndex = startIndex;
            this.endIndex = endIndex;
            this.sampleCount = sampleCount;
            this.threshold = threshold;
            this.blocks = blocks;
            this.verdicts = Collections.unmodifiableMap(new LinkedHashMap<>(verdicts));
            this.pairs = List
                    .copyOf(pairs.stream()
                            .sorted(Comparator.comparingDouble(
                                    (Pair pair) -> Double.isNaN(pair.sharedVariance()) ? -1d : pair.sharedVariance())
                                    .reversed())
                            .toList());
        }

        /**
         * @return 需要保留的指标名称，按照添加的顺序排列
         * @since 0.30.2
         */
        public List<String> kept() {
            return verdicts.values().stream().filter(verdict -> !verdict.redundant()).map(Verdict::name).toList();
        }

        /**
         * @return 多余指标的名称，按照添加的顺序排列
         * @since 0.30.2
         */
        public List<String> dropped() {
            return verdicts.values().stream().filter(Verdict::redundant).map(Verdict::name).toList();
        }

        /**
         * @return 按照指标添加的顺序，对每一个判断结果进行处理。
         * @since 0.30.2
         */
        public List<Verdict> verdicts() {
            return List.copyOf(verdicts.values());
        }

        /**
         * @param name 已分析的指标名称
         * @return 该指标的具体评估结果
         * @throws IllegalArgumentException 如果没有名为该指标的指标
         * @since 0.30.2
         */
        public Verdict explain(String name) {
            Verdict verdict = verdicts.get(name);
            if (verdict == null) {
                throw new IllegalArgumentException("No analyzed indicator named " + name);
            }
            return verdict;
        }

        /**
         * @param name 已分析的指标名称
         * @return 其方差中其他分析指标无法解释的部分
         * @throws IllegalArgumentException 如果没有名为该指标的指标
         * @since 0.30.2
         */
        public double uniqueShare(String name) {
            return explain(name).uniqueShare();
        }

        /**
         * @param first  已分析的指标名称
         * @param second 另一个被分析的指标名称
         * @return 他们共同的波动幅度，以 {@code first} 为第一个数值记录
         * @throws IllegalArgumentException 如果名称未知或两者相等
         * @since 0.30.2
         */
        public Pair pair(String first, String second) {
            explain(first);
            explain(second);
            if (first.equals(second)) {
                throw new IllegalArgumentException("A pair needs two different indicators");
            }
            for (Pair pair : pairs) {
                if (pair.first().equals(first) && pair.second().equals(second)) {
                    return pair;
                }
                if (pair.first().equals(second) && pair.second().equals(first)) {
                    return new Pair(first, second, pair.correlation(), pair.sharedVariance(),
                            pair.worstPeriodSharedVariance());
                }
            }
            throw new IllegalStateException("Missing pair " + first + "/" + second);
        }

        /**
         * @return 每对数据，按最高共享方差排序
         * @since 0.30.2
         */
        public List<Pair> pairs() {
            return pairs;
        }

        /**
         * @return 第一个被比较的值所在的 K 线，如果没有样本的话，就是 {@code -1}
         * @since 0.30.2
         */
        public int startIndex() {
            return startIndex;
        }

        /**
         * @return 最后读取的 K 线索引，无样本时为 {@code -1}
         * @since 0.30.2
         */
        public int endIndex() {
            return endIndex;
        }

        /**
         * @return 每个视图被定义的 K 线数量。
         * @since 0.30.2
         */
        public int sampleCount() {
            return sampleCount;
        }

        /**
         * @return 使用的共享方差阈值。
         * @since 0.30.2
         */
        public double threshold() {
            return threshold;
        }

        /**
         * @return 每个判断必须持续的周期数
         * @since 0.30.2
         */
        public int blocks() {
            return blocks;
        }

        @Override
        public String toString() {
            StringBuilder text = new StringBuilder("IndicatorRedundancy.Report{samples=").append(sampleCount)
                    .append(", threshold=")
                    .append(threshold)
                    .append(", kept=")
                    .append(kept());
            for (Verdict verdict : verdicts.values()) {
                if (verdict.redundant()) {
                    text.append(", ")
                            .append(verdict.name())
                            .append(String.format(" explained by %s (shared %.3f)", verdict.explainedBy(),
                                    verdict.sharedVariance()));
                }
            }
            return text.append('}').toString();
        }
    }

    /**
     * 参数扫描的构建工具；参见 {@link IndicatorRedundancy#sweep(Function, List)}。
     *
     * @param <T> 参数类型
     * @since 0.30.2
     */
    public static final class Sweep<T> {

        private final BarSeries series;
        private final List<T> values;
        private final List<Indicator<Num>> indicators;
        private View view = View.CHANGE;
        private double coverage = DEFAULT_COVERAGE;
        private boolean coverageSet;
        private double minimumShare = Double.NaN;

        private Sweep(BarSeries series, List<T> values, List<Indicator<Num>> indicators) {
            this.series = series;
            this.values = values;
            this.indicators = indicators;
        }

        /**
         * 设置如何比较被扫描的指标。默认值为 {@link View#CHANGE}。
         *
         * @param view 视图
         * @return 当前构建器
         * @since 0.30.2
         */
        public Sweep<T> view(View view) {
            this.view = Objects.requireNonNull(view, "view must not be null");
            return this;
        }

        /**
         * 根据值进行排名，每次选择都会增加平均最佳共享方差，并保留达到 {@code coverage} 的最短前缀。排名并不保证是达到该值的最小集合。默认为
         * {@value IndicatorRedundancy#DEFAULT_COVERAGE}。
         *
         * @param coverage {@code (0, 1]} 中的目标
         * @return 当前构建器
         * @throws IllegalArgumentException 如果 {@code coverage} 不在 {@code (0, 1]} 之外
         * @throws IllegalStateException    如果设置了 {@link #minimumShare(double)}
         * @since 0.30.2
         */
        public Sweep<T> coverage(double coverage) {
            if (!Double.isNaN(minimumShare)) {
                throw new IllegalStateException("Choose coverage or minimumShare, not both");
            }
            this.coverage = requireShare(coverage, "coverage");
            this.coverageSet = true;
            return this;
        }

        /**
         * 将给定顺序中的数值分割成连续的区间，每个区间内的每个数值至少与相邻的其他数值相差
         * {@code minimumShare}，并用其最中心的值来表示每个区间。
         *
         * @param minimumShare {@code (0, 1]} 中的共享方差
         * @return 当前构建器
         * @throws IllegalArgumentException 如果 {@code minimumShare} 不在 {@code (0, 1]} 之外
         * @throws IllegalStateException    如果设置了 {@link #coverage(double)}
         * @since 0.30.2
         */
        public Sweep<T> minimumShare(double minimumShare) {
            if (coverageSet) {
                throw new IllegalStateException("Choose coverage or minimumShare, not both");
            }
            this.minimumShare = requireShare(minimumShare, "minimumShare");
            return this;
        }

        /**
         * 执行减少操作。
         *
         * @return 不可更改的报告
         * @throws ConcurrentModificationException 如果在每次读取过程中系列历史发生变化
         * @since 0.30.2
         */
        public SweepReport<T> analyze() {
            List<Source> sources = indicators.stream().map(indicator -> new Source(indicator, view)).toList();
            Samples samples = Samples.read(series, sources);
            int count = values.size();
            double[][] share = new double[count][count];
            double[][] reported = new double[count][count];
            boolean defined = samples.size() >= MIN_SAMPLES_PER_BLOCK;
            if (defined) {
                double[][] correlation = samples.correlation(0, samples.size());
                for (int first = 0; first < count; first++) {
                    for (int second = 0; second < count; second++) {
                        double value = square(correlation[first][second]);
                        reported[first][second] = value;
                        share[first][second] = first == second ? 1d : Double.isNaN(value) ? 0d : value;
                    }
                }
            } else {
                for (int row = 0; row < count; row++) {
                    Arrays.fill(share[row], Double.NaN);
                    Arrays.fill(reported[row], Double.NaN);
                }
            }

            List<Double> curve = new ArrayList<>();
            int[] owner;
            if (!defined) {
                owner = new int[count];
                for (int index = 0; index < count; index++) {
                    owner[index] = index;
                }
            } else if (Double.isNaN(minimumShare)) {
                List<Integer> greedy = greedyCover(share, curve);
                int needed = 1;
                while (needed < curve.size() && curve.get(needed - 1) < coverage) {
                    needed++;
                }
                owner = nearestOwners(share, greedy.subList(0, needed));
            } else {
                greedyCover(share, curve);
                owner = bandOwners(share, minimumShare);
            }
            List<Integer> representatives = Arrays.stream(owner).distinct().sorted().boxed().toList();
            List<Group<T>> groups = new ArrayList<>();
            double total = 0d;
            for (int representative : representatives) {
                List<T> members = new ArrayList<>();
                double weakest = 1d;
                for (int index = 0; index < count; index++) {
                    if (owner[index] == representative) {
                        members.add(values.get(index));
                        weakest = Math.min(weakest, reported[representative][index]);
                        total += share[representative][index];
                    }
                }
                groups.add(new Group<>(values.get(representative), members, defined ? weakest : Double.NaN));
            }
            double achieved = defined ? total / count : Double.NaN;
            return new SweepReport<>(samples.startIndex(), samples.endIndex(), samples.size(), values, reported, groups,
                    achieved, curve);
        }

        private static List<Integer> greedyCover(double[][] share, List<Double> curve) {
            int count = share.length;
            double[] best = new double[count];
            boolean[] chosen = new boolean[count];
            List<Integer> order = new ArrayList<>();
            double covered = 0d;
            while (order.size() < count && covered < 1d) {
                int pick = -1;
                double pickTotal = -1d;
                for (int candidate = 0; candidate < count; candidate++) {
                    if (chosen[candidate]) {
                        continue;
                    }
                    double total = 0d;
                    for (int index = 0; index < count; index++) {
                        total += Math.max(best[index], share[candidate][index]);
                    }
                    if (total > pickTotal) {
                        pick = candidate;
                        pickTotal = total;
                    }
                }
                chosen[pick] = true;
                order.add(pick);
                for (int index = 0; index < count; index++) {
                    best[index] = Math.max(best[index], share[pick][index]);
                }
                covered = pickTotal / count;
                curve.add(covered);
            }
            return order;
        }

        private static int[] nearestOwners(double[][] share, List<Integer> representatives) {
            int[] owner = new int[share.length];
            for (int index = 0; index < share.length; index++) {
                int best = representatives.get(0);
                for (int representative : representatives) {
                    if (representative == index) {
                        best = representative;
                        break;
                    }
                    if (share[representative][index] > share[best][index]) {
                        best = representative;
                    }
                }
                owner[index] = best;
            }
            return owner;
        }

        private static int[] bandOwners(double[][] share, double minimumShare) {
            int count = share.length;
            int[] owner = new int[count];
            int start = 0;
            while (start < count) {
                int end = start;
                while (end + 1 < count && fitsBand(share, start, end + 1, minimumShare)) {
                    end++;
                }
                int center = start;
                double centerWorst = -1d;
                for (int candidate = start; candidate <= end; candidate++) {
                    double worst = 1d;
                    for (int member = start; member <= end; member++) {
                        worst = Math.min(worst, share[candidate][member]);
                    }
                    if (worst > centerWorst) {
                        center = candidate;
                        centerWorst = worst;
                    }
                }
                Arrays.fill(owner, start, end + 1, center);
                start = end + 1;
            }
            return owner;
        }

        private static boolean fitsBand(double[][] share, int start, int added, double minimumShare) {
            for (int member = start; member < added; member++) {
                if (share[member][added] < minimumShare) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * 代表性的参数值及其在其中的含义。
     *
     * @param representative 需要回测的值。
     * @param members        其代表的值，包括该值本身，按扫描顺序排列。
     * @param minimumShare   代表者与成员之间的最低共享方差；当未定义时，{@code NaN}
     * @param <T>            参数类型
     * @since 0.30.2
     */
    public record Group<T>(T representative, List<T> members, double minimumShare) {

        /**
         * 规范构造方法
         */
        public Group {
            Objects.requireNonNull(representative, "representative must not be null");
            members = List.copyOf(members);
        }
    }

    /**
     * {@link Sweep#analyze()} 的结果
     *
     * @param <T> 参数类型
     * @since 0.30.2
     */
    public static final class SweepReport<T> {

        private final int startIndex;
        private final int endIndex;
        private final int sampleCount;
        private final List<T> values;
        private final Map<T, Integer> positions;
        private final double[][] share;
        private final List<Group<T>> groups;
        private final double coverage;
        private final List<Double> coverageCurve;

        private SweepReport(int startIndex, int endIndex, int sampleCount, List<T> values, double[][] share,
                List<Group<T>> groups, double coverage, List<Double> coverageCurve) {
            this.startIndex = startIndex;
            this.endIndex = endIndex;
            this.sampleCount = sampleCount;
            this.values = List.copyOf(values);
            this.positions = new LinkedHashMap<>();
            for (int index = 0; index < values.size(); index++) {
                positions.put(values.get(index), index);
            }
            this.share = share;
            this.groups = List.copyOf(groups);
            this.coverage = coverage;
            this.coverageCurve = List.copyOf(coverageCurve);
        }

        /**
         * @return 用于回测的值，按扫描顺序
         * @since 0.30.2
         */
        public List<T> representatives() {
            return groups.stream().map(Group::representative).toList();
        }

        /**
         * @param value 扫描值
         * @return 代表该指标的角色。
         * @throws IllegalArgumentException 如果 {@code value} 未被清除
         * @since 0.30.2
         */
        public T representativeOf(T value) {
            position(value);
            for (Group<T> group : groups) {
                if (group.members().contains(value)) {
                    return group.representative();
                }
            }
            throw new IllegalStateException("Unassigned value " + value);
        }

        /**
         * @return 每位代表者都代表着其所代表的数值，按扫描顺序排列。
         * @since 0.30.2
         */
        public List<Group<T>> groups() {
            return groups;
        }

        /**
         * @param first  扫描值
         * @param second 另一个已扫描的值
         * @return 它们的共享方差；{@code NaN} 表示未定义的情况
         * @throws IllegalArgumentException 如果某个值未被清除
         * @since 0.30.2
         */
        public double sharedVariance(T first, T second) {
            return share[position(first)][position(second)];
        }

        /**
         * @return 与其代表值相比，每個扫描值的平均共享方差；当样本数量太少时，结果为 {@code NaN}
         * @since 0.30.2
         */
        public double coverage() {
            return coverage;
        }

        /**
         * 通过精心挑选的最佳 1、2、3……等代表来覆盖所有领域，直至实现全面覆盖。利用这一方法，可以了解在何处停止添加回测部分。
         *
         * @return 代表人数与覆盖范围的对应关系，第一个代表条目；当样本数量不足时，该字段为空。
         * @since 0.30.2
         */
        public List<Double> coverageCurve() {
            return coverageCurve;
        }

        /**
         * @return 按扫描顺序的每个扫描值
         * @since 0.30.2
         */
        public List<T> values() {
            return values;
        }

        /**
         * @return 第一个被比较的值所在的 K 线，如果没有样本的话，就是 {@code -1}
         * @since 0.30.2
         */
        public int startIndex() {
            return startIndex;
        }

        /**
         * @return 最后读取的 K 线索引，无样本时为 {@code -1}
         * @since 0.30.2
         */
        public int endIndex() {
            return endIndex;
        }

        /**
         * @return 每个扫描视图被定义的 K 线数量
         * @since 0.30.2
         */
        public int sampleCount() {
            return sampleCount;
        }

        private int position(T value) {
            Integer position = positions.get(value);
            if (position == null) {
                throw new IllegalArgumentException("Value was not swept: " + value);
            }
            return position;
        }

        @Override
        public String toString() {
            return String.format("IndicatorRedundancy.SweepReport{samples=%d, representatives=%s, coverage=%.3f}",
                    sampleCount, representatives(), coverage);
        }
    }

    private record Source(Indicator<Num> indicator, View view) {
    }

    private record Bounds(int begin, int end, long revision) {

        static List<Bounds> capture(List<BarSeries> series) {
            List<Bounds> bounds = new ArrayList<>(series.size());
            for (BarSeries each : series) {
                bounds.add(each.withReadLock(
                        () -> new Bounds(each.getBeginIndex(), each.getEndIndex(), each.getBarHistoryRevision())));
            }
            return bounds;
        }

        // 一次迁移将窗口化的源重新锚定在新的头部，因此可能会导致
        // 读取失败；无法简单追加。
        static boolean extended(List<Bounds> before, List<Bounds> after) {
            for (int i = 0; i < before.size(); i++) {
                Bounds was = before.get(i);
                Bounds now = after.get(i);
                if (now.revision() != was.revision() || now.begin() != was.begin() || now.end() < was.end()) {
                    return false;
                }
            }
            return true;
        }
    }

    private record Samples(int startIndex, int endIndex, double[][] columns) {

        int size() {
            return columns.length == 0 ? 0 : columns[0].length;
        }

        static Samples read(BarSeries series, List<Source> sources) {
            List<BarSeries> observed = new ArrayList<>(List.of(series));
            int[][] sourceSeries = new int[sources.size()][];
            for (int source = 0; source < sources.size(); source++) {
                sourceSeries[source] = observeSeries(sources.get(source).indicator(), observed);
            }
            for (int attempt = 0; attempt < MAX_READ_ATTEMPTS; attempt++) {
                List<Bounds> before = Bounds.capture(observed);
                Samples samples;
                try {
                    samples = readWithin(before, sources, sourceSeries);
                } catch (TransientValueException transientRead) {
                    continue;
                } catch (RuntimeException failure) {
                    if (Bounds.extended(before, Bounds.capture(observed))) {
                        throw failure;
                    }
                    continue;
                }
                // 即使是简单的追加操作，也能移动末端锚定的窗口，比如趋势线。
                if (before.equals(Bounds.capture(observed))) {
                    return samples;
                }
            }
            throw new ConcurrentModificationException("Bar series '" + series.getName() + "' changed during each of "
                    + MAX_READ_ATTEMPTS + " attempts to read a consistent history");
        }

        // 在指标的图表中添加该系列数据，并将它们返回到相应的位置。
        private static int[] observeSeries(Indicator<Num> root, List<BarSeries> observed) {
            Set<Integer> positions = new TreeSet<>();
            Set<Indicator<?>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            Deque<Indicator<?>> pending = new ArrayDeque<>(List.of(root));
            while (!pending.isEmpty()) {
                Indicator<?> indicator = pending.removeLast();
                if (!visited.add(indicator)) {
                    continue;
                }
                BarSeries dependencySeries = indicator.getBarSeries();
                if (dependencySeries != null) {
                    int position = 0;
                    while (position < observed.size()
                            && !IndicatorUtils.isSameSeries(observed.get(position), dependencySeries)) {
                        position++;
                    }
                    if (position == observed.size()) {
                        observed.add(dependencySeries);
                    }
                    positions.add(position);
                }
                pending.addAll(indicator.getDependencies());
            }
            return positions.stream().mapToInt(Integer::intValue).toArray();
        }

        private static Samples readWithin(List<Bounds> bounds, List<Source> sources, int[][] sourceSeries) {
            int count = sources.size();
            int end = Integer.MAX_VALUE;
            long first = 0L;
            for (Bounds each : bounds) {
                end = Math.min(end, each.end());
                first = Math.max(first, each.begin());
            }
            // 每个数据源从其自身的图表中开始升温。
            for (int column = 0; column < count; column++) {
                Source source = sources.get(column);
                long begin = 0L;
                for (int position : sourceSeries[column]) {
                    begin = Math.max(begin, bounds.get(position).begin());
                }
                long lag = source.view() == View.LEVEL ? 0L : 1L;
                first = Math.max(first, begin + source.indicator().getCountOfUnstableBars() + lag);
            }
            if (end < 0 || first > end) {
                return new Samples(-1, -1, new double[count][0]);
            }
            int start = (int) first;
            int length = end - start + 1;
            double[][] raw = new double[count][length];
            boolean[] valid = new boolean[length];
            Arrays.fill(valid, true);
            for (int column = 0; column < count; column++) {
                Source source = sources.get(column);
                Indicator<Num> indicator = source.indicator();
                Num previous = source.view() == View.LEVEL ? null
                        : CachedIndicator.readNonTransient(indicator::getValue, start - 1);
                for (int row = 0; row < length; row++) {
                    Num current = CachedIndicator.readNonTransient(indicator::getValue, start + row);
                    double value = switch (source.view()) {
                    case CHANGE -> change(current, previous);
                    case LOG_CHANGE -> logChange(current, previous);
                    case LEVEL -> current.doubleValue();
                    };
                    raw[column][row] = value;
                    if (!Double.isFinite(value)) {
                        valid[row] = false;
                    }
                    previous = current;
                }
            }
            int kept = 0;
            int firstValid = -1;
            for (int row = 0; row < length; row++) {
                if (valid[row]) {
                    firstValid = firstValid < 0 ? start + row : firstValid;
                    kept++;
                }
            }
            if (kept == 0) {
                return new Samples(-1, -1, new double[count][0]);
            }
            double[][] columns = new double[count][kept];
            for (int column = 0; column < count; column++) {
                int target = 0;
                for (int row = 0; row < length; row++) {
                    if (valid[row]) {
                        columns[column][target++] = raw[column][row];
                    }
                }
            }
            return new Samples(firstValid, end, columns);
        }

        int[] periodSizes(int blocks) {
            int size = size();
            int[] sizes = new int[blocks];
            for (int block = 0; block < blocks; block++) {
                sizes[block] = (int) ((long) size * (block + 1) / blocks) - (int) ((long) size * block / blocks);
            }
            return sizes;
        }

        double[][][] periodCorrelations(int blocks) {
            int size = size();
            if (size / blocks < MIN_SAMPLES_PER_BLOCK) {
                return null;
            }
            double[][][] periods = new double[blocks][][];
            for (int block = 0; block < blocks; block++) {
                int from = (int) ((long) size * block / blocks);
                int to = (int) ((long) size * (block + 1) / blocks);
                periods[block] = correlation(from, to);
            }
            return periods;
        }

        double[][] correlation(int from, int to) {
            int count = columns.length;
            double[][] result = new double[count][count];
            if (to - from < MIN_SAMPLES_PER_BLOCK) {
                for (double[] row : result) {
                    Arrays.fill(row, Double.NaN);
                }
                return result;
            }
            double[][] centered = new double[count][to - from];
            double[] spread = new double[count];
            for (int column = 0; column < count; column++) {
                // 与第一个值相比，小幅波动围绕一个较大的水平保持稳定。
                // 并且一列是固定的；缩放时其平方值保持有限。在相反的两极之间的偏移量会溢出，因此这些列会先进行缩放。
                double[] values = columns[column];
                double anchor = values[from];
                double scale = 0d;
                for (int row = from; row < to; row++) {
                    scale = Math.max(scale, Math.abs(values[row] - anchor));
                }
                boolean offsetsFinite = Double.isFinite(scale);
                if (!offsetsFinite) {
                    scale = 0d;
                    for (int row = from; row < to; row++) {
                        scale = Math.max(scale, Math.abs(values[row]));
                    }
                }
                // 一个 2 的幂次能够恰好整除数据，同时使相邻样本保持不同。
                scale = scale == 0d ? 1d : Math.scalb(1d, Math.getExponent(scale));
                double[] offsets = centered[column];
                double sum = 0d;
                for (int row = from; row < to; row++) {
                    double offset = offsetsFinite ? (values[row] - anchor) / scale
                            : values[row] / scale - anchor / scale;
                    offsets[row - from] = offset;
                    sum += offset;
                }
                double meanOffset = sum / (to - from);
                double squares = 0d;
                for (int row = 0; row < offsets.length; row++) {
                    double deviation = offsets[row] - meanOffset;
                    offsets[row] = deviation;
                    squares += deviation * deviation;
                }
                spread[column] = Math.sqrt(squares);
            }
            for (int first = 0; first < count; first++) {
                for (int second = first; second < count; second++) {
                    double value;
                    if (!(spread[first] > 0d) || !(spread[second] > 0d)) {
                        value = Double.NaN;
                    } else if (first == second || Arrays.equals(centered[first], centered[second])) {
                        value = 1d;
                    } else if (opposite(centered[first], centered[second])) {
                        value = -1d;
                    } else {
                        double products = 0d;
                        double[] left = centered[first];
                        double[] right = centered[second];
                        for (int row = 0; row < left.length; row++) {
                            products += left[row] * right[row];
                        }
                        value = Math.max(-1d, Math.min(1d, products / spread[first] / spread[second]));
                    }
                    result[first][second] = value;
                    result[second][first] = value;
                }
            }
            return result;
        }

        private static boolean opposite(double[] left, double[] right) {
            for (int row = 0; row < left.length; row++) {
                if (left[row] != -right[row]) {
                    return false;
                }
            }
            return true;
        }
    }
}
