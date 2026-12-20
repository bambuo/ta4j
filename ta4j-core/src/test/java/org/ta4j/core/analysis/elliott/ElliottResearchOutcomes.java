/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.Bar;
import org.ta4j.core.analysis.elliott.ElliottResearchEvents.Event;
import org.ta4j.core.analysis.elliott.ElliottResearchEvents.Stream;
import org.ta4j.core.analysis.elliott.ElliottResearchEvents.Tape;
import org.ta4j.core.analysis.elliott.swing.SwingPivotType;
import org.ta4j.core.num.Num;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/**
 * 具备未来意识，{@link ElliottResearchEvents} 的离线结果标签和汇总数据。
 *
 * <p>
 * 对于每个已注册的事件和每个配置好的时间范围 {@code h}，会分别回答两个问题，决策索引为 {@code d}：
 * </p>
 * <ul>
 * <li><strong>结构</strong>：第一个被吸收的结构化结果 {@code r}
 * 是修正完成、撤资和无效化的最早阶段。{@code r <= d} 是 {@link Structural#ALREADY_RESOLVED already
 * resolved at enrollment}，并留下了预期分母。 {@code r - d <= h}（包括恰好在边界处的确认，而下一根 K
 * 线则不包括）表示成功或无效/撤单。否则，一个观测到 {@code d + h} 的流会报告
 * {@link Structural#HORIZON_EXPIRED full-horizon
 * failure}；较早结束的流则会被右删。如果无效和完成在同一观测点发生，则结果被判定为无效。</li>
 * <li><strong>价格</strong>：原始且推动浪导向的接近接近的收益率，以及仅针对 {@code d+1..d+h}
 * 的远期波动，仅当整个窗口位于流的分割区域内时才会发生。 结构解析不会提供截断的价格窗口。 相同 K 线目标和无效触摸在研究政策下为
 * {@link Touch#UNRESOLVED_INTRABAR_ORDER unresolved}；与已发布的
 * {@code ElliottWaveOutcomeLabeler} 相同 K 线规则相同，该政策也被一并报告。</li>
 * </ul>
 *
 * <p>
 * 按数据流（真实数据或指定的一个零假设样本）、分区和预测期分别汇总可相加的 {@link Tally tallies}，另用一行 {@code ALL}
 * 汇总同一数据流的各分区。 解决率为 {@code success / resolved}；无假设的情况下的范围范围为
 * {@code success / prospective} 至 {@code (success + censored) / prospective}。
 * 候选事件与地平线事件有重叠，因此确定性的非重叠队列仅作为敏感性视图，不计算任何显著性。 此处没有任何内容是通过识别方式读取的。
 * </p>
 *
 * @since 0.26.1
 */
final class ElliottResearchOutcomes {

    static final String SCHEMA = "ta4j-elliott-research-events/1";
    static final String EVENTS_FILE = "events.jsonl";
    static final String OUTCOMES_FILE = "outcomes.csv";
    static final String SUMMARY_FILE = "outcomes-summary.csv";
    static final String ALL_PARTITIONS = "ALL";
    /**
     * 冻结动量-方向基线的追踪关闭-接近关闭回查。
     */
    static final int MOMENTUM_BARS = 20;
    static final List<Integer> DEFAULT_HORIZONS = List.of(5, 20, 60);
    static final String DEFAULT_STRUCTURAL_MODE = "all-rules";

    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();
    private static final List<String> OUTCOMES_HEADER = List.of("dataset", "stream", "partition", "candidateKey",
            "version", "direction", "decisionIndex", "decisionTime", "ambiguous", "carriedIn", "horizon", "structural",
            "cause", "resolutionIndex", "priceStatus", "priceReason", "rawReturn", "alignedReturn",
            "favorableExcursion", "adverseExcursion", "researchTouch", "legacyTouch");
    private static final List<String> SUMMARY_HEADER = List.of("dataset", "stream", "partition", "horizon",
            "structuralMode", "invalidation", "enrolled", "alreadyResolved", "prospective", "success", "invalidated",
            "expired", "censored", "resolved", "resolvedRate", "lowerBound", "upperBound", "priceAvailable",
            "priceBeyondPartition", "priceInvalid", "priceNoTape", "meanRaw", "meanAligned", "meanFavorable",
            "meanAdverse", "upRate", "researchTarget", "researchInvalidation", "researchUnresolved", "researchNeither",
            "legacyTarget", "legacyInvalidation", "legacyNeither", "unconditionalDates", "unconditionalMeanRaw",
            "unconditionalUpRate", "momentumAllDates", "momentumAllMeanAligned", "momentumEventDates",
            "momentumEventMeanAligned", "cohortKept", "cohortDiscarded", "cohortSuccess", "cohortInvalidated",
            "cohortExpired", "cohortCensored", "cohortResolvedRate");
    private static final List<String> OUTCOME_IDENTITY_FIELDS = List.of("dataset", "stream", "partition",
            "candidateKey", "version", "direction");
    private static final List<String> SUMMARY_IDENTITY_FIELDS = List.of("dataset", "stream", "partition",
            "structuralMode", "invalidation");

    private ElliottResearchOutcomes() {
    }

    /** 某一事件在某一时间点的终端结构状态。 */
    enum Structural {
        CORRECTION_COMPLETED("correction-completed"), INVALIDATED_OR_WITHDRAWN("invalidated/withdrawn"),
        HORIZON_EXPIRED("horizon-expired-without-completion"), CENSORED("censored"),
        ALREADY_RESOLVED("already-resolved-at-enrollment");

        private final String id;

        Structural(final String id) {
            this.id = id;
        }

        String id() {
            return id;
        }
    }

    /** 首先，在价格窗口内进行了结构层面的测试。 */
    enum Touch {
        TARGET_FIRST("target-first"), INVALIDATION_FIRST("invalidation-first"),
        UNRESOLVED_INTRABAR_ORDER("unresolved-intrabar-order"), NEITHER("neither");

        private final String id;

        Touch(final String id) {
            this.id = id;
        }

        String id() {
            return id;
        }
    }

    /** 如何声明推动浪无效，无论是针对真实数据还是空数据。 */
    enum Invalidation {
        /** 随后确认的反向枢轴点超过推动浪起始价格。 */
        ORIGIN_PIVOT("origin-pivot"),
        /** 任何之后的 K 线极端值超出起始价格。 */
        ORIGIN_PRICE("origin-price");

        private final String id;

        Invalidation(final String id) {
            this.id = id;
        }

        String id() {
            return id;
        }

        static Invalidation parse(final String text) {
            for (final Invalidation value : values()) {
                if (value.id.equals(text)) {
                    return value;
                }
            }
            throw new IllegalArgumentException(
                    "outcomes.invalidation '" + text + "' must be one of origin-pivot, origin-price");
        }
    }

