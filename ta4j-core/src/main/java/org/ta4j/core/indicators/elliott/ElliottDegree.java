/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.Comparator;
import java.util.ArrayList;
import java.time.Duration;
import java.util.Objects;
import java.util.List;

/**
 * 列举常见的艾略特波浪等级。
 *
 * <p>
 * “度”表示相对的时间范围，而不是固定的持续时间。传统艾略特波浪理论文献中常用的范围包括：
 * <ul>
 * <li>{@link #GRAND_SUPERCYCLE}：从数十年到一个世纪的时间跨度</li>
 * <li>{@link #SUPER_CYCLE}: 几十年</li>
 * <li>{@link #CYCLE}：年数</li>
 * <li>{@link #PRIMARY}: 从几个月到几年</li>
 * <li>{@link #INTERMEDIATE}: 周到月</li>
 * <li>{@link #MINOR}: 天数转换为周数</li>
 * <li>{@link #MINUTE}: 小时转换为天数</li>
 * <li>{@link #MINUETTE}: 分钟转换为小时</li>
 * <li>{@link #SUB_MINUETTE}: 分钟及以下</li>
 * </ul>
 *
 * <p>
 * 使用这个枚举来标记您所预期的波动范围和情景。 度数由
 * {@link ElliottSwingIndicator}、{@link ElliottScenarioGenerator} 和
 * {@link ElliottWaveFacade} 消耗，以保持与 K 线分辨率一致的解释方式。
 *
 * <p>
 * 基于 K 线的分析实用指南：
 * <ul>
 * <li>每周 K 线：{@link #CYCLE}, {@link #PRIMARY}, {@link #INTERMEDIATE}；
 * {@link #MINOR} 及以下的等级通常过于细致。</li>
 * <li>每日 K 线：{@link #PRIMARY} 至 {@link #MINUTE}；不建议使用 {@link #MINUETTE} 和
 * {@link #SUB_MINUETTE}。</li>
 * <li>每小时 K 线：{@link #INTERMEDIATE} 至 {@link #MINUETTE}； {@link #SUB_MINUETTE}
 * 需要高分辨率的日内数据。</li>
 * <li>5-15 分钟的时间段 K 线：从 {@link #MINOR} 到
 * {@link #SUB_MINUETTE}；更高级的图表需要更长的历史数据。</li>
 * </ul>
 *
 * <p>
 * 历史长度：在选定的度上，至少要有 2-3 个完整的冲劲+修正序列，并确保典型的波动跨越多根 K 线（而不是单根 K 线的翻转）。对于日线 K
 * 线，一个常见的起点是：
 * <ul>
 * <li>{@link #MINUTE}: 30-90 根 K 线</li>
 * <li>{@link #MINOR}: 60-180 根 K 线</li>
 * <li>{@link #INTERMEDIATE}: 180-400 根 K 线</li>
 * <li>{@link #PRIMARY}: 400-1000 根 K 线数据</li>
 * <li>{@link #CYCLE} 或更高：1000+根 K 线</li>
 * </ul>
 *
 * <p>
 * 如果可用的历史数据低于某个范围，就降低一个等级。一旦历史数据能够舒适地位于上限以上，并且波动显得过于嘈杂，那么可以考虑提高一个等级。
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/e/elliottwavetheory.asp">Investopedia:
 *      艾略特波浪理论</a>
 * @since 0.22.0
 */
public enum ElliottDegree {

    /** 大超级周期波度（多十年至一个世纪的时间跨度）。 */
    GRAND_SUPERCYCLE,

    /** 超级周期波级（以十年为单位）。 */
    SUPER_CYCLE,

    /** 周期波度（年）。 */
    CYCLE,

    /** 主波程度（从几个月到几年）。 */
    PRIMARY,

    /** 中间波段程度（从几周到几个月）。 */
    INTERMEDIATE,

    /** 小周期波级（以天至周为单位）。 */
    MINOR,

    /** 分钟波度（从几小时到几天）。 */
    MINUTE,

    /** Minuette 波度（分钟至小时） */
    MINUETTE,

    /** 子分钟浪的等级（分钟及以下）。 */
    SUB_MINUETTE;

