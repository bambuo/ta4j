/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.supportresistance;

import org.ta4j.core.Bar;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.RecentSwingIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.serialization.ComponentDescriptor;
import org.ta4j.core.serialization.ComponentSerialization;

import java.util.*;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 这是依赖之前确认的波段高点或低点的趋势线指标的抽象基础。
 * <p>
 * 默认情况下，该指标为<em>end-anchored</em>：它计算最新一窗口内 {@code barCount} 根 K
 * 线的最佳趋势线，并将该趋势线绘制在窗口的每个索引位置。 那些落在回看窗口之外的 K 线将返回 {@code NaN}。 当存在至少两个波段拐点时，窗口内的
 * K 线（包括 {@code windowStart}）会返回活动线；否则，它们会返回 {@code NaN}。 当新的 K
 * 线出现时，当前趋势线会针对新的窗口重新计算，所有数值也会重新赋值。
 * 因此，较早的索引值使用的是在该索引之后确认的波动：在预加载的序列中，每个索引都会用最后的 K 线来拟合。 这适合绘制当前趋势的图表，而不是进行回测。
 * <p>
 * A <em>因果</em>指标（参见 {@link #isCausal()} 以及子类的 {@code causal} 工厂）适用于每个索引
 * {@code i}，根据 {@code i} 确认的波动，将 {@code barCount}K 线窗口的线条延伸至 {@code i}，并在
 * {@code i} 报告该线条的值。 一个数值仅取决于其索引之前的 K 线，并且在后续 K 线到来时不会发生变化；该数值等于在 {@code i}
 * 时一个末端锚定指标所报告的数值，而 {@code i} 则是最后一根 K 线。 每个索引需要进行一次完整的候选搜索（每对最多
 * {@code maxSwingPointsForTrendline}
 * 个在窗口内波动的配对，每个配对都需要与所有配对进行比较），而末端锚定的指标在每系列结束时进行一次搜索。
 * <p>
 * 与其他窗口指标一样，因果指标也会计算其窗口内的 {@link #getCountOfUnstableBars()}：波段源的不稳定 K 线，以及
 * {@code barCount - 1}，因为该值会读取窗口内的 K 线以及确认其波动的 K 线。 与
 * {@link org.ta4j.core.indicators.averages.SMAIndicator} 的情况相同，早期的指标并不具有
 * {@code NaN} 的特性：它们适用于较短的时间窗口，因此，那些不得不在这些指标上应用的策略，会将该窗口内的不稳定 K 线数量计入其中。
 * 在一个有界序列中，当窗口起点前移时，新保留的 K 线内，前若干根 K 线的值会在下一次读取时从保留的 K
 * 线中重新计算。因此，某个值后面的行不会依赖于该值是在更旧的 K 线被移除之前还是之后被读取的；后续的值会保持它们缓存的拟合结果。 行坐标是从第一个保留的
 * K 线开始测量的，因此在窗口起点前移后计算出的数值可能与缓存中的数值在最后几位上有所不同。
 * <p>
 * 当前的分段和容差设置可以通过 {@link #getCurrentSegment()} 和 {@link #getToleranceSettings()}
 * 进行查看。 默认情况下，搜索范围限制为最近的 {@value #DEFAULT_MAX_SWING_POINTS_FOR_TRENDLINE} Swing
 * 点和 {@value #DEFAULT_MAX_CANDIDATE_PAIRS} 候选对；使用扩展的构造方法可以将搜索范围扩展到
 * {@value #MAX_SWING_POINTS_FOR_TRENDLINE} Swing 点和
 * {@value #MAX_CANDIDATE_PAIRS} 对。
 *
 * @since 0.20
 */
public abstract class AbstractTrendLineIndicator extends CachedIndicator<Num> {

    /**
     * 在构建趋势线候选点时，默认考虑的最大波段拐点数数量。这个上限可以防止在回看窗口中存在大量波段拐点时导致计算量过大。只有最近到这个限制内的波段拐点数才会被使用。
     */
    public static final int DEFAULT_MAX_SWING_POINTS_FOR_TRENDLINE = 64;

    /**
     * 要评估的候选趋势线对的最大数量上限。这个限制可以防止在存在许多波段拐点对时造成过多的计算。一旦达到这个限制，搜索就会停止，会优先评估顺序中较早出现的趋势线对。
     */
    public static final int DEFAULT_MAX_CANDIDATE_PAIRS = 2048;

    /**
     * 最大的可接受
     * {@code maxSwingPointsForTrendline}。每次重新计算都会将每个保留的波段拐点与后续的所有波段拐点进行配对，并对每对波段拐点进行评分，其工作量会随着这个值的平方而增长。
     *
     * @since 0.30.2
     */
    public static final int MAX_SWING_POINTS_FOR_TRENDLINE = 512;

    /**
     * 最大的接受范围 {@code maxCandidatePairs}：每对 {@value #MAX_SWING_POINTS_FOR_TRENDLINE}
     * 的波段拐点。在重新计算之间，候选几何图形会被保留，因此这个限制会节省内存。
     *
     * @since 0.30.2
     */
    public static final int MAX_CANDIDATE_PAIRS = MAX_SWING_POINTS_FOR_TRENDLINE * (MAX_SWING_POINTS_FOR_TRENDLINE - 1)
            / 2;

    private final RecentSwingIndicator swingIndicator;
    private final transient Indicator<Num> priceIndicator;
    private final int barCount;
    private final TrendLineSide side;
    private final ScoringWeights scoringWeights;
    private final ToleranceSettings toleranceSettings;
    private final int maxSwingPointsForTrendline;
    private final int maxCandidatePairs;
    private final boolean causal;

    private transient volatile TrendLineCandidate cachedSegment;
    private transient int cachedEndIndex = Integer.MIN_VALUE;
    private transient int cachedWindowStart = Integer.MIN_VALUE;
    private transient int cachedRemovedBars = Integer.MIN_VALUE;
    private transient List<Integer> cachedWindowSwings = List.of();
    private transient List<TrendLineCandidate> cachedGeometries = List.of();
    private transient long coordinateBaseEpochMillis = Long.MIN_VALUE;
    private transient int coordinateBaseIndex = Integer.MIN_VALUE;

    protected AbstractTrendLineIndicator(RecentSwingIndicator swingIndicator, int barCount, TrendLineSide side,
            ScoringWeights scoringWeights) {
        this(validatedConfig(swingIndicator, barCount, side, resolve(scoringWeights),
                ToleranceSettings.defaultSettings(), DEFAULT_MAX_SWING_POINTS_FOR_TRENDLINE,
                DEFAULT_MAX_CANDIDATE_PAIRS));
    }

    protected AbstractTrendLineIndicator(RecentSwingIndicator swingIndicator, int barCount, TrendLineSide side,
            double touchCountWeight, double touchesExtremeWeight, double outsideCountWeight,
            double averageDeviationWeight, double anchorRecencyWeight, ToleranceSettings toleranceSettings) {
        this(validatedConfig(swingIndicator, barCount, side, touchCountWeight, touchesExtremeWeight, outsideCountWeight,
                averageDeviationWeight, anchorRecencyWeight, toleranceSettings, DEFAULT_MAX_SWING_POINTS_FOR_TRENDLINE,
                DEFAULT_MAX_CANDIDATE_PAIRS, false));
    }

    protected AbstractTrendLineIndicator(RecentSwingIndicator swingIndicator, int barCount, TrendLineSide side,
            double touchCountWeight, double touchesExtremeWeight, double outsideCountWeight,
            double averageDeviationWeight, double anchorRecencyWeight, ToleranceSettings toleranceSettings,
            int maxSwingPointsForTrendline, int maxCandidatePairs) {
        this(validatedConfig(swingIndicator, barCount, side, touchCountWeight, touchesExtremeWeight, outsideCountWeight,
                averageDeviationWeight, anchorRecencyWeight, toleranceSettings, maxSwingPointsForTrendline,
                maxCandidatePairs, false));
    }

    /**
     * 构造方法还选择了末端锚定或因果评估。
     *
     * @param swingIndicator             锚点的波段源
     * @param barCount                   K 线中的历史数据窗口
     * @param side                       支撑或阻力位
     * @param touchCountWeight           波段拐点触碰次数权重
     * @param touchesExtremeWeight       极端点包含权重
     * @param outsideCountWeight         最小化外部波动的权重
     * @param averageDeviationWeight     用于最小化平均偏差的权重
     * @param anchorRecencyWeight        锚点最近性的权重
     * @param toleranceSettings          触摸检测的容忍度设置
     * @param maxSwingPointsForTrendline 需要考虑的最大波段拐点数。
     * @param maxCandidatePairs          需要评估的候选对的最大数量
     * @param causal                     {@code true}：仅适用于从 K
     *                                   线到该指数的每个指数；{@code false}：适用于末端锚定线。
     * @since 0.29.1
     */
    protected AbstractTrendLineIndicator(RecentSwingIndicator swingIndicator, int barCount, TrendLineSide side,
            double touchCountWeight, double touchesExtremeWeight, double outsideCountWeight,
            double averageDeviationWeight, double anchorRecencyWeight, ToleranceSettings toleranceSettings,
            int maxSwingPointsForTrendline, int maxCandidatePairs, boolean causal) {
        this(validatedConfig(swingIndicator, barCount, side, touchCountWeight, touchesExtremeWeight, outsideCountWeight,
                averageDeviationWeight, anchorRecencyWeight, toleranceSettings, maxSwingPointsForTrendline,
                maxCandidatePairs, causal));
    }

    private AbstractTrendLineIndicator(Config config) {
        super(config.priceIndicator());
        this.swingIndicator = config.swingIndicator();
        this.priceIndicator = config.priceIndicator();
        this.barCount = config.barCount();
        this.side = config.side();
        this.scoringWeights = config.scoringWeights();
        this.toleranceSettings = config.toleranceSettings();
        this.maxSwingPointsForTrendline = config.maxSwingPointsForTrendline();
        this.maxCandidatePairs = config.maxCandidatePairs();
        this.causal = config.causal();
    }

    protected AbstractTrendLineIndicator(RecentSwingIndicator swingIndicator, TrendLineSide side,
            ScoringWeights scoringWeights) {
        this(validatedConfig(swingIndicator, maximumBarCount(swingIndicator), side, resolve(scoringWeights),
                ToleranceSettings.defaultSettings(), DEFAULT_MAX_SWING_POINTS_FOR_TRENDLINE,
                DEFAULT_MAX_CANDIDATE_PAIRS));
    }

    private static Config validatedConfig(RecentSwingIndicator swingIndicator, int barCount, TrendLineSide side,
            double touchCountWeight, double touchesExtremeWeight, double outsideCountWeight,
            double averageDeviationWeight, double anchorRecencyWeight, ToleranceSettings toleranceSettings,
            int maxSwingPointsForTrendline, int maxCandidatePairs, boolean causal) {
        RecentSwingIndicator validatedSwingIndicator = Objects.requireNonNull(swingIndicator,
                "swingIndicator must not be null");
        Indicator<Num> priceIndicator = Objects.requireNonNull(validatedSwingIndicator.getPriceIndicator(),
                "swingIndicator must reference a price indicator");
        TrendLineSide validatedSide = Objects.requireNonNull(side, "side must not be null");
        validateWindowConfiguration(barCount, maxSwingPointsForTrendline, maxCandidatePairs);
        ScoringWeights weights = new ScoringWeights(touchCountWeight, touchesExtremeWeight, outsideCountWeight,
                averageDeviationWeight, anchorRecencyWeight);
        ToleranceSettings resolvedTolerance = toleranceSettings == null ? ToleranceSettings.defaultSettings()
                : toleranceSettings;
        return new Config(validatedSwingIndicator, priceIndicator, barCount, validatedSide, weights, resolvedTolerance,
                maxSwingPointsForTrendline, maxCandidatePairs, causal);
    }

    private static Config validatedConfig(RecentSwingIndicator swingIndicator, int barCount, TrendLineSide side,
            ScoringWeights scoringWeights, ToleranceSettings toleranceSettings, int maxSwingPointsForTrendline,
            int maxCandidatePairs) {
        RecentSwingIndicator validatedSwingIndicator = Objects.requireNonNull(swingIndicator,
                "swingIndicator must not be null");
        Indicator<Num> priceIndicator = Objects.requireNonNull(validatedSwingIndicator.getPriceIndicator(),
                "swingIndicator must reference a price indicator");
        TrendLineSide validatedSide = Objects.requireNonNull(side, "side must not be null");
        validateWindowConfiguration(barCount, maxSwingPointsForTrendline, maxCandidatePairs);
        ScoringWeights resolvedWeights = resolve(scoringWeights);
        ToleranceSettings resolvedTolerance = toleranceSettings == null ? ToleranceSettings.defaultSettings()
                : toleranceSettings;
        return new Config(validatedSwingIndicator, priceIndicator, barCount, validatedSide, resolvedWeights,
                resolvedTolerance, maxSwingPointsForTrendline, maxCandidatePairs, false);
    }

    private static void validateWindowConfiguration(int barCount, int maxSwingPointsForTrendline,
            int maxCandidatePairs) {
        if (barCount < 2) {
            throw new IllegalArgumentException("barCount must be at least 2 to build a trend line");
        }
        if (maxSwingPointsForTrendline < 2 || maxSwingPointsForTrendline > MAX_SWING_POINTS_FOR_TRENDLINE) {
            throw new IllegalArgumentException(
                    "maxSwingPointsForTrendline must be between 2 and " + MAX_SWING_POINTS_FOR_TRENDLINE);
        }
        if (maxCandidatePairs < 1 || maxCandidatePairs > MAX_CANDIDATE_PAIRS) {
            throw new IllegalArgumentException("maxCandidatePairs must be between 1 and " + MAX_CANDIDATE_PAIRS);
        }
    }

    private static int maximumBarCount(RecentSwingIndicator swingIndicator) {
        RecentSwingIndicator validatedSwingIndicator = Objects.requireNonNull(swingIndicator,
                "swingIndicator must not be null");
        return validatedSwingIndicator.getBarSeries().getMaximumBarCount();
    }

    private record Config(RecentSwingIndicator swingIndicator, Indicator<Num> priceIndicator, int barCount,
            TrendLineSide side, ScoringWeights scoringWeights, ToleranceSettings toleranceSettings,
            int maxSwingPointsForTrendline, int maxCandidatePairs, boolean causal) {
    }

    /**
     * 返回波段源的不稳定 K 线，加上 {@code barCount - 1}
     * 作为因果指标的数值，该数值在索引处的取值表示整个窗口在此处结束。窗口起点前移缓存的底层使用这个计数，因此在有界序列中，因果值的窗口中已移除的 K
     * 线需要从保留的 K 线中重新计算。
     *
     * @return 不稳定期的 K 线数量
     */
    @Override
    public int getCountOfUnstableBars() {
        final int swingUnstableBars = swingIndicator.getCountOfUnstableBars();
        return causal ? (int) Math.min(Integer.MAX_VALUE, (long) swingUnstableBars + barCount - 1) : swingUnstableBars;
    }

    @Override
    public synchronized Num getValue(int index) {
        if (causal) {
            final boolean inSeries = index >= getBarSeries().getBeginIndex() && index <= getBarSeries().getEndIndex();
            return inSeries ? super.getValue(index) : NaN;
        }
        refreshCachedState();
        final int beginIndex = getBarSeries().getBeginIndex();
        final int endIndex = getBarSeries().getEndIndex();
        if (index < beginIndex || index > endIndex) {
            return NaN;
        }
        final int windowStart = Math.max(beginIndex, endIndex - barCount + 1);
        if (index < windowStart) {
            return NaN;
        }
        try {
            readNonTransient(windowEnd -> {
                ensureGeometries(windowStart, windowEnd);
                ensureCandidate(windowStart, windowEnd);
                return windowEnd;
            }, endIndex);
        } catch (TransientValueException transientRead) {
            cachedGeometries = List.of();
            cachedWindowSwings = List.of();
            cachedSegment = null;
            return NaN;
        }
        return super.getValue(index);
    }

    /**
     * 由于因果关系的刷新，与 {@link #getValue(int)} 同步。
     */
    @Override
    protected synchronized Num calculate(int index) {
        final TrendLineCandidate segment = causal ? fitWindowEndingAt(index) : cachedSegment;
        if (segment == null) {
            return NaN;
        }
        return segment.valueAt(index);
    }

    /**
     * 符合窗口的线条，结束于 {@code windowEnd}，由 {@code windowEnd} 确认的秋千，且不触碰末端锚定状态。
     */
    private TrendLineCandidate fitWindowEndingAt(int windowEnd) {
        final int windowStart = Math.max(getBarSeries().getBeginIndex(), windowEnd - barCount + 1);
        final List<Integer> windowSwings = windowedSwings(windowStart, windowEnd,
                swingIndicator.getSwingPointIndexesBetween(windowStart, windowEnd));
        final List<TrendLineCandidate> geometries = buildGeometries(windowStart, windowEnd, windowSwings);
        if (geometries.isEmpty()) {
            return null;
        }
        return selectBestCandidate(geometries, windowEnd, resolvePriceAtIndex(windowEnd));
    }

    private void refreshCachedState() {
        final int endIndex = getBarSeries().getEndIndex();
        final int removedBars = getBarSeries().getRemovedBarsCount();
        if (endIndex != cachedEndIndex || removedBars != cachedRemovedBars) {
            invalidateCache();
            cachedSegment = null;
            cachedWindowStart = Integer.MIN_VALUE;
            cachedEndIndex = Integer.MIN_VALUE;
            cachedWindowSwings = List.of();
            cachedGeometries = List.of();
            cachedRemovedBars = removedBars;
            cachedEndIndex = endIndex;
        }
    }

    private void ensureGeometries(int windowStart, int windowEnd) {
        final List<Integer> windowSwings = windowedSwings(windowStart, windowEnd,
                swingIndicator.getSwingPointIndexesBetween(windowStart, windowEnd));
        final boolean geometryStale = cachedGeometries.isEmpty() || cachedEndIndex != windowEnd
                || cachedWindowStart != windowStart || !cachedWindowSwings.equals(windowSwings);
        if (!geometryStale) {
            return;
        }
        invalidateFrom(windowStart);
        cachedGeometries = buildGeometries(windowStart, windowEnd, windowSwings);
        cachedWindowSwings = windowSwings;
        cachedSegment = null;
    }

    private void ensureCandidate(int windowStart, int windowEnd) {
        if (cachedGeometries.isEmpty()) {
            cachedSegment = null;
            return;
        }
        cachedSegment = selectBestCandidate(cachedGeometries, windowEnd, resolvePriceAtIndex(windowEnd));
        cachedEndIndex = windowEnd;
        cachedWindowStart = windowStart;
    }

    private List<Integer> windowedSwings(int windowStart, int windowEnd, List<Integer> swingPoints) {
        final List<Integer> windowedSwings = new ArrayList<>();
        for (int idx : swingPoints) {
            if (idx >= windowStart && idx <= windowEnd) {
                final Num price = swingPriceAt(idx);
                if (Num.isNaNOrNull(price)) {
                    continue;
                }
                windowedSwings.add(idx);
            }
        }
        if (windowedSwings.size() <= maxSwingPointsForTrendline) {
            return windowedSwings;
        }
        return windowedSwings.subList(windowedSwings.size() - maxSwingPointsForTrendline, windowedSwings.size());
    }

    private List<TrendLineCandidate> buildGeometries(int windowStart, int windowEnd, List<Integer> swingPoints) {
        if (swingPoints.size() < 2) {
            return List.of();
        }
        final Num extremeSwingPrice = findExtremeSwingPrice(swingPoints);
        final Num swingRange = findSwingRange(swingPoints);
        if (Num.isNaNOrNull(extremeSwingPrice) || Num.isNaNOrNull(swingRange)) {
            return List.of();
        }
        refreshCoordinateBase();
        final int windowLength = windowEnd - windowStart + 1;
        final List<TrendLineCandidate> geometries = new ArrayList<>();
        for (int i = 0; i < swingPoints.size() - 1; i++) {
            final int firstSwingIndex = swingPoints.get(i);
            for (int j = i + 1; j < swingPoints.size(); j++) {
                final int secondSwingIndex = swingPoints.get(j);
                final TrendLineCandidate geometry = buildCandidateGeometry(firstSwingIndex, secondSwingIndex,
                        swingPoints, windowStart, windowEnd, windowLength, extremeSwingPrice, swingRange);
                if (geometry != null) {
                    geometries.add(geometry);
                    if (geometries.size() >= maxCandidatePairs) {
                        return geometries;
                    }
                }
            }
        }
        return geometries;
    }

    /**
     * 返回由底层波动指标追踪的所有已确认的交易点索引。这些交易点是经过确认的（不仅仅是候选波段拐点），并且可用于构建趋势线。
     *
     * @return 按时间顺序列出的、出现确认波段拐点的 K 线索引列表
     */
    public List<Integer> getSwingPointIndexes() {
        return swingIndicator.getSwingPointIndexes();
    }

    private Num resolvePriceAtIndex(int index) {
        final Num price = priceIndicator.getValue(index);
        if (!Num.isNaNOrNull(price)) {
            return price;
        }
        if (getBarSeries() == null || index < getBarSeries().getBeginIndex() || index > getBarSeries().getEndIndex()) {
            return price;
        }
        return side.selectBarPrice(getBarSeries().getBar(index));
    }

    private Num swingPriceAt(int index) {
        final Num price = priceIndicator.getValue(index);
        if (!Num.isNaNOrNull(price)) {
            return price;
        }
        if (getBarSeries() == null || index < getBarSeries().getBeginIndex() || index > getBarSeries().getEndIndex()) {
            return price;
        }
        final Num fallback = side.selectBarPrice(getBarSeries().getBar(index));
        return Num.isNaNOrNull(fallback) ? price : fallback;
    }

    private TrendLineCandidate selectBestCandidate(List<TrendLineCandidate> geometries, int evaluationIndex,
            Num priceAtEvaluation) {
        TrendLineCandidate bestCandidate = null;
        for (TrendLineCandidate candidate : geometries) {
            final Num projected = candidate.valueAt(evaluationIndex);
            if (Num.isNaNOrNull(projected)) {
                continue;
            }
            if (bestCandidate == null || candidate.isBetterThan(bestCandidate, priceAtEvaluation)) {
                bestCandidate = candidate;
            }
        }
        return bestCandidate;
    }

    private TrendLineCandidate buildCandidateGeometry(int firstSwingIndex, int secondSwingIndex,
            List<Integer> swingPointIndexes, int windowStart, int windowEnd, int windowLength, Num extremeSwingPrice,
            Num swingRange) {
        final Num firstValue = swingPriceAt(firstSwingIndex);
        final Num secondValue = swingPriceAt(secondSwingIndex);
        if (Num.isNaNOrNull(firstValue) || Num.isNaNOrNull(secondValue)) {
            return null;
        }
        final NumFactory numFactory = getBarSeries().numFactory();
        final Num x1 = coordinateForIndex(firstSwingIndex);
        final Num x2 = coordinateForIndex(secondSwingIndex);
        final Num denominator = x2.minus(x1);
        if (Num.isNaNOrNull(denominator) || denominator.isZero()) {
            return null;
        }
        final Num slope = secondValue.minus(firstValue).dividedBy(denominator);
        if (Num.isNaNOrNull(slope)) {
            return null;
        }
        final Num intercept = firstValue.minus(slope.multipliedBy(x1));
        if (Num.isNaNOrNull(intercept)) {
            return null;
        }

        int touchCount = 0;
        int outsideCount = 0;
        boolean touchesExtreme = false;
        Num totalDeviation = numFactory.zero();
        for (int swingIndex : swingPointIndexes) {
            final Num swingPrice = swingPriceAt(swingIndex);
            if (Num.isNaNOrNull(swingPrice)) {
                return null;
            }
            final Num projectedAtSwing = slope.multipliedBy(coordinateForIndex(swingIndex)).plus(intercept);
            if (Num.isNaNOrNull(projectedAtSwing)) {
                return null;
            }
            final Num tolerance = toleranceForSwing(swingRange, numFactory);
            final boolean isAnchor = swingIndex == firstSwingIndex || swingIndex == secondSwingIndex;
            final Num deviation = projectedAtSwing.minus(swingPrice).abs();
            final boolean touchesSwing = isAnchor
                    || (!Num.isNaNOrNull(tolerance) && (deviation.isZero() || deviation.isLessThanOrEqual(tolerance)));
            if (touchesSwing) {
                touchCount++;
                if (!Num.isNaNOrNull(extremeSwingPrice) && swingPrice.isEqual(extremeSwingPrice)) {
                    touchesExtreme = true;
                }
            } else {
                outsideCount++;
                if (side.violates(projectedAtSwing, swingPrice)) {
                    return null;
                }
            }
            totalDeviation = totalDeviation.plus(deviation);
        }

        final int mostRecentAnchor = Math.max(firstSwingIndex, secondSwingIndex);
        final double recencyAnchorScore = Math.min(1d,
                Math.max(0d, (double) (mostRecentAnchor - windowStart) / windowLength));
        final double baseScore = calculateBaseScore(touchCount, swingPointIndexes.size(), touchesExtreme, outsideCount,
                totalDeviation.doubleValue(), swingRange.doubleValue(), recencyAnchorScore);

        return new TrendLineCandidate(firstSwingIndex, secondSwingIndex, slope, intercept, touchCount, outsideCount,
                touchesExtreme, baseScore, windowStart, windowEnd);
    }

    private Num findSwingRange(List<Integer> swingPointIndexes) {
        Num min = null;
        Num max = null;
        for (int swingIndex : swingPointIndexes) {
            final Num swingPrice = swingPriceAt(swingIndex);
            if (Num.isNaNOrNull(swingPrice)) {
                continue;
            }
            if (min == null || swingPrice.isLessThan(min)) {
                min = swingPrice;
            }
            if (max == null || swingPrice.isGreaterThan(max)) {
                max = swingPrice;
            }
        }
        if (min == null) {
            return NaN;
        }
        final Num range = max.minus(min);
        if (range.isZero()) {
            return getBarSeries().numFactory().numOf(1e-9);
        }
        return range;
    }

    private Num toleranceForSwing(Num swingRange, NumFactory numFactory) {
        return toleranceSettings.toleranceFor(swingRange, numFactory);
    }

    private Num findExtremeSwingPrice(List<Integer> swingPointIndexes) {
        Num extreme = null;
        for (int swingIndex : swingPointIndexes) {
            final Num swingPrice = swingPriceAt(swingIndex);
            if (Num.isNaNOrNull(swingPrice)) {
                continue;
            }
            if (extreme == null) {
                extreme = swingPrice;
                continue;
            }
            extreme = side.pickExtreme(extreme, swingPrice);
        }
        return extreme == null ? NaN : extreme;
    }

    private double calculateBaseScore(int touchCount, int totalSwingAnchorPoints, boolean touchesExtreme,
            int outsideCount, double totalSwingDeviation, double swingRange, double recencyAnchorScore) {
        if (totalSwingAnchorPoints <= 0) {
            return 0d;
        }
        final double touchScore = (double) touchCount / (double) totalSwingAnchorPoints;
        final double extremeScore = touchesExtreme ? 1d : 0d;
        final double outsidePenalty = Math.min(outsideCount, totalSwingAnchorPoints);
        final double outsideScore = 1d - (outsidePenalty / (double) totalSwingAnchorPoints);
        final double averageDeviation = totalSwingDeviation / (double) totalSwingAnchorPoints;
        final boolean invalidRange = Double.isNaN(swingRange) || swingRange <= 0d;
        final double normalizedDeviation = invalidRange ? 0d : Math.min(1d, averageDeviation / swingRange);
        final double proximityScore = 1d - normalizedDeviation;
        return scoringWeights.touchCountWeight * touchScore + scoringWeights.touchesExtremeWeight * extremeScore
                + scoringWeights.outsideCountWeight * outsideScore
                + scoringWeights.averageDeviationWeight * proximityScore
                + scoringWeights.anchorRecencyWeight * recencyAnchorScore;
    }

    private final class TrendLineCandidate {
        private final int firstIndex;
        private final int secondIndex;
        private final Num slope;
        private final Num intercept;
        private final int touchCount;
        private final int outsideCount;
        private final boolean touchesExtreme;
        private final double score;
        private final int windowStart;
        private final int windowEnd;

        private TrendLineCandidate(int firstIndex, int secondIndex, Num slope, Num intercept, int touchCount,
                int outsideCount, boolean touchesExtreme, double score, int windowStart, int windowEnd) {
            this.firstIndex = firstIndex;
            this.secondIndex = secondIndex;
            this.slope = slope;
            this.intercept = intercept;
            this.touchCount = touchCount;
            this.outsideCount = outsideCount;
            this.touchesExtreme = touchesExtreme;
            this.score = score;
            this.windowStart = windowStart;
            this.windowEnd = windowEnd;
        }

        private boolean isBetterThan(TrendLineCandidate other, Num priceAtEvaluation) {
            if (other == null) {
                return true;
            }
            if (Double.compare(this.score, other.score) != 0) {
                return this.score > other.score;
            }
            if (this.touchCount != other.touchCount) {
                return this.touchCount > other.touchCount;
            }
            if (this.outsideCount != other.outsideCount) {
                return this.outsideCount < other.outsideCount;
            }
            final int span = this.secondIndex - this.firstIndex;
            final int otherSpan = other.secondIndex - other.firstIndex;
            if (span != otherSpan) {
                return span > otherSpan;
            }
            if (priceAtEvaluation != null && !priceAtEvaluation.isNaN()) {
                final Num thisValue = valueAt(windowEnd);
                final Num otherValue = other.valueAt(other.windowEnd);
                final Num distance = thisValue.minus(priceAtEvaluation).abs();
                final Num otherDistance = otherValue.minus(priceAtEvaluation).abs();
                if (distance.isLessThan(otherDistance)) {
                    return true;
                }
                if (distance.isGreaterThan(otherDistance)) {
                    return false;
                }
            }
            return this.secondIndex > other.secondIndex;
        }

        private Num valueAt(int index) {
            final Num coordinate = coordinateForIndex(index);
            return slope.multipliedBy(coordinate).plus(intercept);
        }
    }

    /**
     * 列举趋势线的两侧，确定指标是显示支撑位（价格下方）还是阻力位（价格上方）趋势线。
     */
    protected enum TrendLineSide {
        /**
         * 支持趋势线位于价格走势下方，连接波段低点。趋势线不得超过任何波段低点的价格。
         */
        SUPPORT {
            @Override
            boolean violates(Num projected, Num swingPrice) {
                return projected.isGreaterThan(swingPrice);
            }

            @Override
            boolean contains(Num value, Num price) {
                return !value.isGreaterThan(price);
            }

            @Override
            Num pickExtreme(Num currentExtreme, Num candidate) {
                if (currentExtreme == null || candidate.isLessThan(currentExtreme)) {
                    return candidate;
                }
                return currentExtreme;
            }

            @Override
            Num selectBarPrice(Bar bar) {
                return bar.getLowPrice();
            }
        },
        /**
         * 位于价格走势上方的阻力趋势线，连接了波段高点。 趋势线不得低于任何最高价。
         */
        RESISTANCE {
            @Override
            boolean violates(Num projected, Num swingPrice) {
                return projected.isLessThan(swingPrice);
            }

            @Override
            boolean contains(Num value, Num price) {
                return !value.isLessThan(price);
            }

            @Override
            Num pickExtreme(Num currentExtreme, Num candidate) {
                if (currentExtreme == null || candidate.isGreaterThan(currentExtreme)) {
                    return candidate;
                }
                return currentExtreme;
            }

            @Override
            Num selectBarPrice(Bar bar) {
                return bar.getHighPrice();
            }
        };

        abstract boolean violates(Num projected, Num swingPrice);

        abstract boolean contains(Num value, Num price);

        abstract Num pickExtreme(Num currentExtreme, Num candidate);

        abstract Num selectBarPrice(Bar bar);
    }

    /**
     * 返回用于评估趋势线候选者的评分权重。这些权重决定了不同因素（触碰次数、极端点包含、外部波动、偏差、时间敏感性）对整体评分的贡献程度。
     *
     * @return 评分权重配置，永远不会为 null。
     */
    public ScoringWeights getScoringWeights() {
        return scoringWeights;
    }

    /**
     * 返回确定波段拐点必须距离趋势线多近才能被视为“触碰”趋势线的公差设置。公差可以指定为波段范围的百分比、绝对值，或者以 tick 大小来表示。
     *
     * @return 公差设置，切勿为空
     */
    public ToleranceSettings getToleranceSettings() {
        return toleranceSettings;
    }

    /**
     * 返回构建趋势线候选时考虑的最大波段拐点数。仅使用最新的、不超过此限制数量的波段拐点。
     *
     * @return 需要考虑的最大波段拐点数数量
     */
    public int getMaxSwingPointsForTrendline() {
        return maxSwingPointsForTrendline;
    }

    /**
     * 返回需要评估的候选趋势线对的最大数量。当达到这个限制时，搜索将停止。
     *
     * @return 需要评估的候选对的最大数量。
     */
    public int getMaxCandidatePairs() {
        return maxCandidatePairs;
    }

    /**
     * 返回有关最新窗口中当前所选趋势线段的元数据。这包括锚点、线方程（斜率和截距）、评分指标以及窗口边界。这对于图表绘制、诊断以及理解为何选择某个特定趋势线非常有用。
     * <p>
     * 该片段是延迟计算的，并会被缓存。当新的 K
     * 线出现或系列数据被修改时，该片段会被重新计算。每次调用时，都会使用一个因果指标来匹配它；该指标位于最后一个索引值后面的那条线上。
     *
     * @return 当前趋势线段，或者如果无法计算出有效的趋势线，则使用 {@code null}（例如，存在少于两个波段拐点）
     */
    public synchronized TrendLineSegment getCurrentSegment() {
        final TrendLineCandidate segment;
        if (causal) {
            segment = fitWindowEndingAt(getBarSeries().getEndIndex());
        } else {
            refreshCachedState();
            final int beginIndex = getBarSeries().getBeginIndex();
            final int endIndex = getBarSeries().getEndIndex();
            final int windowStart = Math.max(beginIndex, endIndex - barCount + 1);
            ensureGeometries(windowStart, endIndex);
            ensureCandidate(windowStart, endIndex);
            segment = cachedSegment;
        }
        if (segment == null) {
            return null;
        }
        return new TrendLineSegment(segment.firstIndex, segment.secondIndex, segment.slope, segment.intercept,
                segment.touchCount, segment.outsideCount, segment.touchesExtreme, segment.score, segment.windowStart,
                segment.windowEnd);
    }

    /**
     * 该指标是否具有因果关系：每个索引都显示从 K 线到该索引的拟合线，而不是最新窗口中的末端锚定线。
     *
     * @return {@code true} 当值为因果时
     * @since 0.29.1
     */
    public boolean isCausal() {
        return causal;
    }

    @Override
    public ComponentDescriptor toDescriptor() {
        final Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("barCount", barCount);
        parameters.put("touchCountWeight", scoringWeights.touchCountWeight);
        parameters.put("touchesExtremeWeight", scoringWeights.touchesExtremeWeight);
        parameters.put("outsideCountWeight", scoringWeights.outsideCountWeight);
        parameters.put("averageDeviationWeight", scoringWeights.averageDeviationWeight);
        parameters.put("anchorRecencyWeight", scoringWeights.anchorRecencyWeight);
        parameters.put("maxSwingPointsForTrendline", maxSwingPointsForTrendline);
        parameters.put("maxCandidatePairs", maxCandidatePairs);
        parameters.put("toleranceMode", toleranceSettings.mode.name());
        parameters.put("toleranceValue", toleranceSettings.value);
        parameters.put("toleranceMinimum", toleranceSettings.minimumAbsolute);
        if (causal) {
            parameters.put("causal", true);
        }
        final ComponentDescriptor swingDescriptor = swingIndicator.toDescriptor();

        return ComponentDescriptor.builder()
                .withType(getClass().getSimpleName())
                .withParameters(parameters)
                .addComponent(swingDescriptor)
                .build();
    }

    @Override
    public String toJson() {
        return ComponentSerialization.toJson(toDescriptor());
    }

    private static ScoringWeights resolve(ScoringWeights scoringWeights) {
        return scoringWeights == null ? ScoringWeights.defaultWeights() : scoringWeights;
    }

    /**
     * 关于所选趋势线的元数据，包括其几何形状、评分指标以及窗口边界。此类提供了对趋势线属性的只读访问权限，用于图表绘制和分析目的。
     */
    public static final class TrendLineSegment {
        /** 第一个锚点的 K 线指标（时间较早）。 */
        public final int firstIndex;

        /** 第二个锚点的 K 线指标索引。 */
        public final int secondIndex;

        /** 趋势线的斜率（每单位时间的价格变化）。 */
        public final Num slope;

        /** 趋势线在坐标基点的y 轴截距。 */
        public final Num intercept;

        /**
         * 与趋势线接触或处于趋势线容忍范围内的波段拐点数数量。数值越高，表示拟合度越好。
         */
        public final int touchCount;

        /**
         * 落在趋势线之外但并未违反趋势线的波段拐点数数量。数值越低表示拟合度越高。
         */
        public final int outsideCount;

        /**
         * 趋势线是否触及极端波段拐点（支撑时最低，阻力时最高）。这是一个正向评分因素。
         */
        public final boolean touchesExtreme;

        /**
         * 该趋势线候选者的综合评分，是通过所有评分因素的加权组合计算得出的。评分越高，表示候选者表现更好。
         */
        public final double score;

        /** 评估窗口中的第一根 K 线索引。 */
        public final int windowStart;

        /** 评估窗口中的最后一根 K 线指标索引（通常是序列的结束）。 */
        public final int windowEnd;

        private TrendLineSegment(int firstIndex, int secondIndex, Num slope, Num intercept, int touchCount,
                int outsideCount, boolean touchesExtreme, double score, int windowStart, int windowEnd) {
            this.firstIndex = firstIndex;
            this.secondIndex = secondIndex;
            this.slope = slope;
            this.intercept = intercept;
            this.touchCount = touchCount;
            this.outsideCount = outsideCount;
            this.touchesExtreme = touchesExtreme;
            this.score = score;
            this.windowStart = windowStart;
            this.windowEnd = windowEnd;
        }
    }

    /**
     * 配置项用于确定 Swing 点必须距离趋势线有多近才能被视为“触碰”趋势线。容差可以在三种模式下指定：以 Swing 价格范围的百分比、以绝对价格值，或以
     * tick 大小为单位。
     */
    public static final class ToleranceSettings {
        /**
         * 容忍度计算模式。
         */
        public enum Mode {
            /**
             * 容忍度以评估窗口内波动价格区间（最大值 - 最小值）的百分比来计算。
             */
            PERCENTAGE,

            /**
             * Tolerance 是一个固定的绝对价格值，与价格区间无关。
             */
            ABSOLUTE,

            /**
             * 容差以 tick 大小为单位进行指定，适用于具有固定 tick 增量的金融工具。
             */
            TICK_SIZE
        }

        /** 容差计算模式。 */
        public final Mode mode;

        /**
         * 容忍度值。解释取决于模式：百分比（0.0-1.0）、绝对价格或 tick 大小。
         */
        public final double value;

        /**
         * 无论采用何种模式，都需要应用的最小绝对容忍值。这可以防止容忍值在非常狭窄的价格区间变得过小。
         */
        public final double minimumAbsolute;

        private ToleranceSettings(Mode mode, double value, double minimumAbsolute) {
            this.mode = mode;
            validateValue(mode, value);
            validateMinimum(minimumAbsolute);
            this.value = value;
            this.minimumAbsolute = Math.max(0d, minimumAbsolute);
        }

        /**
         * 返回默认的容忍度设置：波动范围的 2%，最小绝对容忍度为 1e-9。这实现了合理的价格波动与保持趋势线质量之间的良好平衡。
         *
         * @return 默认容忍度设置
         */
        public static ToleranceSettings defaultSettings() {
            return percentage(0.02d, 1e-9d);
        }

        /**
         * 创建容差设置，其中容差以波段价格范围的百分比来计算。
         *
         * @param fraction        容忍度以波动范围的百分比表示（例如，2%的容忍度为 0.02）
         * @param minimumAbsolute 需要应用的最小绝对容忍度
         * @return 以百分比模式设置的容忍度
         */
        public static ToleranceSettings percentage(double fraction, double minimumAbsolute) {
            return new ToleranceSettings(Mode.PERCENTAGE, fraction, minimumAbsolute);
        }

        /**
         * 创建具有固定绝对价格容忍度的容忍设置。
         *
         * @param absoluteTolerance 绝对价格容忍度
         * @return 采用绝对模式的容忍度设置
         */
        public static ToleranceSettings absolute(double absoluteTolerance) {
            return new ToleranceSettings(Mode.ABSOLUTE, absoluteTolerance, 0d);
        }

        /**
         * Tolerance 设置中，Tolerance 以 Tick 大小为单位进行指定。
         *
         * @param tickSize 刻度大小的容忍度
         * @return 容差设置，采用刻度模式。
         */
        public static ToleranceSettings tickSize(double tickSize) {
            return new ToleranceSettings(Mode.TICK_SIZE, tickSize, 0d);
        }

        public static ToleranceSettings from(String mode, double value, double minimumAbsolute) {
            final Mode parsedMode = Mode.valueOf(mode);
            return new ToleranceSettings(parsedMode, value, minimumAbsolute);
        }

        public static ToleranceSettings from(Mode mode, double value, double minimumAbsolute) {
            return new ToleranceSettings(mode, value, minimumAbsolute);
        }

        private void validateValue(Mode mode, double candidateValue) {
            if (Double.isNaN(candidateValue) || Double.isInfinite(candidateValue)) {
                throw new IllegalArgumentException("Tolerance value must be finite");
            }
            if (candidateValue < 0d) {
                throw new IllegalArgumentException("Tolerance value must be non-negative");
            }
            if (mode == Mode.PERCENTAGE && candidateValue > 1d) {
                throw new IllegalArgumentException("Percentage tolerance must be between 0.0 and 1.0");
            }
        }

        private void validateMinimum(double candidateMinimum) {
            if (Double.isNaN(candidateMinimum) || Double.isInfinite(candidateMinimum)) {
                throw new IllegalArgumentException("Minimum absolute tolerance must be finite");
            }
        }

        private Num toleranceFor(Num swingRange, NumFactory numFactory) {
            switch (mode) {
            case ABSOLUTE:
                return sanitize(numFactory.numOf(value), numFactory);
            case TICK_SIZE:
                return sanitize(numFactory.numOf(value), numFactory);
            case PERCENTAGE:
            default:
                if (swingRange == null || swingRange.isNaN()) {
                    return NaN;
                }
                final Num fraction = numFactory.numOf(value);
                final Num tolerance = swingRange.multipliedBy(fraction);
                return sanitize(tolerance, numFactory);
            }
        }

        private Num sanitize(Num tolerance, NumFactory numFactory) {
            final Num minimum = numFactory.numOf(minimumAbsolute);
            if (tolerance.isNaN() || tolerance.isZero()) {
                return minimum;
            }
            return tolerance.isLessThan(minimum) ? minimum : tolerance;
        }
    }

    private void refreshCoordinateBase() {
        final var series = getBarSeries();
        if (series == null || series.isEmpty()) {
            coordinateBaseIndex = Integer.MIN_VALUE;
            coordinateBaseEpochMillis = Long.MIN_VALUE;
            return;
        }
        final int beginIndex = series.getBeginIndex();
        if (coordinateBaseIndex != beginIndex) {
            coordinateBaseIndex = beginIndex;
            coordinateBaseEpochMillis = resolveEndTimeMillis(beginIndex);
        }
    }

    private Num coordinateForIndex(int index) {
        final var series = getBarSeries();
        if (series == null || index < series.getBeginIndex() || index > series.getEndIndex()) {
            return NaN;
        }
        refreshCoordinateBase();
        if (coordinateBaseEpochMillis == Long.MIN_VALUE) {
            return NaN;
        }
        final long epochMillis = resolveEndTimeMillis(index);
        return series.numFactory().numOf(epochMillis - coordinateBaseEpochMillis);
    }

    private long resolveEndTimeMillis(int index) {
        final var series = getBarSeries();
        if (series == null || index < series.getBeginIndex() || index > series.getEndIndex()) {
            return 0L;
        }
        final Bar bar = series.getBar(index);
        return bar.getEndTime().toEpochMilli();
    }

    /**
     * 配置用于确定不同因素如何影响趋势线候选评估的权重。所有权重都是 0.0 到 1.0 之间的分数百分比，并且总和必须为 1.0（100%）。这些数值以
     * indicator 描述符/JSON 格式序列化，以便用户偏好可以正确地传递。
     */
    public static final class ScoringWeights {
        /**
         * 根据触及趋势线的波段拐点的比例来加权。数值越高，越有利于那些穿过更多波段拐点的趋势线。
         */
        public final double touchCountWeight;

        /**
         * 用于减少超出趋势线的波段拐点。数值越高，对那些出现多次超出趋势线的交易点的惩罚就越重。
         */
        public final double outsideCountWeight;

        /**
         * 该权重用于衡量趋势线是否触及极端波段拐点（最低点代表支撑位，最高点代表阻力位）。数值越高，越有利于包含该极端点的趋势线。
         */
        public final double touchesExtremeWeight;

        /**
         * 用于最小化波段拐点相对于趋势线的平均偏差的权重。 较高的数值有利于那些保持在所有波动价格附近的趋势线。
         */
        public final double averageDeviationWeight;

        /**
         * 权重更倾向于支持更近期的锚定点。数值越高，越支持以更近期的波段拐点作为锚点的趋势线。
         */
        public final double anchorRecencyWeight;

        private ScoringWeights(double touchCountWeight, double touchesExtremeWeight, double outsideCountWeight,
                double averageDeviationWeight, double anchorRecencyWeight) {
            this.touchCountWeight = touchCountWeight;
            this.outsideCountWeight = outsideCountWeight;
            this.touchesExtremeWeight = touchesExtremeWeight;
            this.averageDeviationWeight = averageDeviationWeight;
            this.anchorRecencyWeight = anchorRecencyWeight;
            validateWeights();
        }

        /**
         * 从明确的分数百分比中创建评分权重。所有权重必须在 0.0 到 1.0 之间，并且总和必须为 1.0。
         *
         * @param touchCountWeight       波段拐点触碰次数权重
         * @param touchesExtremeWeight   极端点包含权重
         * @param outsideCountWeight     最小化外部波动的权重
         * @param averageDeviationWeight 用于最小化平均偏差的权重
         * @param anchorRecencyWeight    锚点最近性的权重
         * @return 用指定的值对权重进行评分
         * @throws IllegalArgumentException 如果权重无效或总和不为 1.0
         */
        public static ScoringWeights of(double touchCountWeight, double touchesExtremeWeight, double outsideCountWeight,
                double averageDeviationWeight, double anchorRecencyWeight) {
            return new ScoringWeights(touchCountWeight, touchesExtremeWeight, outsideCountWeight,
                    averageDeviationWeight, anchorRecencyWeight);
        }

        /**
         * 返回默认的评分权重，以平衡地评估所有因素。这些默认值主要依赖于价格匹配度，同时强调极端波动的重要性，对触碰次数给予轻微奖励，并保留少量近期性因素。将其视为“先匹配”的预设设置，无需在其他地方硬编码相关比例。
         *
         * @return 默认评分权重
         */
        public static ScoringWeights defaultWeights() {
            return new ScoringWeights(0.10d, 0.15d, 0.05d, 0.65d, 0.05d);
        }

        /**
         * 返回预设权重，重点强调触碰波段拐点，对超出波段范围的交易给予更严厉的惩罚，并具备足够的偏差控制能力，以使得结果合理。在您希望趋势线能够连接尽可能多的波段拐点时非常有用，即使这会牺牲极端点的锚定效果。
         *
         * @return 评分权重倾向于触碰次数。
         */
        public static ScoringWeights touchCountBiasPreset() {
            return new ScoringWeights(0.55d, 0.05d, 0.20d, 0.15d, 0.05d);
        }

        /**
         * 返回预设权重，同时强调触碰极端波段拐点的重要性，同时还会奖励更多的触碰次数，并使线条与价格走势保持合理的接近。当您希望得到包含最重要波段拐点的趋势线时，此功能非常有用。
         *
         * @return 计算有利于极端点的评分权重
         */
        public static ScoringWeights extremeSwingBiasPreset() {
            return new ScoringWeights(0.20d, 0.50d, 0.10d, 0.15d, 0.05d);
        }

        /**
         * {@link #defaultWeights()} 的别名，以强调这些代表评分权重。
         */
        public static ScoringWeights defaultScoringWeights() {
            return defaultWeights();
        }

        public static Builder builder() {
            return new Builder();
        }

        public static final class Builder {
            private double touchCountWeight = 0.10d;
            private double outsideCountWeight = 0.05d;
            private double touchesExtremeWeight = 0.15d;
            private double averageDeviationWeight = 0.65d;
            private double anchorRecencyWeight = 0.05d;

            public Builder weightForTouchingSwingPoints(double weightFraction) {
                this.touchCountWeight = weightFraction;
                return this;
            }

            public Builder weightForTouchingExtremeSwing(double weightFraction) {
                this.touchesExtremeWeight = weightFraction;
                return this;
            }

            public Builder weightForKeepingSwingsInsideLine(double weightFraction) {
                this.outsideCountWeight = weightFraction;
                return this;
            }

            public Builder weightForStayingCloseToSwings(double weightFraction) {
                this.averageDeviationWeight = weightFraction;
                return this;
            }

            public Builder weightForRecentAnchorPoints(double weightFraction) {
                this.anchorRecencyWeight = weightFraction;
                return this;
            }

            public ScoringWeights build() {
                return new ScoringWeights(touchCountWeight, touchesExtremeWeight, outsideCountWeight,
                        averageDeviationWeight, anchorRecencyWeight);
            }
        }

        private void validateWeights() {
            validateFraction(touchCountWeight, "touchCountWeight");
            validateFraction(touchesExtremeWeight, "touchesExtremeWeight");
            validateFraction(outsideCountWeight, "outsideCountWeight");
            validateFraction(averageDeviationWeight, "averageDeviationWeight");
            validateFraction(anchorRecencyWeight, "anchorRecencyWeight");
            final double sum = touchCountWeight + touchesExtremeWeight + outsideCountWeight + averageDeviationWeight
                    + anchorRecencyWeight;
            final double epsilon = 1e-6;
            if (Math.abs(1.0d - sum) > epsilon) {
                throw new IllegalArgumentException(
                        String.format("Scoring weights must sum to 1.0 (100%%). Got %.6f", sum));
            }
        }

        private void validateFraction(double value, String label) {
            if (Double.isNaN(value) || Double.isInfinite(value) || value < 0.0d || value > 1.0d) {
                throw new IllegalArgumentException(String
                        .format("%s must be between 0.0 and 1.0 (fractional percentage). Got %.6f", label, value));
            }
        }
    }
}
