/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.replay;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import ta4jexamples.charting.replay.ReplayArtifact.PriceBar;
import ta4jexamples.charting.replay.ReplayTraceIndex.Family;

/**
 * 不可变，即一个重放光标所观察到的语义状态。
 *
 * <p>
 * 该框架是图表、文本和 JSON 导出文件的单一来源，因此三者只有在此投影有误时才会产生分歧。 它由一个记录为“截至记录时”的图表以及光标位置以上的 K
 * 线组成；光标之后的部分无法影响到它。 那些确认指数位于光标之后的枢转点将被删除，并在 {@link #suppressedFuture()}
 * 中计数，而由研究记录器产生的数据则保持为零。
 *
 * @param comparisonKey     {@code comparisons.csv} 键，重放功能是从这里开启的
 * @param family            记录流（部分、模式、语法、检测器、分区）
 * @param activeRules       在记录模式下生效的规则 ID
 * @param cursor            截至 K 线索引
 * @param asOfTime          记录的时间戳
 * @param kind              记录类型（{@code topology} 或 {@code alternative}）
 * @param status            记录的拓扑/替代状态
 * @param direction         记录的方向或空白
 * @param windowStart       第一个可见的 K 线索引
 * @param pivots            已确认的枢轴点，按最旧的顺序排列
 * @param candidates        按记录顺序保留的每个替代选项
 * @param labels            记录的观察标签
 * @param overlayCap        最大同时显示层数
 * @param overlayed         被选中的候选者数量
 * @param truncated         因上限限制而未能决出的候选项数量
 * @param axis              可见窗口的价格范围
 * @param suppressedFuture  由因果保护机制移除的支撑/定位点。
 * @param clippedPoints     可见窗口左侧的叠加点
 * @param initial           这是记录流中的第一个记录，因此没有更早的记录可供比较。
 * @param transition        该记录是否与之前的记录有所不同；对于初始记录，始终为 false
 * @param selectedCandidate 选定的候选键或空
 * @param ruleEvidenceHint  用于评估无规则或为空模式的指针
 */
