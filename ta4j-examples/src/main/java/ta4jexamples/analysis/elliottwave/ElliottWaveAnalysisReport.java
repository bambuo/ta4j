/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis.elliottwave;

import java.math.RoundingMode;
import java.math.BigDecimal;
import java.io.IOException;
import java.util.Optional;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.indicators.elliott.ElliottInvalidationIndicator;
import org.ta4j.core.indicators.elliott.ElliottConfluenceIndicator;
import org.ta4j.core.indicators.elliott.ElliottChannelIndicator;
import org.ta4j.core.indicators.elliott.ElliottRatio.RatioType;
import org.ta4j.core.indicators.elliott.ElliottPhaseIndicator;
import org.ta4j.core.indicators.elliott.ElliottRatioIndicator;
import org.ta4j.core.indicators.elliott.ElliottSwingMetadata;
import org.ta4j.core.indicators.elliott.ElliottScenarioSet;
import org.ta4j.core.indicators.elliott.ElliottConfidence;
import org.ta4j.core.indicators.elliott.ElliottScenario;
import org.ta4j.core.indicators.elliott.ElliottChannel;
import org.ta4j.core.indicators.elliott.ElliottDegree;
import org.ta4j.core.indicators.elliott.ElliottSwing;
import org.ta4j.core.indicators.elliott.ElliottRatio;
import org.ta4j.core.indicators.elliott.ElliottPhase;
import org.ta4j.core.indicators.elliott.ScenarioType;
import org.ta4j.core.indicators.elliott.ElliottTrendBias;
import org.ta4j.core.indicators.elliott.walkforward.ElliottWaveWalkForwardProfiles;
import org.ta4j.core.num.Num;

import ta4jexamples.charting.workflow.ChartWorkflow;
import ta4jexamples.charting.builder.ChartPlan;

import com.google.gson.annotations.JsonAdapter;
import com.google.gson.ExclusionStrategy;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import com.google.gson.stream.JsonToken;
import com.google.gson.FieldAttributes;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.Gson;

/**
 * 领域模型，用于捕获由 {@link ElliottWaveIndicatorSuiteDemo} 生成的艾略特波浪分析结果。
 * <p>
 * 该类提供了对分析结果的结构化访问，包括波动快照、阶段信息、比率和通道数据、汇合分数、情景概述、趋势偏好，以及详细的基准情景和替代情景信息。
 * <p>
 * 该类包含适用于所有场景的预渲染图表图像（PNG 格式，Base64 编码），无需外部数据或图表生成库即可查看图表。图表以 Base64 编码的 PNG
 * 字节数组形式嵌入，可在浏览器、报告中或任何支持 PNG 图像的系统中直接查看。
 * <p>
 * 该类可以通过 Gson 转换为 JSON 格式，提供适合存储、传输或进一步处理的结构化表示。
 *
 * @see ElliottWaveIndicatorSuiteDemo
 * @since 0.22.4
 */
