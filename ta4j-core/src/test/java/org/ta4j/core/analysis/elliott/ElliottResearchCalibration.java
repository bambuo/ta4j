/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import org.ta4j.core.BarSeries;
import org.ta4j.core.analysis.elliott.ElliottResearchEvents.Event;
import org.ta4j.core.analysis.elliott.ElliottResearchOutcomes.Evaluated;
import org.ta4j.core.analysis.elliott.ElliottResearchOutcomes.Label;

/**
 * 对已注册的艾略特推动浪替代方案进行明确的结果校准。
 *
 * <p>
 * 第一个目标是 {@link ElliottResearchOutcomes} 结构标签
 * {@code correction-completed}：已注册的推动浪的声明性修正在无效或撤回之前，并且在 {@code h} 根 K 线周期内完成。
 * 唯一的特征是启发式证据得分 {@code PASS / (PASS + FAIL)}，该得分基于在候选项的冻结注册枢轴点上评估的声明规则；
 * {@code PENDING}、{@code UNAVAILABLE} 和 {@code NOT_APPLICABLE}
 * 规则是覆盖状态，而非失败状态。如果一个候选者没有可评估的规则，那么它就没有特征，也没有概率。 该估计器是一个五分箱、平滑加权频率
 * {@code p = (S + 1) / (W + 2)}，根据可用的规则掩模进行拟合，其中每个数据集、分区和决策索引的合格选项都赋予
 * {@code 1 / m} 的权重。 如果 bin
 * 弃权，需要明确其具体原因及其原始支持依据，除非它拥有足够多的不同决策组，并且至少有一个成功案例和一个失败案例。
 * </p>
 *
 * <p>
 * 拟合是按时间顺序进行的：只有当整个标签窗口的结束时间符合拟合截止时间时，才符合拟合条件的行才具有资格，即使某个吸收结果在更早的时候就已经出现，因此估计结果只会使用在决策时已经存在的表格。
 * 启发式评分永远不会被重新标记为概率：两者始终作为独立的领域存在。
 * 估计值对于每种替代方案来说都处于边缘状态，并且不会在同时存在的替代方案之间进行标准化处理。 此处没有声明预测性效果；报告的结果显示校准不佳且损失高于基线。
 * </p>
 *
 * @since 0.26.1
 */
final class ElliottResearchCalibration {

    /** 序列化校准表的架构。 */
    static final String SCHEMA = "ta4j-elliott-calibration-table/1";
    static final String TABLES_FILE = "calibration-tables.json";
    static final String PREDICTIONS_FILE = "calibration-predictions.csv";
    static final String SUMMARY_FILE = "calibration-summary.csv";
    static final String RELIABILITY_FILE = "calibration-reliability.csv";
    /**
     * 声明事件：修正在无效化之前完成，且发生在时间范围内。
     */
    static final String TARGET = "correction-completes-before-invalidation-within-horizon";
    static final String FEATURE = "pass/(pass+fail)";
    static final String GRAMMAR = "MOTIVE_5";
    static final String VIEW_GROUPED = "group-weighted";
    static final String VIEW_COHORT = "non-overlapping-cohort";
    static final String STAGE_VALIDATION = "validation";
    static final String STAGE_EVALUATION = "evaluation";
    static final int BINS = 5;
    static final int DEFAULT_MIN_GROUPS = 30;
    static final String DEFAULT_FIT = "calibration";
    static final String DEFAULT_VALIDATION = "validation";
    static final String DEFAULT_EVALUATION = "holdout";
    static final String STATUS_PREDICTED = "predicted";
    static final String STATUS_NO_FEATURE = "no-feature";
    static final String STATUS_UNSUPPORTED = "unsupported";
    static final String RANK_ENROLLMENT = "enrollment";
    static final String RANK_PROBABILITY = "probability";

    private static final double[] EDGES = { 0.0, 0.2, 0.4, 0.6, 0.8, 1.0 };
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping()
            .serializeNulls()
            .setPrettyPrinting()
            .create();
    private static final List<String> PREDICTION_HEADER = List.of("dataset", "stage", "partition", "candidateKey",
            "version", "direction", "enrollIndex", "enrollTime", "target", "horizon", "mask", "pass", "fail", "pending",
            "unavailable", "notApplicable", "heuristicScore", "scoreBin", "status", "probability", "baseProbability",
            "reason", "fitCutoff", "fitFirstIndex", "fitGroups", "fitWeight", "fitSuccessWeight", "fitSuccesses",
            "fitFailures", "outcome", "availableIndex", "windowEnd", "resolutionIndex", "cohort", "weight");
    private static final List<String> SUMMARY_HEADER = List.of("dataset", "stage", "partition", "view", "target",
            "horizon", "fitPartitions", "fitCutoff", "estimatorStatus", "validationStatus", "candidates", "purged",
            "alreadyResolved", "censored", "incompleteWindow", "eligible", "groups", "weight", "success", "failure",
            "noFeature", "unsupported", "predicted", "coverage", "modelBrier", "baseBrier", "brierVsBase",
            "modelLogLoss", "baseLogLoss", "logLossVsBase");
    private static final List<String> RELIABILITY_HEADER = List.of("dataset", "stage", "view", "bin", "lower", "upper",
            "rows", "groups", "weight", "successes", "failures", "meanForecast", "observedRate", "meanBase");
    private static final List<String> PREDICTION_IDENTITY_FIELDS = List.of("dataset", "stage", "partition",
            "candidateKey", "version", "direction", "target");
    private static final List<String> SUMMARY_IDENTITY_FIELDS = List.of("dataset", "stage", "partition", "view",
            "target", "fitPartitions");
    private static final List<String> RELIABILITY_IDENTITY_FIELDS = List.of("dataset", "stage", "view");

    private ElliottResearchCalibration() {
    }

    // ------------------------------------------------------------- settings

    /**
     * 声明的校准方案。
     *
     * @param horizon    在 K 线中，标出了目标的最终结果。
     * @param fit        按时间顺序排列的第一个分区，基础拟合窗口。
     * @param validation 那些预测使用仅适用于 {@code fit} 的表格的划分
     * @param evaluation 在 {@code fit} 和 {@code validation} 上显示的预测结果使用表格进行划分的板块
     * @param minGroups  一个 bin 所需的最小不同决策组
     * @since 0.26.1
     */
    record Settings(int horizon, String fit, String validation, String evaluation, int minGroups) {

        private static final List<String> FIELDS = List.of("horizon", "fit", "validation", "evaluation", "minGroups");

        Settings {
            if (horizon < 1) {
                throw new IllegalArgumentException("calibration.horizon must be positive, was " + horizon);
            }
            Objects.requireNonNull(fit, "fit");
            Objects.requireNonNull(validation, "validation");
            Objects.requireNonNull(evaluation, "evaluation");
            if (minGroups < 1) {
                throw new IllegalArgumentException("calibration.minGroups must be positive, was " + minGroups);
            }
            if (new HashSet<>(List.of(fit, validation, evaluation)).size() != 3) {
                throw new IllegalArgumentException("calibration.fit, validation, and evaluation must name three"
                        + " distinct partitions, were " + List.of(fit, validation, evaluation));
            }
        }

        /**
         * 解析可选的配方对象。由于目标仅在指定的时间范围内定义，因此需要指定时间范围；没有默认的汇总方式。
         *
         * @param json       {@code calibration} 对象
         * @param outcomes   该配方的结果设置必须属于“地平线”类别。
         * @param partitions 配方的分割
         * @return 已验证的设置
         * @since 0.26.1
         */
        static Settings parse(final JsonObject json, final ElliottResearchOutcomes.Settings outcomes,
                final List<StudyRunner.Partition> partitions) {
            for (final String key : json.keySet()) {
                if (!FIELDS.contains(key)) {
                    throw new IllegalArgumentException("calibration has unknown field '" + key + "'");
                }
            }
            if (!json.has("horizon")) {
                throw new IllegalArgumentException(
                        "calibration.horizon is required: the event is declared at one outcome horizon of "
                                + outcomes.horizons());
            }
            final int horizon = requiredInteger(json, "horizon", "calibration.");
            if (!outcomes.horizons().contains(horizon)) {
                throw new IllegalArgumentException(
                        "calibration.horizon " + horizon + " must be one of outcomes.horizons " + outcomes.horizons());
            }
            final Settings settings = new Settings(horizon, text(json, "fit", DEFAULT_FIT),
                    text(json, "validation", DEFAULT_VALIDATION), text(json, "evaluation", DEFAULT_EVALUATION),
                    json.has("minGroups") ? requiredInteger(json, "minGroups", "calibration.") : DEFAULT_MIN_GROUPS);
            final Map<String, StudyRunner.Partition> byName = new LinkedHashMap<>();
            partitions.forEach(partition -> byName.put(partition.name(), partition));
            final List<StudyRunner.Partition> ordered = new ArrayList<>();
            for (final String name : List.of(settings.fit(), settings.validation(), settings.evaluation())) {
                final StudyRunner.Partition partition = byName.get(name);
                if (partition == null) {
                    throw new IllegalArgumentException(
                            "calibration names unknown partition '" + name + "'; the recipe has " + byName.keySet());
                }
                ordered.add(partition);
            }
            for (int at = 1; at < ordered.size(); at++) {
                if (!ordered.get(at - 1).end().isBefore(ordered.get(at).start())) {
                    throw new IllegalArgumentException("calibration partitions must be chronological and disjoint"
                            + " (fit, validation, evaluation); '" + ordered.get(at - 1).name() + "' does not end"
                            + " before '" + ordered.get(at).name() + "' starts");
                }
            }
            return settings;
        }

