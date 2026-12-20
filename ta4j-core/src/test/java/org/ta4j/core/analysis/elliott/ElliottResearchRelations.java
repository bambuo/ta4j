/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

import org.ta4j.core.BarSeries;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/**
 * 用于明确父子级别关系的研究运行产物。
 *
 * <p>
 * 在 {@code hierarchy} 的配方中，每个数据集会生成一个副文件；{@code relations/<dataset>.jsonl}
 * 则包括一个标题，以及每个改变了关系集或提取记录的观测值对应的 {@code frame} 行；最后还有一个 footer。
 * 帧携带不可更改的生命周期事件；后面的帧不会重写之前的帧，因此，在任意当前索引处的活跃关系集可以通过重放直到该索引的帧来恢复。 父版本和子版本都是
 * {@link ElliottResearchTrace#candidateVersion topology-only candidate
 * versions}，因此一个边缘的候选键会连接同一运行中的任何观察记录。
 *
 * <p>
 * 该文件是一个研究成果，并非已发布的 API；其中的运行观察记录、比较数据以及报告均未发生变化。
 */
final class ElliottResearchRelations {

    static final String SCHEMA = "elliott-research-relations/1";
    static final String RELATIONS_DIR = "relations";

    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();
    private static final List<String> COVERAGE_COUNTS = List.of("parentCandidates", "legsChecked", "edgesGenerated",
            "edgesRetained", "edgesOmitted", "edgeCap", "decompositionLegsTruncated");
    static final Set<String> LIFECYCLES = labels(ScaleRelation.Lifecycle.class);
    private static final Set<String> RELATION_REASONS = labels(ScaleRelation.Reason.class);
    private static final Set<String> RELATION_STATES = labels(ScaleRelation.State.class);

    private ElliottResearchRelations() {
    }

    static String fileName(final String datasetId) {
        return RELATIONS_DIR + "/" + datasetId + ".jsonl";
    }

    /**
     * 声明了一个配方层次结构的比例尺度。
     *
     * @param detector  配置的检测器名称（主要或鲁棒性检测器）
     * @param degree    可选标签，仅作为元数据记录
     * @param dataset   可选的数据集，其声明中的规模必须等于层次结构中的数据集。
     * @param timeframe 可选的 K 线周期，该参数声明要与序列的 K 线周期保持一致
     */
    record HierarchyScale(String detector, String degree, String dataset, Duration timeframe) {
        HierarchyScale {
            Objects.requireNonNull(detector, "detector");
        }
    }

    /**
     * 一个明确的、有序的（从粗到细）的等级链。
     *
     * @param scales   两个或三个已声明的等级
     * @param interior 内部锚定策略
     * @param edgeCap  每次观察中保留的边缘
     */
    record Hierarchy(List<HierarchyScale> scales, ScaleRelation.Interior interior, int edgeCap) {
        Hierarchy {
            scales = List.copyOf(scales);
            Objects.requireNonNull(interior, "interior");
            if (scales.size() < 2 || scales.size() > ScaleRelation.MAX_SCALES) {
                throw new IllegalArgumentException("recipe.hierarchy.scales needs 2 to " + ScaleRelation.MAX_SCALES
                        + " entries but has " + scales.size());
            }
            final List<String> seen = new ArrayList<>();
            for (final HierarchyScale scale : scales) {
                if (seen.contains(scale.detector())) {
                    throw new IllegalArgumentException("recipe.hierarchy.scales names detector '" + scale.detector()
                            + "' twice; a scale cannot be related to itself");
                }
                seen.add(scale.detector());
            }
            if (edgeCap < 1) {
                throw new IllegalArgumentException("recipe.hierarchy.edgeCap must be positive, was " + edgeCap);
            }
        }

        /**
         * 在任何检测器运行之前，先检查所声明的时间周期与将要进行研究的序列是否一致。
         */
        void validateSeries(final String datasetId, final BarSeries series) {
            for (int i = 0; i < scales.size(); i++) {
                final Duration declared = scales.get(i).timeframe();
                if (declared == null || series.isEmpty()) {
                    continue;
                }
                final Duration actual = series.getBar(series.getBeginIndex()).getTimePeriod();
                if (!declared.equals(actual)) {
                    throw new IllegalArgumentException("recipe.hierarchy.scales[" + i + "].timeframe " + declared
                            + " does not match the bar period " + actual + " of dataset '" + datasetId
                            + "'; scales are not resampled or aligned automatically");
                }
            }
        }