    private static final DegreeRange[] RECOMMENDED_DAYS = { new DegreeRange(20000.0, 0.0),
            new DegreeRange(7000.0, 20000.0), new DegreeRange(1000.0, 7000.0), new DegreeRange(400.0, 1000.0),
            new DegreeRange(180.0, 400.0), new DegreeRange(60.0, 180.0), new DegreeRange(30.0, 90.0),
            new DegreeRange(7.0, 30.0), new DegreeRange(2.0, 7.0) };
    private static final double MIN_RECOMMENDATION_SCORE = 0.5;
    private static final ElliottDegree[] VALUES = values();

    /**
     * 返回此等级在（日历）天内的推荐历史范围。
     *
     * <p>
     * 这些度数并不与单根 K 线的持续时间绑定。此范围表示<em>总</em>历史跨度，该跨度能够在给定的度数范围内产生稳定的波数统计，且不受 K
     * 线分辨率的限制。使用此范围可以选择合适的回溯窗口（例如，通过截取较长的时间序列，仅保留最近的 {@code maxDays} 个数据）。
     *
     * <p>
     * 这个范围是根据与 {@link #getRecommendedDegrees(Duration, int)} 相同的经验法则得出的。
     *
     * @return 推荐的歷史数据跨度以天为单位
     * @since 0.22.3
     */
    public RecommendedHistory recommendedHistoryDays() {
        final DegreeRange range = RECOMMENDED_DAYS[ordinal()];
        return new RecommendedHistory(range.minDays(), range.maxDays());
    }

    /**
     * 计算系列持续时间和 K 线数量与这一级别推荐的历史跨度之间的匹配程度。
     *
     * <p>
     * 得分在 {@code (0.0, 1.0]} 范围内，其中 {@code 1.0} 表示总序列跨度在推荐范围内。低于 {@code 1.0}
     * 的值表示序列长度短于最小值或长于最大值。
     *
     * @param barDuration 每根 K 线的持续时间
     * @param barCount    可用的 K 线数量。
     * @return 拟合得分（0.0 - 1.0）
     * @throws IllegalArgumentException 如果 {@code barCount <= 0} 或持续时间为零/负数
     * @since 0.22.3
     */
    public double historyFitScore(final Duration barDuration, final int barCount) {
        Objects.requireNonNull(barDuration, "barDuration cannot be null");
        if (barCount <= 0) {
            throw new IllegalArgumentException("barCount must be positive");
        }
        if (barDuration.isZero() || barDuration.isNegative()) {
            throw new IllegalArgumentException("barDuration must be positive");
        }

        final double totalDays = toDays(barDuration) * barCount;
        final DegreeRange range = RECOMMENDED_DAYS[ordinal()];
        return range.scoreForDays(totalDays);
    }

    /**
     * 返回更高阶（更大时间周期）的波浪级别。
     *
     * @return 如果已经处于最高位，则为 {@code this} 的高阶位。
     * @since 0.22.0
     */
    public ElliottDegree higherDegree() {
        int currentOrdinal = ordinal();
        return currentOrdinal == 0 ? this : VALUES[currentOrdinal - 1];
    }

    /**
     * 返回下一个较低时间周期的波段等级。
     *
     * @return 如果已经处于最低级别，则使用 {@code this} 作为等级。
     * @since 0.22.0
     */
    public ElliottDegree lowerDegree() {
        int currentOrdinal = ordinal();
        return currentOrdinal == VALUES.length - 1 ? this : VALUES[currentOrdinal + 1];
    }

    /**
     * 返回该度数是否大于或等于指定的度数。
     *
     * @param other 用于比较的等级
     * @return {@code true}：如果这一等级在更长时间范围内大于或等于 {@code other}。
     * @since 0.22.0
     */
    public boolean isHigherOrEqual(final ElliottDegree other) {
        return ordinal() <= other.ordinal();
    }

    /**
     * 返回该程度是否小于或等于指定的程度。
     *
     * @param other 用于比较的等级
     * @return {@code true} 如果此等级较小（时间范围较短）且小于或等于 {@code other}
     * @since 0.22.0
     */
    public boolean isLowerOrEqual(final ElliottDegree other) {
        return ordinal() >= other.ordinal();
    }

