/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.ta4j.core.analysis.elliott.StudyReport.PartitionMetrics;

/**
 * 在 Elliott 研究过程中，采用紧凑的比较行、空引用摘要、CSV 格式和 Markdown 格式输出结果。
 *
 * <p>
 * 每一行都会将一个分区的某个观测 {@link StudyReport}
 * 指标与同一分区的匹配空集成在成员级数值进行比较。空摘要是一种非推断性参考区间，而非观测效应的置信区间；所报告的排名是一种经验性参考排名，而非精确的引导法p
 * 值。
 * </p>
 *
 * @since 0.25.1
 */
final class ElliottResearchReport {

    static final String AVAILABLE = "available";
    static final String UNAVAILABLE = "unavailable";
    static final String NOT_COMPARABLE = "not-comparable";

    private static final double LOW_QUANTILE = 0.025d;
    private static final double MEDIAN_QUANTILE = 0.5d;
    private static final double HIGH_QUANTILE = 0.975d;
    private static final double RANK_EPSILON = 1.0e-9d;
    private static final MathContext DISPLAY_PRECISION = new MathContext(4);
    private static final String EVIDENCE_NOT_CAPTURED = "evidence not captured";
    private static final Set<String> AVAILABILITIES = Set.of(AVAILABLE, UNAVAILABLE, NOT_COMPARABLE);
    private static final Map<String, Metric> METRICS_BY_ID = Arrays.stream(Metric.values())
            .collect(Collectors.toUnmodifiableMap(Metric::id, Function.identity()));
    private static final List<String> ROW_HEADER = List.of("key", "dataset", "asset", "section", "mode", "grammar",
            "activeRules", "detector", "policy", "partition", "metric", "nullBlockLength", "observed", "numerator",
            "denominator", "validNullMembers", "requestedNullMembers", "unavailableNullMembers", "nullMedian",
            "nullLow", "nullHigh", "observedMinusNullMedian", "empiricalReferenceRank", "availability");
    private static final List<String> COVERAGE_HEADER = List.of("dataset", "asset", "requestedFrom", "requestedTo",
            "effectiveFrom", "effectiveTo", "bars", "status", "message");
    private static final Set<String> COVERAGE_STATUSES = Set.of("complete", "partial", "failed");

    private ElliottResearchReport() {
    }

    /**
     * 报告用于比较的度量指标；{@code matchRate} 因研究关注的是占用率而非匹配情况，故未列出。
     */
    enum Metric {
        COMPLETE_OCCUPANCY("completeOccupancyRate", false, PartitionMetrics::completeOccupancyRate,
                PartitionMetrics::completeCount, PartitionMetrics::evaluationCount),
        AMBIGUOUS("ambiguousRate", false, PartitionMetrics::ambiguousRate, PartitionMetrics::ambiguousCount,
                PartitionMetrics::evaluationCount),
        NO_MATCH("noMatchRate", false, PartitionMetrics::noMatchRate, PartitionMetrics::noMatchCount,
                PartitionMetrics::evaluationCount),
        CONFIRMATION_LAG("confirmationLagBars", false, PartitionMetrics::confirmationLagBars, null, null),
        LABEL_STABILITY("labelStabilityJaccard", false, PartitionMetrics::labelStabilityJaccard, null, null),
        EVIDENCE_PASS("evidencePassRate", true, PartitionMetrics::evidencePassRate, PartitionMetrics::evidencePassCount,
                PartitionMetrics::evidenceEvaluationCount),
        JOINT_PASS("jointPassRate", true, PartitionMetrics::jointPassRate, PartitionMetrics::jointPassCount,
                PartitionMetrics::jointEvaluationCount);

        private final String id;
        private final boolean evidence;
        private final Function<PartitionMetrics, Double> value;
        private final Function<PartitionMetrics, Long> numerator;
        private final Function<PartitionMetrics, Long> denominator;

        Metric(final String id, final boolean evidence, final Function<PartitionMetrics, Double> value,
                final Function<PartitionMetrics, Long> numerator, final Function<PartitionMetrics, Long> denominator) {
            this.id = id;
            this.evidence = evidence;
            this.value = value;
            this.numerator = numerator;
            this.denominator = denominator;
        }

        String id() {
            return id;
        }

        double value(final PartitionMetrics metrics) {
            return value.apply(metrics);
        }

        /** @return 分子支持，或者当报告为空时，为 {@code null} */
        Long numerator(final PartitionMetrics metrics) {
            return numerator == null ? null : numerator.apply(metrics);
        }

        /** @return 分母支持，或者当报告中没有分母时使用的 {@code null} */
        Long denominator(final PartitionMetrics metrics) {
            return denominator == null ? null : denominator.apply(metrics);
        }
    }