        JsonObject toJson() {
            final JsonObject json = new JsonObject();
            final JsonArray array = new JsonArray();
            for (int i = 0; i < scales.size(); i++) {
                final HierarchyScale scale = scales.get(i);
                final JsonObject entry = new JsonObject();
                entry.addProperty("name", scale.detector());
                entry.addProperty("rank", i);
                entry.addProperty("degree", scale.degree());
                entry.addProperty("timeframe", scale.timeframe() == null ? null : scale.timeframe().toString());
                array.add(entry);
            }
            json.add("scales", array);
            json.addProperty("interiorAnchors", interior.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'));
            json.addProperty("edgeCap", edgeCap);
            return json;
        }
    }

    /** 写入关系文件的精确总数。 */
    record Totals(long frames, long events, long truncatedFrames, long incompleteFrames, int peakRetainedEdges) {
    }

    // ---------------------------------------------------------------- write

    /**
     * 在 {@code [start, end]} 上重放已声明的比例，并写入关系文件。
     *
     * @return 确切的总数，也记录在页脚中
     * @throws IOException 在文件系统失败情况下
     */
    static Totals write(final Path file, final String datasetId, final String revision, final String fingerprint,
            final String sourceSha256, final Hierarchy hierarchy, final List<ScaleRelationStudy.ScaleInput> inputs,
            final List<RelationshipRule> childRules, final StudyRunner.Partitions partitions, final BarSeries series,
            final int start, final int end, final DetectorReplays replays) throws IOException {
        final ScaleRelation.Policy policy = ScaleRelation.Policy.defaults()
                .withInterior(hierarchy.interior())
                .withEdgeCap(hierarchy.edgeCap());
        final ScaleRelationStudy study = new ScaleRelationStudy(inputs, policy, childRules, identity(), partitions);
        final Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        final long[] counts = new long[4];
        final int[] peak = new int[1];
        try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            final JsonObject header = new JsonObject();
            header.addProperty("schema", SCHEMA);
            header.addProperty("dataset", datasetId);
            header.addProperty("revision", revision);
            header.addProperty("fingerprint", fingerprint);
            header.addProperty("sourceSha256", sourceSha256);
            final JsonObject declared = hierarchy.toJson();
            declared.entrySet().forEach(entry -> header.add(entry.getKey(), entry.getValue()));
            header.addProperty("parentGrammar", policy.parentGrammar().name());
            final JsonArray rules = new JsonArray();
            childRules.forEach(rule -> rules.add(rule.id()));
            header.add("childRules", rules);
            writeLine(writer, header);
            try {
                study.run(series, start, end, replays, frame -> {
                    try {
                        writeLine(writer, frameJson(datasetId, frame));
                    } catch (final IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    counts[0]++;
                    counts[1] += frame.events().size();
                    counts[2] += frame.coverage().truncated() ? 1 : 0;
                    counts[3] += frame.coverage().incomplete() ? 1 : 0;
                    peak[0] = Math.max(peak[0], frame.coverage().edgesRetained());
                });
            } catch (final UncheckedIOException e) {
                throw e.getCause();
            }
            final JsonObject footer = new JsonObject();
            footer.addProperty("complete", true);
            footer.addProperty("frames", counts[0]);
            footer.addProperty("events", counts[1]);
            footer.addProperty("truncatedFrames", counts[2]);
            footer.addProperty("incompleteFrames", counts[3]);
            footer.addProperty("peakRetainedEdges", peak[0]);
            writeLine(writer, footer);
        }
        return new Totals(counts[0], counts[1], counts[2], counts[3], peak[0]);
    }

    static ScaleRelationExtractor.Identity identity() {
        return new ScaleRelationExtractor.Identity() {
            @Override
            public String key(final TopologyCandidate candidate) {
                return ElliottResearchTrace.candidateKey(candidate);
            }

            @Override
            public String version(final TopologyCandidate candidate, final List<RuleEvidence> evidence) {
                return ElliottResearchTrace.candidateVersion(candidate, evidence);
            }
        };
    }

    static void writeLine(final BufferedWriter writer, final JsonObject line) throws IOException {
        JSON.toJson(line, writer);
        writer.write('\n');
    }

