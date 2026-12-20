/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 滚动领先/滞后相关性指标：在评估的索引上扫描一个包含的滞后范围，并报告选定的相关性，同时提供完整的 {@link Profile} 诊断视图。
 *
 * <p>
 * 每个滞后值都是根据 {@link LaggedCorrelationIndicator} 的精确窗口语义进行评估的：{@code barCount}
 * 对齐的样本在评估的索引处结束，而第一个指标则随着滞后值而移动。
 * 如果某个滞后没有足够的历史数据，或者其窗口内没有变化，那么该滞后在报告中会被标记为“未定义”，而不是默默地减少其样本数量。因此，所有已定义的滞后都会在大小相同的窗口中进行比较。
 * </p>
 *
 * <p>
 * 符号约定与 {@link LaggedCorrelationIndicator}
 * 一致：正滞后表示第一个指标领先于第二个指标，负滞后则表示第二个指标领先于第一个指标。 计算结果始终只显示到评估的索引位。
 * {@code getValue(index)} 保持为
 * {@code NaN}，直到整个配置的时间延迟范围达到其最慢的预热边界（即使内部延迟已经定义），并且当范围内没有延迟时，它也变为
 * {@code NaN}；否则，它就是所选延迟下的相关性。 预热边界与保留的序列头相对：当历史数据被丢弃后，不稳定期的 K
 * 线数量的计数将从保留的起始索引重新开始，因此那些原本会显示为“下降条”的窗口将保持未定义状态。 {@code getProfile(index)}
 * 重新扫描该索引的完整轮廓。
 *
 * <p>
 * {@code L = maximumLag - minimumLag + 1} 延迟的复杂性为 {@code O(L * barCount)}
 * 时间，每延迟的 {@code O(barCount)} 内存； 不会为每个指标创建缓存数据，而是在每次访问时重新计算该指标，而不是将其缓存起来。
 * </p>
 *
 * @since 0.24.2
 */
public final class LeadLagCorrelationIndicator extends CachedIndicator<Num> {

    /**
     * 单个配置文件可以扫描的最大延迟数。保护配置文件分配和 {@code O(L * barCount)}
     * 扫描，防止因整数溢出和内存耗尽导致敌对延迟范围的影响。
     */
    static final long MAX_PROFILE_LAGS = 1_000_000L;

    private final Indicator<Num> first;
    private final Indicator<Num> second;
    private final int barCount;
    private final int minimumLag;
    private final int maximumLag;
    private final LagSelectionPolicy selectionPolicy;

    /**
     * 构造方法。
     *
     * @param first           第一个数字指标
     * @param second          第二个数字指标
     * @param barCount        所有延迟器共享的对齐窗口长度至少为 2
     * @param minimumLag      包含性的较低延迟界限
     * @param maximumLag      包含性的上界限制，至少为 {@code minimumLag}
     * @param selectionPolicy 选择 {@code bestLags} 的政策
     * @throws IllegalArgumentException 如果
     *                                  {@code barCount < 2}、{@code minimumLag > maximumLag}，滞后限制过大，无法安全索引，滞后范围超过配置文件容量保护，或者指标使用不同的序列
     * @throws NullPointerException     如果指标或政策为空
     * @since 0.24.2
     */
    public LeadLagCorrelationIndicator(Indicator<Num> first, Indicator<Num> second, int barCount, int minimumLag,
            int maximumLag, LagSelectionPolicy selectionPolicy) {
        super(first, second);
        IndicatorUtils.requireSameSeries(first, second);
        this.first = first;
        this.second = second;
        this.barCount = CorrelationWindowSupport.validateBarCount(barCount);
        if (minimumLag > maximumLag) {
            throw new IllegalArgumentException("minimumLag must be <= maximumLag");
        }
        CorrelationWindowSupport.validateLag(minimumLag, this.barCount);
        CorrelationWindowSupport.validateLag(maximumLag, this.barCount);
        if ((long) maximumLag - minimumLag + 1L > MAX_PROFILE_LAGS) {
            throw new IllegalArgumentException("lag range is too large (at most " + MAX_PROFILE_LAGS + " lags)");
        }
        this.minimumLag = minimumLag;
        this.maximumLag = maximumLag;
        this.selectionPolicy = Objects.requireNonNull(selectionPolicy, "selectionPolicy");
    }