    /**
     * 解析稳定比较键
     *
     * @param nullBlockLength 空块长度，或当不适用时为 {@code -1}
     */
    record Key(String dataset, String section, String mode, String detector, String partition, String metric,
            int nullBlockLength) {

        Key {
            requireKeyPart(dataset, "dataset");
            requireKeyPart(section, "section");
            requireKeyPart(mode, "mode");
            requireKeyPart(detector, "detector");
            requireKeyPart(partition, "partition");
            requireKeyPart(metric, "metric");
            if (nullBlockLength < -1 || nullBlockLength == 0) {
                throw new IllegalArgumentException("nullBlockLength must be positive or -1, was " + nullBlockLength);
            }
        }

        @Override
        public String toString() {
            return String.join("|", dataset, section, mode, detector, partition, metric,
                    nullBlockLength < 0 ? "b-" : "b" + nullBlockLength);
        }
    }

    /**
     * 将观测到的度量值与其零参考值进行简洁的比较。
     *
     * @param numerator   观察到的分子，或未报告时记为 {@code null}
     * @param denominator 已记录的支撑点，或当未报告时记为 {@code null}
     */
    record Row(String dataset, String asset, String section, String mode, String grammar, List<String> activeRules,
            String detector, String policy, String partition, String metric, int nullBlockLength, double observed,
            Long numerator, Long denominator, int validNullMembers, int requestedNullMembers,
            int unavailableNullMembers, double nullMedian, double nullLow, double nullHigh,
            double observedMinusNullMedian, double empiricalReferenceRank, String availability) {

        Row {
            requireText(asset, "asset");
            requireText(grammar, "grammar");
            requireText(policy, "policy");
            activeRules = List.copyOf(activeRules);
            for (final String rule : activeRules) {
                if (rule.isBlank() || rule.contains(";")) {
                    throw new IllegalArgumentException("active rule ids must be non-blank without ';': " + rule);
                }
            }
            if (!AVAILABILITIES.contains(availability)) {
                throw new IllegalArgumentException("unknown availability: " + availability);
            }
            validateNullComparison(nullBlockLength, observed, validNullMembers, requestedNullMembers,
                    unavailableNullMembers, nullMedian, nullLow, nullHigh, observedMinusNullMedian,
                    empiricalReferenceRank, availability);
            new Key(dataset, section, mode, detector, partition, metric, nullBlockLength);
            final Metric definition = METRICS_BY_ID.get(metric);
            if (definition == null) {
                throw new IllegalArgumentException("unknown metric: " + metric);
            }
            if (definition.numerator == null) {
                if (numerator != null || denominator != null) {
                    throw new IllegalArgumentException(
                            "non-rate metrics must not carry numerator or denominator: " + metric);
                }
            } else {
                if (numerator == null || denominator == null || numerator < 0 || denominator < 0
                        || numerator > denominator) {
                    throw new IllegalArgumentException(
                            "rate metrics require non-null non-negative numerator <= denominator: " + metric);
                }
                final double expected = denominator == 0 ? Double.NaN : numerator / (double) denominator;
                if (Double.compare(observed, expected) != 0) {
                    throw new IllegalArgumentException(
                            "observed must equal numerator / denominator for rate metric: " + metric);
                }
            }
        }

        /** @return 此行的稳定检查键 */
        String key() {
            return new Key(dataset, section, mode, detector, partition, metric, nullBlockLength).toString();
        }
    }

    /**
     * 数据集覆盖条目
     *
     * @param requestedFrom ISO-8601 要求的起始时间，未知时为空
     * @param requestedTo   要求的 ISO-8601 格式结束时间，未知时留空
     * @param effectiveFrom ISO-8601 生效的起始时间，未知时为空
     * @param effectiveTo   有效的 ISO-8601 格式结束时间，未知时留空
     * @param status        {@code complete}、{@code partial} 或 {@code failed}
     */
    record CoverageRow(String dataset, String asset, String requestedFrom, String requestedTo, String effectiveFrom,
            String effectiveTo, int bars, String status, String message) {

        CoverageRow {
            requireText(dataset, "dataset");
            requireText(asset, "asset");
            requestedFrom = requestedFrom == null ? "" : requestedFrom;
            requestedTo = requestedTo == null ? "" : requestedTo;
            effectiveFrom = effectiveFrom == null ? "" : effectiveFrom;
            effectiveTo = effectiveTo == null ? "" : effectiveTo;
            message = message == null ? "" : message;
            if (bars < 0) {
                throw new IllegalArgumentException("bars must not be negative");
            }
            if (!COVERAGE_STATUSES.contains(status)) {
                throw new IllegalArgumentException("unknown coverage status: " + status);
            }
        }
    }

    /**
     * 会员级别的空引用摘要。
     *
     * @param requested   配置的集成大小B
     * @param valid       具有有限值的成员
     * @param unavailable 请求的成员中没有有限值
     * @param median      最近邻中位数，当 {@code valid == 0} 时，NaN
     * @param low         最近排名 2.5%的分位数，当 {@code valid == 0} 时，NaN
     * @param high        最近等级 97.5%分位数，当 {@code valid == 0} 时取 NaN
     */
    record NullReference(int requested, int valid, int unavailable, double median, double low, double high) {