    static JsonObject frameJson(final String datasetId, final ScaleRelationStudy.Frame frame) {
        final JsonObject json = new JsonObject();
        json.addProperty("kind", "frame");
        json.addProperty("dataset", datasetId);
        json.addProperty("partition", frame.partition());
        json.addProperty("asOfIndex", frame.asOfIndex());
        json.addProperty("asOfTime", frame.asOfTime().toString());
        json.add("coverage", coverageJson(frame.coverage()));
        final JsonArray events = new JsonArray();
        for (final ScaleRelation.Event event : frame.events()) {
            final JsonObject entry = new JsonObject();
            entry.addProperty("lifecycle", event.lifecycle().name().toLowerCase(java.util.Locale.ROOT));
            entry.addProperty("reason", event.reason().name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'));
            entry.add("edge", edgeJson(event.edge()));
            events.add(entry);
        }
        json.add("events", events);
        return json;
    }

    static JsonObject edgeJson(final ScaleRelation.Edge edge) {
        final JsonObject json = new JsonObject();
        json.addProperty("key", edge.key());
        json.addProperty("version", edge.version());
        json.addProperty("parentScale", edge.parentScale());
        json.addProperty("childScale", edge.childScale());
        json.addProperty("parentCandidateKey", edge.parentCandidateKey());
        json.addProperty("parentVersion", edge.parentVersion());
        json.addProperty("parentGrammar", edge.parentGrammar().name());
        json.addProperty("parentDirection", edge.parentDirection().name());
        json.addProperty("parentLeg", edge.parentLeg());
        json.add("parentStart", pivotJson(edge.parentStart()));
        json.add("parentEnd", pivotJson(edge.parentEnd()));
        json.addProperty("state", edge.state().label());
        json.addProperty("childGrammar", edge.childGrammar() == null ? null : edge.childGrammar().name());
        json.addProperty("childCandidateKey", edge.childCandidateKey());
        json.addProperty("childVersion", edge.childVersion());
        final JsonArray pivots = new JsonArray();
        edge.childPivots().forEach(pivot -> pivots.add(pivotJson(pivot)));
        json.add("childPivots", pivots);
        json.addProperty("childPivotCount", edge.childPivotCount());
        json.add("predicates", predicatesJson(edge.predicates()));
        json.addProperty("availableAt", edge.availableAt());
        return json;
    }

    static JsonObject pivotJson(final ConfirmedPivot pivot) {
        final JsonObject json = new JsonObject();
        json.addProperty("index", pivot.pivotIndex());
        json.addProperty("price", pivot.price().toString());
        json.addProperty("type", pivot.type().name());
        json.addProperty("confirmationIndex", pivot.confirmationIndex());
        return json;
    }

    static JsonObject coverageJson(final ScaleRelation.Coverage coverage) {
        final JsonObject json = new JsonObject();
        json.addProperty("parentCandidates", coverage.parentCandidates());
        json.addProperty("legsChecked", coverage.legsChecked());
        json.addProperty("edgesGenerated", coverage.edgesGenerated());
        json.addProperty("edgesRetained", coverage.edgesRetained());
        json.addProperty("edgesOmitted", coverage.edgesOmitted());
        json.addProperty("edgeCap", coverage.edgeCap());
        json.addProperty("decompositionLegsTruncated", coverage.decompositionLegsTruncated());
        json.addProperty("truncated", coverage.truncated());
        json.addProperty("incomplete", coverage.incomplete());
        return json;
    }

    static JsonArray predicatesJson(final List<ScaleRelation.Predicate> predicates) {
        final JsonArray array = new JsonArray();
        for (final ScaleRelation.Predicate predicate : predicates) {
            final JsonObject entry = new JsonObject();
            entry.addProperty("id", predicate.id());
            entry.addProperty("state", predicate.state().name());
            entry.addProperty("detail", predicate.detail());
            array.add(entry);
        }
        return array;
    }

    // ----------------------------------------------------------------- read

    /** 页眉、页脚以及关联文件的计数；框架会流向汇流区。 */
    record Meta(JsonObject header, JsonObject footer, long frames, boolean complete) {
    }

    /**
     * 流式传输一个关系文件，验证每一行数据，并将每一帧数据传递给 {@code sink}；内存大小由接收端所保留的数据量决定。
     *
     * @throws IllegalArgumentException 当模式不受支持或某行损坏时，需指定命名文件和行号
     */
    static Meta read(final Path path, final Consumer<JsonObject> sink) throws IOException {
        return read(path, SCHEMA, ElliottResearchRelations::requireFrame, sink);
    }

    /** 检查一帧画面的形状，如果不符合要求则设置 {@link IllegalArgumentException}。 */
    @FunctionalInterface
    interface FrameCheck {
        void check(Path path, long line, JsonObject frame);
    }

    /**
     * 流式传输 {@code schema} 的标题/框架/页脚文件；与关系文件的行协议之后的文件共享。
     */
    static Meta read(final Path path, final String schema, final FrameCheck frameCheck, final Consumer<JsonObject> sink)
            throws IOException {
        final boolean newlineTerminated = endsWithNewline(path);
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            final String headerLine = reader.readLine();
            if (headerLine == null) {
                throw corrupt(path, 1, "missing header");
            }
            final JsonObject header = parse(path, 1, headerLine);
            final JsonElement declared = header.get("schema");
            if (declared == null || !declared.isJsonPrimitive() || !schema.equals(declared.getAsString())) {
                throw corrupt(path, 1, "unsupported schema " + declared);
            }
            try {
                requireInt(header, "edgeCap");
            } catch (final IllegalArgumentException e) {
                throw corrupt(path, 1, "malformed header: " + e.getMessage());
            }
            JsonObject footer = null;
            long frames = 0;
            long lineNumber = 1;
            String line = reader.readLine();
            while (line != null) {
                lineNumber++;
                final String next = reader.readLine();
                final JsonObject object;
                try {
                    object = parse(path, lineNumber, line);
                } catch (final IllegalArgumentException e) {
                    if (next == null && !newlineTerminated && footer == null) {
                        break;
                    }
                    throw e;
                }
                if (footer != null) {
                    throw corrupt(path, lineNumber, "content after footer");
                }
                if ("frame".equals(text(object, "kind"))) {
                    frameCheck.check(path, lineNumber, object);
                    frames++;
                    sink.accept(object);
                } else if (object.has("complete") && !object.has("kind")) {
                    final long count;
                    try {
                        count = requireLong(object, "frames");
                        requireLong(object, "events");
                        requireLong(object, "truncatedFrames");
                        requireLong(object, "incompleteFrames");
                        requireInt(object, "peakRetainedEdges");
                    } catch (final IllegalArgumentException e) {
                        throw corrupt(path, lineNumber, "malformed footer: " + e.getMessage());
                    }
                    if (count != frames || !object.get("complete").isJsonPrimitive()
                            || !object.get("complete").getAsJsonPrimitive().isBoolean()
                            || !object.get("complete").getAsBoolean()) {
                        throw corrupt(path, lineNumber, "footer disagrees with the " + frames + " frames read");
                    }
                    footer = object;
                } else {
                    throw corrupt(path, lineNumber, "line is neither a frame nor a footer");
                }
                line = next;
            }
            return new Meta(header, footer, frames, footer != null);
        }
    }