public record ElliottWaveAnalysisReport(ElliottDegree degree, int endIndex, SwingSnapshot swingSnapshot,
        LatestAnalysis latestAnalysis, ScenarioSummary scenarioSummary, ElliottTrendBias trendBias,
        ProbabilityCalibration probabilityCalibration, OutlookGate outlookGate, BaseCaseScenario baseCase,
        List<AlternativeScenario> alternatives, String baseCaseChartImage, List<String> alternativeChartImages) {
    private static final Logger LOG = LogManager.getLogger(ElliottWaveAnalysisReport.class);
    private static final double SCENARIO_TYPE_OVERLAP_WEIGHT = 0.3;
    private static final double CONSENSUS_ADJUSTMENT_WEIGHT = 0.4;
    private static final double DIRECTION_OVERLAP_WEIGHT = 0.2;
    private static final double PHASE_OVERLAP_WEIGHT = 0.5;
    private static final double MIN_CONFIDENCE_CONTRAST_EXPONENT = 1.5;
    private static final double MAX_CONFIDENCE_CONTRAST_EXPONENT = 6.0;
    private static final double CONFIDENCE_SPREAD_TARGET = 0.25;
    private static final String CALIBRATION_METHOD = "centered_shrinkage_renormalized";
    private static final String CALIBRATION_PROFILE = "wf-baseline-minute-f2-h2l2-max25-sw0__k1-200-65-320";
    private static final double CALIBRATION_BASE_SHRINK_FACTOR = 0.72;
    private static final double CALIBRATION_STRONG_CONSENSUS_BONUS = 0.08;
    private static final double CALIBRATION_DIRECTIONAL_CONSENSUS_BONUS = 0.06;
    private static final double CALIBRATION_WEAK_TREND_PENALTY = 0.06;
    private static final double CALIBRATION_MIN_SHRINK_FACTOR = 0.45;
    private static final double CALIBRATION_MAX_SHRINK_FACTOR = 0.95;
    private static final double OUTLOOK_MIN_TOP_PROBABILITY = 0.30;
    private static final double OUTLOOK_MIN_TOP_TWO_SPREAD = 0.03;
    private static final double OUTLOOK_MIN_TOP_THREE_SPREAD = 0.08;
    private static final double OUTLOOK_MIN_TREND_STRENGTH = 0.15;
    private static final double CALIBRATION_EPSILON = 1.0e-12;

    public ElliottWaveAnalysisReport {
        alternatives = copyOrEmpty(alternatives);
        alternativeChartImages = copyOrEmpty(alternativeChartImages);
    }

    public List<AlternativeScenario> alternatives() {
        return List.copyOf(alternatives);
    }

    public List<String> alternativeChartImages() {
        return List.copyOf(alternativeChartImages);
    }

    private static <T> List<T> copyOrEmpty(List<T> source) {
        return source == null ? List.of() : List.copyOf(source);
    }

    private static final TypeAdapter<Double> NULLING_DOUBLE_ADAPTER = new TypeAdapter<>() {
        @Override
        public void write(JsonWriter out, Double value) throws IOException {
            if (value == null || value.isNaN() || value.isInfinite()) {
                out.nullValue();
                return;
            }
            out.value(value);
        }

        @Override
        public Double read(JsonReader in) throws IOException {
            if (in.peek() == JsonToken.NULL) {
                in.nextNull();
                return null;
            }
            return in.nextDouble();
        }
    };

    /**
     * 根据当前的分析状态生成分析结果。
     *
     * @param degree                所使用的艾略特波浪等级
     * @param swingMetadata         波段元数据快照
     * @param phaseIndicator        阶段指标（用于最新阶段和确认标志）
     * @param ratioIndicator        比率指标（用于获取最新比率）
     * @param channelIndicator      通道指标（用于最新通道）
     * @param confluenceIndicator   汇合指标（用于最新汇合情况）
     * @param invalidationIndicator 无效化指标（针对最新的无效化情况）。
     * @param scenarioSet           场景集（用于场景摘要和场景）
     * @param endIndex              评估指标的索引
     * @param baseCaseChartPlan     基础情景的图表计划（可选）
     * @param alternativeChartPlans 替代情景的图表规划
     * @return 分析结果中，包含所有记录的数据和图表图像
     */
    public static ElliottWaveAnalysisReport from(ElliottDegree degree, ElliottSwingMetadata swingMetadata,
            ElliottPhaseIndicator phaseIndicator, ElliottRatioIndicator ratioIndicator,
            ElliottChannelIndicator channelIndicator, ElliottConfluenceIndicator confluenceIndicator,
            ElliottInvalidationIndicator invalidationIndicator, ElliottScenarioSet scenarioSet, int endIndex,
            Optional<ChartPlan> baseCaseChartPlan, List<ChartPlan> alternativeChartPlans) {
        Objects.requireNonNull(degree, "degree");
        Objects.requireNonNull(swingMetadata, "swingMetadata");
        Objects.requireNonNull(phaseIndicator, "phaseIndicator");
        Objects.requireNonNull(ratioIndicator, "ratioIndicator");
        Objects.requireNonNull(channelIndicator, "channelIndicator");
        Objects.requireNonNull(confluenceIndicator, "confluenceIndicator");
        Objects.requireNonNull(invalidationIndicator, "invalidationIndicator");
        Objects.requireNonNull(scenarioSet, "scenarioSet");
        Objects.requireNonNull(baseCaseChartPlan, "baseCaseChartPlan");
        Objects.requireNonNull(alternativeChartPlans, "alternativeChartPlans");

        SwingSnapshot snapshot = SwingSnapshot.from(swingMetadata);
        LatestAnalysis latest = LatestAnalysis.from(phaseIndicator, ratioIndicator, channelIndicator,
                confluenceIndicator, invalidationIndicator, endIndex);
        ScenarioSummary summary = ScenarioSummary.from(scenarioSet);
        ElliottTrendBias trendBias = scenarioSet.trendBias();
        Map<String, Double> scenarioProbabilities = computeScenarioProbabilities(scenarioSet);
        CalibrationResult calibrationResult = calibrateScenarioProbabilities(scenarioProbabilities, summary, trendBias);
        Map<String, Double> calibratedProbabilities = calibrationResult.calibratedProbabilities();
        ProbabilityCalibration probabilityCalibration = calibrationResult.calibration();
        OutlookGate outlookGate = OutlookGate.from(scenarioProbabilities, calibratedProbabilities, summary, trendBias);
        BaseCaseScenario baseCase = scenarioSet.base()
                .map(scenario -> BaseCaseScenario.from(scenario, scenarioProbabilities.getOrDefault(scenario.id(), 0.0),
                        calibratedProbabilities.getOrDefault(scenario.id(), 0.0)))
                .orElse(null);
        List<AlternativeScenario> alternatives = scenarioSet.alternatives()
                .stream()
                .map(scenario -> AlternativeScenario.from(scenario,
                        scenarioProbabilities.getOrDefault(scenario.id(), 0.0),
                        calibratedProbabilities.getOrDefault(scenario.id(), 0.0)))
                .toList();

        ChartWorkflow chartWorkflow = new ChartWorkflow();
        String baseCaseChartImage = baseCaseChartPlan.map(plan -> encodeChartAsBase64(chartWorkflow, plan))
                .orElse(null);
        List<String> alternativeChartImages = alternativeChartPlans.stream()
                .map(plan -> encodeChartAsBase64(chartWorkflow, plan))
                .toList();

        return new ElliottWaveAnalysisReport(degree, endIndex, snapshot, latest, summary, trendBias,
                probabilityCalibration, outlookGate, baseCase, alternatives, baseCaseChartImage,
                alternativeChartImages);
    }

    /**
     * 使用 Gson 将此分析结果序列化为 JSON 格式。
     * <p>
     * 默认情况下，为了控制 JSON 文件的大小，会排除图表图像数据。 使用 {@link #toJson(boolean)} 和 {@code true}
     * 来包含图表图像。
     *
     * @return 分析结果的 JSON 表示（不包括图表图像）
     */
    public String toJson() {
        return toJson(false);
    }

    /**
     * 使用 Gson 将此分析结果序列化为 JSON 格式。
     *
     * @param includeChartData 如果 {@code true}，则包含 Base64 编码的 PNG 图表图像；如果
     *                         {@code false}，则排除图表图像以减小 JSON 文件的大小
     * @return 分析结果的 JSON 表示
     */
    public String toJson(boolean includeChartData) {
        GsonBuilder builder = new GsonBuilder().setPrettyPrinting()
                .serializeNulls()
                .registerTypeAdapter(Double.class, NULLING_DOUBLE_ADAPTER)
                .registerTypeAdapter(Double.TYPE, NULLING_DOUBLE_ADAPTER);
        if (!includeChartData) {
            builder.setExclusionStrategies(new ExclusionStrategy() {
                @Override
                public boolean shouldSkipField(FieldAttributes f) {
                    return "baseCaseChartImage".equals(f.getName()) || "alternativeChartImages".equals(f.getName());
                }

                @Override
                public boolean shouldSkipClass(Class<?> clazz) {
                    return false;
                }
            });
        }
        Gson gson = builder.create();
        return gson.toJson(this);
    }

    /**
     * 捕捉当前检测到的波动状态的波动快照数据。
     *
     * @param valid  快照中是否包含每个交易日的有效价格
     * @param swings 所代表的波动次数
     * @param high   最高价被任何波动触及
     * @param low    任何波动触及的最低价
     */
    public record SwingSnapshot(boolean valid, int swings, double high, double low) {
        static SwingSnapshot from(ElliottSwingMetadata metadata) {
            return new SwingSnapshot(metadata.isValid(), metadata.size(), safeDoubleValue(metadata.highestPrice()),
                    safeDoubleValue(metadata.lowestPrice()));
        }
    }

    /**
     * 在评估指标上最新的分析结果。
     *
     * @param phase               当前艾略特阶段
     * @param impulseConfirmed    是否确认了冲浪波
     * @param correctiveConfirmed 是否确认了修正波
     * @param ratioType           比率关系类型（回弹/延伸）
     * @param ratioValue          测量比率值
     * @param channel             通道数据（如果无效则设为 null）
     * @param confluenceScore     交汇点得分
     * @param confluent           是否满足汇合阈值
     * @param invalidation        当前价格走势是否使波数计数无效
     */
    public record LatestAnalysis(ElliottPhase phase, boolean impulseConfirmed, boolean correctiveConfirmed,
            RatioType ratioType, double ratioValue, ChannelData channel, double confluenceScore, boolean confluent,
            boolean invalidation) {
        static LatestAnalysis from(ElliottPhaseIndicator phaseIndicator, ElliottRatioIndicator ratioIndicator,
                ElliottChannelIndicator channelIndicator, ElliottConfluenceIndicator confluenceIndicator,
                ElliottInvalidationIndicator invalidationIndicator, int endIndex) {
            ElliottPhase phase = phaseIndicator.getValue(endIndex);
            boolean impulseConfirmed = phaseIndicator.isImpulseConfirmed(endIndex);
            boolean correctiveConfirmed = phaseIndicator.isCorrectiveConfirmed(endIndex);

            ElliottRatio ratio = ratioIndicator.getValue(endIndex);
            RatioType ratioType = ratio != null ? ratio.type() : RatioType.NONE;
            double ratioValue = ratio != null ? safeDoubleValue(ratio.value()) : Double.NaN;

            ElliottChannel channel = channelIndicator.getValue(endIndex);
            ChannelData channelData = channel != null && channel.isValid() ? ChannelData.from(channel) : null;

            Num confluenceNum = confluenceIndicator.getValue(endIndex);
            double confluenceScore = safeDoubleValue(confluenceNum);
            boolean confluent = confluenceIndicator.isConfluent(endIndex);

            boolean invalidation = invalidationIndicator.getValue(endIndex);

            return new LatestAnalysis(phase, impulseConfirmed, correctiveConfirmed, ratioType, ratioValue, channelData,
                    confluenceScore, confluent, invalidation);
        }
    }

    /**
     * 通道边界数据
     *
     * @param valid  通道是否有效
     * @param upper  预期的阻力位
     * @param lower  预期支撑边界
     * @param median 上下限之间的算术中线
     */
    public record ChannelData(boolean valid, double upper, double lower, double median) {
        static ChannelData from(ElliottChannel channel) {
            return new ChannelData(channel.isValid(), safeDoubleValue(channel.upper()),
                    safeDoubleValue(channel.lower()), safeDoubleValue(channel.median()));
        }
    }

    /**
     * 所有情景下的情景总结。
     *
     * @param summary         描述场景分布的易于理解的描述性摘要
     * @param strongConsensus 是否存在强烈的共识（单一高置信度情景或较大的价差）
     * @param consensusPhase  如果所有高置信度场景都一致，则进入约定阶段；否则则不进入该阶段。
     */
    public record ScenarioSummary(String summary, boolean strongConsensus, ElliottPhase consensusPhase) {
        static ScenarioSummary from(ElliottScenarioSet scenarioSet) {
            return new ScenarioSummary(scenarioSet.summary(), scenarioSet.hasStrongConsensus(),
                    scenarioSet.consensus());
        }
    }

    /**
     * 描述如何为本次分析校准概率的元数据。
     *
     * @param profile      从滚动前推调优中获取的校准配置文件 ID
     * @param method       校准转换标识符
     * @param shrinkFactor 应用于居中场景概率的收缩因子
     */
    public record ProbabilityCalibration(String profile, String method, double shrinkFactor) {
        static ProbabilityCalibration from(double shrinkFactor) {
            final String profile = CALIBRATION_PROFILE + "|cfg="
                    + ElliottWaveWalkForwardProfiles.baselineConfig().configHash();
            return new ProbabilityCalibration(profile, CALIBRATION_METHOD, shrinkFactor);
        }
    }

    /**
     * 方向视图门的状态。
     *
     * <p>
     * 当情景概率过于集中或共识信号较弱时，将禁止定向发布。
     *
     * @param eligible                 是否可以发布方向性展望
     * @param outlookLabel             方向标签或 {@code NEUTRAL}
     * @param reason                   明确的决策解释
     * @param topScenarioProbability   顶级原始场景概率
     * @param calibratedTopProbability 最高校准场景概率
     * @param topTwoSpread             前 1 位与前 2 位原始概率之间的差距
     * @param topThreeSpread           前 1 位与前 3 位原始概率之间的差距
     * @param strongConsensus          是否存在强烈的情景共识
     * @param directionalConsensus     是否存在方向性共识
     * @param trendStrength            趋势偏见强度（0.0-1.0）
     */
    public record OutlookGate(boolean eligible, String outlookLabel, String reason, double topScenarioProbability,
            double calibratedTopProbability, double topTwoSpread, double topThreeSpread, boolean strongConsensus,
            boolean directionalConsensus, double trendStrength) {
        static OutlookGate from(Map<String, Double> rawProbabilities, Map<String, Double> calibratedProbabilities,
                ScenarioSummary summary, ElliottTrendBias trendBias) {
            if (rawProbabilities == null || rawProbabilities.isEmpty()) {
                return new OutlookGate(false, "NEUTRAL", "No scenarios available", Double.NaN, Double.NaN, Double.NaN,
                        Double.NaN, false, false, Double.NaN);
            }

            final List<Double> rawSorted = rawProbabilities.values()
                    .stream()
                    .filter(Double::isFinite)
                    .sorted((a, b) -> Double.compare(b, a))
                    .toList();
            final List<Double> calibratedSorted = calibratedProbabilities.values()
                    .stream()
                    .filter(Double::isFinite)
                    .sorted((a, b) -> Double.compare(b, a))
                    .toList();
            if (rawSorted.isEmpty()) {
                return new OutlookGate(false, "NEUTRAL", "Scenario probabilities were not finite", Double.NaN,
                        Double.NaN, Double.NaN, Double.NaN, false, false, Double.NaN);
            }

            final double top = rawSorted.get(0);
            final double topTwoSpread = rawSorted.size() > 1 ? top - rawSorted.get(1) : top;
            final double topThreeSpread = rawSorted.size() > 2 ? top - rawSorted.get(2) : topTwoSpread;
            final double calibratedTop = calibratedSorted.isEmpty() ? Double.NaN : calibratedSorted.get(0);

            final boolean strongConsensus = summary != null && summary.strongConsensus();
            final boolean directionalConsensus = trendBias != null && trendBias.consensus();
            final boolean knownTrend = trendBias != null && !trendBias.isUnknown() && !trendBias.isNeutral();
            final double trendStrength = trendBias == null ? Double.NaN : trendBias.strength();
            final boolean strongTrend = Double.isFinite(trendStrength) && trendStrength >= OUTLOOK_MIN_TREND_STRENGTH;
            final boolean topProbabilityPass = top >= OUTLOOK_MIN_TOP_PROBABILITY;
            final boolean spreadPass = topTwoSpread >= OUTLOOK_MIN_TOP_TWO_SPREAD
                    && topThreeSpread >= OUTLOOK_MIN_TOP_THREE_SPREAD;

            final boolean eligible = strongConsensus && directionalConsensus && knownTrend && strongTrend
                    && topProbabilityPass && spreadPass;
            final String label = eligible ? trendBias.direction().name() : "NEUTRAL";
            final String reason;
            if (eligible) {
                reason = "Directional outlook passed consensus and spread gates";
            } else if (!strongConsensus) {
                reason = "Strong scenario consensus not established";
            } else if (!directionalConsensus || !knownTrend) {
                reason = "Directional consensus is weak or trend is neutral";
            } else if (!strongTrend) {
                reason = "Trend strength is below baseline threshold";
            } else if (!topProbabilityPass) {
                reason = "Top scenario probability is below publication threshold";
            } else {
                reason = "Top scenarios are too close; low-conviction outlook";
            }

            return new OutlookGate(eligible, label, reason, top, calibratedTop, topTwoSpread, topThreeSpread,
                    strongConsensus, directionalConsensus, trendStrength);
        }
    }

    /**
     * 用于校准概率和校准元数据的内部结果容器。
     */
    private record CalibrationResult(Map<String, Double> calibratedProbabilities, ProbabilityCalibration calibration) {
    }

    /**
     * 基础情景的详细信息
     *
     * @param currentPhase          该情景为当前价格走势分配的阶段
     * @param type                  模式类型分类
     * @param overallConfidence     整体信心百分比（0-100）
     * @param scenarioProbability   原始场景概率比例（0.0-1.0）
     * @param calibratedProbability 滚动前推校准情景概率比（0.0-1.0）
     * @param confidenceLevel       置信度（高、中等或低）
     * @param fibonacciScore        斐波那契接近度得分百分比（0-100）
     * @param timeScore             时间比例得分百分比（0-100）
     * @param alternationScore      交替质量得分百分比（0-100）
     * @param channelScore          通道遵守分数以百分比表示（0-100）
     * @param completenessScore     结构完整性得分，以百分比表示（0-100）
     * @param primaryReason         对主要因素的描述易于理解。
     * @param weakestFactor         最弱的评分因素的描述
     * @param direction             趋势方向（牛市或熊市）
     * @param invalidationPrice     会使此计数无效的价格水平
     * @param primaryTarget         主要的斐波那契投影目标
     * @param swings                为构建波浪标签确定波段序列
     */
    public record BaseCaseScenario(ElliottPhase currentPhase, ScenarioType type, double overallConfidence,
            @JsonAdapter(ScenarioProbabilityAdapter.class) double scenarioProbability,
            @JsonAdapter(ScenarioProbabilityAdapter.class) double calibratedProbability, String confidenceLevel,
            double fibonacciScore, double timeScore, double alternationScore, double channelScore,
            double completenessScore, String primaryReason, String weakestFactor, String direction,
            double invalidationPrice, double primaryTarget, List<SwingData> swings) {
        public BaseCaseScenario {
            swings = copyOrEmpty(swings);
        }

        public List<SwingData> swings() {
            return List.copyOf(swings);
        }

        static BaseCaseScenario from(ElliottScenario scenario, double scenarioProbability,
                double calibratedProbability) {
            ElliottConfidence confidence = scenario.confidence();
            double overallConfidence = confidence.asPercentage();
            String confidenceLevel = confidence.isHighConfidence() ? "HIGH"
                    : confidence.isLowConfidence() ? "LOW" : "MEDIUM";

            double fibonacciScore = safeDoubleValue(confidence.fibonacciScore()) * 100.0;
            double timeScore = safeDoubleValue(confidence.timeProportionScore()) * 100.0;
            double alternationScore = safeDoubleValue(confidence.alternationScore()) * 100.0;
            double channelScore = safeDoubleValue(confidence.channelScore()) * 100.0;
            double completenessScore = safeDoubleValue(confidence.completenessScore()) * 100.0;

            String direction = scenario.isBullish() ? "BULLISH" : "BEARISH";
            double invalidationPrice = safeDoubleValue(scenario.invalidationPrice());
            double primaryTarget = safeDoubleValue(scenario.primaryTarget());

            List<SwingData> swings = scenario.swings().stream().map(SwingData::from).toList();

            return new BaseCaseScenario(scenario.currentPhase(), scenario.type(), overallConfidence,
                    scenarioProbability, calibratedProbability, confidenceLevel, fibonacciScore, timeScore,
                    alternationScore, channelScore, completenessScore, confidence.primaryReason(),
                    confidence.weakestFactor(), direction, invalidationPrice, primaryTarget, swings);
        }
    }

    /**
     * 替代情景详情。
     *
     * @param currentPhase          该情景为当前价格走势分配的阶段
     * @param type                  模式类型分类
     * @param confidencePercent     整体信心百分比（0-100）
     * @param scenarioProbability   原始场景概率比例（0.0-1.0）
     * @param calibratedProbability 滚动前推校准情景概率比（0.0-1.0）
     * @param swings                为构建波浪标签确定波段序列
     */
    public record AlternativeScenario(ElliottPhase currentPhase, ScenarioType type, double confidencePercent,
            @JsonAdapter(ScenarioProbabilityAdapter.class) double scenarioProbability,
            @JsonAdapter(ScenarioProbabilityAdapter.class) double calibratedProbability, List<SwingData> swings) {
        public AlternativeScenario {
            swings = copyOrEmpty(swings);
        }

        public List<SwingData> swings() {
            return List.copyOf(swings);
        }

        static AlternativeScenario from(ElliottScenario scenario, double scenarioProbability,
                double calibratedProbability) {
            List<SwingData> swings = scenario.swings().stream().map(SwingData::from).toList();
            return new AlternativeScenario(scenario.currentPhase(), scenario.type(),
                    scenario.confidence().asPercentage(), scenarioProbability, calibratedProbability, swings);
        }
    }

    /**
     * 用于构建波浪标签的波动数据。
     *
     * @param fromIndex 起始 K 线索引
     * @param toIndex   结束 K 线索引
     * @param fromPrice 起始价格
     * @param toPrice   结束价格
     * @param isRising  判断波动是否处于上升通道
     */
    public record SwingData(int fromIndex, int toIndex, double fromPrice, double toPrice, boolean isRising) {
        static SwingData from(ElliottSwing swing) {
            return new SwingData(swing.fromIndex(), swing.toIndex(), safeDoubleValue(swing.fromPrice()),
                    safeDoubleValue(swing.toPrice()), swing.isRising());
        }
    }

    /**
     * 通过应用自适应对比度来计算场景概率，然后根据重叠的共识因素（阶段、类型和方向）进行调整。
     *
     * @param scenarioSet 要评估的场景集
     * @return 根据场景 ID 确定的场景概率比率
     */
    static Map<String, Double> computeScenarioProbabilities(ElliottScenarioSet scenarioSet) {
        Objects.requireNonNull(scenarioSet, "scenarioSet");
        List<ElliottScenario> scenarios = scenarioSet.all();
        if (scenarios.isEmpty()) {
            return Map.of();
        }

        EnumMap<ElliottPhase, Integer> phaseCounts = new EnumMap<>(ElliottPhase.class);
        EnumMap<ScenarioType, Integer> typeCounts = new EnumMap<>(ScenarioType.class);
        double minConfidence = Double.POSITIVE_INFINITY;
        double maxConfidence = Double.NEGATIVE_INFINITY;
        int scenarioCount = scenarios.size();
        double[] confidenceScores = new double[scenarioCount];
        int knownPhaseCount = 0;
        int knownTypeCount = 0;
        int bullishCount = 0;
        int bearishCount = 0;
        int knownDirectionCount = 0;

        for (int i = 0; i < scenarioCount; i++) {
            ElliottScenario scenario = scenarios.get(i);
            ElliottPhase phase = scenario.currentPhase();
            if (phase != ElliottPhase.NONE) {
                phaseCounts.merge(phase, 1, Integer::sum);
                knownPhaseCount++;
            }

            ScenarioType type = scenario.type();
            if (type != ScenarioType.UNKNOWN) {
                typeCounts.merge(type, 1, Integer::sum);
                knownTypeCount++;
            }

            if (scenario.hasKnownDirection()) {
                knownDirectionCount++;
                if (scenario.isBullish()) {
                    bullishCount++;
                } else {
                    bearishCount++;
                }
            }

            double confidence = safeScoreValue(scenario.confidenceScore());
            confidenceScores[i] = confidence;
            minConfidence = Math.min(minConfidence, confidence);
            maxConfidence = Math.max(maxConfidence, confidence);
        }

        double[] baseWeights = new double[scenarioCount];
        double totalConfidence = 0.0;
        double contrastExponent = confidenceContrastExponent(minConfidence, maxConfidence, scenarioCount);
        for (int i = 0; i < scenarioCount; i++) {
            double confidence = confidenceScores[i];
            double contrasted = applyConfidenceContrast(confidence, contrastExponent);
            baseWeights[i] = contrasted;
            totalConfidence += contrasted;
        }
        if (totalConfidence > 0.0) {
            for (int i = 0; i < scenarioCount; i++) {
                baseWeights[i] /= totalConfidence;
            }
        } else {
            double equalWeight = 1.0 / scenarioCount;
            for (int i = 0; i < scenarioCount; i++) {
                baseWeights[i] = equalWeight;
            }
        }

        double[] overlapScores = new double[scenarioCount];
        double overlapTotal = 0.0;
        int overlapCount = 0;
        for (int i = 0; i < scenarioCount; i++) {
            ElliottScenario scenario = scenarios.get(i);
            double overlapScore = overlapScoreForScenario(scenario, phaseCounts, knownPhaseCount, typeCounts,
                    knownTypeCount, bullishCount, bearishCount, knownDirectionCount);
            overlapScores[i] = overlapScore;
            if (overlapScore > 0.0) {
                overlapTotal += overlapScore;
                overlapCount++;
            }
        }
        double averageOverlap = overlapCount > 0 ? overlapTotal / overlapCount : 0.0;

        double[] adjustedWeights = new double[scenarioCount];
        double adjustedTotal = 0.0;
        for (int i = 0; i < scenarioCount; i++) {
            double overlapScore = overlapScores[i];
            double multiplier = overlapScore > 0.0
                    ? 1.0 + (CONSENSUS_ADJUSTMENT_WEIGHT * (overlapScore - averageOverlap))
                    : 1.0;
            double adjustedWeight = baseWeights[i] * multiplier;
            adjustedWeights[i] = adjustedWeight;
            adjustedTotal += adjustedWeight;
        }

        Map<String, Double> probabilities = new HashMap<>();
        if (adjustedTotal <= 0.0) {
            double fallback = 1.0 / scenarioCount;
            for (ElliottScenario scenario : scenarios) {
                probabilities.put(scenario.id(), fallback);
            }
            return Map.copyOf(probabilities);
        }

        for (int i = 0; i < scenarioCount; i++) {
            ElliottScenario scenario = scenarios.get(i);
            double probability = adjustedWeights[i] / adjustedTotal;
            probabilities.put(scenario.id(), probability);
        }
        return Map.copyOf(probabilities);
    }

    /**
     * 采用滚动前推方法，结合居中收缩和重新归一化技术，进行滚动前推-informed 概率校准。
     *
     * <p>
     * 该变换将概率值缩小到均匀先验的范围内，从而减少过度自信的尾部现象，同时保留原始场景模型中的排序信号。
     */
    private static CalibrationResult calibrateScenarioProbabilities(Map<String, Double> rawProbabilities,
            ScenarioSummary summary, ElliottTrendBias trendBias) {
        if (rawProbabilities == null || rawProbabilities.isEmpty()) {
            ProbabilityCalibration calibration = ProbabilityCalibration.from(CALIBRATION_BASE_SHRINK_FACTOR);
            return new CalibrationResult(Map.of(), calibration);
        }

        Map<String, Double> normalizedRaw = normalizeProbabilityMap(rawProbabilities);
        if (normalizedRaw.isEmpty()) {
            ProbabilityCalibration calibration = ProbabilityCalibration.from(CALIBRATION_BASE_SHRINK_FACTOR);
            return new CalibrationResult(Map.of(), calibration);
        }

        double shrinkFactor = CALIBRATION_BASE_SHRINK_FACTOR;
        if (summary != null && summary.strongConsensus()) {
            shrinkFactor += CALIBRATION_STRONG_CONSENSUS_BONUS;
        }
        if (trendBias != null && trendBias.consensus()) {
            shrinkFactor += CALIBRATION_DIRECTIONAL_CONSENSUS_BONUS;
        }
        if (trendBias == null || trendBias.isUnknown() || trendBias.isNeutral()
                || !Double.isFinite(trendBias.strength()) || trendBias.strength() < OUTLOOK_MIN_TREND_STRENGTH) {
            shrinkFactor -= CALIBRATION_WEAK_TREND_PENALTY;
        }
        shrinkFactor = clamp(shrinkFactor, CALIBRATION_MIN_SHRINK_FACTOR, CALIBRATION_MAX_SHRINK_FACTOR);

        int scenarioCount = normalizedRaw.size();
        double uniformPrior = 1.0 / scenarioCount;
        Map<String, Double> centered = new LinkedHashMap<>();
        for (Map.Entry<String, Double> entry : normalizedRaw.entrySet()) {
            double raw = entry.getValue();
            double calibrated = uniformPrior + (shrinkFactor * (raw - uniformPrior));
            centered.put(entry.getKey(), Math.max(CALIBRATION_EPSILON, calibrated));
        }

        Map<String, Double> calibratedProbabilities = normalizeProbabilityMap(centered);
        ProbabilityCalibration calibration = ProbabilityCalibration.from(shrinkFactor);
        return new CalibrationResult(calibratedProbabilities, calibration);
    }

    private static double overlapScoreForScenario(ElliottScenario scenario, EnumMap<ElliottPhase, Integer> phaseCounts,
            int knownPhaseCount, EnumMap<ScenarioType, Integer> typeCounts, int knownTypeCount, int bullishCount,
            int bearishCount, int knownDirectionCount) {
        double weightedSum = 0.0;
        double weightTotal = 0.0;

        ElliottPhase phase = scenario.currentPhase();
        if (phase != ElliottPhase.NONE && knownPhaseCount > 0) {
            weightedSum += PHASE_OVERLAP_WEIGHT * (phaseCounts.getOrDefault(phase, 0) / (double) knownPhaseCount);
            weightTotal += PHASE_OVERLAP_WEIGHT;
        }

        ScenarioType type = scenario.type();
        if (type != ScenarioType.UNKNOWN && knownTypeCount > 0) {
            weightedSum += SCENARIO_TYPE_OVERLAP_WEIGHT * (typeCounts.getOrDefault(type, 0) / (double) knownTypeCount);
            weightTotal += SCENARIO_TYPE_OVERLAP_WEIGHT;
        }

        if (scenario.hasKnownDirection() && knownDirectionCount > 0) {
            double directionOverlap = scenario.isBullish() ? (double) bullishCount / knownDirectionCount
                    : (double) bearishCount / knownDirectionCount;
            weightedSum += DIRECTION_OVERLAP_WEIGHT * directionOverlap;
            weightTotal += DIRECTION_OVERLAP_WEIGHT;
        }

        if (weightTotal <= 0.0) {
            return 0.0;
        }

        return weightedSum / weightTotal;
    }

    private static double confidenceContrastExponent(double minConfidence, double maxConfidence, int scenarioCount) {
        if (scenarioCount <= 1) {
            return 1.0;
        }
        double spread = maxConfidence - minConfidence;
        if (spread <= 0.0) {
            return MAX_CONFIDENCE_CONTRAST_EXPONENT;
        }
        double normalizedSpread = Math.min(1.0, spread / CONFIDENCE_SPREAD_TARGET);
        return MIN_CONFIDENCE_CONTRAST_EXPONENT
                + (MAX_CONFIDENCE_CONTRAST_EXPONENT - MIN_CONFIDENCE_CONTRAST_EXPONENT) * (1.0 - normalizedSpread);
    }

    private static double applyConfidenceContrast(double confidence, double exponent) {
        if (confidence <= 0.0) {
            return 0.0;
        }
        if (exponent <= 1.0) {
            return confidence;
        }
        return Math.pow(confidence, exponent);
    }

    private static Map<String, Double> normalizeProbabilityMap(Map<String, Double> probabilities) {
        if (probabilities == null || probabilities.isEmpty()) {
            return Map.of();
        }
        Map<String, Double> finitePositive = new LinkedHashMap<>();
        double total = 0.0;
        for (Map.Entry<String, Double> entry : probabilities.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            Double raw = entry.getValue();
            if (raw == null || !Double.isFinite(raw)) {
                continue;
            }
            double sanitized = Math.max(0.0, raw.doubleValue());
            if (sanitized <= 0.0) {
                continue;
            }
            finitePositive.put(entry.getKey(), sanitized);
            total += sanitized;
        }
        if (finitePositive.isEmpty() || total <= CALIBRATION_EPSILON) {
            return Map.of();
        }

        Map<String, Double> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, Double> entry : finitePositive.entrySet()) {
            normalized.put(entry.getKey(), entry.getValue() / total);
        }
        return Map.copyOf(normalized);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * 将图表计划编码为 Base64 编码的 PNG 图像字符串。
     *
     * @param chartWorkflow 渲染的图表工作流
     * @param chartPlan     要编码的图表计划
     * @return Base64 编码的 PNG 图像字符串，如果编码失败则为空
     */
    private static String encodeChartAsBase64(ChartWorkflow chartWorkflow, ChartPlan chartPlan) {
        try {
            byte[] pngBytes = chartWorkflow.getChartAsByteArray(chartWorkflow.render(chartPlan));
            return Base64.getEncoder().encodeToString(pngBytes);
        } catch (Exception ex) {
            LOG.warn("Chart encoding failed for chart plan {}: {}", chartPlan, ex.getMessage(), ex);
            return null;
        }
    }

    /**
     * 将 Num 安全地转换为置信度得分，将无效值视为零。
     *
     * @param num 要转换的数值
     * @return 双精度值，如果为 null 或无效则输出 0.0
     */
    private static double safeScoreValue(Num num) {
        if (num == null || !Num.isValid(num)) {
            return 0.0;
        }
        return num.doubleValue();
    }

    private static double roundScenarioProbability(double value) {
        return BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_UP).doubleValue();
    }

    /**
     * 安全地将 Num 转换为 double，处理 null 和 NaN 情况。
     *
     * @param num 要转换的数值
     * @return 双精度值，如果为 null 或无效则输出 NaN
     */
    private static double safeDoubleValue(Num num) {
        if (num == null || !Num.isValid(num)) {
            return Double.NaN;
        }
        return num.doubleValue();
    }

    private static final class ScenarioProbabilityAdapter extends TypeAdapter<Double> {
        @Override
        public void write(JsonWriter out, Double value) throws IOException {
            if (value == null || value.isNaN() || value.isInfinite()) {
                out.nullValue();
                return;
            }
            out.value(roundScenarioProbability(value));
        }

        @Override
        public Double read(JsonReader in) throws IOException {
            if (in.peek() == JsonToken.NULL) {
                in.nextNull();
                return null;
            }
            return in.nextDouble();
        }
    }
}