        NullReference {
            validateNullSummary(requested, valid, unavailable, median, low, high);
        }

        boolean available() {
            return valid > 0;
        }
    }

    private static void validateNullSummary(final int requested, final int valid, final int unavailable,
            final double median, final double low, final double high) {
        if (requested < 0 || valid < 0 || unavailable < 0 || (long) valid + unavailable != requested) {
            throw new IllegalArgumentException(
                    "null member counts must be non-negative and valid + unavailable must equal requested");
        }
        if (valid == 0) {
            if (!Double.isNaN(median) || !Double.isNaN(low) || !Double.isNaN(high)) {
                throw new IllegalArgumentException("null quantiles must be unavailable when no member is valid");
            }
        } else if (!Double.isFinite(low) || !Double.isFinite(median) || !Double.isFinite(high) || low > median
                || median > high) {
            throw new IllegalArgumentException(
                    "valid null members require finite ordered nullLow <= nullMedian <= nullHigh");
        }
        if (valid > 0 && ((nearestRankPosition(valid, LOW_QUANTILE) == nearestRankPosition(valid, MEDIAN_QUANTILE)
                && Double.compare(low, median) != 0)
                || (nearestRankPosition(valid, MEDIAN_QUANTILE) == nearestRankPosition(valid, HIGH_QUANTILE)
                        && Double.compare(median, high) != 0))) {
            throw new IllegalArgumentException("null quantiles at the same nearest-rank position must agree");
        }
    }

    private static void validateNullComparison(final int blockLength, final double observed, final int valid,
            final int requested, final int unavailable, final double median, final double low, final double high,
            final double difference, final double rank, final String availability) {
        validateNullSummary(requested, valid, unavailable, median, low, high);
        if (Double.isInfinite(observed)) {
            throw new IllegalArgumentException("observed must be finite or unavailable");
        }
        if (blockLength == 0 || blockLength < -1 || (blockLength < 0 ? requested != 0 : requested == 0)) {
            throw new IllegalArgumentException("null block length and requested member count are inconsistent");
        }
        final boolean comparable = blockLength > 0 && valid > 0 && Double.isFinite(observed);
        final String expected = comparable ? AVAILABLE
                : blockLength < 0 && Double.isFinite(observed) ? NOT_COMPARABLE : UNAVAILABLE;
        if (!expected.equals(availability)) {
            throw new IllegalArgumentException(
                    "availability must be " + expected + " for the observed and null values");
        }
        if (!comparable) {
            if (!Double.isNaN(difference) || !Double.isNaN(rank)) {
                throw new IllegalArgumentException("unavailable null comparisons cannot carry a difference or rank");
            }
            return;
        }
        if (!Double.isFinite(difference) || Double.compare(difference, observed - median) != 0) {
            throw new IllegalArgumentException("observedMinusNullMedian must equal observed - nullMedian");
        }
        final double denominator = valid + 1.0d;
        if (!Double.isFinite(rank) || rank <= 0.0d || rank > 1.0d
                || Double.compare(rank, Math.rint(rank * denominator) / denominator) != 0) {
            throw new IllegalArgumentException(
                    "empiricalReferenceRank must be k / (validNullMembers + 1), for 1 <= k <= validNullMembers + 1");
        }
        final long atLeast = Math.round(rank * denominator) - 1L;
        validateQuantileRank(observed, low, nearestRankPosition(valid, LOW_QUANTILE), valid, atLeast);
        validateQuantileRank(observed, median, nearestRankPosition(valid, MEDIAN_QUANTILE), valid, atLeast);
        validateQuantileRank(observed, high, nearestRankPosition(valid, HIGH_QUANTILE), valid, atLeast);
    }

    private static void validateQuantileRank(final double observed, final double quantile, final int position,
            final int valid, final long atLeast) {
        if (observed <= quantile ? atLeast < (long) valid - position + 1 : atLeast > (long) valid - position) {
            throw new IllegalArgumentException("empiricalReferenceRank contradicts the null nearest-rank quantiles");
        }
    }

    /**
     * 两个模式导致一个生成的空成员出现差异。
     *
     * @param partition   划分出两个成员类别
     * @param memberIndex 该分区内生成的成员索引
     * @param difference  被减数减去减数，当两者都不明确时，结果为 NaN
     */
    record PairedDifference(String partition, int memberIndex, double difference) {
    }

    private record NullSource(int blockLength, int requested, List<StudyReport.NullMemberMetrics> members) {
    }