        /** @return 在 {@code run.json} 中记录的配方对象 */
        JsonObject toJson() {
            final JsonObject json = new JsonObject();
            json.addProperty("target", TARGET);
            json.addProperty("horizon", horizon);
            json.addProperty("fit", fit);
            json.addProperty("validation", validation);
            json.addProperty("evaluation", evaluation);
            json.addProperty("minGroups", minGroups);
            return json;
        }

        private static String text(final JsonObject json, final String field, final String fallback) {
            if (!json.has(field)) {
                return fallback;
            }
            return requiredText(json.get(field), "calibration." + field);
        }
    }

    private static String requiredText(final JsonElement element, final String field) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()
                || element.getAsString().isBlank()) {
            throw new IllegalArgumentException(field + " must be a non-blank string");
        }
        return element.getAsString();
    }

    private static int requiredInteger(final JsonObject json, final String field, final String where) {
        final JsonElement element = json.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(where + field + " must be an integer");
        }
        try {
            return element.getAsBigDecimal().intValueExact();
        } catch (final ArithmeticException | NumberFormatException e) {
            throw new IllegalArgumentException(
                    where + field + " must be an integer in [" + Integer.MIN_VALUE + ", " + Integer.MAX_VALUE + "]", e);
        }
    }

    // ------------------------------------------------------------- identity

    /**
     * 表格的有效性仅适用于以下参数：数据集范围、语法、检测器及其配置、规则集以及特征背后的动量回推时间、结构策略、目标、特征和期限。检测器通过其工厂、参数以及显示名称来标识，因此两个虽然名称相同但检测不同规模波动的检测器永远不会共享同一个表格。
     *
     * @param dataset        数据集 ID
     * @param detector       主要检测器的显示名称
     * @param detectorConfig 主要检测器工厂及其参数，例如。 {@code fractal(3)}
     * @param grammar        注册的语法规则
     * @param structuralMode 定义完成的结构模式
     * @param invalidation   无效化政策 ID
     * @param rules          活跃的规则 ID
     * @param momentum       在规则背后的动量指标证据，例如 {@code RSI(14)}
     * @param target         声明事件 ID
     * @param feature        声明特征 ID
     * @param horizon        以 K 线数量表示的预测期
     * @since 0.26.1
     */
    record Identity(String dataset, String detector, String detectorConfig, String grammar, String structuralMode,
            String invalidation, List<String> rules, String momentum, String target, String feature, int horizon) {

        /** 其中校准事件的实际流来源。 */
        static final String ENROLLMENT_SECTION = "h1";

        Identity {
            rules = List.copyOf(rules);
        }

        /**
         * @param dataset        数据集 ID
         * @param detector       主要检测器的显示名称
         * @param detectorConfig 主要检测器工厂及参数
         * @param rules          活跃的规则 ID
         * @param momentum       规则证据背后的动量指标。
         * @param outcomes       配方结果设置
         * @param settings       校准设置
         * @return 声明中的身份
         */
        static Identity of(final String dataset, final String detector, final String detectorConfig,
                final List<String> rules, final String momentum, final ElliottResearchOutcomes.Settings outcomes,
                final Settings settings) {
            return new Identity(dataset, detector, detectorConfig, GRAMMAR, outcomes.structuralMode(),
                    outcomes.invalidation().id(), rules, momentum, TARGET, FEATURE, settings.horizon());
        }

        JsonObject toJson() {
            final JsonObject json = new JsonObject();
            json.addProperty("dataset", dataset);
            json.addProperty("detector", detector);
            json.addProperty("detectorConfig", detectorConfig);
            json.addProperty("grammar", grammar);
            json.addProperty("structuralMode", structuralMode);
            json.addProperty("invalidation", invalidation);
            final JsonArray array = new JsonArray();
            rules.forEach(array::add);
            json.add("rules", array);
            json.addProperty("momentum", momentum);
            json.addProperty("target", target);
            json.addProperty("feature", feature);
            json.addProperty("horizon", horizon);
            return json;
        }

        static Identity fromJson(final JsonObject json) {
            final List<String> rules = new ArrayList<>();
            for (final JsonElement element : json.getAsJsonArray("rules")) {
                rules.add(element.getAsString());
            }
            return new Identity(requiredText(json.get("dataset"), "identity.dataset"),
                    requiredText(json.get("detector"), "identity.detector"),
                    requiredText(json.get("detectorConfig"), "identity.detectorConfig"),
                    requiredText(json.get("grammar"), "identity.grammar"),
                    requiredText(json.get("structuralMode"), "identity.structuralMode"),
                    requiredText(json.get("invalidation"), "identity.invalidation"), rules,
                    requiredText(json.get("momentum"), "identity.momentum"),
                    requiredText(json.get("target"), "identity.target"),
                    requiredText(json.get("feature"), "identity.feature"),
                    requiredInteger(json, "horizon", "identity."));
        }

        /** @return 与 {@code other} 不同的字段名称 */
        List<String> differences(final Identity other) {
            final List<String> fields = new ArrayList<>();
            check(fields, "dataset", dataset, other.dataset);
            check(fields, "detector", detector, other.detector);
            check(fields, "detectorConfig", detectorConfig, other.detectorConfig);
            check(fields, "grammar", grammar, other.grammar);
            check(fields, "structuralMode", structuralMode, other.structuralMode);
            check(fields, "invalidation", invalidation, other.invalidation);
            check(fields, "rules", rules, other.rules);
            check(fields, "momentum", momentum, other.momentum);
            check(fields, "target", target, other.target);
            check(fields, "feature", feature, other.feature);
            check(fields, "horizon", horizon, other.horizon);
            return fields;
        }

        /**
         * 检查此表格的估计值是否描述了已检查的比较范围。 校准事件是指主检测器所检测的声明语法中的真实 {@code h1} 流，因此，鲁棒性检测器、竞争语法或
         * {@code h2} 假设也是该表未涵盖的范围。
         *
         * @param section  被检查行中的比较部分
         * @param grammar  被检查行的语法
         * @param detector 被检查行的检测器
         * @return 表格不适用的情况，或者当表格适用时 {@code null} 的情况。
         */
        String scopeMismatch(final String section, final String grammar, final String detector) {
            final List<String> fields = new ArrayList<>();
            check(fields, "section", ENROLLMENT_SECTION, section);
            check(fields, "grammar", this.grammar, grammar);
            check(fields, "detector", this.detector, detector);
            return fields.isEmpty() ? null : String.join("; ", fields);
        }

        private static void check(final List<String> fields, final String name, final Object left, final Object right) {
            if (!left.equals(right)) {
                fields.add(name + " (" + left + " vs " + right + ")");
            }
        }
    }

    /**
     * 一个已拟合表的执行过程和代码标识
     *
     * @param fingerprint 配方指纹
     * @param revision    代码修订，运行已执行
     * @since 0.26.1
     */
    record Provenance(String fingerprint, String revision) {
    }

    // ----------------------------------------------------------------- rows

    /** 在声明的时间范围内，一个已注册的选项的结果类别。 */
    enum Outcome {
        SUCCESS("success"), FAILURE("failure"), CENSORED("censored"), ALREADY_RESOLVED("already-resolved"),
        INCOMPLETE_WINDOW("incomplete-window");

        private final String id;

        Outcome(final String id) {
            this.id = id;
        }

        String id() {
            return id;
        }

        static Outcome parse(final String id) {
            for (final Outcome outcome : values()) {
                if (outcome.id.equals(id)) {
                    return outcome;
                }
            }
            throw new IllegalArgumentException("unknown calibration outcome '" + id + "'");
        }
    }

    /**
     * 一种备选方案：该特征在决策时冻结，结果会在之后记录。
     *
     * @param dataset         数据集 ID
     * @param partition       实际分割替代方案已注册
     * @param candidateKey    规范候选键
     * @param version         注册时的候选版本
     * @param direction       推动浪方向
     * @param enrollIndex     决策索引以源坐标表示
     * @param enrollTime      决策时间
     * @param pass            通过注册的规则
     * @param fail            规则在注册时失败
     * @param pending         规则待在注册阶段
     * @param unavailable     注册时无法使用的规则
     * @param notApplicable   规则在注册时不适用。
     * @param mask            可评估的（通过或失败）规则 ID，由 {@code +} 连接
     * @param outcome         结果类别
     * @param availableIndex  结构标签的索引是已知的。
     * @param windowEnd       标签窗口的最后一个索引，决策加视野。
     * @param resolutionIndex 吸收结果的索引，即 {@code -1}
     * @param cohort          该行是否属于非重叠的敏感性队列
     * @since 0.26.1
     */
    record Row(String dataset, String partition, String candidateKey, String version, String direction, int enrollIndex,
            Instant enrollTime, int pass, int fail, int pending, int unavailable, int notApplicable, String mask,
            Outcome outcome, int availableIndex, int windowEnd, int resolutionIndex, boolean cohort) {

        /** @return 该行是否有一个完全观察到的成功或失败标签 */
        boolean eligible() {
            return outcome == Outcome.SUCCESS || outcome == Outcome.FAILURE;
        }

        boolean hasFeature() {
            return pass + fail > 0;
        }

        /**
         * @return {@code PASS / (PASS + FAIL)}，或没有可评估规则的 {@code NaN}
         */
        double feature() {
            return hasFeature() ? (double) pass / (pass + fail) : Double.NaN;
        }

        /** @return 评分区间，或没有特征的 {@code -1} */
        int bin() {
            return hasFeature() ? Math.min(BINS - 1, BINS * pass / (pass + fail)) : -1;
        }

        String identity() {
            return dataset + "|" + partition + "|" + enrollIndex + "|" + candidateKey + "|" + version;
        }

        String group() {
            return dataset + "|" + partition + "|" + enrollIndex;
        }
    }

    /** 带有决策组权重的行。 */
    record Weighted(Row row, double weight) {
    }

    /**
     * 评估所声明的关系规则在注册推动浪上的应用情况，就像其注册观察结果所展示的那样：冻结位置的转折点，通过真实序列进行读取。每条规则仅读取与其转折点相一致的 K
     * 线，从不读取标签窗口中的内容，因此证据在决策索引处具有因果关系。
     *
     * @param event  已注册的真实流事件
     * @param rules  声明性关系规则
     * @param series 真实源系列
     * @return 每条规则有一个证据条目，按规则顺序排列
     * @since 0.26.1
     */
    static List<RuleEvidence> enrollmentEvidence(final Event event, final List<RelationshipRule> rules,
            final BarSeries series) {
        final TopologyCandidate candidate = new TopologyCandidate(TopologyGrammar.MOTIVE_5, event.direction,
                event.pivots);
        final List<RuleEvidence> evidence = new ArrayList<>(rules.size());
        for (final RelationshipRule rule : rules) {
            evidence.add(rule.evaluate(candidate, series));
        }
        return List.copyOf(evidence);
    }

    /**
     * 构建来自同一 {@link ElliottResearchOutcomes} 政策报告的数据集的真实数据流中的行。这些不重叠的数据集来自同一个政策。
     *
     * @param result       结果标签
     * @param lastObserved 每个真实分区对应的最后一个观测源索引
     * @param horizon      声明的时间范围
     * @param evidence     评估某一事件的证据，在登记时进行评估
     * @return 每个真实注册的选项对应一行，按标签顺序排列。
     * @since 0.26.1
     */
    static List<Row> rows(final ElliottResearchOutcomes.Result result, final Map<String, Integer> lastObserved,
            final int horizon, final Function<Event, List<RuleEvidence>> evidence) {
        final Map<String, List<Label>> byPartition = new LinkedHashMap<>();
        final List<Label> labels = new ArrayList<>();
        for (final Evaluated evaluated : result.events()) {
            if (!evaluated.event().stream.real()) {
                continue;
            }
            final Label label = evaluated.labels()
                    .stream()
                    .filter(candidate -> candidate.horizon() == horizon)
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "no label at horizon " + horizon + " for " + evaluated.event().candidateKey));
            labels.add(label);
            byPartition.computeIfAbsent(evaluated.event().stream.partition(), key -> new ArrayList<>()).add(label);
        }
        final Set<Label> cohort = new HashSet<>();
        byPartition.values().forEach(group -> cohort.addAll(ElliottResearchOutcomes.cohortLabels(group, horizon)));
        final List<Row> rows = new ArrayList<>(labels.size());
        for (final Label label : labels) {
            rows.add(row(result.dataset(), label, lastObserved, cohort.contains(label), evidence));
        }
        return rows;
    }

    private static Row row(final String dataset, final Label label, final Map<String, Integer> lastObserved,
            final boolean cohort, final Function<Event, List<RuleEvidence>> evidence) {
        final Event event = label.event();
        final int windowEnd = label.windowEnd();
        final boolean observed = windowEnd <= lastObserved.getOrDefault(event.stream.partition(), -1);
        final Outcome outcome = switch (label.structural()) {
        case ALREADY_RESOLVED -> Outcome.ALREADY_RESOLVED;
        case CENSORED -> Outcome.CENSORED;
        case CORRECTION_COMPLETED -> observed ? Outcome.SUCCESS : Outcome.INCOMPLETE_WINDOW;
        case INVALIDATED_OR_WITHDRAWN -> observed ? Outcome.FAILURE : Outcome.INCOMPLETE_WINDOW;
        case HORIZON_EXPIRED -> Outcome.FAILURE;
        };
        int pass = 0;
        int fail = 0;
        int pending = 0;
        int unavailable = 0;
        int notApplicable = 0;
        final List<String> evaluable = new ArrayList<>();
        for (final RuleEvidence rule : evidence.apply(event)) {
            switch (rule.state()) {
            case PASS -> pass++;
            case FAIL -> fail++;
            case PENDING -> pending++;
            case UNAVAILABLE -> unavailable++;
            case NOT_APPLICABLE -> notApplicable++;
            }
            if (rule.state() == EvidenceState.PASS || rule.state() == EvidenceState.FAIL) {
                evaluable.add(rule.ruleId());
            }
        }
        return new Row(dataset, event.stream.partition(), event.candidateKey, event.version, event.direction.name(),
                event.enrollIndex, event.enrollTime, pass, fail, pending, unavailable, notApplicable,
                String.join("+", evaluable), outcome, label.structuralAvailableIndex(), windowEnd,
                label.resolutionIndex(), cohort);
    }

    /**
     * 通过规范注册和候选版本键进行去重处理，然后为每个符合条件的替代数据集、分区和决策索引赋予权重
     * {@code 1 / m}、{@code m}，统计该组所有符合条件的替代选项。没有成功或失败的标签的行权重为零。
     *
     * @param rows 候选行
     * @return 具有权重的唯一行，按首次出现的顺序排序。
     * @throws IllegalStateException 当某个键包含冲突的行时
     * @since 0.26.1
     */
    static List<Weighted> weigh(final Collection<Row> rows) {
        final Map<String, Row> unique = new LinkedHashMap<>();
        for (final Row row : rows) {
            final Row previous = unique.putIfAbsent(row.identity(), row);
            if (previous != null && !previous.equals(row)) {
                throw new IllegalStateException("conflicting rows share the candidate-version key " + row.identity());
            }
        }
        final Map<String, Integer> sizes = new HashMap<>();
        for (final Row row : unique.values()) {
            if (row.eligible()) {
                sizes.merge(row.group(), 1, Integer::sum);
            }
        }
        final List<Weighted> weighted = new ArrayList<>(unique.size());
        for (final Row row : unique.values()) {
            weighted.add(new Weighted(row, row.eligible() ? 1.0d / sizes.get(row.group()) : 0.0d));
        }
        return weighted;
    }

    // ----------------------------------------------------------- calibrator

    /**
     * 一个区间的加权支持。
     *
     * @param weight        {@code W}，权重总和
     * @param successWeight {@code S}，成功权重之和
     * @param groups        不同的决策组
     * @param successes     不同的成功行
     * @param failures      不同的失败行
     * @since 0.26.1
     */
    record BinFit(double weight, double successWeight, int groups, int successes, int failures) {

        static final BinFit EMPTY = new BinFit(0.0d, 0.0d, 0, 0, 0);

        /** @return 平滑估计值 {@code (S + 1) / (W + 2)} */
        double probability() {
            return (successWeight + 1.0d) / (weight + 2.0d);
        }

        /** @return 弃权理由，或在支持该 bin 时出现的 {@code null} */
        String reason(final int minGroups) {
            if (groups < minGroups) {
                return "insufficient decision groups: " + groups + " < " + minGroups;
            }
            if (successes == 0) {
                return "no observed success";
            }
            if (failures == 0) {
                return "no observed failure";
            }
            return null;
        }
    }

    /**
     * 一个已声明的估计值
     *
     * @param status          预测、无特征或不受支持的
     * @param probability     估计值，{@code NaN}，除非预测
     * @param baseProbability 除非预测到，否则基础利率为 {@code NaN}。
     * @param bin             评分等级，或没有特征的 {@code -1}。
     * @param support         带有原始计数的 bin 支持
     * @param reason          弃权原因，或为空字符串
     * @since 0.26.1
     */
    record Estimate(String status, double probability, double baseProbability, int bin, BinFit support, String reason) {

        boolean predicted() {
            return STATUS_PREDICTED.equals(status);
        }
    }

    /**
     * 一个拟合的校准表：其适用的身份、拟合区间，以及每个可用规则掩码和得分区间的加权计数。
     *
     * @param stage         阶段表格的作用
     * @param identity      该表格适用于
     * @param provenance    配方与代码标识
     * @param minGroups     每个交易单元的支持位
     * @param fitPartitions 分割拟合读数
     * @param firstIndex    第一个拟合的决策指标，或 {@code -1}
     * @param cutoffIndex   拟合截止点：每个拟合标签窗口以“it”结尾结束。
     * @param base          所有拟合行中的训练基础率
     * @param masks         根据可用规则掩码划分的区间。
     * @since 0.26.1
     */
    record Calibrator(String stage, Identity identity, Provenance provenance, int minGroups, List<String> fitPartitions,
            int firstIndex, int cutoffIndex, BinFit base, Map<String, List<BinFit>> masks) {

        Calibrator {
            fitPartitions = List.copyOf(fitPartitions);
            final Map<String, List<BinFit>> copy = new TreeMap<>();
            masks.forEach((mask, bins) -> copy.put(mask, List.copyOf(bins)));
            masks = java.util.Collections.unmodifiableMap(copy);
        }

        private static final class Acc {
            private double weight;
            private double successWeight;
            private final Set<String> groups = new HashSet<>();
            private int successes;
            private int failures;

            void add(final Weighted weighted) {
                weight += weighted.weight();
                groups.add(weighted.row().group());
                if (weighted.row().outcome() == Outcome.SUCCESS) {
                    successWeight += weighted.weight();
                    successes++;
                } else {
                    failures++;
                }
            }

            BinFit fit() {
                return new BinFit(weight, successWeight, groups.size(), successes, failures);
            }
        }

        /**
         * 只适用于一个表格。只有当一个行符合资格、位于适合的位置、其标签在截止日期之前被识别，并且其整个标签窗口在截止日期之后结束时，该行才会进入适合的状态。因此，不会有后续的结果来影响表格的形态。
         *
         * @param stage         阶段表格的作用
         * @param identity      声明范围
         * @param provenance    配方与代码标识
         * @param minGroups     每个交易单元的支持位
         * @param rows          数据集中的所有候选行
         * @param fitPartitions 可适配的分割
         * @param cutoff        最后索引：拟合可能已观察到
         * @return 拟合表格
         * @since 0.26.1
         */
        static Calibrator fit(final String stage, final Identity identity, final Provenance provenance,
                final int minGroups, final List<Row> rows, final List<String> fitPartitions, final int cutoff) {
            final List<Row> fitRows = rows.stream()
                    .filter(row -> fitPartitions.contains(row.partition()) && row.eligible()
                            && row.availableIndex() <= cutoff && row.windowEnd() <= cutoff)
                    .toList();
            final Acc base = new Acc();
            final Map<String, List<Acc>> masks = new TreeMap<>();
            int first = -1;
            for (final Weighted weighted : weigh(fitRows)) {
                final Row row = weighted.row();
                first = first < 0 ? row.enrollIndex() : Math.min(first, row.enrollIndex());
                base.add(weighted);
                if (row.hasFeature()) {
                    masks.computeIfAbsent(row.mask(), mask -> {
                        final List<Acc> bins = new ArrayList<>();
                        for (int bin = 0; bin < BINS; bin++) {
                            bins.add(new Acc());
                        }
                        return bins;
                    }).get(row.bin()).add(weighted);
                }
            }
            final Map<String, List<BinFit>> fitted = new TreeMap<>();
            masks.forEach((mask, bins) -> fitted.put(mask, bins.stream().map(Acc::fit).toList()));
            return new Calibrator(stage, identity, provenance, minGroups, fitPartitions, first, cutoff, base.fit(),
                    fitted);
        }

        /**
         * @return 训练基础率，或 {@code NaN}，在基础不支持的情况下。
         */
        double baseProbability() {
            return base.reason(minGroups) == null ? base.probability() : Double.NaN;
        }

        /**
         * @return {@code fitted}：当至少有一个箱子被支持时，否则为 {@code unavailable}
         */
        String estimatorStatus() {
            for (final List<BinFit> bins : masks.values()) {
                for (final BinFit bin : bins) {
                    if (bin.reason(minGroups) == null) {
                        return "fitted";
                    }
                }
            }
            return "unavailable";
        }

        /**
         * 估计一种替代方案。
         *
         * @param requested 调用者将表格应用于相同拟合率。
         * @param row       在筛选截止时间后注册的替代方案。
         * @return 估计结果，或基于其理由和原始支持的弃权
         * @throws IllegalArgumentException 当身份与表格中的内容不一致时
         * @throws IllegalStateException    当该行在拟合截止时间或之前被记录时，因此表格在决策时并不存在。
         * @since 0.26.1
         */
        Estimate estimate(final Identity requested, final Row row) {
            final List<String> differences = identity.differences(requested);
            if (!differences.isEmpty()) {
                throw new IllegalArgumentException(
                        "calibration table identity mismatch, not applied: " + String.join("; ", differences));
            }
            if (row.enrollIndex() <= cutoffIndex) {
                throw new IllegalStateException("alternative enrolled at index " + row.enrollIndex()
                        + " is not after the fit cutoff " + cutoffIndex + ": the table did not exist at its decision");
            }
            if (!row.hasFeature()) {
                return new Estimate(STATUS_NO_FEATURE, Double.NaN, Double.NaN, -1, BinFit.EMPTY,
                        "no evaluable rule at enrollment");
            }
            final List<BinFit> bins = masks.get(row.mask());
            final BinFit support = bins == null ? BinFit.EMPTY : bins.get(row.bin());
            final String reason = support.reason(minGroups);
            if (reason != null) {
                return new Estimate(STATUS_UNSUPPORTED, Double.NaN, Double.NaN, row.bin(), support, reason);
            }
            return new Estimate(STATUS_PREDICTED, support.probability(), baseProbability(), row.bin(), support, "");
        }

        /** @return 序列化后的表 */
        JsonObject toJson() {
            final JsonObject json = new JsonObject();
            json.addProperty("schema", SCHEMA);
            json.addProperty("stage", stage);
            json.add("identity", identity.toJson());
            final JsonObject policy = new JsonObject();
            final JsonArray edges = new JsonArray();
            for (final double edge : EDGES) {
                edges.add(edge);
            }
            policy.add("binEdges", edges);
            policy.addProperty("binRule", "lower edge inclusive; the last bin includes 1");
            policy.addProperty("smoothing", "(S + 1) / (W + 2)");
            policy.addProperty("weighting",
                    "1 / m per dataset, partition, and decision-index group of m eligible rows");
            policy.addProperty("deduplication", "dataset|partition|enrollIndex|candidateKey|version");
            policy.addProperty("minGroups", minGroups);
            policy.addProperty("requiresSuccessAndFailure", true);
            policy.addProperty("clipping", "none");
            json.add("policy", policy);
            final JsonObject fit = new JsonObject();
            final JsonArray partitions = new JsonArray();
            fitPartitions.forEach(partitions::add);
            fit.add("partitions", partitions);
            fit.addProperty("firstIndex", firstIndex);
            fit.addProperty("cutoffIndex", cutoffIndex);
            json.add("fit", fit);
            final JsonObject provenanceJson = new JsonObject();
            provenanceJson.addProperty("fingerprint", provenance.fingerprint());
            provenanceJson.addProperty("revision", provenance.revision());
            json.add("provenance", provenanceJson);
            json.add("base", binJson(-1, base));
            final JsonArray maskArray = new JsonArray();
            masks.forEach((mask, bins) -> {
                final JsonObject entry = new JsonObject();
                entry.addProperty("mask", mask);
                final JsonArray binArray = new JsonArray();
                for (int bin = 0; bin < bins.size(); bin++) {
                    binArray.add(binJson(bin, bins.get(bin)));
                }
                entry.add("bins", binArray);
                maskArray.add(entry);
            });
            json.add("masks", maskArray);
            return json;
        }

        private JsonObject binJson(final int bin, final BinFit fit) {
            final JsonObject json = new JsonObject();
            if (bin >= 0) {
                json.addProperty("bin", bin);
                json.addProperty("lower", EDGES[bin]);
                json.addProperty("upper", EDGES[bin + 1]);
            }
            json.addProperty("weight", fit.weight());
            json.addProperty("successWeight", fit.successWeight());
            json.addProperty("groups", fit.groups());
            json.addProperty("successes", fit.successes());
            json.addProperty("failures", fit.failures());
            final String reason = fit.reason(minGroups);
            json.addProperty("supported", reason == null);
            json.add("probability", reason == null ? new JsonPrimitive(fit.probability()) : JsonNull.INSTANCE);
            json.add("reason", reason == null ? JsonNull.INSTANCE : new JsonPrimitive(reason));
            return json;
        }

        /**
         * 重新加载序列化表格；估计值根据存储的计数重新计算。
         *
         * @param json 序列化表
         * @return 表格
         * @throws IllegalArgumentException 当模式、分箱策略或所需字段无效时
         * @since 0.26.1
         */
        static Calibrator fromJson(final JsonObject json) {
            if (!SCHEMA.equals(json.has("schema") ? json.get("schema").getAsString() : null)) {
                throw new IllegalArgumentException("calibration table schema must be " + SCHEMA);
            }
            final JsonObject policy = json.getAsJsonObject("policy");
            final JsonArray edges = policy.getAsJsonArray("binEdges");
            if (edges.size() != EDGES.length) {
                throw new IllegalArgumentException("calibration table bin edges differ from " + List.of(EDGES));
            }
            for (int at = 0; at < EDGES.length; at++) {
                if (edges.get(at).getAsDouble() != EDGES[at]) {
                    throw new IllegalArgumentException("calibration table bin edges differ from the declared bins");
                }
            }
            final JsonObject fit = json.getAsJsonObject("fit");
            final List<String> partitions = new ArrayList<>();
            fit.getAsJsonArray("partitions")
                    .forEach(element -> partitions.add(requiredText(element, "fit.partitions")));
            final JsonObject provenance = json.getAsJsonObject("provenance");
            final Map<String, List<BinFit>> masks = new TreeMap<>();
            for (final JsonElement element : json.getAsJsonArray("masks")) {
                final JsonObject entry = element.getAsJsonObject();
                final List<BinFit> bins = new ArrayList<>();
                for (final JsonElement bin : entry.getAsJsonArray("bins")) {
                    bins.add(binFit(bin.getAsJsonObject(), "masks.bins."));
                }
                if (bins.size() != BINS) {
                    throw new IllegalArgumentException("calibration table mask '" + entry.get("mask").getAsString()
                            + "' must hold " + BINS + " bins");
                }
                masks.put(entry.get("mask").getAsString(), bins);
            }
            return new Calibrator(requiredText(json.get("stage"), "stage"),
                    Identity.fromJson(json.getAsJsonObject("identity")),
                    new Provenance(provenance.get("fingerprint").getAsString(),
                            provenance.get("revision").getAsString()),
                    requiredInteger(policy, "minGroups", "policy."), partitions,
                    requiredInteger(fit, "firstIndex", "fit."), requiredInteger(fit, "cutoffIndex", "fit."),
                    binFit(json.getAsJsonObject("base"), "base."), masks);
        }

        private static BinFit binFit(final JsonObject json, final String where) {
            return new BinFit(json.get("weight").getAsDouble(), json.get("successWeight").getAsDouble(),
                    requiredInteger(json, "groups", where), requiredInteger(json, "successes", where),
                    requiredInteger(json, "failures", where));
        }
    }

    // ------------------------------------------------------- computation

    /**
     * 一个估计值，包括其行、权重以及生成该估计值的表格。
     *
     * @param stage      阶段名称
     * @param row        替代方案
     * @param estimate   估计值
     * @param weight     分组权重，对于不符合条件的行为零。
     * @param calibrator 使用的表格
     * @since 0.26.1
     */
    record Prediction(String stage, Row row, Estimate estimate, double weight, Calibrator calibrator) {
    }

    /** 一条总结行：覆盖、支持以及某一阶段和视图的丧失。 */
    record Metrics(String dataset, String stage, String partition, String view, Settings settings,
            Calibrator calibrator, String validationStatus, int candidates, int purged, int alreadyResolved,
            int censored, int incompleteWindow, int eligible, int groups, double weight, int success, int failure,
            int noFeature, int unsupported, int predicted, double coverage, double modelBrier, double baseBrier,
            double modelLogLoss, double baseLogLoss) {

        /**
         * @return {@code better}、{@code worse}、{@code equal}，或为空且无数值
         */
        static String versus(final double model, final double base) {
            if (!Double.isFinite(model) || !Double.isFinite(base)) {
                return "";
            }
            final int order = Double.compare(model, base);
            return order < 0 ? "better" : order > 0 ? "worse" : "equal";
        }

        List<String> cells() {
            return List.of(dataset, stage, partition, view, TARGET, Integer.toString(settings.horizon()),
                    String.join("+", calibrator.fitPartitions()), Integer.toString(calibrator.cutoffIndex()),
                    calibrator.estimatorStatus(), validationStatus, Integer.toString(candidates),
                    Integer.toString(purged), Integer.toString(alreadyResolved), Integer.toString(censored),
                    Integer.toString(incompleteWindow), Integer.toString(eligible), Integer.toString(groups),
                    ElliottResearchReport.plain(weight), Integer.toString(success), Integer.toString(failure),
                    Integer.toString(noFeature), Integer.toString(unsupported), Integer.toString(predicted),
                    ElliottResearchReport.plain(coverage), ElliottResearchReport.plain(modelBrier),
                    ElliottResearchReport.plain(baseBrier), versus(modelBrier, baseBrier),
                    ElliottResearchReport.plain(modelLogLoss), ElliottResearchReport.plain(baseLogLoss),
                    versus(modelLogLoss, baseLogLoss));
        }
    }

    /** 一个预测仓位的持有可靠性。 */
    record Reliability(String dataset, String stage, String view, int bin, int rows, int groups, double weight,
            int successes, int failures, double meanForecast, double observedRate, double meanBase) {

        List<String> cells() {
            return List.of(dataset, stage, view, Integer.toString(bin), ElliottResearchReport.plain(EDGES[bin]),
                    ElliottResearchReport.plain(EDGES[bin + 1]), Integer.toString(rows), Integer.toString(groups),
                    ElliottResearchReport.plain(weight), Integer.toString(successes), Integer.toString(failures),
                    ElliottResearchReport.plain(meanForecast), ElliottResearchReport.plain(observedRate),
                    ElliottResearchReport.plain(meanBase));
        }
    }

    /**
     * 一个数据集的所有校准输出。
     *
     * @param dataset     数据集 ID
     * @param settings    声明配方
     * @param tables      拟合表格，验证然后评估
     * @param predictions 验证和评估中每个估计的划分
     * @param metrics     每个阶段的总结行和视图
     * @param reliability 每个阶段、视图和预测分区的保持可靠性
     * @since 0.26.1
     */
    record Computation(String dataset, Settings settings, List<Calibrator> tables, List<Prediction> predictions,
            List<Metrics> metrics, List<Reliability> reliability) {

        Computation {
            tables = List.copyOf(tables);
            predictions = List.copyOf(predictions);
            metrics = List.copyOf(metrics);
            reliability = List.copyOf(reliability);
        }
    }

    /**
     * 调整并评估这些时间顺序表。验证阶段仅使用适用于拟合分区的表格；评估阶段则使用适用于拟合和验证分区的表格。没有进行任何调整或选择：区间、支持层度和分区都是既定规则。
     *
     * @param result       数据集的结果标签，
     * @param lastObserved 每个真实分区对应的最后一个观测源索引
     * @param settings     声明性校准配方
     * @param identity     声明表标识
     * @param provenance   配方与代码标识
     * @param evidence     评估某一事件的证据，在登记时进行评估
     * @return 表格、预测和诊断
     * @since 0.26.1
     */
    static Computation compute(final ElliottResearchOutcomes.Result result, final Map<String, Integer> lastObserved,
            final Settings settings, final Identity identity, final Provenance provenance,
            final Function<Event, List<RuleEvidence>> evidence) {
        final List<Row> rows = rows(result, lastObserved, settings.horizon(), evidence);
        final List<Calibrator> tables = new ArrayList<>();
        final List<Prediction> predictions = new ArrayList<>();
        final List<Metrics> metrics = new ArrayList<>();
        final List<Reliability> reliability = new ArrayList<>();
        final List<String> validationFit = List.of(settings.fit());
        final List<String> evaluationFit = List.of(settings.fit(), settings.validation());
        final String[] stages = { STAGE_VALIDATION, STAGE_EVALUATION };
        final String[] partitions = { settings.validation(), settings.evaluation() };
        final List<List<String>> fits = List.of(validationFit, evaluationFit);
        for (int at = 0; at < stages.length; at++) {
            final List<String> fit = fits.get(at);
            final int cutoff = fit.stream()
                    .mapToInt(partition -> lastObserved.getOrDefault(partition, -1))
                    .max()
                    .orElse(-1);
            final Calibrator table = Calibrator.fit(stages[at], identity, provenance, settings.minGroups(), rows, fit,
                    cutoff);
            tables.add(table);
            final String partition = partitions[at];
            final LineageSplit split = splitLineages(rows, fit, partition);
            final List<Row> purged = split.purged();
            final List<Prediction> stage = new ArrayList<>();
            for (final Weighted weighted : weigh(split.heldOut())) {
                stage.add(new Prediction(stages[at], weighted.row(), table.estimate(identity, weighted.row()),
                        weighted.weight(), table));
            }
            predictions.addAll(stage);
            for (final String view : List.of(VIEW_GROUPED, VIEW_COHORT)) {
                metrics.add(metrics(result.dataset(), stages[at], partition, view, settings, table, stage, purged));
                reliability.addAll(reliability(result.dataset(), stages[at], view, stage));
            }
        }
        return new Computation(result.dataset(), settings, tables, predictions, metrics, reliability);
    }

    /**
     * 在 lineage 清除过程中仍然保留下来的得分分区的行，以及被清除的行。
     *
     * @param heldOut 候选谱系在相应板块中从未出现的行
     * @param purged  其来源出现在适合的分区中的行。
     * @since 0.26.1
     */
    record LineageSplit(List<Row> heldOut, List<Row> purged) {

        LineageSplit {
            heldOut = List.copyOf(heldOut);
            purged = List.copyOf(purged);
        }
    }

    /**
     * 将 {@code partition} 行按候选谱系分开。 CF-587
     * 将每个分区视为独立的流，因此，一个候选者（无论其语法、方向或位置如何）在分区边界上可见时，可以为一个拟合表提供合适的结果，并为后续评分阶段提供另一个结果。
     * 因此，任何适合的分区中的谱系都不会被从得分分区中清除，而是不会针对帮助该分区成功的表格进行评分。
     *
     * @param rows      数据集中的所有候选行
     * @param fit       表格的分割部分已安装完毕
     * @param partition 表格的划分基于
     * @return 剩余的以及被清除的 {@code partition} 行
     * @since 0.26.1
     */
    static LineageSplit splitLineages(final List<Row> rows, final List<String> fit, final String partition) {
        final Set<String> fitLineages = new HashSet<>();
        for (final Row row : rows) {
            if (fit.contains(row.partition())) {
                fitLineages.add(row.candidateKey());
            }
        }
        final List<Row> heldOut = new ArrayList<>();
        final List<Row> purged = new ArrayList<>();
        for (final Row row : rows) {
            if (row.partition().equals(partition)) {
                (fitLineages.contains(row.candidateKey()) ? purged : heldOut).add(row);
            }
        }
        return new LineageSplit(heldOut, purged);
    }

    private static double weightIn(final String view, final Prediction prediction) {
        return VIEW_GROUPED.equals(view) ? prediction.weight() : prediction.row().eligible() ? 1.0d : 0.0d;
    }

    private static List<Prediction> inView(final String view, final List<Prediction> stage) {
        return VIEW_GROUPED.equals(view) ? stage
                : stage.stream().filter(prediction -> prediction.row().cohort()).toList();
    }

    private static Metrics metrics(final String dataset, final String stage, final String partition, final String view,
            final Settings settings, final Calibrator table, final List<Prediction> all, final List<Row> purged) {
        final List<Prediction> predictions = inView(view, all);
        int alreadyResolved = 0;
        int censored = 0;
        int incomplete = 0;
        int eligible = 0;
        int success = 0;
        int failure = 0;
        int noFeature = 0;
        int unsupported = 0;
        int predicted = 0;
        double weight = 0.0d;
        double scored = 0.0d;
        double modelBrier = 0.0d;
        double baseBrier = 0.0d;
        double modelLoss = 0.0d;
        double baseLoss = 0.0d;
        final Set<String> groups = new HashSet<>();
        for (final Prediction prediction : predictions) {
            final Row row = prediction.row();
            switch (row.outcome()) {
            case ALREADY_RESOLVED -> alreadyResolved++;
            case CENSORED -> censored++;
            case INCOMPLETE_WINDOW -> incomplete++;
            case SUCCESS -> success++;
            case FAILURE -> failure++;
            }
            if (!row.eligible()) {
                continue;
            }
            eligible++;
            final double w = weightIn(view, prediction);
            weight += w;
            groups.add(row.group());
            switch (prediction.estimate().status()) {
            case STATUS_NO_FEATURE -> noFeature++;
            case STATUS_UNSUPPORTED -> unsupported++;
            default -> {
                predicted++;
                final double y = row.outcome() == Outcome.SUCCESS ? 1.0d : 0.0d;
                final double p = prediction.estimate().probability();
                final double base = prediction.estimate().baseProbability();
                scored += w;
                modelBrier += w * (p - y) * (p - y);
                baseBrier += w * (base - y) * (base - y);
                modelLoss += w * logLoss(p, y);
                baseLoss += w * logLoss(base, y);
            }
            }
        }
        final String validation = predicted > 0 ? "evaluated with diagnostics" : "not evaluated";
        final double coverage = eligible == 0 ? Double.NaN : (double) predicted / eligible;
        final int purgedRows = (int) purged.stream().filter(row -> VIEW_GROUPED.equals(view) || row.cohort()).count();
        return new Metrics(dataset, stage, partition, view, settings, table, validation, predictions.size(), purgedRows,
                alreadyResolved, censored, incomplete, eligible, groups.size(), weight, success, failure, noFeature,
                unsupported, predicted, coverage, scored > 0 ? modelBrier / scored : Double.NaN,
                scored > 0 ? baseBrier / scored : Double.NaN, scored > 0 ? modelLoss / scored : Double.NaN,
                scored > 0 ? baseLoss / scored : Double.NaN);
    }

    private static double logLoss(final double probability, final double outcome) {
        return -(outcome * Math.log(probability) + (1.0d - outcome) * Math.log(1.0d - probability));
    }

    private static List<Reliability> reliability(final String dataset, final String stage, final String view,
            final List<Prediction> all) {
        final List<Reliability> bins = new ArrayList<>();
        for (int bin = 0; bin < BINS; bin++) {
            int rows = 0;
            int successes = 0;
            int failures = 0;
            double weight = 0.0d;
            double forecast = 0.0d;
            double observed = 0.0d;
            double base = 0.0d;
            final Set<String> groups = new HashSet<>();
            for (final Prediction prediction : inView(view, all)) {
                final Row row = prediction.row();
                if (!row.eligible() || !prediction.estimate().predicted()
                        || forecastBin(prediction.estimate().probability()) != bin) {
                    continue;
                }
                final double w = weightIn(view, prediction);
                final double y = row.outcome() == Outcome.SUCCESS ? 1.0d : 0.0d;
                rows++;
                groups.add(row.group());
                successes += (int) y;
                failures += 1 - (int) y;
                weight += w;
                forecast += w * prediction.estimate().probability();
                observed += w * y;
                base += w * prediction.estimate().baseProbability();
            }
            bins.add(new Reliability(dataset, stage, view, bin, rows, groups.size(), weight, successes, failures,
                    weight > 0 ? forecast / weight : Double.NaN, weight > 0 ? observed / weight : Double.NaN,
                    weight > 0 ? base / weight : Double.NaN));
        }
        return bins;
    }

    /** @return 概率的预测区间，最后一个区间包含 1 */
    static int forecastBin(final double probability) {
        for (int bin = BINS - 1; bin > 0; bin--) {
            if (probability >= EDGES[bin]) {
                return bin;
            }
        }
        return 0;
    }

    // --------------------------------------------------------------- files

    /**
     * 写入 {@code calibration-tables.json}：每个拟合表都应包含其标识、策略、拟合区间、来源以及加权计数。
     *
     * @param path         目标文件
     * @param computations 每个数据集的输出
     * @throws IOException 当文件无法写入时
     * @since 0.26.1
     */
    static void writeTables(final Path path, final List<Computation> computations) throws IOException {
        final JsonObject json = new JsonObject();
        json.addProperty("schema", SCHEMA);
        final JsonArray tables = new JsonArray();
        computations.forEach(computation -> computation.tables().forEach(table -> tables.add(table.toJson())));
        json.add("tables", tables);
        Files.writeString(path, JSON.toJson(json) + "\n", StandardCharsets.UTF_8);
    }

    /**
     * 重新加载已编写的 {@code calibration-tables.json} 表格。
     *
     * @param path 要读取的文件
     * @return 文件中的表格顺序
     * @throws IOException 当文件无法读取时：
     * @since 0.26.1
     */
    static List<Calibrator> readTables(final Path path) throws IOException {
        final String text = Files.readString(path, StandardCharsets.UTF_8);
        final List<Calibrator> tables = new ArrayList<>();
        try {
            final JsonObject json = JsonParser.parseString(text).getAsJsonObject();
            for (final JsonElement element : json.getAsJsonArray("tables")) {
                tables.add(Calibrator.fromJson(element.getAsJsonObject()));
            }
        } catch (final JsonParseException | IllegalStateException | ClassCastException | NullPointerException
                | UnsupportedOperationException | IllegalArgumentException exception) {
            throw new IllegalArgumentException(path + " is not a calibration table file: " + exception.getMessage());
        }
        return tables;
    }

    /**
     * 检查被检查的比较范围与数据集的校准表的身份是否一致。
     *
     * @param tables   {@code calibration-tables.json}
     * @param dataset  被检查行的数据集 ID
     * @param section  被检查行中的比较部分
     * @param grammar  被检查行的语法
     * @param detector 被检查行的检测器
     * @return 由于校准无法描述该范围，或者当 {@code null} 时无法描述
     * @throws IOException 当表格无法读取时
     * @since 0.26.1
     */
    static String scopeMismatch(final Path tables, final String dataset, final String section, final String grammar,
            final String detector) throws IOException {
        for (final Calibrator table : readTables(tables)) {
            if (table.identity().dataset().equals(dataset)) {
                return table.identity().scopeMismatch(section, grammar, detector);
            }
        }
        return "no calibration table for dataset " + dataset;
    }

    /**
     * 写入 {@code calibration-predictions.csv}：每行估计值对应一条记录，并附有相关链接。
     */
    static void writePredictions(final Path path, final List<Computation> computations) {
        final List<List<String>> table = new ArrayList<>();
        for (final Computation computation : computations) {
            for (final Prediction prediction : computation.predictions()) {
                final Row row = prediction.row();
                final Estimate estimate = prediction.estimate();
                final Calibrator calibrator = prediction.calibrator();
                final BinFit fit = estimate.support();
                table.add(List.of(row.dataset(), prediction.stage(), row.partition(), row.candidateKey(), row.version(),
                        row.direction(), Integer.toString(row.enrollIndex()), row.enrollTime().toString(), TARGET,
                        Integer.toString(computation.settings().horizon()), row.mask(), Integer.toString(row.pass()),
                        Integer.toString(row.fail()), Integer.toString(row.pending()),
                        Integer.toString(row.unavailable()), Integer.toString(row.notApplicable()),
                        ElliottResearchReport.plain(row.feature()), row.bin() < 0 ? "" : Integer.toString(row.bin()),
                        estimate.status(), ElliottResearchReport.plain(estimate.probability()),
                        ElliottResearchReport.plain(estimate.baseProbability()), estimate.reason(),
                        Integer.toString(calibrator.cutoffIndex()), Integer.toString(calibrator.firstIndex()),
                        Integer.toString(fit.groups()), ElliottResearchReport.plain(fit.weight()),
                        ElliottResearchReport.plain(fit.successWeight()), Integer.toString(fit.successes()),
                        Integer.toString(fit.failures()), row.outcome().id(), Integer.toString(row.availableIndex()),
                        Integer.toString(row.windowEnd()), Integer.toString(row.resolutionIndex()),
                        Boolean.toString(row.cohort()), ElliottResearchReport.plain(prediction.weight())));
            }
        }
        ElliottResearchReport.writeTable(path, PREDICTION_HEADER, table);
    }

    /**
     * 写入 {@code calibration-summary.csv}：每个阶段的覆盖情况、支持度以及损失情况，并提供了查看功能。
     */
    static void writeSummary(final Path path, final List<Computation> computations) {
        final List<List<String>> table = new ArrayList<>();
        computations.forEach(computation -> computation.metrics().forEach(metrics -> table.add(metrics.cells())));
        ElliottResearchReport.writeTable(path, SUMMARY_HEADER, table);
    }

    /**
     * 写入 {@code calibration-reliability.csv}：根据预测，持有的可靠性。
     */
    static void writeReliability(final Path path, final List<Computation> computations) {
        final List<List<String>> table = new ArrayList<>();
        computations.forEach(computation -> computation.reliability().forEach(bin -> table.add(bin.cells())));
        ElliottResearchReport.writeTable(path, RELIABILITY_HEADER, table);
    }

    /**
     * 该记录统计了其校准过程中产生的各种数据：表格、预测行、摘要行以及它所编写的可靠性数据。
     *
     * @param computations 每个数据集的输出结果都是根据数据生成的
     * @return {@code tables}、{@code predictions}、{@code summary} 和
     *         {@code reliability} 记录数量
     * @since 0.26.1
     */
    static JsonObject recordCounts(final List<Computation> computations) {
        long tables = 0;
        long predictions = 0;
        long summary = 0;
        long reliability = 0;
        for (final Computation computation : computations) {
            tables += computation.tables().size();
            predictions += computation.predictions().size();
            summary += computation.metrics().size();
            reliability += computation.reliability().size();
        }
        final JsonObject counts = new JsonObject();
        counts.addProperty("tables", tables);
        counts.addProperty("predictions", predictions);
        counts.addProperty("summary", summary);
        counts.addProperty("reliability", reliability);
        return counts;
    }

    /**
     * 检查已发布的校准结果与为这些结果所声明的计数是否一致。一个仅包含标题的文件、整行的前缀、跳过最后一行，或者一个丢失了表格的表格文件，都不会与校准结果匹配，因此读者永远不会将部分证据作为没有校准证据的数据集来报告。
     *
     * @param tables      {@code calibration-tables.json}
     * @param predictions {@code calibration-predictions.csv}
     * @param summary     {@code calibration-summary.csv}
     * @param reliability {@code calibration-reliability.csv}
     * @param declared    来自 {@link #recordCounts} 的计数
     * @throws IllegalArgumentException 命名第一个与当前观点不同的成果
     * @since 0.26.1
     */
    static void verifyArtifacts(final Path tables, final Path predictions, final Path summary, final Path reliability,
            final JsonObject declared) {
        verifyTables(tables, ElliottResearchOutcomes.declaredCount(declared, "tables"));
        ElliottResearchOutcomes.verifyRows(predictions, PREDICTION_HEADER,
                ElliottResearchOutcomes.declaredCount(declared, "predictions"), PREDICTION_IDENTITY_FIELDS);
        verifyProbabilities(predictions);
        ElliottResearchOutcomes.verifyRows(summary, SUMMARY_HEADER,
                ElliottResearchOutcomes.declaredCount(declared, "summary"), SUMMARY_IDENTITY_FIELDS);
        ElliottResearchOutcomes.verifyRows(reliability, RELIABILITY_HEADER,
                ElliottResearchOutcomes.declaredCount(declared, "reliability"), RELIABILITY_IDENTITY_FIELDS);
    }

    /**
     * 拒绝那些概率不在[0, 1]区间内的预测行。
     */
    private static void verifyProbabilities(final Path predictions) {
        final List<List<String>> table = ElliottResearchReport.parseCsv(predictions);
        final int column = PREDICTION_HEADER.indexOf("probability");
        for (int row = 1; row < table.size(); row++) {
            final String cell = table.get(row).get(column);
            if (!cell.isEmpty()) {
                try {
                    probability(cell);
                } catch (final IllegalArgumentException invalid) {
                    throw new IllegalArgumentException(predictions + " row " + row + ": " + invalid.getMessage(),
                            invalid);
                }
            }
        }
    }

    private static void verifyTables(final Path path, final long declared) {
        final int held;
        try {
            held = readTables(path).size();
        } catch (final IOException e) {
            throw new UncheckedIOException("Unable to read " + path, e);
        }
        if (held != declared) {
            throw new IllegalArgumentException(path + " holds " + held + " tables but the run recorded " + declared);
        }
    }

    // ------------------------------------------------------------- summary

    /**
     * 压缩 Markdown 部分在 {@code calibration-summary.csv} 和
     * {@code calibration-reliability.csv} 之后，因此 {@code summarize} 会从记录的数据中重新生成它。
     *
     * @param summaryCsv     {@code calibration-summary.csv}
     * @param reliabilityCsv {@code calibration-reliability.csv}
     * @return Markdown 部分
     * @since 0.26.1
     */
    static String summaryMarkdown(final Path summaryCsv, final Path reliabilityCsv) {
        final List<List<String>> summary = checked(summaryCsv, SUMMARY_HEADER);
        final List<List<String>> reliability = checked(reliabilityCsv, RELIABILITY_HEADER);
        final StringBuilder text = new StringBuilder("## Outcome calibration\n\n");
        text.append("Declared event `")
                .append(TARGET)
                .append("`; heuristic evidence score `")
                .append(FEATURE)
                .append("` is kept separate from the estimated event probability. Estimates are smoothed weighted")
                .append(" frequencies `(S + 1) / (W + 2)` per available-rule mask and score bin, marginal per")
                .append(" alternative (never normalised across alternatives). A bin abstains below its support")
                .append(" floor or without both outcomes. Loss compares the model with the training base rate on the")
                .append(" same predicted rows and weights; poor calibration or worse-than-base loss is a reported")
                .append(" result, not a failure, and no predictive efficacy is claimed. Per-row estimates are in `")
                .append(PREDICTIONS_FILE)
                .append("`, tables in `")
                .append(TABLES_FILE)
                .append("`.\n\n");
        if (summary.size() <= 1) {
            return text.append("No dataset produced calibration evidence.\n").toString();
        }
        text.append("| dataset | stage | partition | view | estimator | validation | purged | eligible | groups"
                + " | predicted | coverage | model Brier | base Brier | Brier vs base | model log loss"
                + " | base log loss | log loss vs base |\n");
        text.append("|---|---|---|---|---|---|---:|---:|---:|---:|---:|---:|---:|---|---:|---:|---|\n");
        for (final List<String> cells : summary.subList(1, summary.size())) {
            text.append("| ");
            for (final String column : List.of("dataset", "stage", "partition", "view", "estimatorStatus",
                    "validationStatus", "purged", "eligible", "groups", "predicted", "coverage", "modelBrier",
                    "baseBrier", "brierVsBase", "modelLogLoss", "baseLogLoss", "logLossVsBase")) {
                final String cell = cells.get(SUMMARY_HEADER.indexOf(column));
                text.append(cell.isEmpty() ? "n/a" : rounded(cell)).append(" | ");
            }
            text.setLength(text.length() - 1);
            text.append('\n');
        }
        text.append("\nHeld-out reliability by forecast bin (group-weighted view; empty bins are shown as n/a):\n\n");
        text.append("| dataset | stage | bin | rows | groups | weight | successes | failures | mean forecast"
                + " | observed rate | mean base |\n");
        text.append("|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|\n");
        for (final List<String> cells : reliability.subList(1, reliability.size())) {
            if (!VIEW_GROUPED.equals(cells.get(RELIABILITY_HEADER.indexOf("view")))) {
                continue;
            }
            text.append("| ");
            for (final String column : List.of("dataset", "stage", "bin", "rows", "groups", "weight", "successes",
                    "failures", "meanForecast", "observedRate", "meanBase")) {
                final String cell = cells.get(RELIABILITY_HEADER.indexOf(column));
                text.append(cell.isEmpty() ? "n/a" : "bin".equals(column) ? binLabel(cell) : rounded(cell))
                        .append(" | ");
            }
            text.setLength(text.length() - 1);
            text.append('\n');
        }
        return text.toString();
    }

    private static String binLabel(final String bin) {
        final int at;
        try {
            at = Integer.parseInt(bin);
        } catch (final NumberFormatException e) {
            throw new IllegalArgumentException("calibration bin cell is not an integer: '" + bin + "'", e);
        }
        if (at < 0 || at >= BINS) {
            throw new IllegalArgumentException("calibration bin index " + at + " is outside [0," + BINS + ")");
        }
        return "[" + ElliottResearchReport.plain(EDGES[at]) + "," + ElliottResearchReport.plain(EDGES[at + 1])
                + (at == BINS - 1 ? "]" : ")");
    }

    private static List<List<String>> checked(final Path csv, final List<String> header) {
        final List<List<String>> table = ElliottResearchReport.parseCsv(csv);
        if (table.isEmpty() || !table.get(0).equals(header)) {
            throw new IllegalArgumentException(csv + ":1: unexpected header, expected " + header);
        }
        return table;
    }

    private static String rounded(final String cell) {
        if (!cell.contains(".")) {
            return cell;
        }
        try {
            final double value = Double.parseDouble(cell);
            return Double.isFinite(value) ? String.format(Locale.ROOT, "%.4g", value) : "n/a";
        } catch (final NumberFormatException exception) {
            return cell;
        }
    }

    // ------------------------------------------------------------- inspect

    /**
     * 显示一个数据集的校准视图，并对其进行分区：根据不同的替代方案，展示启发式证据得分、估计的事件概率、目标和时间范围、拟合支持度以及可用性等信息，这些信息都与相应的校准表、特征记录和事件相关联。
     * 默认视图仅适用于决策时间，并以注册顺序列出备选方案，这与拓扑结构和传统排名所使用的顺序相同。
     * 概率排名是自愿参与的，并明确其依据；最终结果和评估支持则是回顾性的，仅应要求才会提供。
     *
     * @param out            输出
     * @param predictionsCsv {@code calibration-predictions.csv}
     * @param reliabilityCsv {@code calibration-reliability.csv}
     * @param dataset        数据集 ID
     * @param partition      被检查的比较行的划分
     * @param candidate      要关注的候选键前缀或精确版本，或者 {@code null}
     * @param asOf           最后决定索引用于显示，或 {@code null}
     * @param limit          显示最大数量的替代方案
     * @param rank           {@code enrollment} 或 {@code probability}
     * @param retrospective  是否显示结果和评估支持信息。
     * @since 0.26.1
     */
    static void inspect(final PrintStream out, final Path predictionsCsv, final Path reliabilityCsv,
            final String dataset, final String partition, final String candidate, final Integer asOf, final int limit,
            final String rank, final boolean retrospective) {
        final List<List<String>> table = checked(predictionsCsv, PREDICTION_HEADER);
        final List<Map<String, String>> matching = new ArrayList<>();
        for (final List<String> cells : table.subList(1, table.size())) {
            final Map<String, String> record = new LinkedHashMap<>();
            for (int at = 0; at < PREDICTION_HEADER.size(); at++) {
                record.put(PREDICTION_HEADER.get(at), cells.get(at));
            }
            if (record.get("dataset").equals(dataset) && record.get("partition").equals(partition)
                    && (candidate == null || ElliottResearchTrace.selects(candidate, record.get("candidateKey"),
                            record.get("version")))
                    && (asOf == null || integer("enrollIndex", record.get("enrollIndex")) <= asOf)) {
                matching.add(record);
            }
        }
        out.println();
        out.println("Calibration: target " + TARGET + "; heuristic score " + FEATURE
                + " is not a probability; estimates are marginal per alternative");
        if (matching.isEmpty()) {
            out.println("No calibration predictions for dataset " + dataset + " partition " + partition
                    + (candidate == null ? "" : " candidate " + candidate)
                    + " (predictions exist for the validation and evaluation partitions of the recipe).");
            return;
        }
        if (RANK_PROBABILITY.equals(rank)) {
            matching.sort(Comparator.comparingDouble((Map<String, String> record) -> probabilityOf(record)).reversed());
        }
        out.println("Ranking basis: "
                + (RANK_PROBABILITY.equals(rank) ? "estimated event probability, descending (opt-in; abstentions last)"
                        : "enrollment order (default; unchanged heuristic and topology ordering)"));
        out.println("Showing " + Math.min(limit, matching.size()) + " of " + matching.size() + " alternatives"
                + (asOf == null ? "" : " enrolled at or before index " + asOf) + "; stage "
                + matching.get(0).get("stage") + ", horizon " + matching.get(0).get("horizon"));
        for (final Map<String, String> record : matching.subList(0, Math.min(limit, matching.size()))) {
            out.println("- " + record.get("candidateKey") + " (version " + record.get("version") + ", "
                    + record.get("direction") + ") decision index " + record.get("enrollIndex") + " at "
                    + record.get("enrollTime"));
            out.println("    heuristic evidence score: "
                    + (record.get("heuristicScore").isEmpty() ? "unavailable (no evaluable rule)"
                            : rounded(record.get("heuristicScore")) + " (pass " + record.get("pass") + ", fail "
                                    + record.get("fail") + "; pending " + record.get("pending") + ", unavailable "
                                    + record.get("unavailable") + ", not applicable " + record.get("notApplicable")
                                    + "; mask " + (record.get("mask").isEmpty() ? "-" : record.get("mask")) + ")"));
            out.println("    estimated event probability: "
                    + (record.get("probability").isEmpty() ? record.get("status") + " - " + record.get("reason")
                            : rounded(record.get("probability")) + " (base rate "
                                    + rounded(record.get("baseProbability")) + "; score bin " + record.get("scoreBin")
                                    + ")"));
            out.println("    target/horizon: " + record.get("target") + " / " + record.get("horizon") + " bars");
            out.println("    fit support: " + record.get("fitGroups") + " decision groups, weight "
                    + rounded(record.get("fitWeight")) + ", " + record.get("fitSuccesses") + " successes, "
                    + record.get("fitFailures") + " failures; fit cutoff index " + record.get("fitCutoff")
                    + ", fit from index " + record.get("fitFirstIndex"));
            out.println("    availability: available at decision index " + record.get("enrollIndex") + " from the "
                    + record.get("stage") + "-stage table fitted by index " + record.get("fitCutoff"));
            out.println("    links: " + TABLES_FILE + " (stage " + record.get("stage") + ", mask "
                    + (record.get("mask").isEmpty() ? "-" : record.get("mask")) + ", bin " + record.get("scoreBin")
                    + "); " + ElliottResearchOutcomes.EVENTS_FILE + " (candidate " + record.get("candidateKey") + "); "
                    + ElliottResearchOutcomes.OUTCOMES_FILE + " (horizon " + record.get("horizon") + ")");
            if (retrospective) {
                out.println("    retrospective outcome: " + record.get("outcome") + " (label known at index "
                        + availableText(record.get("availableIndex")) + ", window ends " + record.get("windowEnd")
                        + ", resolution index " + resolutionText(record.get("resolutionIndex")) + ")");
            }
        }
        if (retrospective) {
            printEvaluationSupport(out, reliabilityCsv, dataset, matching.get(0).get("stage"));
        } else {
            out.println("Outcomes and held-out evaluation support are hidden; rerun with --retrospective to reveal"
                    + " them.");
        }
    }

    private static double probabilityOf(final Map<String, String> record) {
        return record.get("probability").isEmpty() ? Double.NEGATIVE_INFINITY : probability(record.get("probability"));
    }

    private static String availableText(final String index) {
        return integer("availableIndex", index) == Integer.MAX_VALUE ? "never (censored)" : index;
    }

    private static String resolutionText(final String index) {
        return integer("resolutionIndex", index) < 0 ? "none" : index;
    }

    private static int integer(final String column, final String cell) {
        try {
            return Integer.parseInt(cell);
        } catch (final NumberFormatException e) {
            throw new IllegalArgumentException(
                    "calibration table column " + column + " holds '" + cell + "', not an integer", e);
        }
    }

    private static double probability(final String cell) {
        final double value;
        try {
            value = Double.parseDouble(cell);
        } catch (final NumberFormatException e) {
            throw new IllegalArgumentException(
                    "calibration table column probability holds '" + cell + "', not a number", e);
        }
        if (!(value >= 0.0 && value <= 1.0)) {
            throw new IllegalArgumentException(
                    "calibration table column probability holds '" + cell + "', outside [0, 1]");
        }
        return value;
    }

    private static void printEvaluationSupport(final PrintStream out, final Path reliabilityCsv, final String dataset,
            final String stage) {
        out.println("Retrospective evaluation support (" + stage + " stage, " + VIEW_GROUPED
                + " view, held-out outcomes by forecast bin):");
        final List<List<String>> table = checked(reliabilityCsv, RELIABILITY_HEADER);
        for (final List<String> cells : table.subList(1, table.size())) {
            if (cells.get(0).equals(dataset) && cells.get(1).equals(stage) && cells.get(2).equals(VIEW_GROUPED)) {
                out.println("  forecast bin " + binLabel(cells.get(3)) + ": " + cells.get(6) + " rows, " + cells.get(7)
                        + " groups, observed rate " + (cells.get(12).isEmpty() ? "n/a" : rounded(cells.get(12)))
                        + " vs mean forecast " + (cells.get(11).isEmpty() ? "n/a" : rounded(cells.get(11))));
            }
        }
    }
}