    /**
     * 具有对称滞后范围的便利构造方法 {@code [-maximumLag, maximumLag]}。
     *
     * @param first           第一个数字指标
     * @param second          第二个数字指标
     * @param barCount        所有延迟器共享的对齐窗口长度至少为 2
     * @param maximumLag      对称滞后范围的包含性绝对界限
     * @param selectionPolicy 选择 {@code bestLags} 的政策
     * @throws IllegalArgumentException 如果
     *                                  {@code barCount < 2}，滞后限制过大，无法安全索引，滞后范围超过配置文件容量保护，或者指标使用不同的序列
     * @throws NullPointerException     如果指标或政策为空
     * @since 0.24.2
     */
    public LeadLagCorrelationIndicator(Indicator<Num> first, Indicator<Num> second, int barCount, int maximumLag,
            LagSelectionPolicy selectionPolicy) {
        this(first, second, barCount, -maximumLag, maximumLag, selectionPolicy);
    }

    /**
     * @param index 评估指标
     * @return 在选定的滞后时间点的相关性，或者在那个索引上没有定义滞后时间时，为 {@code NaN}
     */
    @Override
    protected Num calculate(int index) {
        // 不稳定的 K 线边界是相对于保留的序列头部而言的，所以
        // 绝对索引需要开始索引的偏移量；长整型运算在整数范围的极端情况下确保比较不会溢出，并采用精确的（未缩小的）边界，因此饱和的已发布计数永远不会使无法到达的预热边界看起来是完整的。
        if ((long) index < (long) getBarSeries().getBeginIndex() + exactUnstableBars()) {
            return NaN.NaN;
        }
        return scanProfile(index).selectedCorrelation();
    }

    /**
     * 以下边界以下，范围中的滞后无法形成完整的窗口：整个范围内滞后最严重的不稳定 K 线边界。该边界以下，每个滞后的未定义点仍会被保留。
     *
     * <p>
     * 当精确边界超过 {@code Integer.MAX_VALUE} 时，已发布的计数在 {@code Integer.MAX_VALUE}
     * 处达到饱和；可用性保护在内部使用精确的长边界，因此饱和状态不会使无法到达的预热边界看起来可访问。
     * </p>
     *
     * @return 不稳定期的 K 线数量
     */
    @Override
    public int getCountOfUnstableBars() {
        return CorrelationWindowSupport.clampUnstableBars(exactUnstableBars());
    }

    /**
     * 在整个配置的滞后范围内，相对于保留的序列头部，最糟糕的未锁定不稳定 K 线的精确边界。
     */
    private long exactUnstableBars() {
        // 最差的延迟是 maximumLag，针对第一个指标的偏移
        // minimumLag 用于第二个指标的偏移量；长整型数字能够防止整数范围的溢出问题。
        long firstUnstable = (long) first.getCountOfUnstableBars() + Math.max((long) maximumLag, 0L);
        long secondUnstable = (long) second.getCountOfUnstableBars() + Math.max(-(long) minimumLag, 0L);
        return Math.max(firstUnstable, secondUnstable) + (long) barCount - 1L;
    }