    /**
     * 解析由 {@link Row#key()} 生成的比较键。
     *
     * @param text 关键文本
     * @return 七个关键部分
     * @throws IllegalArgumentException 在格式错误时保持预期格式
     */
    static Key parseKey(final String text) {
        final String expected = "expected dataset|section|mode|detector|partition|metric|b<blockLength> "
                + "(seven non-blank '|'-separated parts, last 'b-' or 'b<positive integer>')";
        if (text == null) {
            throw new IllegalArgumentException("Malformed comparison key: null; " + expected);
        }
        final String[] parts = text.split("\\|", -1);
        if (parts.length != 7) {
            throw new IllegalArgumentException(
                    "Malformed comparison key '" + text + "': found " + parts.length + " part(s); " + expected);
        }
        for (final String part : parts) {
            if (part.isBlank()) {
                throw new IllegalArgumentException("Malformed comparison key '" + text + "': blank part; " + expected);
            }
        }
        final String block = parts[6];
        final int blockLength = "b-".equals(block) ? -1 : blockLength(block);
        if (blockLength == 0) {
            throw new IllegalArgumentException(
                    "Malformed comparison key '" + text + "': bad block token '" + block + "'; " + expected);
        }
        return new Key(parts[0], parts[1], parts[2], parts[3], parts[4], parts[5], blockLength);
    }

    /**
     * @return {@code b<n>} 标记的正数块长度，或在格式错误或超出整数范围时为 0。
     */
    private static int blockLength(final String block) {
        if (!block.matches("b[1-9][0-9]*")) {
            return 0;
        }
        try {
            return Integer.parseInt(block.substring(1));
        } catch (final NumberFormatException outOfRange) {
            return 0;
        }
    }

    /**
     * 构建一个数据集报告的比较行。
     *
     * @param datasetId 在键和文件名中使用的数据集标识符。
     * @param report    研究报告
     * @return 按报告顺序排列的具有唯一键的行
     */
    static List<Row> comparisons(final String datasetId, final StudyReport report) {
        Objects.requireNonNull(report, "report");
        final String asset = report.assetId();
        final String detector = report.primaryDetector();
        final List<Row> rows = new ArrayList<>();
        for (final StudyReport.ModeReport mode : report.h1().modes()) {
            rows.addAll(modeRows(datasetId, asset, "h1", mode, detector, grammarPolicy(mode),
                    grammarSources(report, mode.grammar())));
        }
        for (final StudyReport.ModeReport mode : report.h2().modes()) {
            rows.addAll(modeRows(datasetId, asset, "h2", mode, detector,
                    mode.activeRuleIds().isEmpty() ? "kernel-topology" : "kernel-topology+evidence",
                    modeSources(report, mode)));
        }
        for (final StudyReport.ModeReport mode : report.competingGrammars()) {
            rows.addAll(modeRows(datasetId, asset, "competing", mode, detector, grammarPolicy(mode),
                    grammarSources(report, mode.grammar())));
        }
        for (final StudyReport.DetectorResult result : report.robustness().detectors()) {
            rows.addAll(modeRows(datasetId, asset, "robustness", result.mode(), result.name(), "robustness-detector",
                    List.of()));
        }
        final Set<String> keys = new HashSet<>();
        for (final Row row : rows) {
            if (!keys.add(row.key())) {
                throw new IllegalStateException("Duplicate comparison key: " + row.key());
            }
        }
        return List.copyOf(rows);
    }

    private static String grammarPolicy(final StudyReport.ModeReport mode) {
        final boolean kernel = Arrays.stream(TopologyGrammar.values())
                .anyMatch(grammar -> grammar.name().equals(mode.grammar()));
        return kernel ? "kernel-topology" : "unmatched-recognizer";
    }

    private static List<NullSource> grammarSources(final StudyReport report, final String grammar) {
        final List<NullSource> sources = new ArrayList<>();
        for (final StudyReport.NullReport nullReport : report.nulls()) {
            if (nullReport.grammar().equals(grammar)) {
                sources.add(new NullSource(nullReport.blockLength(), nullReport.ensembleSize(), nullReport.members()));
            }
        }
        return sources;
    }

    private static List<NullSource> modeSources(final StudyReport report, final StudyReport.ModeReport mode) {
        final List<NullSource> sources = new ArrayList<>();
        for (final StudyReport.NullReport nullReport : report.nulls()) {
            if (!nullReport.grammar().equals(mode.grammar())) {
                continue;
            }
            for (final StudyReport.NullModeReport nullMode : nullReport.modes()) {
                if (nullMode.mode().equals(mode.mode())) {
                    sources.add(
                            new NullSource(nullReport.blockLength(), nullReport.ensembleSize(), nullMode.members()));
                }
            }
        }
        return sources;
    }