    /**
     * 声明了结果配方设置。Horizons 是示例的 K 线计数，而非调整后的数值。
     *
     * @param horizons       在 K 线中严格呈现递增的正向趋势
     * @param structuralMode H2 研究模式，其完整周期候选者定义了修正的完成；该模式被拒绝，因为其执行者无法进行评估
     * @param invalidation   无效策略
     */
    record Settings(List<Integer> horizons, String structuralMode, Invalidation invalidation) {

        Settings {
            horizons = List.copyOf(Objects.requireNonNull(horizons, "horizons"));
            Objects.requireNonNull(structuralMode, "structuralMode");
            Objects.requireNonNull(invalidation, "invalidation");
            if (horizons.isEmpty()) {
                throw new IllegalArgumentException("outcomes.horizons must not be empty");
            }
            int previous = 0;
            for (final int horizon : horizons) {
                if (horizon <= previous) {
                    throw new IllegalArgumentException(
                            "outcomes.horizons must be positive and strictly increasing, was " + horizons);
                }
                previous = horizon;
            }
            if (structuralMode.isBlank()) {
                throw new IllegalArgumentException("outcomes.structuralMode must not be blank");
            }
        }

        static Settings defaults() {
            return new Settings(DEFAULT_HORIZONS, DEFAULT_STRUCTURAL_MODE, Invalidation.ORIGIN_PIVOT);
        }

        /** 解析可选的配方对象；如果字段不存在，则保持默认设置。 */
        static Settings parse(final JsonObject json) {
            final Settings defaults = defaults();
            if (json == null) {
                return defaults;
            }
            for (final String key : json.keySet()) {
                if (!List.of("horizons", "structuralMode", "invalidation").contains(key)) {
                    throw new IllegalArgumentException("outcomes has unknown field '" + key + "'");
                }
            }
            List<Integer> horizons = defaults.horizons();
            if (json.has("horizons")) {
                if (!json.get("horizons").isJsonArray()) {
                    throw new IllegalArgumentException("outcomes.horizons must be an array of integers");
                }
                final List<Integer> parsed = new ArrayList<>();
                for (final JsonElement element : json.getAsJsonArray("horizons")) {
                    if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()
                            || element.getAsDouble() != Math.rint(element.getAsDouble())
                            || Math.abs(element.getAsDouble()) > Integer.MAX_VALUE) {
                        throw new IllegalArgumentException("outcomes.horizons must be an array of integers");
                    }
                    parsed.add(element.getAsInt());
                }
                horizons = parsed;
            }
            String mode = defaults.structuralMode();
            if (json.has("structuralMode")) {
                mode = text(json, "structuralMode");
            }
            Invalidation invalidation = defaults.invalidation();
            if (json.has("invalidation")) {
                invalidation = Invalidation.parse(text(json, "invalidation"));
            }
            return new Settings(horizons, mode, invalidation);
        }