record ReplayFrame(String comparisonKey, Family family, List<String> activeRules, int cursor, String asOfTime,
        String kind, String status, String direction, int windowStart, List<Pivot> pivots, List<Candidate> candidates,
        List<String> labels, int overlayCap, int overlayed, int truncated, Axis axis, int suppressedFuture,
        int clippedPoints, boolean initial, boolean transition, String selectedCandidate, String ruleEvidenceHint) {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** 光标处可见的枢轴点。 */
    record Pivot(int index, String price, String type, int confirmationIndex, boolean newlyConfirmed,
            boolean inWindow) {
    }

    /** 候选者的一个腿部端点。 */
    record Point(int index, String price, String type, boolean inWindow) {
    }

    /** 已记录了一个候选者的一个规则评估。 */
    record Rule(String id, String state, String score, List<String> observations, String explanation) {
    }

    /** 光标处保留的替代选项 */
    record Candidate(int ordinal, String candidateKey, String version, String direction, List<Point> placement,
            List<Rule> rules, boolean overlayed, boolean selected) {
    }

    /** 价格范围仅来源于可见窗口。 */
    record Axis(String low, String high) {
    }

    ReplayFrame {
        activeRules = List.copyOf(activeRules);
        pivots = List.copyOf(pivots);
        candidates = List.copyOf(candidates);
        labels = List.copyOf(labels);
    }

    /**
     * 将已记录的项目放入一个框架中。
     *
     * @param comparisonKey    比较键被重新加载
     * @param family           记录所属的家族。
     * @param activeRules      在录制模式下生效的规则
     * @param record           按记录时间记录
     * @param bars             数据集中所有保留的 K 线；仅读取 {@code [windowStart, cursor]}
     * @param initial          该记录是否是其系列中的第一个版本。
     * @param transition       该记录是否与其前一个记录有所不同； 对于初始记录来说，这永远不会成立
     * @param selected         选定的候选键或空
     * @param window           可见的 K 线数量
     * @param cap              最大同时显示层数
     * @param ruleEvidenceHint 当模式不执行任何规则时显示的指针
     * @param firstBar         保留价格的第一根 K 线索引（对于真实记录为 0；对于空成员则后续使用，这些成员仅记录从第一个时间点的 K
     *                         线）
     * @return 框架
     */
    static ReplayFrame project(final String comparisonKey, final Family family, final List<String> activeRules,
            final JsonObject record, final List<PriceBar> bars, final boolean initial, final boolean transition,
            final String selected, final int window, final int cap, final String ruleEvidenceHint, final int firstBar) {
        if (initial && transition) {
            throw new IllegalArgumentException("an initial record has no predecessor, so it cannot be a transition");
        }
        Objects.requireNonNull(selected, "selected");
        if (window < 1 || cap < 1) {
            throw new IllegalArgumentException("window and overlay cap must be positive");
        }
        final int cursor = record.get("asOfIndex").getAsInt();
        if (cursor >= bars.size() || cursor < firstBar) {
            throw new ReplayArtifactException("trace records as-of " + cursor + " but the retained price bars end at "
                    + (bars.size() - 1) + "; the bundle is inconsistent. Regenerate the run.");
        }
        final int windowStart = Math.max(firstBar, cursor - window + 1);
        int suppressed = 0;
        final List<Pivot> pivots = new ArrayList<>();
        final List<Integer> rejected = new ArrayList<>();
        for (final JsonElement element : array(record, "pivots")) {
            final JsonObject pivot = element.getAsJsonObject();
            final int index = pivot.get("index").getAsInt();
            final int confirmation = pivot.get("confirmationIndex").getAsInt();
            if (index > cursor || confirmation > cursor) {
                suppressed++;
                rejected.add(index);
                continue;
            }
            pivots.add(new Pivot(index, text(pivot, "price"), text(pivot, "type"), confirmation, confirmation == cursor,
                    index >= windowStart));
        }
        final List<Candidate> candidates = new ArrayList<>();
        final JsonArray rawCandidates = array(record, "candidates");
        final List<Integer> overlaySlots = overlaySlots(rawCandidates, selected, cap);
        int clipped = 0;
        for (int ordinal = 0; ordinal < rawCandidates.size(); ordinal++) {
            final JsonObject candidate = rawCandidates.get(ordinal).getAsJsonObject();
            final boolean overlay = overlaySlots.contains(ordinal);
            final List<Point> placement = new ArrayList<>();
            for (final JsonElement element : array(candidate, "placement")) {
                final JsonObject point = element.getAsJsonObject();
                final int index = point.get("index").getAsInt();
                if (index > cursor || rejected.contains(index)) {
                    suppressed++;
                    continue;
                }
                final boolean inWindow = index >= windowStart;
                if (overlay && !inWindow) {
                    clipped++;
                }
                placement.add(new Point(index, text(point, "price"), text(point, "type"), inWindow));
            }
            final List<Rule> rules = new ArrayList<>();
            for (final JsonElement element : array(candidate, "rules")) {
                final JsonObject rule = element.getAsJsonObject();
                final List<String> observations = new ArrayList<>();
                array(rule, "observations").forEach(observation -> observations.add(observation.getAsString()));
                rules.add(new Rule(text(rule, "id"), text(rule, "state"),
                        rule.has("score") && !rule.get("score").isJsonNull() ? rule.get("score").getAsString() : "",
                        List.copyOf(observations), text(rule, "explanation")));
            }
            final String key = text(candidate, "candidateKey");
            candidates.add(new Candidate(ordinal, key, text(candidate, "version"), text(candidate, "direction"),
                    List.copyOf(placement), List.copyOf(rules), overlay, key.equals(selected)));
        }
        final List<String> labels = new ArrayList<>();
        array(record, "labels").forEach(label -> labels.add(label.getAsString()));
        final int overlayed = overlaySlots.size();
        return new ReplayFrame(comparisonKey, family, activeRules, cursor, text(record, "asOfTime"),
                text(record, "kind"), text(record, "status"), text(record, "direction"), windowStart, pivots,
                candidates, labels, cap, overlayed, rawCandidates.size() - overlayed,
                axis(bars, windowStart, cursor, pivots, candidates), suppressed, clipped, initial, transition, selected,
                ruleEvidenceHint);
    }

    /** 首先选择候选者，然后记录订单，直到达到上限。 */
    private static List<Integer> overlaySlots(final JsonArray candidates, final String selected, final int cap) {
        final List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < candidates.size() && slots.size() < cap; i++) {
            if (text(candidates.get(i).getAsJsonObject(), "candidateKey").equals(selected)) {
                slots.add(i);
            }
        }
        for (int i = 0; i < candidates.size() && slots.size() < cap; i++) {
            if (!slots.contains(i)) {
                slots.add(i);
            }
        }
        return slots;
    }

    private static Axis axis(final List<PriceBar> bars, final int from, final int to, final List<Pivot> pivots,
            final List<Candidate> candidates) {
        final List<BigDecimal> values = new ArrayList<>();
        for (int i = from; i <= to; i++) {
            values.add(new BigDecimal(bars.get(i).low()));
            values.add(new BigDecimal(bars.get(i).high()));
        }
        pivots.stream().filter(Pivot::inWindow).forEach(pivot -> values.add(new BigDecimal(pivot.price())));
        candidates.stream()
                .filter(Candidate::overlayed)
                .flatMap(candidate -> candidate.placement().stream())
                .filter(Point::inWindow)
                .forEach(point -> values.add(new BigDecimal(point.price())));
        return new Axis(Collections.min(values).toPlainString(), Collections.max(values).toPlainString());
    }

    /**
     * @return 如果在此光标处存在给定的关键字，则处理该关键字。
     */
    java.util.Optional<Candidate> candidate(final String candidateKey) {
        return candidates.stream().filter(candidate -> candidate.candidateKey().equals(candidateKey)).findFirst();
    }

    /**
     * 以固定的字段顺序序列化帧，使得相等的帧在字节层面上是相同的。
     *
     * @return 以换行符结尾的漂亮打印 JSON 格式
     */
    String toSemanticJson() {
        final JsonObject root = new JsonObject();
        root.addProperty("schema", "elliott-replay-frame/1");
        root.addProperty("comparisonKey", comparisonKey);
        final JsonObject familyObject = new JsonObject();
        familyObject.addProperty("section", family.section());
        familyObject.addProperty("mode", family.mode());
        familyObject.addProperty("grammar", family.grammar());
        familyObject.addProperty("detector", family.detector());
        familyObject.addProperty("partition", family.partition());
        root.add("family", familyObject);
        root.add("activeRules", strings(activeRules));
        root.addProperty("cursor", cursor);
        root.addProperty("asOfTime", asOfTime);
        root.addProperty("kind", kind);
        root.addProperty("status", status);
        root.addProperty("direction", direction);
        root.addProperty("initial", initial);
        root.addProperty("transition", transition);
        final JsonObject window = new JsonObject();
        window.addProperty("start", windowStart);
        window.addProperty("end", cursor);
        root.add("window", window);
        final JsonObject axisObject = new JsonObject();
        axisObject.addProperty("low", axis.low());
        axisObject.addProperty("high", axis.high());
        root.add("axis", axisObject);
        final JsonArray pivotArray = new JsonArray();
        for (final Pivot pivot : pivots) {
            final JsonObject object = new JsonObject();
            object.addProperty("index", pivot.index());
            object.addProperty("price", pivot.price());
            object.addProperty("type", pivot.type());
            object.addProperty("confirmationIndex", pivot.confirmationIndex());
            object.addProperty("newlyConfirmed", pivot.newlyConfirmed());
            object.addProperty("inWindow", pivot.inWindow());
            pivotArray.add(object);
        }
        root.add("pivots", pivotArray);
        final JsonObject overlay = new JsonObject();
        overlay.addProperty("cap", overlayCap);
        overlay.addProperty("total", candidates.size());
        overlay.addProperty("drawn", overlayed);
        overlay.addProperty("truncated", truncated);
        overlay.addProperty("clippedPoints", clippedPoints);
        root.add("overlay", overlay);
        root.addProperty("selectedCandidate", selectedCandidate);
        final JsonArray candidateArray = new JsonArray();
        for (final Candidate candidate : candidates) {
            candidateArray.add(candidateJson(candidate));
        }
        root.add("candidates", candidateArray);
        root.add("labels", strings(labels));
        root.addProperty("suppressedFuture", suppressedFuture);
        root.addProperty("ruleEvidenceHint", ruleEvidenceHint);
        return GSON.toJson(root) + "\n";
    }

    private static JsonObject candidateJson(final Candidate candidate) {
        final JsonObject object = new JsonObject();
        object.addProperty("ordinal", candidate.ordinal());
        object.addProperty("candidateKey", candidate.candidateKey());
        object.addProperty("version", candidate.version());
        object.addProperty("direction", candidate.direction());
        object.addProperty("overlayed", candidate.overlayed());
        object.addProperty("selected", candidate.selected());
        final JsonArray placement = new JsonArray();
        for (final Point point : candidate.placement()) {
            final JsonObject pointObject = new JsonObject();
            pointObject.addProperty("index", point.index());
            pointObject.addProperty("price", point.price());
            pointObject.addProperty("type", point.type());
            pointObject.addProperty("inWindow", point.inWindow());
            placement.add(pointObject);
        }
        object.add("placement", placement);
        final JsonArray rules = new JsonArray();
        for (final Rule rule : candidate.rules()) {
            final JsonObject ruleObject = new JsonObject();
            ruleObject.addProperty("id", rule.id());
            ruleObject.addProperty("state", rule.state());
            ruleObject.addProperty("score", rule.score());
            ruleObject.add("observations", strings(rule.observations()));
            ruleObject.addProperty("explanation", rule.explanation());
            rules.add(ruleObject);
        }
        object.add("rules", rules);
        return object;
    }

    /**
     * @return SHA-256 的 {@link #toSemanticJson()} 值
     */
    String digest() {
        return ReplayArtifact.sha256(toSemanticJson().getBytes(StandardCharsets.UTF_8));
    }

    private static JsonArray strings(final List<String> values) {
        final JsonArray array = new JsonArray();
        values.forEach(array::add);
        return array;
    }

    private static JsonArray array(final JsonObject object, final String name) {
        final JsonElement value = object.get(name);
        if (value == null || !value.isJsonArray()) {
            throw new ReplayArtifactException("trace record field '" + name + "' is missing or not an array; "
                    + "the trace is corrupt or foreign, regenerate the run");
        }
        return value.getAsJsonArray();
    }

    private static String text(final JsonObject object, final String name) {
        final JsonElement value = object.get(name);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }
}