    private static List<Row> modeRows(final String datasetId, final String asset, final String section,
            final StudyReport.ModeReport mode, final String detector, final String policy,
            final List<NullSource> sources) {
        final boolean withEvidence = !mode.activeRuleIds().isEmpty();
        final List<Row> rows = new ArrayList<>();
        for (final PartitionMetrics partition : mode.partitions()) {
            for (final Metric metric : Metric.values()) {
                if (metric.evidence && !withEvidence) {
                    continue;
                }
                final double observed = metric.value(partition);
                final Long numerator = metric.numerator(partition);
                final Long denominator = metric.denominator(partition);
                if (sources.isEmpty()) {
                    rows.add(new Row(datasetId, asset, section, mode.mode(), mode.grammar(), mode.activeRuleIds(),
                            detector, policy, partition.partition(), metric.id(), -1, observed, numerator, denominator,
                            0, 0, 0, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                            Double.isFinite(observed) ? NOT_COMPARABLE : UNAVAILABLE));
                    continue;
                }
                for (final NullSource source : sources) {
                    final double[] memberValues = source.members()
                            .stream()
                            .filter(member -> member.partition().equals(partition.partition()))
                            .mapToDouble(member -> metric.value(member.partitions().get(0)))
                            .toArray();
                    final NullReference reference = summarize(memberValues, source.requested());
                    final boolean comparable = Double.isFinite(observed) && reference.available();
                    rows.add(new Row(datasetId, asset, section, mode.mode(), mode.grammar(), mode.activeRuleIds(),
                            detector, policy, partition.partition(), metric.id(), source.blockLength(), observed,
                            numerator, denominator, reference.valid(), reference.requested(), reference.unavailable(),
                            reference.median(), reference.low(), reference.high(),
                            comparable ? observed - reference.median() : Double.NaN,
                            comparable ? referenceRank(observed, memberValues) : Double.NaN,
                            comparable ? AVAILABLE : UNAVAILABLE));
                }
            }
        }
        return rows;
    }

    /**
     * 对有限成员中的成员级空值进行汇总，每个成员具有相同的权重。 分位数是指排序后的有限值中的最近等级
     * {@code x[ceil(q * B) - 1]}，其中B 是有限成员计数；目前没有现有的项目辅助工具采用这种惯例。
     *
     * @param memberValues 每个生成的成员对应一个值；非有限值被定义为未定义。
     * @param requested    配置好的集成规模
     * @return 计数加上中位数以及 2.5%/97.5%的参考分位数
     */
    static NullReference summarize(final double[] memberValues, final int requested) {
        final double[] finite = Arrays.stream(memberValues).filter(Double::isFinite).sorted().toArray();
        if (memberValues.length > requested) {
            throw new IllegalArgumentException(
                    "member values (" + memberValues.length + ") exceed requested members (" + requested + ")");
        }
        final int valid = finite.length;
        if (valid == 0) {
            return new NullReference(requested, 0, requested, Double.NaN, Double.NaN, Double.NaN);
        }
        return new NullReference(requested, valid, requested - valid, nearestRank(finite, MEDIAN_QUANTILE),
                nearestRank(finite, LOW_QUANTILE), nearestRank(finite, HIGH_QUANTILE));
    }

    /**
     * 上尾经验参考等级 {@code (1 + count(null >= observed)) / (B + 1)} 在有限成员上；并非精确的引导随机化p
     * 值。
     *
     * @param observed     观测值
     * @param memberValues 每个生成的成员有一个值；非有限值被忽略
     * @return 排名，或者当观测值或每个成员都未定义时的 NaN
     */
    static double referenceRank(final double observed, final double[] memberValues) {
        if (!Double.isFinite(observed)) {
            return Double.NaN;
        }
        int valid = 0;
        int atLeast = 0;
        for (final double value : memberValues) {
            if (Double.isFinite(value)) {
                valid++;
                if (value >= observed) {
                    atLeast++;
                }
            }
        }
        return valid == 0 ? Double.NaN : (1.0d + atLeast) / (valid + 1.0d);
    }

    private static double nearestRank(final double[] sorted, final double quantile) {
        return sorted[nearestRankPosition(sorted.length, quantile) - 1];
    }

    private static int nearestRankPosition(final int count, final double quantile) {
        final int rank = (int) Math.ceil(quantile * count - RANK_EPSILON);
        return Math.min(count, Math.max(1, rank));
    }

