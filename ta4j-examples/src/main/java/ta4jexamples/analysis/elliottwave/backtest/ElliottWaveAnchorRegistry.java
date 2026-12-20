/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis.elliottwave.backtest;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.elliott.ElliottPhase;

import com.google.gson.Gson;

/**
 * 加载并解析 CF-17 锚点感知校准研究中使用的 BTC 锚点注册表。
 *
 * <p>
 * 该注册表存储了广泛的日历窗口以及来源信息。解析结果是确定性的：每个锚点窗口都被缩放到本地 BTC
 * 数据集中最高的高点或最低的低点，然后，解析出的锚点按时间顺序被划分为验证段和保留段。
 *
 * <p>
 * 这些确定的窗口是 CF-17 宏观研究的标准 BTC 每日验证数据集。
 * {@link ElliottWaveAnchorCalibrationHarness#defaultBitcoinAnchors(BarSeries)}
 * 通过将从已确定的极值点到每个窗口边缘的距离转换为 {@code toleranceBefore} 和 {@code toleranceAfter}
 * 来保留该合同，因此可接受的匹配窗口会固定在注册表中，而不是通过运行时启发式算法进行漂移。
 *
 * @since 0.22.7
 */
final class ElliottWaveAnchorRegistry {

    static final String DEFAULT_RESOURCE = "/ta4jexamples/analysis/elliottwave/backtest/BTC-anchor-registry-v2.json";

    private static final Gson GSON = new Gson();

    private final String registryId;
    private final String datasetResource;
    private final String provenance;
    private final List<AnchorSpec> anchors;

    private ElliottWaveAnchorRegistry(String registryId, String datasetResource, String provenance,
            List<AnchorSpec> anchors) {
        this.registryId = requireText(registryId, "registryId");
        this.datasetResource = requireText(datasetResource, "datasetResource");
        this.provenance = requireText(provenance, "provenance");
        if (anchors == null || anchors.isEmpty()) {
            throw new IllegalArgumentException("anchors must not be empty");
        }
        this.anchors = anchors.stream().sorted(Comparator.comparing(AnchorSpec::windowStart)).toList();
    }