    /**
     * 返回给定 K 线持续时间和历史长度对应的推荐艾略特度。这些推荐是启发式的，根据总历史长度与每个度级的典型范围之间的匹配程度进行排序，对于那些对于 K
     * 线持续时间来说过于精细的度级则被过滤掉。
     *
     * <p>
     * 列表按照推荐程度从高到低排序。如果没有符合最低分数阈值的程度，则返回最相近的推荐程度。
     *
     * @param barDuration 每根 K 线的持续时间
     * @param barCount    系列中的 K 线数量
     * @return 推荐的等级顺序列表（先最佳匹配）。
     * @throws IllegalArgumentException 如果 {@code barCount <= 0} 或持续时间为零/负数
     * @since 0.22.0
     */
    public static List<ElliottDegree> getRecommendedDegrees(final Duration barDuration, final int barCount) {
        Objects.requireNonNull(barDuration, "barDuration cannot be null");
        if (barCount <= 0) {
            throw new IllegalArgumentException("barCount must be positive");
        }
        if (barDuration.isZero() || barDuration.isNegative()) {
            throw new IllegalArgumentException("barDuration must be positive");
        }

        double totalDays = toDays(barDuration) * barCount;
        ElliottDegree minimumDegree = minimumDegreeForDuration(barDuration);
        List<Recommendation> recommendations = new ArrayList<>();

        for (ElliottDegree degree : VALUES) {
            if (!degree.isHigherOrEqual(minimumDegree)) {
                continue;
            }
            DegreeRange range = RECOMMENDED_DAYS[degree.ordinal()];
            recommendations
                    .add(new Recommendation(degree, range.scoreForDays(totalDays), range.midpointDistance(totalDays)));
        }

        recommendations.sort(Comparator.comparingDouble(Recommendation::score)
                .reversed()
                .thenComparingDouble(Recommendation::midpointDistance)
                .thenComparing(Recommendation::degree));

        List<ElliottDegree> filtered = recommendations.stream()
                .filter(recommendation -> recommendation.score() >= MIN_RECOMMENDATION_SCORE)
                .map(Recommendation::degree)
                .toList();

        if (!filtered.isEmpty()) {
            return filtered;
        }

        if (recommendations.isEmpty()) {
            return List.of();
        }

        return List.of(recommendations.get(0).degree());
    }

    private static ElliottDegree minimumDegreeForDuration(final Duration barDuration) {
        if (barDuration.compareTo(Duration.ofDays(7)) >= 0) {
            return INTERMEDIATE;
        }
        if (barDuration.compareTo(Duration.ofDays(1)) >= 0) {
            return MINUTE;
        }
        if (barDuration.compareTo(Duration.ofHours(1)) >= 0) {
            return MINUETTE;
        }
        if (barDuration.compareTo(Duration.ofMinutes(15)) > 0) {
            return MINUETTE;
        }
        return SUB_MINUETTE;
    }

    private static double toDays(final Duration barDuration) {
        return barDuration.toMillis() / (double) Duration.ofDays(1).toMillis();
    }

    /**
     * 推荐的歷史數據範圍以天為單位。
     *
     * <p>
     * {@code maxDays} 可能升级为 {@code 0.0}，以表示无上限的范围（例如，在非常高的度数情况下）。
     *
     * @param minDays 最低推荐的天数（&gt; 0）
     * @param maxDays 推荐最长天数（&gt;=0）或无限制情况下的 {@code 0.0}
     * @since 0.22.3
     */
    public record RecommendedHistory(double minDays, double maxDays) {

        public RecommendedHistory {
            if (minDays <= 0.0) {
                throw new IllegalArgumentException("minDays must be positive");
            }
            if (maxDays < 0.0) {
                throw new IllegalArgumentException("maxDays must be >= 0.0");
            }
            if (maxDays > 0.0 && maxDays < minDays) {
                throw new IllegalArgumentException("maxDays must be >= minDays when bounded");
            }
        }

        /**
         * @return {@code true} 当 {@code maxDays} 为正上限时
         * @since 0.22.3
         */
        public boolean hasMax() {
            return maxDays > 0.0;
        }
    }

    private record Recommendation(ElliottDegree degree, double score, double midpointDistance) {
    }

    private record DegreeRange(double minDays, double maxDays) {

        private double scoreForDays(final double totalDays) {
            if (totalDays < minDays) {
                return totalDays / minDays;
            }
            if (maxDays > 0.0 && totalDays > maxDays) {
                return maxDays / totalDays;
            }
            return 1.0;
        }

        private double midpointDistance(final double totalDays) {
            if (totalDays < minDays) {
                return minDays - totalDays;
            }
            if (maxDays <= 0.0) {
                return 0.0;
            }
            if (totalDays > maxDays) {
                return totalDays - maxDays;
            }
            return Math.abs(totalDays - ((minDays + maxDays) / 2.0));
        }
    }
}
