/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.replay;

import java.time.Instant;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import ta4jexamples.charting.replay.ReplayArtifact.ComparisonRow;
import ta4jexamples.charting.replay.ReplayArtifact.Dataset;
import ta4jexamples.charting.replay.ReplayArtifact.PriceBar;
import ta4jexamples.charting.replay.ReplayTraceIndex.Entry;
import ta4jexamples.charting.replay.ReplayTraceIndex.Family;

/**
 * 光标在某一比较行后面的记录流上移动。
 *
 * <p>
 * 会话不会重复显示检测：它只会在研究记录器已经记录过的记录之间移动，因此每个帧都显示的是在那根 K
 * 线时刻可以获取的信息，而不会显示之后的内容。每个导航方法都会返回新的
 * {@link ReplayFrame}；即使候选键在新光标处不存在，选定的候选键在导航过程中仍然会保留。
 */
final class ReplaySession {

    /** 默认可见 K 线数量 */
    static final int DEFAULT_WINDOW = 120;
    /** 默认的最大同时存在的候选项叠加层数。 */
    static final int DEFAULT_OVERLAY_CAP = 8;
    /** {@link #candidateTimeline(String)} 已检查的最新记录。 */
    static final int TIMELINE_LOOKBACK = 5_000;

    private static final int FRAME_CACHE_SIZE = 32;

    /** 一个候选者的独特记录版本。 */
    record TimelineEntry(int asOfIndex, String version, boolean present) {
    }

    private final ReplayArtifact artifact;
    private final ComparisonRow row;
    private final Dataset dataset;
    private final List<PriceBar> bars;
    private final int firstBar;
    private final ReplayTraceIndex trace;
    private final String traceFile;
    private final Family family;
    private final List<Entry> entries;
    private final int window;
    private final int overlayCap;
    private final String ruleEvidenceHint;
    private final String comparisonEvidence;
    private final Map<String, ReplayFrame> cache = new LinkedHashMap<>(16, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(final Map.Entry<String, ReplayFrame> eldest) {
            return size() > FRAME_CACHE_SIZE;
        }
    };

    private int position;
    private String selected = "";

    private ReplaySession(final ReplayArtifact artifact, final ComparisonRow row, final Dataset dataset,
            final List<PriceBar> bars, final int firstBar, final ReplayTraceIndex trace, final String traceFile,
            final Family family, final List<Entry> entries, final int window, final int overlayCap,
            final String ruleEvidenceHint, final String comparisonEvidence) {
        this.artifact = artifact;
        this.row = row;
        this.dataset = dataset;
        this.bars = bars;
        this.firstBar = firstBar;
        this.trace = trace;
        this.traceFile = traceFile;
        this.family = family;
        this.entries = entries;
        this.window = window;
        this.overlayCap = overlayCap;
        this.ruleEvidenceHint = ruleEvidenceHint;
        this.comparisonEvidence = comparisonEvidence;
    }