    /**
     * 从给定的类路径资源中加载注册表。
     *
     * @param resource classpath 资源路径
     * @return 解析注册表
     * @since 0.22.7
     */
    static ElliottWaveAnchorRegistry load(String resource) {
        String normalized = resource != null && resource.startsWith("/") ? resource : "/" + resource;
        try (InputStream stream = ElliottWaveAnchorRegistry.class.getResourceAsStream(normalized)) {
            if (stream == null) {
                throw new IllegalStateException("Missing anchor registry resource: " + normalized);
            }
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                RegistryDocument document = GSON.fromJson(reader, RegistryDocument.class);
                Objects.requireNonNull(document, "document");
                List<RegistryAnchor> rawAnchors = document.anchors();
                if (rawAnchors == null) {
                    throw new IllegalArgumentException("Anchor registry " + normalized + " is missing \"anchors\"");
                }
                List<AnchorSpec> anchorSpecs = new ArrayList<>(rawAnchors.size());
                for (int index = 0; index < rawAnchors.size(); index++) {
                    RegistryAnchor anchor = rawAnchors.get(index);
                    if (anchor == null) {
                        throw new IllegalArgumentException(
                                "Anchor registry " + normalized + " contains null anchor at index " + index);
                    }
                    anchorSpecs.add(anchor.toSpec());
                }
                return new ElliottWaveAnchorRegistry(document.registryId(), document.datasetResource(),
                        document.provenance(), anchorSpecs);
            }
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to load anchor registry: " + normalized, ex);
        }
    }

    /**
     * 将每个存储的锚窗与提供的序列进行匹配，并将尾随的锚点分配给保持期。
     *
     * <p>
     * 分辨率不会扩展或收缩已确定的日历窗口。JSON 窗口的边界仍然具有权威性；选定的 K 线仅仅是每个存储范围内内的局部极值。
     *
     * @param series       用于解析的 BTC 系列
     * @param holdoutCount 为 holdout 保留的已解析的锚点
     * @return 按时间顺序排列的已解决的锚点
     * @since 0.22.7
     */
    List<ResolvedAnchor> resolve(BarSeries series, int holdoutCount) {
        Objects.requireNonNull(series, "series");
        List<ResolvedAnchor> resolved = new ArrayList<>(anchors.size());
        for (AnchorSpec anchor : anchors) {
            resolved.add(resolve(series, anchor));
        }
        resolved.sort(Comparator.comparing(ResolvedAnchor::resolvedTime));

        if (holdoutCount < 0 || holdoutCount > resolved.size()) {
            throw new IllegalArgumentException("holdoutCount must be between 0 and " + resolved.size());
        }
        int validationCutoff = resolved.size() - holdoutCount;

        List<ResolvedAnchor> partitioned = new ArrayList<>(resolved.size());
        for (int i = 0; i < resolved.size(); i++) {
            AnchorPartition partition = i < validationCutoff ? AnchorPartition.VALIDATION : AnchorPartition.HOLDOUT;
            partitioned.add(resolved.get(i).withPartition(partition));
        }
        return List.copyOf(partitioned);
    }

    /**
     * @return 注册标识符
     * @since 0.22.7
     */
    String registryId() {
        return registryId;
    }

    /**
     * @return 支持 BTC 数据集资源名称
     * @since 0.22.7
     */
    String datasetResource() {
        return datasetResource;
    }

    /**
     * @return 来源摘要
     * @since 0.22.7
     */
    String provenance() {
        return provenance;
    }

    /**
     * @return 存储的锚点规格
     * @since 0.22.7
     */
    List<AnchorSpec> anchors() {
        return anchors;
    }

    private static ResolvedAnchor resolve(BarSeries series, AnchorSpec anchor) {
        long midpointEpochMillis = anchor.windowStart().toEpochMilli()
                + ((anchor.windowEnd().toEpochMilli() - anchor.windowStart().toEpochMilli()) / 2L);

        int bestIndex = -1;
        double bestPrice = anchor.kind() == AnchorKind.TOP ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
        long bestDistance = Long.MAX_VALUE;
        boolean foundBarInWindow = false;
        boolean foundValidPrice = false;

        for (int index = series.getBeginIndex(); index <= series.getEndIndex(); index++) {
            Bar bar = series.getBar(index);
            Instant endTime = bar.getEndTime();
            if (endTime.isBefore(anchor.windowStart()) || endTime.isAfter(anchor.windowEnd())) {
                continue;
            }

            foundBarInWindow = true;
            double candidatePrice = priceFor(bar, anchor.kind());
            if (!Double.isFinite(candidatePrice)) {
                continue;
            }
            foundValidPrice = true;
            long candidateDistance = Math.abs(endTime.toEpochMilli() - midpointEpochMillis);
            if (shouldReplaceBest(anchor.kind(), candidatePrice, bestPrice, candidateDistance, bestDistance, index,
                    bestIndex)) {
                bestIndex = index;
                bestPrice = candidatePrice;
                bestDistance = candidateDistance;
            }
        }

        if (bestIndex < 0) {
            if (!foundBarInWindow) {
                throw new IllegalStateException("No bars found inside anchor window " + anchor.id());
            }
            if (!foundValidPrice) {
                throw new IllegalStateException("Bars found inside anchor window " + anchor.id() + " but no finite "
                        + anchor.kind() + " prices were available");
            }
            throw new IllegalStateException("Failed to resolve anchor window " + anchor.id());
        }

        return new ResolvedAnchor(anchor, bestIndex, series.getBar(bestIndex).getEndTime(), bestPrice,
                AnchorPartition.VALIDATION);
    }

    private static boolean better(AnchorKind kind, double candidatePrice, double bestPrice) {
        if (kind == AnchorKind.TOP) {
            return candidatePrice > bestPrice;
        }
        return candidatePrice < bestPrice;
    }

    private static boolean shouldReplaceBest(AnchorKind kind, double candidatePrice, double bestPrice,
            long candidateDistance, long bestDistance, int candidateIndex, int bestIndex) {
        return bestIndex < 0 || better(kind, candidatePrice, bestPrice)
                || (same(candidatePrice, bestPrice) && (candidateDistance < bestDistance
                        || (candidateDistance == bestDistance && candidateIndex < bestIndex)));
    }

    private static boolean same(double left, double right) {
        return Double.compare(left, right) == 0;
    }

    private static double priceFor(Bar bar, AnchorKind kind) {
        Objects.requireNonNull(bar, "bar");
        double value = kind == AnchorKind.TOP ? bar.getHighPrice().doubleValue() : bar.getLowPrice().doubleValue();
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            value = bar.getClosePrice().doubleValue();
        }
        return value;
    }

    private static String requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }

    private static AnchorKind parseKind(String kind, String anchorId) {
        String normalizedKind = requireText(kind, "kind");
        try {
            return AnchorKind.valueOf(normalizedKind);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unknown anchor kind '" + normalizedKind + "' for anchor " + anchorId,
                    ex);
        }
    }

    private static Instant parseInstant(String value, String field, String anchorId) {
        String normalizedValue = requireText(value, field);
        try {
            return Instant.parse(normalizedValue);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("Invalid " + field + " '" + normalizedValue + "' for anchor " + anchorId,
                    ex);
        }
    }

    private static ElliottPhase parsePhase(String phase, String anchorId) {
        String normalizedPhase = requireText(phase, "phase");
        try {
            return ElliottPhase.valueOf(normalizedPhase);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Unknown expected phase '" + normalizedPhase + "' for anchor " + anchorId, ex);
        }
    }

    /**
     * 用于确定局部极值的方向。
     *
     * @since 0.22.7
     */
    enum AnchorKind {
        TOP, BOTTOM
    }

    /**
     * 用于验证与保留报告的时间顺序锚点分割。
     *
     * @since 0.22.7
     */
    enum AnchorPartition {
        VALIDATION, HOLDOUT
    }

    /**
     * 从注册文件中加载不变的锚点规范。
     *
     * @param id             稳定的锚点标识符
     * @param label          人类可读的标签
     * @param kind           锚定方向
     * @param windowStart    包含窗口开始
     * @param windowEnd      包含窗口结束时间
     * @param expectedPhases 可接受的艾略特阶段以触发命中
     * @param source         来源字符串
     * @param notes          可选注释
     * @since 0.22.7
     */
    record AnchorSpec(String id, String label, AnchorKind kind, Instant windowStart, Instant windowEnd,
            Set<ElliottPhase> expectedPhases, String source, String notes) {

        /**
         * 创建已验证的锚点规范。
         */
        AnchorSpec {
            id = requireText(id, "id");
            label = requireText(label, "label");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(windowStart, "windowStart");
            Objects.requireNonNull(windowEnd, "windowEnd");
            if (windowEnd.isBefore(windowStart)) {
                throw new IllegalArgumentException("windowEnd must not be before windowStart");
            }
            expectedPhases = expectedPhases == null || expectedPhases.isEmpty() ? EnumSet.noneOf(ElliottPhase.class)
                    : Collections.unmodifiableSet(EnumSet.copyOf(expectedPhases));
            if (expectedPhases.isEmpty()) {
                throw new IllegalArgumentException("expectedPhases must not be empty");
            }
            source = requireText(source, "source");
            notes = notes == null ? "" : notes.trim();
        }
    }

    /**
     * 具体锚点根据 BTC 系列进行解析。
     *
     * @param spec          原始锚点规范
     * @param decisionIndex 已解析的系列索引。
     * @param resolvedTime  已解析的 K 线结束时间。
     * @param resolvedPrice 用于匹配的已解决的 K 线高/低点
     * @param partition     验证或保留测试集
     * @since 0.22.7
     */
    record ResolvedAnchor(AnchorSpec spec, int decisionIndex, Instant resolvedTime, double resolvedPrice,
            AnchorPartition partition) {

        /**
         * 创建已验证的解析锚点。
         */
        ResolvedAnchor {
            Objects.requireNonNull(spec, "spec");
            if (decisionIndex < 0) {
                throw new IllegalArgumentException("decisionIndex must be >= 0");
            }
            Objects.requireNonNull(resolvedTime, "resolvedTime");
            Objects.requireNonNull(partition, "partition");
            if (Double.isNaN(resolvedPrice) || Double.isInfinite(resolvedPrice)) {
                throw new IllegalArgumentException("resolvedPrice must be finite");
            }
        }

        /**
         * 创建具有不同分区的副本。
         *
         * @param newPartition 新分区
         * @return 复制的解决锚点
         * @since 0.22.7
         */
        ResolvedAnchor withPartition(AnchorPartition newPartition) {
            return new ResolvedAnchor(spec, decisionIndex, resolvedTime, resolvedPrice, newPartition);
        }
    }

    /**
     * 通过 Gson 加载的原始注册表文档。
     *
     * @param registryId      注册标识符
     * @param datasetResource 数据集资源名称
     * @param provenance      来源摘要
     * @param anchors         原始锚点
     */
    private record RegistryDocument(String registryId, String datasetResource, String provenance,
            List<RegistryAnchor> anchors) {
    }

    /**
     * 通过 Gson 加载原始锚点记录
     *
     * @param id             稳定的锚点标识符
     * @param label          人类可读的标签
     * @param kind           锚定方向
     * @param windowStart    ISO-8601 格式中的包含窗口起始时间
     * @param windowEnd      包含窗口结束时间，采用 ISO-8601 格式表示
     * @param expectedPhases 接受的艾略特相位作为枚举名称
     * @param source         来源字符串
     * @param notes          可选注释
     */
    private record RegistryAnchor(String id, String label, String kind, String windowStart, String windowEnd,
            List<String> expectedPhases, String source, String notes) {

        private AnchorSpec toSpec() {
            Set<ElliottPhase> phases = EnumSet.noneOf(ElliottPhase.class);
            for (String phase : Objects.requireNonNull(expectedPhases, "expectedPhases")) {
                phases.add(parsePhase(phase, id));
            }
            return new AnchorSpec(id, label, parseKind(kind, id), parseInstant(windowStart, "windowStart", id),
                    parseInstant(windowEnd, "windowEnd", id), phases, source, notes);
        }
    }
}