    private static void requireFrame(final Path path, final long line, final JsonObject frame) {
        for (final String field : List.of("asOfIndex", "partition", "coverage", "events")) {
            if (!frame.has(field) || frame.get(field).isJsonNull()) {
                throw corrupt(path, line, "frame lacks " + field);
            }
        }
        try {
            requireInt(frame, "asOfIndex");
            requireLabel(frame, "dataset");
            requireLabel(frame, "partition");
            requireCoverage(frame.getAsJsonObject("coverage"));
            for (final JsonElement event : frame.getAsJsonArray("events")) {
                final JsonObject object = event.getAsJsonObject();
                final JsonObject edge = object.getAsJsonObject("edge");
                requireLabel(edge, "parentScale");
                requireLabel(edge, "childScale");
                requireIdentity(edge, "key", "version");
                requireIdentity(edge, "parentCandidateKey", "parentVersion");
                requireOptionalIdentity(edge, "childCandidateKey", "childVersion");
                requireInt(edge, "parentLeg");
                requireInt(edge, "childPivotCount");
                requireInt(edge, "availableAt");
                requirePivot(edge.getAsJsonObject("parentStart"));
                requirePivot(edge.getAsJsonObject("parentEnd"));
                for (final JsonElement pivot : edge.getAsJsonArray("childPivots")) {
                    requirePivot(pivot.getAsJsonObject());
                }
                requireOneOf(object, "lifecycle", LIFECYCLES);
                requireOneOf(object, "reason", RELATION_REASONS);
                requireOneOf(edge, "state", RELATION_STATES);
            }
        } catch (final RuntimeException e) {
            throw corrupt(path, line, "malformed frame: " + e.getMessage());
        }
    }