    /**
     * 在给定索引处重新扫描整个相关性曲线。
     *
     * <p>
     * 该配置文件没有缓存：每次调用都会重新执行 {@code O(L * barCount)} 扫描，因此调用方应避免在热点路径上重复访问配置文件。
     * {@link #getValue(int)} 拥有相同的扫描结果，是缓存的访问器。
     * </p>
     *
     * @param index 评估指标，在系列中
     * @return 不可更改的配置文件，升序延迟顺序中，每延迟一个点为一个条目
     * @throws IllegalArgumentException 如果 {@code index} 不在该序列之外
     * @since 0.24.2
     */
    public Profile getProfile(int index) {
        if (getBarSeries().isEmpty() || index < getBarSeries().getBeginIndex()
                || index > getBarSeries().getEndIndex()) {
            throw new IllegalArgumentException("index must be within the series");
        }
        return scanProfile(index);
    }

    private Profile scanProfile(int index) {
        NumFactory numFactory = getBarSeries().numFactory();
        List<Point> points = new ArrayList<>(maximumLag - minimumLag + 1);
        Num bestScore = null;
        // 使用 long 计数器，避免扫描到 int 取值范围的两端时发生溢出。
        // 每个滞后期仍须单独校验，确保其在允许范围内。
        for (long lag = minimumLag; lag <= maximumLag; lag++) {
            int lagIndex = (int) lag;
            Point point = lagPoint(first, second, index, barCount, lagIndex, numFactory,
                    getBarSeries().getBeginIndex());
            points.add(point);
            if (point.isDefined()) {
                Num score = selectionScore(point.correlation(), selectionPolicy);
                if (bestScore == null || score.compareTo(bestScore) > 0) {
                    bestScore = score;
                }
            }
        }

        List<Integer> bestLags = new ArrayList<>();
        for (Point point : points) {
            if (!point.isDefined()) {
                continue;
            }
            Num score = selectionScore(point.correlation(), selectionPolicy);
            if (score.compareTo(bestScore) == 0) {
                bestLags.add(point.lag());
            }
        }

        if (bestLags.isEmpty()) {
            return new Profile(index, barCount, minimumLag, maximumLag, selectionPolicy, points, bestLags,
                    OptionalInt.empty(), NaN.NaN);
        }
        int selectedLag = bestLags.get(0);
        for (int i = 1; i < bestLags.size(); i++) {
            int candidate = bestLags.get(i);
            // 长算术运算在 int 范围的极端情况下，能够确保决胜局的溢出安全。
            long candidateDistance = Math.abs((long) candidate);
            long selectedDistance = Math.abs((long) selectedLag);
            if (candidateDistance < selectedDistance
                    || (candidateDistance == selectedDistance && candidate < selectedLag)) {
                selectedLag = candidate;
            }
        }
        Num selectedCorrelation = null;
        for (Point point : points) {
            if (point.lag() == selectedLag) {
                selectedCorrelation = point.correlation();
                break;
            }
        }
        return new Profile(index, barCount, minimumLag, maximumLag, selectionPolicy, points, bestLags,
                OptionalInt.of(selectedLag), selectedCorrelation);
    }

    private static Point lagPoint(Indicator<Num> first, Indicator<Num> second, int endIndex, int barCount, int lag,
            NumFactory numFactory, int seriesBeginIndex) {
        // 完全镜像 LaggedCorrelationIndicator 的不稳定 K 线边界：
        // 即使基础指标在预热期间会输出有限的值，低于滞后不稳定期的 K 线数量的索引仍必须保持未定义状态。该计数是相对于保留的序列头部的，因此
        // 绝对结束索引需要以开始索引为基准进行偏移处理；长整型数的比较在整数范围的极端情况下会防止溢出，并且使用精确的（未缩小的）边界，因此饱和的已发布计数永远不会使无法到达的预热边界看起来是完整的。
        if ((long) endIndex < (long) seriesBeginIndex
                + CorrelationWindowSupport.laggedUnstableBarsAsLong(barCount, lag, first, second)) {
            return new Point(lag, NaN.NaN, 0);
        }
        CorrelationWindowSupport.NumericWindow window = CorrelationWindowSupport.laggedWindow(first, second, endIndex,
                barCount, lag);
        if (window == null) {
            return new Point(lag, NaN.NaN, 0);
        }
        Num correlation = CorrelationWindowSupport.pearson(numFactory, window);
        // Pearson 在数学上被限制在[-1, 1]的范围内；方差和协方差的总和可能会因为四舍五入的噪声而使得计算值超出这个范围（例如，在 10,000
        // 个样本浮点窗口中，大约会出现 1.0000113 这样的数值）。将这种偏差限制在数学范围内，这样评估器就不会输出超出[-1, 1]范围的点，从而保持……
        // 点记录的公用验证采用裸度量精度，而不是以累积大小进行缩放。
        Num one = numFactory.one();
        if (correlation.isGreaterThan(one)) {
            correlation = one;
        } else if (correlation.isLessThan(one.negate())) {
            correlation = one.negate();
        }
        return new Point(lag, correlation, barCount);
    }