    /**
     * 在比较行 {@code key} 上打开一个会话。
     *
     * @param artifact   运行包
     * @param key        比较键来自 {@code comparisons.csv}
     * @param traceMode  {@link ReplayArtifact#TRACE_MODE_REAL} 或
     *                   {@link ReplayArtifact#TRACE_MODE_NULL_MEMBER}
     * @param window     可见的 K 线数量
     * @param overlayCap 最大同时存在的候选覆盖项
     * @return 在默认光标处定位的会话（即第一个不确定的记录，否则为第一个记录）
     */
    static ReplaySession open(final ReplayArtifact artifact, final String key, final String traceMode, final int window,
            final int overlayCap) {
        Objects.requireNonNull(artifact, "artifact");
        if (window < 1) {
            throw new ReplayArtifactException("--window must be at least 1 bar, got " + window);
        }
        if (overlayCap < 1) {
            throw new ReplayArtifactException("--overlay-cap must be at least 1, got " + overlayCap);
        }
        final ComparisonRow row = artifact.comparison(key);
        final Dataset dataset = artifact.dataset(row.dataset());
        final String traceFile = artifact.selectTrace(dataset, traceMode);
        final boolean nullMember = ReplayArtifact.TRACE_MODE_NULL_MEMBER.equals(traceMode);
        final Family family = nullMember ? nullFamily(row) : row.family();
        final ReplayTraceIndex trace = ReplayTraceIndex.scan(artifact.resolveInside(traceFile), traceFile,
                family::equals, rulesByFamily(artifact, row.dataset(), nullMember), row.metric());
        if (nullMember) {
            requireBlockLength(row, trace, traceFile);
        }
        final List<Entry> entries = trace.entries(family);
        if (entries.isEmpty()) {
            throw new ReplayArtifactException("trace " + traceFile + " holds no as-of records for key '" + key + "' ("
                    + family + "); the row was not recorded in this trace mode. Try --trace "
                    + (ReplayArtifact.TRACE_MODE_REAL.equals(traceMode) ? ReplayArtifact.TRACE_MODE_NULL_MEMBER
                            : ReplayArtifact.TRACE_MODE_REAL));
        }
        final List<PriceBar> bars = nullMember ? recordedBars(entries, traceFile) : artifact.bars(dataset);
        artifact.verifyTraceDigest(dataset, traceFile);
        final String comparisonEvidence = trace.comparisonEvidence(family, row, nullMember);
        final int firstBar = nullMember ? entries.getFirst().asOfIndex() : 0;
        final String hint = hint(artifact, row);
        final ReplaySession session = new ReplaySession(artifact, row, dataset, bars, firstBar, trace, traceFile,
                family, entries, window, overlayCap, hint, comparisonEvidence);
        session.position = session.defaultPosition();
        return session;
    }

    private static Map<Family, List<String>> rulesByFamily(final ReplayArtifact artifact, final String dataset,
            final boolean nullMember) {
        final Map<Family, List<String>> rules = new HashMap<>();
        for (final ComparisonRow row : artifact.comparisons()) {
            if (!row.dataset().equals(dataset)) {
                continue;
            }
            if (!nullMember) {
                rules.put(row.family(), row.activeRules());
            } else if (("h1".equals(row.section()) || "h2".equals(row.section())) && row.nullBlockLength() > 0) {
                rules.put(nullFamily(row), row.activeRules());
            }
        }
        return rules;
    }

    /**
     * 将比较行映射到生产者为其空集合成员记录的数据流中：{@code null} 部分，语法名称与模式相同，除了H2
     * 消融模式，它们保留了自己的名称。竞争性和鲁棒性行没有对应的空成员。
     */
    private static Family nullFamily(final ComparisonRow row) {
        if (!"h1".equals(row.section()) && !"h2".equals(row.section())) {
            throw new ReplayArtifactException("key '" + row.key() + "' is a '" + row.section()
                    + "' row; the selected null member records only h1 and h2 rows. Replay it with --trace real");
        }
        if (row.nullBlockLength() < 1) {
            throw new ReplayArtifactException("key '" + row.key()
                    + "' carries no null block length, so no null-member stream corresponds to it; replay it with --trace real");
        }
        final String mode = "h2".equals(row.section()) ? row.mode() : row.grammar();
        return new Family("null", mode, row.grammar(), row.detector(), row.partition());
    }

    private static void requireBlockLength(final ComparisonRow row, final ReplayTraceIndex trace,
            final String traceFile) {
        final int recorded = trace.header().get("nullBlockLength").getAsInt();
        if (recorded != row.nullBlockLength()) {
            throw new ReplayArtifactException("key '" + row.key() + "' was measured with null block length "
                    + row.nullBlockLength() + " but " + traceFile + " records block length " + recorded
                    + "; regenerate the null trace with --trace selected-null-member --block " + row.nullBlockLength());
        }
    }