    static void requireCoverage(final JsonObject coverage) {
        for (final String field : COVERAGE_COUNTS) {
            requireInt(coverage, field);
        }
        requireBoolean(coverage, "truncated");
        requireBoolean(coverage, "incomplete");
    }

    static void requirePivot(final JsonObject pivot) {
        requireInt(pivot, "index");
        requireInt(pivot, "confirmationIndex");
    }

    static int requireInt(final JsonObject owner, final String field) {
        final BigDecimal integer = requireInteger(owner, field);
        try {
            return integer.intValueExact();
        } catch (final ArithmeticException e) {
            throw new IllegalArgumentException(field + " " + owner.get(field) + " is outside the integer range");
        }
    }

    static long requireLong(final JsonObject owner, final String field) {
        final BigDecimal integer = requireInteger(owner, field);
        try {
            return integer.longValueExact();
        } catch (final ArithmeticException e) {
            throw new IllegalArgumentException(field + " " + owner.get(field) + " is outside the long integer range");
        }
    }

    private static BigDecimal requireInteger(final JsonObject owner, final String field) {
        final JsonElement value = owner.get(field);
        try {
            final BigDecimal integer = value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                    ? value.getAsBigDecimal()
                    : null;
            if (integer == null || integer.stripTrailingZeros().scale() > 0) {
                throw new IllegalArgumentException(field + " is missing or not an integer");
            }
            return integer;
        } catch (final ArithmeticException | NumberFormatException e) {
            throw new IllegalArgumentException(field + " " + value + " is not a supported integer");
        }
    }

    static void requireLabel(final JsonObject owner, final String field) {
        final JsonElement value = owner.get(field);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                || value.getAsString().isBlank()) {
            throw new IllegalArgumentException(field + " must be a nonblank JSON string");
        }
    }