        private static String text(final JsonObject json, final String field) {
            final JsonElement element = json.get(field);
            if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException("outcomes." + field + " must be a string");
            }
            return element.getAsString();
        }

        int maxHorizon() {
            return horizons.get(horizons.size() - 1);
        }

        JsonObject toJson() {
            final JsonObject json = new JsonObject();
            final JsonArray array = new JsonArray();
            horizons.forEach(array::add);
            json.add("horizons", array);
            json.addProperty("structuralMode", structuralMode);
            json.addProperty("invalidation", invalidation.id());
            json.addProperty("momentumBars", MOMENTUM_BARS);
            return json;
        }
    }

    /**
     * 某一事件在某一时间窗口内的价格信息。
     *
     * @param available     是否观察了整个未来窗口
     * @param reason        {@code null} 如果可用，否则使用
     *                      {@code HORIZON_BEYOND_PARTITION}、{@code INVALID_PRICE} 或
     *                      {@code NO_TAPE}
     * @param raw           {@code C[d+h]/C[d]-1}
     * @param aligned       按推动浪方向确定正负号的原始收益率
     * @param favorable     超过 {@code d+1..d+h} 的最大有利波动幅度
     * @param adverse       {@code d+1..d+h} 以上的最大不利波动
     * @param researchTouch 目标/无效化顺序，同一 K 线未解析。
     * @param legacyTouch   条件相同，但优先处理同一根 K 线上的失效事件
     */
    record Price(boolean available, String reason, double raw, double aligned, double favorable, double adverse,
            Touch researchTouch, Touch legacyTouch) {

        static Price unavailable(final String reason) {
            return new Price(false, reason, Double.NaN, Double.NaN, Double.NaN, Double.NaN, null, null);
        }
    }

    /**
     * 一个事件在某一时间点的标签
     *
     * @param event           已注册事件
     * @param horizon         以 K 线数量表示的预测期
     * @param structural      终端结构状态中
     * @param cause           {@code completed}、{@code withdrawn}、{@code pivot-invalidation}、{@code origin-price-invalidation}
     *                        或 {@code none}
     * @param resolutionIndex 吸收结果的索引，即 {@code -1}
     * @param price           价格窗口数据
     */
    record Label(Event event, int horizon, Structural structural, String cause, int resolutionIndex, Price price) {

        /**
         * @return 标签窗口的最后一根 K 线，饱和度达到 {@link Integer#MAX_VALUE}，因此每个可观察 K
         *         线的末尾会超出索引范围，而不会在最后一根 K 线处结束，从而避免出现负数情况。
         */
        int windowEnd() {
            return (int) Math.min((long) event.enrollIndex + horizon, Integer.MAX_VALUE);
        }

        /**
         * @return 第一个索引，在该索引处，结构标签在行政上已被确认，或者对于从未在其流中解析出的被审查标签，其
         *         {@link Integer#MAX_VALUE} 值即为该索引。
         */
        int structuralAvailableIndex() {
            return switch (structural) {
            case CORRECTION_COMPLETED, INVALIDATED_OR_WITHDRAWN -> resolutionIndex;
            case ALREADY_RESOLVED -> Math.max(resolutionIndex, event.enrollIndex);
            case HORIZON_EXPIRED -> windowEnd();
            case CENSORED -> Integer.MAX_VALUE;
            };
        }

        /**
         * @return 第一个索引，即价格标签在行政上已知的位置，或者当该位置不可用时使用 {@link Integer#MAX_VALUE}。
         */
        int priceAvailableIndex() {
            return price.available() ? windowEnd() : Integer.MAX_VALUE;
        }
    }

    /** 根据配置的时间范围，标注了相关事件。 */
    record Evaluated(Event event, List<Label> labels) {
        Evaluated {
            labels = List.copyOf(labels);
        }
    }

    /**
     * 只保留那些结构结果可以通过未来的拟合截止时间在行政上获得的标签，因此拟合模型不会训练那些在截止时间之后仍然有效的标签。
     *
     * @param labels      候选训练标签
     * @param cutoffIndex 最后一个源索引，可能已观察到匹配情况
     * @return 在截止时间或之前解析的标签
     */
    static List<Label> purgeStructural(final List<Label> labels, final int cutoffIndex) {
        return labels.stream().filter(label -> label.structuralAvailableIndex() <= cutoffIndex).toList();
    }

    /**
     * 仅保留那些整个价格窗口结束于或早于截止点的标签。
     *
     * @param labels      候选训练标签
     * @param cutoffIndex 最后一个源索引，可能已观察到匹配情况
     * @return 具有有效价格窗口的标签，该窗口的结束时间或之前
     */
    static List<Label> purgePrice(final List<Label> labels, final int cutoffIndex) {
        return labels.stream().filter(label -> label.priceAvailableIndex() <= cutoffIndex).toList();
    }

    /** 一个流、分区和地平线的加法计数器。 */
    static final class Tally {
        long enrolled;
        long alreadyResolved;
        long success;
        long invalidated;
        long expired;
        long censored;
        long priceAvailable;
        long beyondPartition;
        long invalidPrice;
        long noTape;
        double sumRaw;
        double sumAligned;
        double sumFavorable;
        double sumAdverse;
        long up;
        long researchTarget;
        long researchInvalidation;
        long researchUnresolved;
        long researchNeither;
        long legacyTarget;
        long legacyInvalidation;
        long legacyNeither;
        long unconditionalDates;
        double unconditionalSum;
        long unconditionalUp;
        long momentumAllDates;
        double momentumAllSum;
        long momentumEventDates;
        double momentumEventSum;
        long cohortKept;
        long cohortDiscarded;
        long cohortSuccess;
        long cohortInvalidated;
        long cohortExpired;
        long cohortCensored;

        long prospective() {
            return enrolled - alreadyResolved;
        }

        long resolved() {
            return success + invalidated + expired;
        }

        double resolvedRate() {
            return ratio(success, resolved());
        }

        double lowerBound() {
            return ratio(success, prospective());
        }

        double upperBound() {
            return ratio(success + censored, prospective());
        }

        double cohortResolvedRate() {
            return ratio(cohortSuccess, cohortSuccess + cohortInvalidated + cohortExpired);
        }

        void add(final Tally other) {
            enrolled += other.enrolled;
            alreadyResolved += other.alreadyResolved;
            success += other.success;
            invalidated += other.invalidated;
            expired += other.expired;
            censored += other.censored;
            priceAvailable += other.priceAvailable;
            beyondPartition += other.beyondPartition;
            invalidPrice += other.invalidPrice;
            noTape += other.noTape;
            sumRaw += other.sumRaw;
            sumAligned += other.sumAligned;
            sumFavorable += other.sumFavorable;
            sumAdverse += other.sumAdverse;
            up += other.up;
            researchTarget += other.researchTarget;
            researchInvalidation += other.researchInvalidation;
            researchUnresolved += other.researchUnresolved;
            researchNeither += other.researchNeither;
            legacyTarget += other.legacyTarget;
            legacyInvalidation += other.legacyInvalidation;
            legacyNeither += other.legacyNeither;
            unconditionalDates += other.unconditionalDates;
            unconditionalSum += other.unconditionalSum;
            unconditionalUp += other.unconditionalUp;
            momentumAllDates += other.momentumAllDates;
            momentumAllSum += other.momentumAllSum;
            momentumEventDates += other.momentumEventDates;
            momentumEventSum += other.momentumEventSum;
            cohortKept += other.cohortKept;
            cohortDiscarded += other.cohortDiscarded;
            cohortSuccess += other.cohortSuccess;
            cohortInvalidated += other.cohortInvalidated;
            cohortExpired += other.cohortExpired;
            cohortCensored += other.cohortCensored;
        }

        void structural(final Structural state, final boolean cohort) {
            if (cohort) {
                switch (state) {
                case CORRECTION_COMPLETED -> cohortSuccess++;
                case INVALIDATED_OR_WITHDRAWN -> cohortInvalidated++;
                case HORIZON_EXPIRED -> cohortExpired++;
                case CENSORED -> cohortCensored++;
                case ALREADY_RESOLVED -> {
                    // 已解决的事件永远不会进入预期队列
                }
                }
                return;
            }
            enrolled++;
            switch (state) {
            case CORRECTION_COMPLETED -> success++;
            case INVALIDATED_OR_WITHDRAWN -> invalidated++;
            case HORIZON_EXPIRED -> expired++;
            case CENSORED -> censored++;
            case ALREADY_RESOLVED -> alreadyResolved++;
            }
        }

        void price(final Price price) {
            if (!price.available()) {
                switch (price.reason()) {
                case "HORIZON_BEYOND_PARTITION" -> beyondPartition++;
                case "INVALID_PRICE" -> invalidPrice++;
                default -> noTape++;
                }
                return;
            }
            priceAvailable++;
            sumRaw += price.raw();
            sumAligned += price.aligned();
            sumFavorable += price.favorable();
            sumAdverse += price.adverse();
            if (price.raw() > 0.0d) {
                up++;
            }
            switch (price.researchTouch()) {
            case TARGET_FIRST -> researchTarget++;
            case INVALIDATION_FIRST -> researchInvalidation++;
            case UNRESOLVED_INTRABAR_ORDER -> researchUnresolved++;
            case NEITHER -> researchNeither++;
            }
            switch (price.legacyTouch()) {
            case TARGET_FIRST -> legacyTarget++;
            case INVALIDATION_FIRST -> legacyInvalidation++;
            default -> legacyNeither++;
            }
        }

        List<String> cells() {
            final List<String> cells = new ArrayList<>();
            cells.add(Long.toString(enrolled));
            cells.add(Long.toString(alreadyResolved));
            cells.add(Long.toString(prospective()));
            cells.add(Long.toString(success));
            cells.add(Long.toString(invalidated));
            cells.add(Long.toString(expired));
            cells.add(Long.toString(censored));
            cells.add(Long.toString(resolved()));
            cells.add(plain(resolvedRate()));
            cells.add(plain(lowerBound()));
            cells.add(plain(upperBound()));
            cells.add(Long.toString(priceAvailable));
            cells.add(Long.toString(beyondPartition));
            cells.add(Long.toString(invalidPrice));
            cells.add(Long.toString(noTape));
            cells.add(plain(ratio(sumRaw, priceAvailable)));
            cells.add(plain(ratio(sumAligned, priceAvailable)));
            cells.add(plain(ratio(sumFavorable, priceAvailable)));
            cells.add(plain(ratio(sumAdverse, priceAvailable)));
            cells.add(plain(ratio(up, priceAvailable)));
            cells.add(Long.toString(researchTarget));
            cells.add(Long.toString(researchInvalidation));
            cells.add(Long.toString(researchUnresolved));
            cells.add(Long.toString(researchNeither));
            cells.add(Long.toString(legacyTarget));
            cells.add(Long.toString(legacyInvalidation));
            cells.add(Long.toString(legacyNeither));
            cells.add(Long.toString(unconditionalDates));
            cells.add(plain(ratio(unconditionalSum, unconditionalDates)));
            cells.add(plain(ratio(unconditionalUp, unconditionalDates)));
            cells.add(Long.toString(momentumAllDates));
            cells.add(plain(ratio(momentumAllSum, momentumAllDates)));
            cells.add(Long.toString(momentumEventDates));
            cells.add(plain(ratio(momentumEventSum, momentumEventDates)));
            cells.add(Long.toString(cohortKept));
            cells.add(Long.toString(cohortDiscarded));
            cells.add(Long.toString(cohortSuccess));
            cells.add(Long.toString(cohortInvalidated));
            cells.add(Long.toString(cohortExpired));
            cells.add(Long.toString(cohortCensored));
            cells.add(plain(cohortResolvedRate()));
            return cells;
        }
    }

    /**
     * 一条总结行。
     *
     * @param stream    {@code real} 或 {@code null-b<block>-m<member>}
     * @param partition 分区名称或 {@link #ALL_PARTITIONS}
     * @param horizon   以 K 线数量表示的预测期
     * @param tally     计数器
     */
    record SummaryRow(String stream, String partition, int horizon, Tally tally) {
    }

    /**
     * 一个数据集中的所有结果输出
     *
     * @param dataset  数据集 ID
     * @param settings 标签设置是在以下情况下生成的。
     * @param events   按流顺序评估事件
     * @param summary  在每条数据流、分区和时域的聚合中，需要在每条数据流的 {@code ALL} 行和时域之前的行进行分区处理。
     */
    record Result(String dataset, Settings settings, List<Evaluated> events, List<SummaryRow> summary) {
        Result {
            events = List.copyOf(events);
            summary = List.copyOf(summary);
        }

        /** @return 一个流和时域的聚合行，或 {@code null} */
        SummaryRow all(final String stream, final int horizon) {
            return summary.stream()
                    .filter(row -> row.stream().equals(stream) && row.horizon() == horizon
                            && ALL_PARTITIONS.equals(row.partition()))
                    .findFirst()
                    .orElse(null);
        }
    }

    /**
     * 为每一个记录的事件添加标签，并对这些标签进行汇总。
     *
     * @param dataset  数据集 ID
     * @param recorder 记录器，观察运行
     * @param settings 声明了配方设置；{@code maxHorizon} 不得超过记录器的跟踪生命周期
     * @return 标记的事件和摘要。
     */
    static Result evaluate(final String dataset, final ElliottResearchEvents recorder, final Settings settings) {
        final List<Evaluated> evaluated = new ArrayList<>();
        final List<SummaryRow> rows = new ArrayList<>();
        final Map<String, List<Stream>> byStream = new LinkedHashMap<>();
        for (final Stream stream : recorder.streams()) {
            byStream.computeIfAbsent(stream.key().label(), label -> new ArrayList<>()).add(stream);
        }
        for (final Map.Entry<String, List<Stream>> entry : byStream.entrySet()) {
            final Map<Integer, Tally> streamTotals = new LinkedHashMap<>();
            for (final Stream stream : entry.getValue()) {
                final Tape tape = recorder.tapeOf(stream);
                final List<List<Label>> labels = new ArrayList<>();
                final List<Event> events = stream.events();
                final int[] originPrice = new int[events.size()];
                for (int at = 0; at < events.size(); at++) {
                    originPrice[at] = settings.invalidation() == Invalidation.ORIGIN_PRICE
                            ? originPriceIndex(events.get(at), tape, stream.lastObserved(), settings.maxHorizon())
                            : -1;
                    labels.add(new ArrayList<>());
                }
                for (final int horizon : settings.horizons()) {
                    final Tally tally = new Tally();
                    final List<Label> atHorizon = new ArrayList<>(events.size());
                    for (int at = 0; at < events.size(); at++) {
                        final Label label = label(events.get(at), horizon, stream.lastObserved(), tape, settings,
                                originPrice[at]);
                        labels.get(at).add(label);
                        atHorizon.add(label);
                        tally.structural(label.structural(), false);
                        tally.price(label.price());
                    }
                    cohort(atHorizon, horizon, tally);
                    comparators(stream, tape, atHorizon, horizon, tally);
                    rows.add(new SummaryRow(entry.getKey(), stream.key().partition(), horizon, tally));
                    streamTotals.computeIfAbsent(horizon, key -> new Tally()).add(tally);
                }
                for (int at = 0; at < events.size(); at++) {
                    evaluated.add(new Evaluated(events.get(at), labels.get(at)));
                }
            }
            for (final int horizon : settings.horizons()) {
                rows.add(new SummaryRow(entry.getKey(), ALL_PARTITIONS, horizon, streamTotals.get(horizon)));
            }
        }
        rows.sort(Comparator.comparing((SummaryRow row) -> streamRank(byStream, row.stream()))
                .thenComparingInt(row -> row.horizon())
                .thenComparing(row -> ALL_PARTITIONS.equals(row.partition()) ? 1 : 0));
        return new Result(dataset, settings, evaluated, rows);
    }

    private static int streamRank(final Map<String, List<Stream>> byStream, final String stream) {
        int rank = 0;
        for (final String label : byStream.keySet()) {
            if (label.equals(stream)) {
                return rank;
            }
            rank++;
        }
        return rank;
    }

    /**
     * 为每个事件分配一个时间范围
     *
     * @param event            已注册事件
     * @param horizon          以 K 线数量表示的预测期
     * @param lastObserved     最后一个索引是事件流被观察到的；除此之外的情况尚不清楚
     * @param tape             价格条，或 {@code null}
     * @param settings         配方设置
     * @param originPriceIndex 第一个原始价格突破指标，即 {@code -1}；仅用于原始价格策略的参考。
     * @return 标签：
     */
    static Label label(final Event event, final int horizon, final int lastObserved, final Tape tape,
            final Settings settings, final int originPriceIndex) {
        final int decision = event.enrollIndex;
        int resolution = Integer.MAX_VALUE;
        String cause = "none";
        if (event.withdrawnIndex >= 0) {
            resolution = event.withdrawnIndex;
            cause = "withdrawn";
        }
        final int invalidation = settings.invalidation() == Invalidation.ORIGIN_PIVOT ? event.pivotInvalidationIndex
                : originPriceIndex;
        if (invalidation >= 0 && invalidation < resolution) {
            resolution = invalidation;
            cause = settings.invalidation() == Invalidation.ORIGIN_PIVOT ? "pivot-invalidation"
                    : "origin-price-invalidation";
        }
        if (event.completionIndex >= 0 && event.completionIndex < resolution) {
            resolution = event.completionIndex;
            cause = "completed";
        }
        final Structural structural;
        final int resolutionIndex;
        if (resolution != Integer.MAX_VALUE && resolution <= decision) {
            structural = Structural.ALREADY_RESOLVED;
            resolutionIndex = resolution;
        } else if (resolution != Integer.MAX_VALUE && resolution - decision <= horizon) {
            structural = "completed".equals(cause) ? Structural.CORRECTION_COMPLETED
                    : Structural.INVALIDATED_OR_WITHDRAWN;
            resolutionIndex = resolution;
        } else {
            cause = "none";
            resolutionIndex = -1;
            structural = horizon <= lastObserved - decision ? Structural.HORIZON_EXPIRED : Structural.CENSORED;
        }
        return new Label(event, horizon, structural, cause, resolutionIndex, price(event, horizon, lastObserved, tape));
    }

    private static int originPriceIndex(final Event event, final Tape tape, final int lastObserved,
            final int maxHorizon) {
        if (tape == null) {
            return -1;
        }
        final boolean bullish = event.direction == WaveDirection.BULLISH;
        final Num origin = event.origin().price();
        final int limit = (int) Math.min((long) Math.min(lastObserved, tape.last()),
                (long) event.enrollIndex + maxHorizon);
        for (int index = Math.max(event.end().pivotIndex() + 1, tape.first()); index <= limit; index++) {
            final Num extreme = bullish ? low(tape, index) : high(tape, index);
            if (extreme != null && (bullish ? extreme.isLessThan(origin) : extreme.isGreaterThan(origin))) {
                return index;
            }
        }
        return -1;
    }

    private static Price price(final Event event, final int horizon, final int lastObserved, final Tape tape) {
        if (tape == null) {
            return Price.unavailable("NO_TAPE");
        }
        final int decision = event.enrollIndex;
        final int limit = Math.min(lastObserved, tape.last());
        if (decision < tape.first() || horizon > limit - decision) {
            return Price.unavailable("HORIZON_BEYOND_PARTITION");
        }
        if (!eligibleWindow(tape, decision, horizon)) {
            return Price.unavailable("INVALID_PRICE");
        }
        final Num start = close(tape, decision);
        final Num end = close(tape, decision + horizon);
        final boolean bullish = event.direction == WaveDirection.BULLISH;
        final Num target = event.wave4().price();
        final Num invalidation = event.end().price();
        Num maxHigh = high(tape, decision + 1);
        Num minLow = low(tape, decision + 1);
        Touch research = Touch.NEITHER;
        Touch legacy = Touch.NEITHER;
        for (int index = decision + 1; index <= decision + horizon; index++) {
            final Num high = high(tape, index);
            final Num low = low(tape, index);
            maxHigh = high.isGreaterThan(maxHigh) ? high : maxHigh;
            minLow = low.isLessThan(minLow) ? low : minLow;
            if (research == Touch.NEITHER) {
                final boolean targetTouched = bullish ? !low.isGreaterThan(target) : !high.isLessThan(target);
                final boolean invalidationTouched = bullish ? !high.isLessThan(invalidation)
                        : !low.isGreaterThan(invalidation);
                if (targetTouched && invalidationTouched) {
                    research = Touch.UNRESOLVED_INTRABAR_ORDER;
                    legacy = Touch.INVALIDATION_FIRST;
                } else if (targetTouched) {
                    research = Touch.TARGET_FIRST;
                    legacy = Touch.TARGET_FIRST;
                } else if (invalidationTouched) {
                    research = Touch.INVALIDATION_FIRST;
                    legacy = Touch.INVALIDATION_FIRST;
                }
            }
        }
        final Num one = start.getNumFactory().one();
        final Num raw = end.dividedBy(start).minus(one);
        final Num up = maxHigh.dividedBy(start).minus(one);
        final Num down = minLow.dividedBy(start).minus(one);
        final double rawValue = raw.doubleValue();
        final double favorable;
        final double adverse;
        final double aligned;
        if (bullish) {
            aligned = rawValue;
            favorable = up.doubleValue();
            adverse = down.doubleValue();
        } else {
            aligned = raw.negate().doubleValue();
            favorable = down.negate().doubleValue();
            adverse = up.negate().doubleValue();
        }
        return new Price(true, null, rawValue, aligned, favorable, adverse, research, legacy);
    }

    /**
     * 无论决策日期的整个前伸窗口是否都有定价：如果是“正”，则决策日和预测范围内的所有 K 线都将以“正”价格结束；如果是“非 NaN”，则中间的所有 K
     * 线都将以“正”价格或“非 NaN”价格结束。事件价格标签和比较日期遵循相同的规则，因此基准价格和事件结果将涵盖相同的可用性。
     */
    private static boolean eligibleWindow(final Tape tape, final int decision, final int horizon) {
        if (close(tape, decision) == null || close(tape, decision + horizon) == null) {
            return false;
        }
        for (int index = decision + 1; index <= decision + horizon; index++) {
            if (high(tape, index) == null || low(tape, index) == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * 确定性非重叠敏感性队列：按决策顺序处理预期事件，当候选键出现相同时间冲突时，会跳过该事件；在之前保留的事件的时间范围仍在持续时，该事件会被跳过。
     *
     * @param labels  {@code horizon} 流中的标签
     * @param horizon 以 K 线数量表示的预测期
     * @return 按决策顺序保留标签
     */
    static List<Label> cohortLabels(final List<Label> labels, final int horizon) {
        final List<Label> prospective = labels.stream()
                .filter(label -> label.structural() != Structural.ALREADY_RESOLVED)
                .sorted(Comparator.comparingInt((Label label) -> label.event().enrollIndex)
                        .thenComparing(label -> label.event().candidateKey))
                .toList();
        final List<Label> kept = new ArrayList<>();
        long nextFree = Long.MIN_VALUE;
        for (final Label label : prospective) {
            if (label.event().enrollIndex >= nextFree) {
                kept.add(label);
                nextFree = (long) label.event().enrollIndex + horizon;
            }
        }
        return kept;
    }

    /**
     * 记录一个流和地平线的 {@link #cohortLabels sensitivity cohort}。
     */
    static void cohort(final List<Label> labels, final int horizon, final Tally tally) {
        final long prospective = labels.stream()
                .filter(label -> label.structural() != Structural.ALREADY_RESOLVED)
                .count();
        final List<Label> kept = cohortLabels(labels, horizon);
        for (final Label label : kept) {
            tally.cohortKept++;
            tally.structural(label.structural(), true);
        }
        tally.cohortDiscarded += prospective - kept.size();
    }

    /**
     * 在流中符合条件的决策日期范围内，无条件且符合动量方向的比较器：即所有其完整 {@code h} 窗口位于该分区内的观测日期。
     */
    private static void comparators(final Stream stream, final Tape tape, final List<Label> labels, final int horizon,
            final Tally tally) {
        if (tape == null || stream.firstObserved() < 0) {
            return;
        }
        final int limit = Math.min(stream.lastObserved(), tape.last());
        final int first = Math.max(stream.firstObserved(), tape.first());
        for (int date = first; (long) date + horizon <= limit; date++) {
            if (!eligibleWindow(tape, date, horizon)) {
                continue;
            }
            final Num start = close(tape, date);
            final Num end = close(tape, date + horizon);
            final double raw = end.dividedBy(start).minus(start.getNumFactory().one()).doubleValue();
            tally.unconditionalDates++;
            tally.unconditionalSum += raw;
            if (raw > 0.0d) {
                tally.unconditionalUp++;
            }
            final int sign = momentumSign(tape, date);
            if (sign != 0) {
                tally.momentumAllDates++;
                tally.momentumAllSum += sign * raw;
            }
        }
        for (final Label label : labels) {
            if (!label.price().available()) {
                continue;
            }
            final int sign = momentumSign(tape, label.event().enrollIndex);
            if (sign != 0) {
                tally.momentumEventDates++;
                tally.momentumEventSum += sign * label.price().raw();
            }
        }
    }

    /**
     * trailing close 变化的符号，以 {@link #MOMENTUM_BARS} 表示；如果未知或持平，则表示为 0。
     */
    private static int momentumSign(final Tape tape, final int date) {
        if ((long) date - MOMENTUM_BARS < tape.first()) {
            return 0;
        }
        final Num now = close(tape, date);
        final Num before = close(tape, date - MOMENTUM_BARS);
        if (now == null || before == null) {
            return 0;
        }
        return Integer.signum(now.compareTo(before));
    }

    private static Num close(final Tape tape, final int index) {
        return valid(tape, index, 0);
    }

    private static Num high(final Tape tape, final int index) {
        return valid(tape, index, 1);
    }

    private static Num low(final Tape tape, final int index) {
        return valid(tape, index, 2);
    }

    private static Num valid(final Tape tape, final int index, final int field) {
        final Bar bar = tape.bar(index);
        final Num value = bar == null ? null
                : field == 0 ? bar.getClosePrice() : field == 1 ? bar.getHighPrice() : bar.getLowPrice();
        return value == null || value.isNaN() || !value.isPositive() ? null : value;
    }

    private static double ratio(final double numerator, final double denominator) {
        return denominator == 0.0d ? Double.NaN : numerator / denominator;
    }

    private static String plain(final double value) {
        if (!Double.isFinite(value)) {
            return "";
        }
        return value == 0.0d ? "0" : BigDecimal.valueOf(value).toPlainString();
    }

    private static String pivotType(final SwingPivotType type) {
        return type.name();
    }

    // ---------------------------------------------------------------- artifacts

    /**
     * 写入 {@code events.jsonl}：一个标题，每个事件对应一条记录，然后是
     * {@code {"complete":true,"records":N}}的页脚。
     *
     * @param path        目标文件
     * @param fingerprint 该交易的配方特征
     * @param settings    配方设置
     * @param results     按数据集顺序显示的结果
     * @throws IOException 写入失败时
     */
    static void writeEvents(final Path path, final String fingerprint, final Settings settings,
            final List<Result> results) throws IOException {
        final Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            final JsonObject header = new JsonObject();
            header.addProperty("schema", SCHEMA);
            header.addProperty("fingerprint", fingerprint);
            header.add("outcomes", settings.toJson());
            writer.write(JSON.toJson(header));
            writer.write('\n');
            long records = 0;
            for (final Result result : results) {
                for (final Evaluated evaluated : result.events()) {
                    writer.write(JSON.toJson(eventJson(result.dataset(), evaluated)));
                    writer.write('\n');
                    records++;
                }
            }
            final JsonObject footer = new JsonObject();
            footer.addProperty("complete", true);
            footer.addProperty("records", records);
            writer.write(JSON.toJson(footer));
            writer.write('\n');
        }
    }

    static JsonObject eventJson(final String dataset, final Evaluated evaluated) {
        final Event event = evaluated.event();
        final JsonObject json = new JsonObject();
        json.addProperty("kind", "event");
        json.addProperty("dataset", dataset);
        json.addProperty("stream", event.stream.label());
        json.addProperty("nullBlockLength", event.stream.nullBlockLength());
        json.addProperty("nullMemberIndex", event.stream.nullMemberIndex());
        json.addProperty("partition", event.stream.partition());
        json.addProperty("candidateKey", event.candidateKey);
        json.addProperty("version", event.version);
        json.addProperty("direction", event.direction.name());
        json.addProperty("decisionIndex", event.enrollIndex);
        json.addProperty("decisionTime", event.enrollTime.toString());
        json.addProperty("availableIndex", event.availableIndex());
        json.addProperty("carriedIn", event.carriedIn());
        json.addProperty("status", event.status.name());
        json.addProperty("ambiguous", event.ambiguous());
        final JsonArray tied = new JsonArray();
        event.tiedCandidateKeys.forEach(tied::add);
        json.add("tiedCandidateKeys", tied);
        final JsonArray pivots = new JsonArray();
        for (final ConfirmedPivot pivot : event.pivots) {
            final JsonObject item = new JsonObject();
            item.addProperty("pivotIndex", pivot.pivotIndex());
            item.addProperty("confirmationIndex", pivot.confirmationIndex());
            item.addProperty("type", pivotType(pivot.type()));
            item.addProperty("price", pivot.price().toString());
            pivots.add(item);
        }
        json.add("pivots", pivots);
        json.addProperty("originPrice", event.origin().price().toString());
        json.addProperty("targetPrice", event.wave4().price().toString());
        json.addProperty("invalidationPrice", event.end().price().toString());
        final JsonObject lifecycle = new JsonObject();
        lifecycle.add("withdrawnIndex", index(event.withdrawnIndex));
        lifecycle.add("displayRetiredIndex", index(event.retiredIndex));
        lifecycle.add("pivotInvalidationIndex", index(event.pivotInvalidationIndex));
        lifecycle.add("completionIndex", index(event.completionIndex));
        lifecycle.add("completionVersion",
                event.completionVersion == null ? JsonNull.INSTANCE : new JsonPrimitive(event.completionVersion));
        json.add("lifecycle", lifecycle);
        final JsonArray outcomes = new JsonArray();
        for (final Label label : evaluated.labels()) {
            final JsonObject item = new JsonObject();
            item.addProperty("horizon", label.horizon());
            item.addProperty("structural", label.structural().id());
            item.addProperty("cause", label.cause());
            item.add("resolutionIndex", index(label.resolutionIndex()));
            final Price price = label.price();
            final JsonObject priceJson = new JsonObject();
            priceJson.addProperty("status", price.available() ? "available" : "unavailable");
            priceJson.add("reason", price.reason() == null ? JsonNull.INSTANCE : new JsonPrimitive(price.reason()));
            priceJson.add("rawReturn", number(price.raw()));
            priceJson.add("alignedReturn", number(price.aligned()));
            priceJson.add("favorableExcursion", number(price.favorable()));
            priceJson.add("adverseExcursion", number(price.adverse()));
            priceJson.add("researchTouch",
                    price.researchTouch() == null ? JsonNull.INSTANCE : new JsonPrimitive(price.researchTouch().id()));
            priceJson.add("legacyTouch",
                    price.legacyTouch() == null ? JsonNull.INSTANCE : new JsonPrimitive(price.legacyTouch().id()));
            item.add("price", priceJson);
            outcomes.add(item);
        }
        json.add("outcomes", outcomes);
        return json;
    }

    private static JsonElement index(final int value) {
        return value < 0 ? JsonNull.INSTANCE : new JsonPrimitive(value);
    }

    private static JsonElement number(final double value) {
        return Double.isFinite(value) ? new JsonPrimitive(value) : JsonNull.INSTANCE;
    }

    /** 写入 {@code outcomes.csv}：每个事件对应一行，并设定一个时间范围。 */
    static void writeOutcomes(final Path path, final List<Result> results) {
        final List<List<String>> table = new ArrayList<>();
        for (final Result result : results) {
            for (final Evaluated evaluated : result.events()) {
                final Event event = evaluated.event();
                for (final Label label : evaluated.labels()) {
                    final Price price = label.price();
                    table.add(List.of(result.dataset(), event.stream.label(), event.stream.partition(),
                            event.candidateKey, event.version, event.direction.name(),
                            Integer.toString(event.enrollIndex), event.enrollTime.toString(),
                            Boolean.toString(event.ambiguous()), Boolean.toString(event.carriedIn()),
                            Integer.toString(label.horizon()), label.structural().id(), label.cause(),
                            label.resolutionIndex() < 0 ? "" : Integer.toString(label.resolutionIndex()),
                            price.available() ? "available" : "unavailable",
                            price.reason() == null ? "" : price.reason(), plain(price.raw()), plain(price.aligned()),
                            plain(price.favorable()), plain(price.adverse()),
                            price.researchTouch() == null ? "" : price.researchTouch().id(),
                            price.legacyTouch() == null ? "" : price.legacyTouch().id()));
                }
            }
        }
        ElliottResearchReport.writeTable(path, OUTCOMES_HEADER, table);
    }

    /**
     * 写入 {@code outcomes-summary.csv}：每个流、分区和期限对应一行数据。
     */
    static void writeSummary(final Path path, final List<Result> results) {
        final List<List<String>> table = new ArrayList<>();
        for (final Result result : results) {
            for (final SummaryRow row : result.summary()) {
                final List<String> cells = new ArrayList<>(
                        List.of(result.dataset(), row.stream(), row.partition(), Integer.toString(row.horizon()),
                                result.settings().structuralMode(), result.settings().invalidation().id()));
                cells.addAll(row.tally().cells());
                table.add(cells);
            }
        }
        ElliottResearchReport.writeTable(path, SUMMARY_HEADER, table);
    }

    /**
     * {@link #writeEvents}、{@link #writeOutcomes} 和 {@link #writeSummary} 这些产物的计数在
     * {@code results} 中有所体现。一个运行周期只有在这些产物被写入之后才会被声明，因此 {@link #verifyArtifacts}
     * 可以从一个中断或截断的运行周期中推断出完整的运行过程。
     *
     * @param results 按数据集顺序显示的结果
     * @return {@code events}、{@code outcomes} 和 {@code summary} 行计数
     */
    static JsonObject recordCounts(final List<Result> results) {
        long events = 0;
        long outcomes = 0;
        long summary = 0;
        for (final Result result : results) {
            events += result.events().size();
            for (final Evaluated evaluated : result.events()) {
                outcomes += evaluated.labels().size();
            }
            summary += result.summary().size();
        }
        final JsonObject counts = new JsonObject();
        counts.addProperty("events", events);
        counts.addProperty("outcomes", outcomes);
        counts.addProperty("summary", summary);
        return counts;
    }

    /**
     * 检查已发布的文件与为它们声明的运行次数是否一致。
     * 一个仅包含标题的文件、整行的前缀、穿过最后一行的内容，或者一个空白的所需标识，在读者提供部分证据之前会被拒绝。
     *
     * @param events   {@code events.jsonl}
     * @param outcomes {@code outcomes.csv}
     * @param summary  {@code outcomes-summary.csv}
     * @param declared 来自 {@link #recordCounts} 的计数
     * @throws IllegalArgumentException 命名第一个与当前观点不同的成果
     */
    static void verifyArtifacts(final Path events, final Path outcomes, final Path summary, final JsonObject declared) {
        verifyEvents(events, declaredCount(declared, "events"));
        verifyRows(outcomes, OUTCOMES_HEADER, declaredCount(declared, "outcomes"), OUTCOME_IDENTITY_FIELDS);
        verifyRows(summary, SUMMARY_HEADER, declaredCount(declared, "summary"), SUMMARY_IDENTITY_FIELDS);
    }

    /**
     * 记录数量为一个运行所声明的一个产物。
     *
     * @param declared 记录了一个已声明的运行
     * @param name     {@code declared} 中的产物名称
     * @return 已申报的计数
     * @throws IllegalArgumentException 当运行声明没有数字计数时
     */
    static long declaredCount(final JsonObject declared, final String name) {
        final JsonElement count = declared.get(name);
        if (count == null || !count.isJsonPrimitive() || !count.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("the run declares no " + name + " record count");
        }
        return count.getAsLong();
    }

    private static void verifyEvents(final Path path, final long declared) {
        String first = null;
        String last = null;
        long lines = 0;
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                first = lines == 0 ? line : first;
                last = line;
                lines++;
            }
        } catch (final IOException e) {
            throw new UncheckedIOException("Unable to read " + path, e);
        }
        if (lines == 0 || !SCHEMA.equals(headerSchema(first))) {
            throw new IllegalArgumentException(path + " has no " + SCHEMA + " header");
        }
        final long footer = lines < 2 ? -1L : footerRecords(last);
        if (footer < 0) {
            throw new IllegalArgumentException(path + " has no completion footer");
        }
        final long events = lines - 2;
        if (footer != events || events != declared) {
            throw new IllegalArgumentException(path + " holds " + events + " events, its footer counts " + footer
                    + " and the run recorded " + declared);
        }
    }

    private static String headerSchema(final String line) {
        try {
            final JsonElement schema = JsonParser.parseString(line).getAsJsonObject().get("schema");
            return schema != null && schema.isJsonPrimitive() ? schema.getAsString() : null;
        } catch (final JsonParseException | IllegalStateException e) {
            return null;
        }
    }

    /**
     * {@code {"complete":true,"records":N}}行的记录数量，否则为-1。
     */
    private static long footerRecords(final String line) {
        try {
            final JsonObject footer = JsonParser.parseString(line).getAsJsonObject();
            final JsonElement complete = footer.get("complete");
            final JsonElement records = footer.get("records");
            final boolean finished = complete != null && complete.isJsonPrimitive()
                    && complete.getAsJsonPrimitive().isBoolean() && complete.getAsBoolean();
            return finished && records != null && records.isJsonPrimitive() && records.getAsJsonPrimitive().isNumber()
                    ? records.getAsLong()
                    : -1L;
        } catch (final JsonParseException | IllegalStateException e) {
            return -1L;
        }
    }

    /**
     * 将一份以 CSV 格式保存的文档与其声明的记录数量、精确的标题、完整的行以及非空白的必填字段身份进行比对。
     *
     * @param path             检查产物
     * @param header           头文件必须以该字符开头
     * @param declared         行计数：已记录的运行
     * @param requiredIdentity 其身份值不能为空的列。
     * @throws IllegalArgumentException 命名第一个分歧点
     */
    static void verifyRows(final Path path, final List<String> header, final long declared,
            final List<String> requiredIdentity) {
        final List<List<String>> table = ElliottResearchReport.parseCsv(path);
        if (table.isEmpty() || !table.get(0).equals(header)) {
            throw new IllegalArgumentException(path + ":1: unexpected header, expected " + header);
        }
        final long rows = table.size() - 1L;
        if (rows != declared) {
            throw new IllegalArgumentException(path + " holds " + rows + " rows but the run recorded " + declared);
        }
        for (int row = 1; row < table.size(); row++) {
            if (table.get(row).size() != header.size()) {
                throw new IllegalArgumentException(
                        path + " row " + row + " has " + table.get(row).size() + " cells, expected " + header.size());
            }
        }
        for (int identity = 0; identity < requiredIdentity.size(); identity++) {
            final String field = requiredIdentity.get(identity);
            final int column = header.indexOf(field);
            for (int row = 1; row < table.size(); row++) {
                if (table.get(row).get(column).isBlank()) {
                    throw new IllegalArgumentException(path + " row " + row + " has blank " + field + " identity");
                }
            }
        }
        if (!endsWithLineBreak(path)) {
            throw new IllegalArgumentException(path + " ends inside its last row");
        }
    }

    /** 文件是否以 CRLF 结尾，以及每列数据是否以换行符结束。 */
    private static boolean endsWithLineBreak(final Path path) {
        try (SeekableByteChannel channel = Files.newByteChannel(path)) {
            final ByteBuffer tail = ByteBuffer.allocate(2);
            if (channel.size() < tail.capacity()) {
                return false;
            }
            channel.position(channel.size() - tail.capacity());
            while (tail.hasRemaining() && channel.read(tail) >= 0) {
                // 读取直到两个尾随字节在
            }
            return !tail.hasRemaining() && tail.get(0) == '\r' && tail.get(1) == '\n';
        } catch (final IOException e) {
            throw new UncheckedIOException("Unable to read " + path, e);
        }
    }

    /**
     * 在 {@code ALL} 行以上的 Compact Markdown 部分，位于已编写的 {@code outcomes-summary.csv}
     * 文档中，因此 {@code summarize} 会从记录的档案中重新生成该部分。
     *
     * @param summaryCsv {@code outcomes-summary.csv}
     * @return Markdown 部分
     */
    static String summaryMarkdown(final Path summaryCsv) {
        final List<List<String>> table = ElliottResearchReport.parseCsv(summaryCsv);
        if (table.isEmpty() || !table.get(0).equals(SUMMARY_HEADER)) {
            throw new IllegalArgumentException(summaryCsv + ":1: unexpected header, expected " + SUMMARY_HEADER);
        }
        final StringBuilder text = new StringBuilder("## Forward outcomes\n\n");
        final List<List<String>> all = table.stream()
                .skip(1)
                .filter(cells -> ALL_PARTITIONS.equals(cells.get(SUMMARY_HEADER.indexOf("partition"))))
                .toList();
        if (all.isEmpty()) {
            return text.append("No dataset produced outcome evidence.\n").toString();
        }
        final List<String> first = all.get(0);
        text.append("Structural mode `")
                .append(first.get(SUMMARY_HEADER.indexOf("structuralMode")))
                .append("`; invalidation `")
                .append(first.get(SUMMARY_HEADER.indexOf("invalidation")))
                .append("`; horizons are recipe settings, not tuned values. Resolved rate is success / resolved;"
                        + " bounds are success / prospective to (success + censored) / prospective. Events overlap,"
                        + " so no significance is computed; cohort columns are a non-overlapping sensitivity view."
                        + " Per-partition rows and comparators are in `" + SUMMARY_FILE + "`.\n\n");
        final List<String> columns = List.of("enrolled", "alreadyResolved", "success", "invalidated", "expired",
                "censored", "resolvedRate", "lowerBound", "upperBound", "priceAvailable", "meanRaw", "meanAligned",
                "unconditionalMeanRaw", "cohortKept", "cohortDiscarded");
        text.append("| dataset | stream | h | enrolled | already resolved | success | invalidated/withdrawn | expired"
                + " | censored | resolved rate | lower | upper | price events | mean raw | mean aligned"
                + " | uncond. mean raw | cohort kept | cohort discarded |\n");
        text.append("|---|---|---:|").append("---:|".repeat(columns.size())).append('\n');
        for (final List<String> cells : all) {
            text.append("| ")
                    .append(cells.get(SUMMARY_HEADER.indexOf("dataset")))
                    .append(" | ")
                    .append(cells.get(SUMMARY_HEADER.indexOf("stream")))
                    .append(" | ")
                    .append(cells.get(SUMMARY_HEADER.indexOf("horizon")));
            for (final String column : columns) {
                final String cell = cells.get(SUMMARY_HEADER.indexOf(column));
                text.append(" | ").append(cell.isEmpty() ? "n/a" : rounded(cell));
            }
            text.append(" |\n");
        }
        return text.toString();
    }

    private static String rounded(final String cell) {
        if (!cell.contains(".")) {
            return cell;
        }
        try {
            return display(Double.parseDouble(cell));
        } catch (final NumberFormatException exception) {
            return cell;
        }
    }

    private static String display(final double value) {
        return Double.isFinite(value) ? String.format(Locale.ROOT, "%.4g", value) : "n/a";
    }
}