    /** 成员自己的价格，与生产者记录的完全一致。 */
    private static List<PriceBar> recordedBars(final List<Entry> entries, final String traceFile) {
        final List<PriceBar> recorded = new ArrayList<>(entries.size());
        final int first = entries.getFirst().asOfIndex();
        for (final Entry entry : entries) {
            final PriceBar bar = entry.bar();
            if (bar == null || entry.asOfIndex() != first + recorded.size()) {
                throw new ReplayArtifactException("null-member trace " + traceFile + " does not record a price bar for "
                        + "every consecutive as-of (problem at bar " + entry.asOfIndex()
                        + "); it predates bar recording or is incomplete. Regenerate it with --trace selected-null-member");
            }
            recorded.add(bar);
        }
        return new RecordedBars(first, List.copyOf(recorded));
    }

    private static String hint(final ReplayArtifact artifact, final ComparisonRow row) {
        if (!row.activeRules().isEmpty()) {
            return "";
        }
        final String base = "mode '" + row.mode()
                + "' evaluates no rules, so candidates carry no rule evidence (not evaluated)";
        return artifact.ruleEvidenceRow(row)
                .map(rules -> base + "; recorded rule evidence for the same detector and partition is in key "
                        + rules.key())
                .orElse(base + "; the run holds no all-rules ablation for this detector and partition");
    }

    /**
     * 状态记录器为模糊记录所写：{@code TopologyStatus} 名称出现在 {@code topology} 记录中，小写结果
     * {@code StudyRunner} 则被传递到 {@code alternative} 记录中的观察者那里（竞争性的
     * {@code 3+3}/{@code 5+5} 语法）。双方都没有公开相同的常量，因此两个生产者的拼写完全一致。
     */
    private static boolean isAmbiguous(final String status) {
        return "AMBIGUOUS".equals(status) || "ambiguous".equals(status);
    }