    private static Num selectionScore(Num correlation, LagSelectionPolicy selectionPolicy) {
        return selectionPolicy == LagSelectionPolicy.MAXIMUM_CORRELATION ? correlation : correlation.abs();
    }

    /**
     * 不可更改的 {@link LeadLagCorrelationIndicator#getProfile(int)}
     * 扫描结果：在配置的滞后范围内完整的相关性分析，加上确定的最佳滞后选择。
     *
     * <p>
     * {@link #points()} 在升序的延迟顺序中，每个延迟都包含一个条目，包括未定义的延迟。 {@link #bestLags()}
     * 包含了在选择策略下相关性最高的所有滞后值，按升序排列；当没有定义滞后值时，该字段为空。 {@link #selectedLag()} 是
     * {@link #bestLags()} 中的一个确定性选择：最小的绝对延迟，然后是最小的有符号延迟，因此对称的 {@code [-k, k]}
     * 平局会转化为 {@code -k}。 即使采用绝对相关性策略进行筛选，所选出的相关性仍然保持其原始符号。
     * </p>
     *
     * @param endIndex            评估指标该配置文件以
     * @param barCount            所有滞后值共享的对齐窗口长度。
     * @param minimumLag          扫描的包含性下限
     * @param maximumLag          扫描的包含性上限
     * @param selectionPolicy     该政策用于选择 {@link #bestLags()}。
     * @param points              每延迟一个点，呈上升趋势，未定义的延迟被保留
     * @param bestLags            所有延迟都并列最佳得分，按升序排列； 当没有延迟时为空
     * @param selectedLag         从 {@code bestLags} 中确定性的选择；当没有定义延迟时为空
     * @param selectedCorrelation 在没有滞后的情况下，{@code selectedLag} 或 {@code NaN}
     *                            处的有符号相关性
     * @since 0.24.2
     */
    public record Profile(int endIndex, int barCount, int minimumLag, int maximumLag,
            LagSelectionPolicy selectionPolicy, List<Point> points, List<Integer> bestLags, OptionalInt selectedLag,
            Num selectedCorrelation) {

        /**
         * 验证配置文件，并使列表不可修改。
         *
         * @throws NullPointerException     如果
         *                                  {@code selectionPolicy}、{@code points}、{@code bestLags}、{@code selectedLag}
         *                                  或 {@code selectedCorrelation} 为空
         * @throws IllegalArgumentException 如果
         *                                  {@code barCount < 2}、{@code minimumLag > maximumLag}，滞后界限过大，无法安全索引，滞后范围超过轮廓容量保护，{@code bestLags}
         *                                  不是上升的，某个点的 sampleCount 既不是 0 也不是
         *                                  {@code barCount}，或者选定的滞后/相关性组合不一致
         * 
         */
        public Profile {
            if (barCount < 2) {
                throw new IllegalArgumentException("barCount must be >= 2");
            }
            if (minimumLag > maximumLag) {
                throw new IllegalArgumentException("minimumLag must be <= maximumLag");
            }
            // 指标构建器会验证每个边界的可索引性。
            // （绝对延迟必须为对齐的窗口留出空间）；该记录必须强制执行相同的保护机制，因此直接构造或反序列化后的配置文件无法描述那些窗口索引错位且无法安全表示的扫描结果。
            CorrelationWindowSupport.validateLag(minimumLag, barCount);
            CorrelationWindowSupport.validateLag(maximumLag, barCount);
            // 指标构建器拒绝处理超出容量范围的滞后区间
            // 必须确保记录强制执行相同的上限，因此直接构建或反序列化后的配置文件无法宣传出任何指标无法产生的扫描结果。
            if ((long) maximumLag - minimumLag + 1L > MAX_PROFILE_LAGS) {
                throw new IllegalArgumentException("lag range is too large (at most " + MAX_PROFILE_LAGS + " lags)");
            }
            Objects.requireNonNull(selectionPolicy, "selectionPolicy");
            points = List.copyOf(points);
            bestLags = List.copyOf(bestLags);
            Objects.requireNonNull(selectedLag, "selectedLag");
            Objects.requireNonNull(selectedCorrelation, "selectedCorrelation");
            long expectedPointCount = (long) maximumLag - minimumLag + 1L;
            if (points.size() != expectedPointCount) {
                throw new IllegalArgumentException("points must contain one point per requested lag");
            }
            for (int index = 0; index < points.size(); index++) {
                long expectedLag = (long) minimumLag + index;
                if (points.get(index).lag() != expectedLag) {
                    throw new IllegalArgumentException("points must be in ascending requested-lag order");
                }
            }
            for (Point point : points) {
                // 该窗口要么提供完全对齐的 barCount 样本，要么
                // 不可用（0 个样本）；部分计数会导致不同滞后时间段的窗口长度不相等，此指标无法生成这样的结果。
                if (point.sampleCount() != 0 && point.sampleCount() != barCount) {
                    throw new IllegalArgumentException("each point's sampleCount must be 0 or the profile's barCount");
                }
            }
            Integer previousLag = null;
            for (Integer lag : bestLags) {
                if (previousLag != null && lag <= previousLag) {
                    throw new IllegalArgumentException("bestLags must be strictly ascending");
                }
                previousLag = lag;
            }
            boolean selectedDefined = selectedLag.isPresent();
            boolean correlationDefined = !selectedCorrelation.isNaN();
            if (selectedDefined != correlationDefined) {
                throw new IllegalArgumentException(
                        "selectedLag and selectedCorrelation must be defined together or both undefined");
            }
            // 从数据点本身推导出预期的选择结果，这样调用者就无法提供一个自洽但错误的胜者决定列表或平局决定。
            Num bestScore = null;
            for (Point point : points) {
                if (!point.isDefined()) {
                    continue;
                }
                Num score = selectionScore(point.correlation(), selectionPolicy);
                if (bestScore == null || score.compareTo(bestScore) > 0) {
                    bestScore = score;
                }
            }
            List<Integer> expectedBestLags = new ArrayList<>();
            if (bestScore != null) {
                for (Point point : points) {
                    if (!point.isDefined()) {
                        continue;
                    }
                    if (selectionScore(point.correlation(), selectionPolicy).compareTo(bestScore) == 0) {
                        expectedBestLags.add(point.lag());
                    }
                }
            }
            if (!bestLags.equals(expectedBestLags)) {
                throw new IllegalArgumentException("bestLags must contain exactly the maximal-scoring lags, ascending");
            }
            OptionalInt expectedSelectedLag = OptionalInt.empty();
            if (!expectedBestLags.isEmpty()) {
                int selected = expectedBestLags.get(0);
                for (int i = 1; i < expectedBestLags.size(); i++) {
                    int candidate = expectedBestLags.get(i);
                    // 长算术运算在 int 范围的极端情况下，能够确保决胜局的溢出安全。
                    long candidateDistance = Math.abs((long) candidate);
                    long selectedDistance = Math.abs((long) selected);
                    if (candidateDistance < selectedDistance
                            || (candidateDistance == selectedDistance && candidate < selected)) {
                        selected = candidate;
                    }
                }
                expectedSelectedLag = OptionalInt.of(selected);
            }
            if (!selectedLag.equals(expectedSelectedLag)) {
                throw new IllegalArgumentException("selectedLag must be the deterministic pick from bestLags");
            }
            if (selectedDefined) {
                // 只需一次查找：扫描以检测延迟，而不是为每个点生成地图，在较大的延迟范围内，每次评估延迟时都会创建一个新的条目。
                int selectedLagValue = selectedLag.getAsInt();
                Point selectedPoint = null;
                for (Point point : points) {
                    if (point.lag() == selectedLagValue) {
                        selectedPoint = point;
                        break;
                    }
                }
                if (selectedPoint == null || selectedPoint.correlation().compareTo(selectedCorrelation) != 0) {
                    throw new IllegalArgumentException(
                            "selectedCorrelation must equal the correlation of the selected point");
                }
            }
        }
    }