    static void requireBoolean(final JsonObject owner, final String field) {
        final JsonElement value = owner.get(field);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(field + " must be a JSON boolean");
        }
    }

    static void requireOneOf(final JsonObject owner, final String field, final Set<String> allowed) {
        requireLabel(owner, field);
        if (!allowed.contains(owner.get(field).getAsString())) {
            throw new IllegalArgumentException(field + " " + owner.get(field) + " is not one of " + allowed);
        }
    }

    /** {@code type} 的序列化标签：小写字母，连字符。 */
    static <E extends Enum<E>> Set<String> labels(final Class<E> type) {
        final Set<String> labels = new LinkedHashSet<>();
        for (final E constant : type.getEnumConstants()) {
            labels.add(constant.name().toLowerCase(Locale.ROOT).replace('_', '-'));
        }
        return Set.copyOf(labels);
    }

    static void requireIdentity(final JsonObject owner, final String keyField, final String versionField) {
        final String key = requireDigest(owner, keyField);
        final JsonElement value = owner.get(versionField);
        final String version = value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString()
                : null;
        if (version == null || version.length() != 65 || version.charAt(32) != '@' || !version.startsWith(key)
                || !isDigest(version, 33)) {
            throw new IllegalArgumentException(
                    versionField + " must be " + keyField + " followed by @ and a 32-digit lowercase hex digest");
        }
    }

    static void requireOptionalIdentity(final JsonObject owner, final String keyField, final String versionField) {
        final JsonElement key = owner.get(keyField);
        final JsonElement version = owner.get(versionField);
        if ((key == null || key.isJsonNull()) && (version == null || version.isJsonNull())) {
            return;
        }
        requireIdentity(owner, keyField, versionField);
    }

    static String requireDigest(final JsonObject owner, final String field) {
        return requireDigestValue(owner.get(field), field);
    }

    static String requireDigestValue(final JsonElement value, final String field) {
        final String digest = value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString()
                : null;
        if (digest == null || !isDigest(digest, 0)) {
            throw new IllegalArgumentException(field + " is missing or not a 32-digit lowercase hex digest");
        }
        return digest;
    }

    private static boolean isDigest(final String value, final int start) {
        if (value.length() != start + 32) {
            return false;
        }
        for (int index = start; index < value.length(); index++) {
            final char digit = value.charAt(index);
            if ((digit < '0' || digit > '9') && (digit < 'a' || digit > 'f')) {
                return false;
            }
        }
        return true;
    }

    static String text(final JsonObject object, final String key) {
        final JsonElement element = object.get(key);
        return element == null || !element.isJsonPrimitive() ? null : element.getAsString();
    }

    static JsonObject parse(final Path path, final long line, final String text) {
        try {
            final JsonElement element = JsonParser.parseString(text);
            if (!element.isJsonObject()) {
                throw corrupt(path, line, "not a JSON object");
            }
            return element.getAsJsonObject();
        } catch (final JsonParseException | UnsupportedOperationException | IllegalStateException e) {
            throw corrupt(path, line, "invalid JSON: " + e.getMessage());
        }
    }

    static IllegalArgumentException corrupt(final Path path, final long line, final String message) {
        return new IllegalArgumentException(path + ": line " + line + ": " + message);
    }

    /** 仅读取最后一位字节，因此检查的成本为O(1)内存和I/O。 */
    private static boolean endsWithNewline(final Path path) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(path)) {
            final long size = channel.size();
            if (size == 0) {
                return false;
            }
            channel.position(size - 1);
            final ByteBuffer last = ByteBuffer.allocate(1);
            return channel.read(last) == 1 && last.get(0) == '\n';
        }
    }

    // --------------------------------------------------------------- replay

    /** 在某一索引处活跃的关联边，以及其背后的证据。 */
    record Replay(Integer cursor, String cursorTime, JsonObject coverage, Map<String, JsonObject> active,
            Map<String, Integer> observedByState, Map<String, Integer> endedByReason, List<JsonObject> history,
            long truncatedFrames, long incompleteFrames) {
    }

    /**
     * 重播帧数包括 {@code asOf}
     *
     * @param asOf    最后的指数应包含在内，或者整个文件的 {@code null}
     * @param edgeKey 将事件收集到 {@link Replay#history()} 或 {@code null} 中的边缘
     */
    static Replay replay(final Path path, final Integer asOf, final String edgeKey) throws IOException {
        final Map<String, JsonObject> active = new TreeMap<>();
        final Map<String, Integer> observed = new TreeMap<>();
        final Map<String, Integer> ended = new TreeMap<>();
        final List<JsonObject> history = new ArrayList<>();
        final Object[] cursor = new Object[3];
        final long[] flags = new long[2];
        read(path, frame -> {
            final int index = frame.get("asOfIndex").getAsInt();
            if (asOf != null && index > asOf) {
                return;
            }
            cursor[0] = index;
            cursor[1] = text(frame, "asOfTime");
            cursor[2] = frame.getAsJsonObject("coverage");
            final JsonObject coverage = frame.getAsJsonObject("coverage");
            flags[0] += coverage.get("truncated").getAsBoolean() ? 1 : 0;
            flags[1] += coverage.get("incomplete").getAsBoolean() ? 1 : 0;
            for (final JsonElement element : frame.getAsJsonArray("events")) {
                final JsonObject event = element.getAsJsonObject();
                final JsonObject edge = event.getAsJsonObject("edge");
                final String key = edge.get("key").getAsString();
                if ("ended".equals(event.get("lifecycle").getAsString())) {
                    active.remove(key);
                    ended.merge(event.get("reason").getAsString(), 1, Integer::sum);
                } else {
                    active.put(key, edge);
                    if ("observed".equals(event.get("reason").getAsString())) {
                        observed.merge(edge.get("state").getAsString(), 1, Integer::sum);
                    }
                }
                if (key.equals(edgeKey)) {
                    final JsonObject entry = event.deepCopy();
                    entry.addProperty("asOfIndex", index);
                    history.add(entry);
                }
            }
        });
        return new Replay((Integer) cursor[0], (String) cursor[1], (JsonObject) cursor[2], active, observed, ended,
                history, flags[0], flags[1]);
    }

    // --------------------------------------------------------------- render

    /**
     * 在指定索引处显示关系集。
     *
     * @param out     目的地
     * @param path    关系文件
     * @param asOf    截至指数，或 {@code null} 为最后记录帧
     * @param limit   大部分边缘被打印出来
     * @param edgeKey 边缘，其完整的事件历史也一并被打印出来，或者 {@code null}
     * @return {@code false} 当文件不完整时
     */
    static boolean print(final PrintStream out, final Path path, final Integer asOf, final int limit,
            final String edgeKey) throws IOException {
        final Meta meta = read(path, frame -> {
        });
        final Replay replay = replay(path, asOf, edgeKey);
        out.println("Relations: " + path);
        out.println("Dataset: " + text(meta.header(), "dataset") + "  scales: " + scaleNames(meta.header())
                + "  interior: " + text(meta.header(), "interiorAnchors") + "  edge cap: "
                + meta.header().get("edgeCap").getAsInt());
        if (!meta.complete()) {
            out.println("Note: the file has no footer; the run was interrupted and the relations are incomplete.");
        }
        if (replay.cursor() == null) {
            out.println("No relation frame at or before index " + asOf + "; no relation was observable yet.");
            return meta.complete();
        }
        out.println("As of index " + replay.cursor() + " (" + replay.cursorTime() + "): " + replay.active().size()
                + " active edge(s)");
        final JsonObject coverage = replay.coverage();
        out.println("Coverage: parentCandidates=" + coverage.get("parentCandidates").getAsInt() + " legsChecked="
                + coverage.get("legsChecked").getAsInt() + " generated=" + coverage.get("edgesGenerated").getAsInt()
                + " retained=" + coverage.get("edgesRetained").getAsInt() + " omitted="
                + coverage.get("edgesOmitted").getAsInt() + " cap=" + coverage.get("edgeCap").getAsInt()
                + " decompositionLegsTruncated=" + coverage.get("decompositionLegsTruncated").getAsInt());
        if (coverage.get("incomplete").getAsBoolean()) {
            out.println("Note: a bound was hit at this observation; absent edges are not proof of absent structure.");
        }
        final Map<String, Integer> byState = new TreeMap<>();
        replay.active().values().forEach(edge -> byState.merge(edge.get("state").getAsString(), 1, Integer::sum));
        out.println("Active by state: " + (byState.isEmpty() ? "(none)" : byState));
        final List<JsonObject> edges = replay.active()
                .values()
                .stream()
                .sorted(Comparator.comparing((JsonObject edge) -> edge.get("parentScale").getAsString())
                        .thenComparing(edge -> edge.get("parentStart").getAsJsonObject().get("index").getAsInt())
                        .thenComparing(edge -> edge.get("parentLeg").getAsInt())
                        .thenComparing(edge -> edge.get("key").getAsString()))
                .toList();
        int printed = 0;
        for (final JsonObject edge : edges) {
            if (printed++ >= limit) {
                out.println("... " + (edges.size() - limit) + " more (raise --limit)");
                break;
            }
            out.println(describe(edge));
            evidence(edge, "      ").forEach(out::println);
        }
        if (edgeKey != null) {
            out.println("History of edge " + edgeKey + ":");
            if (replay.history().isEmpty()) {
                out.println("  (no event for this edge up to the cursor)");
            }
            for (final JsonObject event : replay.history()) {
                final JsonObject edge = event.getAsJsonObject("edge");
                out.println("  @" + event.get("asOfIndex").getAsInt() + " " + event.get("lifecycle").getAsString() + " "
                        + event.get("reason").getAsString() + " state=" + edge.get("state").getAsString() + " version="
                        + edge.get("version").getAsString() + " availableAt=" + edge.get("availableAt").getAsInt());
                evidence(edge, "      ").forEach(out::println);
            }
        }
        return meta.complete();
    }

    private static String describe(final JsonObject edge) {
        final JsonObject start = edge.getAsJsonObject("parentStart");
        final JsonObject end = edge.getAsJsonObject("parentEnd");
        final StringBuilder line = new StringBuilder("  ").append(edge.get("key").getAsString())
                .append(' ')
                .append(edge.get("state").getAsString())
                .append(" parent ")
                .append(edge.get("parentScale").getAsString())
                .append(" leg ")
                .append(edge.get("parentLeg").getAsInt() + 1)
                .append(" [")
                .append(start.get("index").getAsInt())
                .append("..")
                .append(end.get("index").getAsInt())
                .append("] ")
                .append(edge.get("parentDirection").getAsString())
                .append(" child ")
                .append(edge.get("childScale").getAsString());
        final JsonElement grammar = edge.get("childGrammar");
        if (grammar != null && !grammar.isJsonNull()) {
            line.append(' ').append(grammar.getAsString());
        }
        line.append(" pivots=").append(edge.get("childPivotCount").getAsInt());
        line.append(" availableAt=").append(edge.get("availableAt").getAsInt());
        final List<String> notable = new ArrayList<>();
        for (final JsonElement element : edge.getAsJsonArray("predicates")) {
            final JsonObject predicate = element.getAsJsonObject();
            final String state = predicate.get("state").getAsString();
            if ("FAIL".equals(state) || "PENDING".equals(state) || "UNAVAILABLE".equals(state)) {
                notable.add(predicate.get("id").getAsString() + "=" + state);
            }
        }
        if (!notable.isEmpty()) {
            line.append(" [").append(String.join(", ", notable)).append(']');
        }
        return line.toString();
    }

    /**
     * 存储的其中一个边缘版本的证据线：每个枢轴点的确认时间，然后是每个谓词及其解释。
     */
    private static List<String> evidence(final JsonObject edge, final String indent) {
        final List<String> lines = new ArrayList<>();
        final JsonArray pivots = edge.getAsJsonArray("childPivots");
        final int count = edge.get("childPivotCount").getAsInt();
        final List<String> rendered = new ArrayList<>();
        for (final JsonElement element : pivots) {
            final JsonObject pivot = element.getAsJsonObject();
            rendered.add(pivot.get("index").getAsInt() + " " + pivot.get("type").getAsString() + " "
                    + pivot.get("price").getAsString() + " (confirmed @" + pivot.get("confirmationIndex").getAsInt()
                    + ")");
        }
        lines.add(indent + "child pivots: " + (rendered.isEmpty() ? "(none)" : String.join(" -> ", rendered)));
        if (count > pivots.size()) {
            lines.add(indent + "note: " + count + " child pivots rely on this edge but only the first " + pivots.size()
                    + " are stored (limit " + ScaleRelation.MAX_STORED_CHILD_PIVOTS
                    + "); the sequence above is truncated");
        }
        for (final JsonElement element : edge.getAsJsonArray("predicates")) {
            final JsonObject predicate = element.getAsJsonObject();
            lines.add(indent + "predicate " + predicate.get("id").getAsString() + " "
                    + predicate.get("state").getAsString() + ": " + predicate.get("detail").getAsString());
        }
        return lines;
    }

    private static String scaleNames(final JsonObject header) {
        final List<String> names = new ArrayList<>();
        for (final JsonElement element : header.getAsJsonArray("scales")) {
            names.add(element.getAsJsonObject().get("name").getAsString());
        }
        return String.join(" > ", names);
    }

    /**
     * Markdown 行总结了 {@code summary.md} 数据集中关系文件的内容。在做出任何声明之前，该文件会与之前的运行结果进行交叉核对。
     *
     * @param expectedHeader 文件必须携带的头部字段应属于该运行范围
     */
    static List<String> summaryLines(final Path path, final String datasetId, final JsonObject expectedHeader) {
        final List<String> lines = new ArrayList<>();
        try {
            final Meta meta = read(path, frame -> {
            });
            for (final Map.Entry<String, JsonElement> field : expectedHeader.entrySet()) {
                final JsonElement actual = meta.header().get(field.getKey());
                if (!field.getValue().equals(actual == null ? JsonNull.INSTANCE : actual)) {
                    lines.add("- `" + datasetId + "`: relation file does not belong to this run (header "
                            + field.getKey() + " differs); rerun the recipe");
                    return lines;
                }
            }
            if (!meta.complete()) {
                lines.add("- `" + datasetId + "`: relation file is incomplete (no footer); rerun the recipe");
                return lines;
            }
            final Replay replay = replay(path, null, null);
            final JsonObject footer = meta.footer();
            lines.add("- `" + datasetId + "`: " + scaleNames(meta.header()) + ", " + meta.frames() + " frame(s), "
                    + footer.get("events").getAsLong() + " event(s); first observed by state "
                    + (replay.observedByState().isEmpty() ? "(none)" : replay.observedByState()) + "; ended by reason "
                    + (replay.endedByReason().isEmpty() ? "(none)" : replay.endedByReason())
                    + "; frames with omitted edges " + footer.get("truncatedFrames").getAsLong()
                    + ", with an unexamined bound " + footer.get("incompleteFrames").getAsLong()
                    + "; peak retained edges " + footer.get("peakRetainedEdges").getAsInt() + " of cap "
                    + meta.header().get("edgeCap").getAsInt());
        } catch (final IOException | IllegalArgumentException unreadable) {
            lines.add("- `" + datasetId + "`: relation file unreadable (" + unreadable.getMessage()
                    + "); rerun the recipe");
        }
        return lines;
    }
}