    /**
     * 首先是一个模糊的记录，否则是第一个带有 2 个以上候选项的记录，否则就是第一个。
     */
    private int defaultPosition() {
        for (int i = 0; i < entries.size(); i++) {
            if (isAmbiguous(entries.get(i).status())) {
                return i;
            }
        }
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).candidateCount() >= 2) {
                return i;
            }
        }
        return 0;
    }

    ComparisonRow row() {
        return row;
    }

    String comparisonEvidence() {
        return comparisonEvidence;
    }

    Dataset dataset() {
        return dataset;
    }

    Family family() {
        return family;
    }

    String traceFile() {
        return traceFile;
    }

    ReplayTraceIndex trace() {
        return trace;
    }

    List<PriceBar> bars() {
        return bars;
    }

    int window() {
        return window;
    }

    int overlayCap() {
        return overlayCap;
    }

    int recordCount() {
        return entries.size();
    }

    int firstAsOf() {
        return entries.getFirst().asOfIndex();
    }

    int lastAsOf() {
        return entries.getLast().asOfIndex();
    }

    int cursor() {
        return entries.get(position).asOfIndex();
    }

    String selectedCandidate() {
        return selected;
    }

    ReplayArtifact artifact() {
        return artifact;
    }

    /**
     * @return 当前光标所在的框架。
     */
    ReplayFrame frame() {
        final String cacheKey = position + "|" + selected;
        final ReplayFrame cached = cache.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        final JsonObject record = trace.read(entries.get(position));
        final boolean initial = position == 0;
        final boolean transition = !initial
                && !entries.get(position).signature().equals(entries.get(position - 1).signature());
        final ReplayFrame frame = ReplayFrame.project(row.key(), family, row.activeRules(), record, bars, initial,
                transition, selected, window, overlayCap, ruleEvidenceHint, firstBar);
        cache.put(cacheKey, frame);
        return frame;
    }

    /**
     * 移动到截至或早于 {@code asOfIndex} 的最新记录位置。
     *
     * @param asOfIndex K 线索引
     * @return 新光标处的框架
     */
    ReplayFrame seek(final int asOfIndex) {
        if (asOfIndex < firstAsOf()) {
            throw new ReplayArtifactException("no record at or before bar " + asOfIndex
                    + "; the first recorded as-of is " + firstAsOf() + " (last " + lastAsOf() + ")");
        }
        int low = 0;
        int high = entries.size() - 1;
        while (low < high) {
            final int mid = (low + high + 1) >>> 1;
            if (entries.get(mid).asOfIndex() <= asOfIndex) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        position = low;
        return frame();
    }

    /**
     * 移动到最新记录中，该记录是在 {@code instant} 之前的 K 线结束时的状态。
     *
     * @param instant 某个时间点
     * @return 新光标处的框架
     */
    ReplayFrame seek(final Instant instant) {
        int found = -1;
        int low = firstBar;
        int high = bars.size() - 1;
        while (low <= high) {
            final int mid = (low + high) >>> 1;
            if (bars.get(mid).end().isAfter(instant)) {
                high = mid - 1;
            } else {
                found = mid;
                low = mid + 1;
            }
        }
        if (found < 0) {
            throw new ReplayArtifactException(
                    "instant " + instant + " precedes the first retained bar ending " + bars.get(firstBar).end());
        }
        return seek(found);
    }

    /**
     * 相邻记录的步骤。
     *
     * @param delta {@code -1} 或 {@code +1} 记录
     * @return 新光标所在的位置；两端均保持不变
     */
    ReplayFrame stepBar(final int delta) {
        position = Math.max(0, Math.min(entries.size() - 1, position + delta));
        return frame();
    }

    /**
     * 前往下一个（{@code +}）或上一个（{@code -}）记录，其状态与前一个记录不同。流中的第一个记录没有前驱记录，因此它是一个初始状态，永远不会成为过渡目标。
     *
     * @param direction 正向交易，反向回撤
     * @return 新光标所在的位置保持不变；如果在该方向上不存在过渡，则保持不变。
     */
    ReplayFrame stepTransition(final int direction) {
        if (direction > 0) {
            for (int i = position + 1; i < entries.size(); i++) {
                if (!entries.get(i).signature().equals(entries.get(i - 1).signature())) {
                    position = i;
                    break;
                }
            }
        } else {
            for (int i = position - 1; i > 0; i--) {
                if (!entries.get(i).signature().equals(entries.get(i - 1).signature())) {
                    position = i;
                    break;
                }
            }
        }
        return frame();
    }

    /**
     * 通过键或基于 1 的序贯号来选择候选者，当前光标所在的位置为选择位置。
     *
     * @param keyOrOrdinal 一个 {@code candidateKey} 或序数
     * @return 应用了选择的框架
     */
    ReplayFrame select(final String keyOrOrdinal) {
        final ReplayFrame current = frame();
        String key = keyOrOrdinal;
        if (keyOrOrdinal.matches("\\d{1,3}")) {
            final int ordinal = Integer.parseInt(keyOrOrdinal);
            if (ordinal < 1 || ordinal > current.candidates().size()) {
                throw new ReplayArtifactException("no candidate #" + ordinal + " at bar " + current.cursor() + "; "
                        + current.candidates().size() + " retained");
            }
            key = current.candidates().get(ordinal - 1).candidateKey();
        } else if (current.candidate(key).isEmpty()) {
            throw new ReplayArtifactException("candidate '" + key + "' is not retained at bar " + current.cursor()
                    + "; retained: " + current.candidates().stream().map(ReplayFrame.Candidate::candidateKey).toList());
        }
        selected = key;
        return frame();
    }

    /**
     * 选择了一个不在当前光标位置的候选键，因此可以在 K 线之间跟随已记录的键。
     *
     * @param key 候选键
     * @return 当前帧
     */
    ReplayFrame follow(final String key) {
        selected = Objects.requireNonNull(key, "key");
        return frame();
    }

    /**
     * @return 未选择任何候选者的框架
     */
    ReplayFrame clearSelection() {
        selected = "";
        return frame();
    }

    /**
     * 列出候选者直到光标位置的各个已记录版本，最新版本在最后。经过修订的候选者会保留其关键部分，但会改变版本，因此早期版本仍然可以阅读，无需重新计算。
     *
     * <p>
     * 只检查最新的 {@link #TIMELINE_LOOKBACK}
     * 记录，并且比较的是该窗口之前的记录，因此窗口开始时间永远不会报告未发生的变化。{@link #timelineStartAsOf()}
     * 则表明之前的历史记录是否被遗漏，以及遗漏的位置。
     *
     * @param candidateKey 候选键
     * @return 存在/版本的变化，最早的在前
     */
    List<TimelineEntry> candidateTimeline(final String candidateKey) {
        return candidateTimeline(candidateKey, TIMELINE_LOOKBACK);
    }

    List<TimelineEntry> candidateTimeline(final String candidateKey, final int lookback) {
        final List<TimelineEntry> timeline = new ArrayList<>();
        final int from = timelineFrom(lookback);
        String lastVersion = from > 0 ? versionAt(entries.get(from - 1), candidateKey) : null;
        for (int i = from; i <= position; i++) {
            final Entry entry = entries.get(i);
            final String version = versionAt(entry, candidateKey);
            if (!Objects.equals(version, lastVersion)) {
                if (version != null || lastVersion != null) {
                    timeline.add(new TimelineEntry(entry.asOfIndex(), version == null ? "" : version, version != null));
                }
                lastVersion = version;
            }
        }
        return List.copyOf(timeline);
    }

    /**
     * @return 最老记录 {@link #candidateTimeline} 的当前索引，或者当它覆盖到光标所在位置的所有数据时的 {@code -1}
     *         索引。
     */
    int timelineStartAsOf() {
        return timelineStartAsOf(TIMELINE_LOOKBACK);
    }

    int timelineStartAsOf(final int lookback) {
        final int from = timelineFrom(lookback);
        return from == 0 ? -1 : entries.get(from).asOfIndex();
    }

    private int timelineFrom(final int lookback) {
        return Math.max(0, position - lookback + 1);
    }

    private String versionAt(final Entry entry, final String candidateKey) {
        if (entry.candidateCount() == 0) {
            return null;
        }
        final JsonElement candidates = trace.read(entry).get("candidates");
        if (candidates != null && candidates.isJsonArray()) {
            for (final JsonElement element : candidates.getAsJsonArray()) {
                final JsonObject candidate = element.getAsJsonObject();
                if (candidateKey.equals(candidate.get("candidateKey").getAsString())) {
                    return candidate.get("version").getAsString();
                }
            }
        }
        return null;
    }

    /**
     * 空集合成员的 K 线。这些成员是重新生成的重采样磁带，其价格仅存在于 trace 中，因此该列表仅包含 trace 中记录的 K 线，通过 K
     * 线索引进行标识；{@code firstBar} 之前的索引不会被保留。
     */
    private static final class RecordedBars extends AbstractList<PriceBar> {
        private final int firstBar;
        private final List<PriceBar> recorded;

        RecordedBars(final int firstBar, final List<PriceBar> recorded) {
            this.firstBar = firstBar;
            this.recorded = recorded;
        }

        @Override
        public PriceBar get(final int index) {
            if (index < firstBar || index >= size()) {
                throw new IndexOutOfBoundsException(
                        "bar " + index + " is outside the recorded null-member bars " + firstBar + ".." + (size() - 1));
            }
            return recorded.get(index - firstBar);
        }

        @Override
        public int size() {
            return firstBar + recorded.size();
        }
    }
}