    /**
     * {@link Profile} 中的滞后相关性。
     *
     * @param lag         滞后，遵循 {@link LaggedCorrelationIndicator}
     *                    符号约定（正值表示第一个指标领先于第二个指标）
     * @param correlation 在此滞后时间点的皮尔森相关系数，即 {@code NaN}，当滞后时间未定义时
     * @param sampleCount 窗口中实际可用的样本数量，或者当窗口本身不可用时，{@code 0}
     * @since 0.24.2
     */
    public record Point(int lag, Num correlation, int sampleCount) {

        /**
         * 验证该点。
         *
         * @throws NullPointerException     如果 {@code correlation} 为空
         * @throws IllegalArgumentException 如果 {@code sampleCount}
         *                                  为负值，相关性在样本数量少于两个的情况下是有限的，或者相关性位于
         *                                  {@code [-1, 1]} 之外，超出了度量工具的舍入容差范围
         */
        public Point {
            Objects.requireNonNull(correlation, "correlation");
            if (sampleCount < 0) {
                throw new IllegalArgumentException("sampleCount must be >= 0");
            }
            if (!correlation.isNaN()) {
                if (!Num.isFinite(correlation)) {
                    throw new IllegalArgumentException("correlation must be finite or NaN");
                }
                double value = correlation.doubleValue();
                // Pearson 在数学上被限制在[-1,
                // 1]的范围内。该指标在构建数据点之前会将其自身的累积舍入到该范围内，因此对于直接构建的值，记录只需要具有毫米级精度的精度即可。
                // 在样本数量相同的情况下，调整这个容差值，使得低精度的工厂与较大的窗口能够接受不可能的相关性（例如，在 1e-5 的 epsilon 条件下，1.9 与
                // 100,000 个样本的情况）。
                double roundingTolerance = correlation.getNumFactory().epsilon().doubleValue();
                if (value < -1.0 - roundingTolerance || value > 1.0 + roundingTolerance) {
                    throw new IllegalArgumentException("a finite correlation must lie in [-1, 1]");
                }
                if (sampleCount < 2) {
                    throw new IllegalArgumentException("a finite correlation requires at least 2 samples");
                }
            }
        }

        /**
         * @return {@code true} 当相关性为确定的（有限的）数值时
         * @since 0.24.2
         */
        public boolean isDefined() {
            return !correlation.isNaN();
        }
    }

    /**
     * 选择最佳 {@link Profile} 滞后期的政策。
     *
     * @since 0.24.2
     */
    public enum LagSelectionPolicy {

        /**
         * 选择具有最高有符号相关性的滞后值。
         */
        MAXIMUM_CORRELATION,
        /**
         * 选择绝对相关性最高的滞后指标；所报告的相关性会保持其原始符号。
         */
        MAXIMUM_ABSOLUTE_CORRELATION
    }
}