    /**
     * 将每个生成的成员列表中的空模式成员列表进行配对和分区处理。一个成员只能与同一索引中同一分区内的其他成员进行配对；
     * 不同分区磁带中的匹配成员数量永远不会成对出现。
     *
     * @param minuend    第一模式成员
     * @param subtrahend 第二模式的成员
     * @param metric     差异度量
     * @return 每个减数对有一个差异，按顺序排序。
     * @throws IllegalArgumentException 当某个成员没有相同的分区对应项，或者列表重复某个成员时
     */
    static List<PairedDifference> pairedDifferences(final List<StudyReport.NullMemberMetrics> minuend,
            final List<StudyReport.NullMemberMetrics> subtrahend, final Metric metric) {
        final Map<String, StudyReport.NullMemberMetrics> counterparts = new HashMap<>();
        for (final StudyReport.NullMemberMetrics member : subtrahend) {
            if (counterparts.put(memberId(member), member) != null) {
                throw new IllegalArgumentException("Repeated null member " + memberId(member) + " in subtrahend");
            }
        }
        final Set<String> paired = new HashSet<>();
        final List<PairedDifference> differences = new ArrayList<>(minuend.size());
        for (final StudyReport.NullMemberMetrics member : minuend) {
            final StudyReport.NullMemberMetrics counterpart = counterparts.get(memberId(member));
            if (counterpart == null || !paired.add(memberId(member))) {
                throw new IllegalArgumentException("Null member " + memberId(member)
                        + " has no unique counterpart in the same partition; cross-partition pairing is refused");
            }
            final double left = metric.value(member.partitions().get(0));
            final double right = metric.value(counterpart.partitions().get(0));
            differences.add(new PairedDifference(member.partition(), member.memberIndex(),
                    Double.isFinite(left) && Double.isFinite(right) ? left - right : Double.NaN));
        }
        if (paired.size() != counterparts.size()) {
            throw new IllegalArgumentException(
                    "Subtrahend contains null members without a same-partition counterpart in the minuend");
        }
        return List.copyOf(differences);
    }

    private static String memberId(final StudyReport.NullMemberMetrics member) {
        return member.partition() + "#" + member.memberIndex();
    }

    /**
     * 以 RFC 4180 CSV 格式写入比较行。数字为纯十进制文本； 未定义的值和不适用的块长度是指空单元格。
     *
     * @param path 目标文件；会创建父目录
     * @param rows 要写入的行
     */
    static void writeCsv(final Path path, final List<Row> rows) {
        final List<List<String>> table = new ArrayList<>(rows.size());
        for (final Row row : rows) {
            table.add(List.of(row.key(), row.dataset(), row.asset(), row.section(), row.mode(), row.grammar(),
                    String.join(";", row.activeRules()), row.detector(), row.policy(), row.partition(), row.metric(),
                    row.nullBlockLength() < 0 ? "" : Integer.toString(row.nullBlockLength()), plain(row.observed()),
                    row.numerator() == null ? "" : row.numerator().toString(),
                    row.denominator() == null ? "" : row.denominator().toString(),
                    count(row.validNullMembers(), row.requestedNullMembers()),
                    count(row.requestedNullMembers(), row.requestedNullMembers()),
                    count(row.unavailableNullMembers(), row.requestedNullMembers()), plain(row.nullMedian()),
                    plain(row.nullLow()), plain(row.nullHigh()), plain(row.observedMinusNullMedian()),
                    plain(row.empiricalReferenceRank()), row.availability()));
        }
        writeTable(path, ROW_HEADER, table);
    }

    /**
     * 阅读由 {@link #writeCsv(Path, List)} 编写的行。
     *
     * @param path CSV 文件
     * @return 行与写入的行相等
     * @throws IllegalArgumentException 当格式错误时，命名文件和行
     */
    static List<Row> readCsv(final Path path) {
        try {
            return readCsv(path, Files.readAllBytes(path));
        } catch (final IOException exception) {
            throw new UncheckedIOException("Unable to read " + path, exception);
        }
    }

    static List<Row> readCsv(final Path path, final byte[] bytes) {
        final List<List<String>> table = parseCsv(path, new String(bytes, StandardCharsets.UTF_8));
        if (table.isEmpty() || !table.get(0).equals(ROW_HEADER)) {
            throw new IllegalArgumentException(path + ":1: unexpected header, expected " + ROW_HEADER);
        }
        final List<Row> rows = new ArrayList<>(table.size() - 1);
        final Set<String> keys = new HashSet<>();
        for (int line = 1; line < table.size(); line++) {
            final List<String> cells = table.get(line);
            final String where = path + ":" + (line + 1);
            if (cells.size() != ROW_HEADER.size()) {
                throw new IllegalArgumentException(
                        where + ": expected " + ROW_HEADER.size() + " cells but found " + cells.size());
            }
            try {
                final Row row = new Row(cells.get(1), cells.get(2), cells.get(3), cells.get(4), cells.get(5),
                        cells.get(6).isEmpty() ? List.of() : List.of(cells.get(6).split(";", -1)), cells.get(7),
                        cells.get(8), cells.get(9), cells.get(10),
                        cells.get(11).isEmpty() ? -1 : Integer.parseInt(cells.get(11)), number(cells.get(12)),
                        cells.get(13).isEmpty() ? null : Long.valueOf(cells.get(13)),
                        cells.get(14).isEmpty() ? null : Long.valueOf(cells.get(14)),
                        Integer.parseInt(cells.get(15).isEmpty() ? "0" : cells.get(15)),
                        Integer.parseInt(cells.get(16).isEmpty() ? "0" : cells.get(16)),
                        Integer.parseInt(cells.get(17).isEmpty() ? "0" : cells.get(17)), number(cells.get(18)),
                        number(cells.get(19)), number(cells.get(20)), number(cells.get(21)), number(cells.get(22)),
                        cells.get(23));
                final String key = row.key();
                if (!key.equals(cells.get(0))) {
                    throw new IllegalArgumentException("key column '" + cells.get(0) + "' does not match row fields");
                }
                if (!keys.add(key)) {
                    throw new IllegalArgumentException("Duplicate comparison key: " + key);
                }
                rows.add(row);
            } catch (final IllegalArgumentException exception) {
                throw new IllegalArgumentException(where + ": " + exception.getMessage(), exception);
            }
        }
        return List.copyOf(rows);
    }

    /**
     * 将数据集覆盖表按照 RFC 4180 CSV 格式编写。
     *
     * @param path     目标文件；会创建父目录
     * @param coverage 覆盖条目
     */
    static void writeCoverage(final Path path, final List<CoverageRow> coverage) {
        final List<List<String>> table = new ArrayList<>(coverage.size());
        for (final CoverageRow row : coverage) {
            table.add(List.of(row.dataset(), row.asset(), row.requestedFrom(), row.requestedTo(), row.effectiveFrom(),
                    row.effectiveTo(), Integer.toString(row.bars()), row.status(), row.message()));
        }
        writeTable(path, COVERAGE_HEADER, table);
    }

    /**
     * 显示简洁的运行摘要
     *
     * @param title            文档标题
     * @param coverage         数据集覆盖项
     * @param rows             所有数据集中的比较行
     * @param tracedDatasets   那些已捕获并验证了观测数据集；其他数据集的行则未捕获到相关证据。
     * @param recaptureCommand 用于捕捉 trace 的 exact 命令；当任何行的数据集不在
     *                         {@code tracedDatasets} 中时，此命令是必需的。
     * @return Markdown 文本
     */
    static String summaryMarkdown(final String title, final List<CoverageRow> coverage, final List<Row> rows,
            final Set<String> tracedDatasets, final String recaptureCommand) {
        final List<String> untraced = rows.stream()
                .map(Row::dataset)
                .distinct()
                .filter(dataset -> !tracedDatasets.contains(dataset))
                .toList();
        if (!untraced.isEmpty() && (recaptureCommand == null || recaptureCommand.isBlank())) {
            throw new IllegalArgumentException("recaptureCommand is required when a trace was not captured");
        }
        final StringBuilder markdown = new StringBuilder();
        markdown.append("# ").append(title).append("\n\n");
        markdown.append("- The null band is a non-inferential reference band (member-level nearest-rank 2.5%-97.5% ")
                .append("quantiles, equal weight per finite member); it is not a confidence interval.\n");
        markdown.append("- The rank is an empirical reference rank, (1 + count(null >= observed)) / (valid + 1); ")
                .append("it is not a p-value.\n");
        markdown.append("- Rows are per partition; null members of different partitions are never pooled.\n\n");
        markdown.append("## Coverage\n\n");
        markdown.append("| dataset | asset | requested | effective | bars | status | message |\n");
        markdown.append("|---|---|---|---|---|---|---|\n");
        for (final CoverageRow row : coverage) {
            markdown.append("| ")
                    .append(cell(row.dataset()))
                    .append(" | ")
                    .append(cell(row.asset()))
                    .append(" | ")
                    .append(cell(range(row.requestedFrom(), row.requestedTo())))
                    .append(" | ")
                    .append(cell(range(row.effectiveFrom(), row.effectiveTo())))
                    .append(" | ")
                    .append(row.bars())
                    .append(" | ")
                    .append(row.status())
                    .append(" | ")
                    .append(cell(row.message()))
                    .append(" |\n");
        }
        final Map<String, List<Row>> byDataset = new LinkedHashMap<>();
        for (final Row row : rows) {
            byDataset.computeIfAbsent(row.dataset(), ignored -> new ArrayList<>()).add(row);
        }
        markdown.append("\n## Comparisons\n");
        for (final Map.Entry<String, List<Row>> entry : byDataset.entrySet()) {
            final List<Row> available = entry.getValue()
                    .stream()
                    .filter(row -> AVAILABLE.equals(row.availability()))
                    .toList();
            markdown.append("\n### ").append(entry.getKey()).append("\n\n");
            markdown.append("| key | observed | n/d | null median | band 2.5%-97.5% | obs - median | rank | ")
                    .append("valid/requested | evidence |\n");
            markdown.append("|---|---|---|---|---|---|---|---|---|\n");
            for (final Row row : available) {
                markdown.append("| `")
                        .append(row.key().replace("|", "\\|"))
                        .append("` | ")
                        .append(display(row.observed()))
                        .append(" | ")
                        .append(support(row))
                        .append(" | ")
                        .append(display(row.nullMedian()))
                        .append(" | ")
                        .append(display(row.nullLow()))
                        .append(" - ")
                        .append(display(row.nullHigh()))
                        .append(" | ")
                        .append(display(row.observedMinusNullMedian()))
                        .append(" | ")
                        .append(display(row.empiricalReferenceRank()))
                        .append(" | ")
                        .append(row.validNullMembers())
                        .append("/")
                        .append(row.requestedNullMembers())
                        .append(" | ")
                        .append(tracedDatasets.contains(row.dataset()) ? "trace captured" : EVIDENCE_NOT_CAPTURED)
                        .append(" |\n");
            }
            final int others = entry.getValue().size() - available.size();
            if (others > 0) {
                markdown.append("\n")
                        .append(others)
                        .append(" unavailable or not-comparable row(s) omitted; see comparisons.csv.\n");
            }
        }
        if (!untraced.isEmpty()) {
            markdown.append("\n## Evidence\n\nEvidence not captured for ")
                    .append(String.join(", ", untraced))
                    .append(". Recapture with:\n\n```\n")
                    .append(recaptureCommand)
                    .append("\n```\n");
        }
        return markdown.toString();
    }

    private static String support(final Row row) {
        return row.numerator() == null || row.denominator() == null ? "-" : row.numerator() + "/" + row.denominator();
    }

    private static String range(final String from, final String to) {
        return from.isEmpty() && to.isEmpty() ? "" : from + " to " + to;
    }

    private static String display(final double value) {
        return Double.isFinite(value)
                ? BigDecimal.valueOf(value).round(DISPLAY_PRECISION).stripTrailingZeros().toPlainString()
                : "-";
    }

    private static String cell(final String text) {
        return text.replace("|", "\\|").replace("\r", " ").replace("\n", " ");
    }

    static String plain(final double value) {
        if (!Double.isFinite(value)) {
            return "";
        }
        return value == 0.0d ? "0" : BigDecimal.valueOf(value).toPlainString();
    }

    private static String count(final int value, final int requested) {
        return requested == 0 ? "" : Integer.toString(value);
    }

    private static double number(final String cell) {
        if (cell.isEmpty()) {
            return Double.NaN;
        }
        try {
            return Double.parseDouble(cell);
        } catch (final NumberFormatException e) {
            throw new IllegalArgumentException("report table cell '" + cell + "' is not a number", e);
        }
    }

    static void writeTable(final Path path, final List<String> header, final List<List<String>> table) {
        try {
            final Path parent = path.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                writeLine(writer, header);
                for (final List<String> cells : table) {
                    writeLine(writer, cells);
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("Unable to write " + path, exception);
        }
    }

    private static void writeLine(final BufferedWriter writer, final List<String> cells) throws IOException {
        for (int index = 0; index < cells.size(); index++) {
            if (index > 0) {
                writer.write(',');
            }
            final String cell = cells.get(index);
            if (cell.indexOf(',') >= 0 || cell.indexOf('"') >= 0 || cell.indexOf('\r') >= 0
                    || cell.indexOf('\n') >= 0) {
                writer.write('"');
                writer.write(cell.replace("\"", "\"\""));
                writer.write('"');
            } else {
                writer.write(cell);
            }
        }
        writer.write("\r\n");
    }

    static List<List<String>> parseCsv(final Path path) {
        try {
            return parseCsv(path, Files.readString(path, StandardCharsets.UTF_8));
        } catch (final IOException exception) {
            throw new UncheckedIOException("Unable to read " + path, exception);
        }
    }

    private static List<List<String>> parseCsv(final Path path, final String text) {
        final List<List<String>> table = new ArrayList<>();
        List<String> cells = new ArrayList<>();
        final StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        boolean pending = false;
        int line = 1;
        for (int index = 0; index < text.length(); index++) {
            final char c = text.charAt(index);
            if (quoted) {
                if (c == '"' && index + 1 < text.length() && text.charAt(index + 1) == '"') {
                    cell.append('"');
                    index++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    cell.append(c);
                    if (c == '\n') {
                        line++;
                    }
                }
            } else if (c == '"' && cell.length() == 0) {
                quoted = true;
                pending = true;
            } else if (c == ',') {
                cells.add(cell.toString());
                cell.setLength(0);
                pending = true;
            } else if (c == '\r' || c == '\n') {
                if (c == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
                cells.add(cell.toString());
                table.add(cells);
                cells = new ArrayList<>();
                cell.setLength(0);
                pending = false;
                line++;
            } else {
                cell.append(c);
                pending = true;
            }
        }
        if (quoted) {
            throw new IllegalArgumentException(path + ":" + line + ": unterminated quoted cell");
        }
        if (pending || cell.length() > 0) {
            cells.add(cell.toString());
            table.add(cells);
        }
        return table;
    }

    /** 拒绝空白的比较关键组件或持有分隔符的组件。 */
    static void requireKeyPart(final String value, final String name) {
        requireText(value, name);
        if (value.indexOf('|') >= 0) {
            throw new IllegalArgumentException(name + " must not contain '|' (comparison key separator): " + value);
        }
    }

    private static void requireText(final String value, final String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
