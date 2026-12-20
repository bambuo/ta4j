/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.supportresistance;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.RecentSwingIndicator;
import org.ta4j.core.indicators.RecentFractalSwingHighIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 绘制一个阻力趋势线，该线跨越可配置的波段高窗口。
 * <p>
 * 该指标选择了在窗口内确认的波段高点中，能够最大化得分函数的直线。
 * 评分因素包括：按权重排序的触底计数、极端锚点包含、最小化外部波动、接近波段价格，以及锚点的时效性。
 * 对触碰距离的容忍度可以配置（以百分比、绝对值或跳动大小表示）。 当前选定的部分可以通过 {@link #getCurrentSegment()}
 * 进行检索，用于图表绘制/诊断。
 * <p>
 * 除非使用 {@code causal = true}
 * 构建，否则该指标会采用末端锚定方式：窗口中的每个索引都会显示位于序列末端拟合的线条，因此早期的值会采用后来确认的波段高点，而所有值在 K
 * 线出现时都会发生变化。 在回测和信号生成中，使用
 * {@link #causal(RecentSwingIndicator, int)}，其每个索引的值仅根据该索引之前的 K 线数据进行拟合（参见
 * {@link AbstractTrendLineIndicator}）。
 *
 * @see <a href="https://www.investopedia.com/trading/trendlines/">Investopedia:
 *      趋势线</a>
 * @see <a href=
 *      "https://www.investopedia.com/terms/r/resistance.asp">Investopedia:
 *      阻力位</a>
 * @since 0.20
 */
public class TrendLineResistanceIndicator extends AbstractTrendLineIndicator {

    /**
     * 从某个任意指标构建阻力趋势线，该指标提供了由基础资产的高点检测器检测到的数值。
     *
     * @param indicator          提供候选 Swing-High 值的指标。
     * @param precedingLowerBars 必须严格低于 Swing High 的、紧接在前的 K 线数量
     * @param followingLowerBars 必须严格低于最高价波段幅度的、紧接其后的 K 线图数量
     * @param allowedEqualBars   在平稳上涨的高位平台中，最大可增加的 K 线数量
     * @param barCount           在选择趋势线的波段拐点时，用于回溯的 K 线数量
     * @since 0.20
     */
    public TrendLineResistanceIndicator(Indicator<Num> indicator, int precedingLowerBars, int followingLowerBars,
            int allowedEqualBars, int barCount) {
        this(indicator, precedingLowerBars, followingLowerBars, allowedEqualBars, barCount,
                ScoringWeights.defaultWeights());
    }

    /**
     * 从某个任意指标构建阻力趋势线，该指标提供了由基础资产的高点检测器检测到的数值。
     *
     * @param indicator          提供候选 Swing-High 值的指标。
     * @param precedingLowerBars 必须严格低于 Swing High 的、紧接在前的 K 线数量
     * @param followingLowerBars 必须严格低于最高价波段幅度的、紧接其后的 K 线图数量
     * @param allowedEqualBars   在平稳上涨的高位平台中，最大可增加的 K 线数量
     * @param barCount           在选择趋势线的波段拐点时，用于回溯的 K 线数量
     * @since 0.20
     */
    public TrendLineResistanceIndicator(Indicator<Num> indicator, int precedingLowerBars, int followingLowerBars,
            int allowedEqualBars, int barCount, ScoringWeights scoringWeights) {
        this(new RecentFractalSwingHighIndicator(indicator, precedingLowerBars, followingLowerBars, allowedEqualBars),
                precedingLowerBars, followingLowerBars, barCount, scoringWeights);
    }

    /**
     * 从某个任意指标构建阻力趋势线，该指标提供了由基础资产的高点检测器检测到的数值。
     *
     * @param indicator          提供候选 Swing-High 值的指标。
     * @param precedingLowerBars 必须严格低于 Swing High 的、紧接在前的 K 线数量
     * @param followingLowerBars 必须严格低于最高价波段幅度的、紧接其后的 K 线图数量
     * @param allowedEqualBars   在平稳上涨的高位平台中，最大可增加的 K 线数量
     * @since 0.20
     */
    public TrendLineResistanceIndicator(Indicator<Num> indicator, int precedingLowerBars, int followingLowerBars,
            int allowedEqualBars) {
        this(indicator, precedingLowerBars, followingLowerBars, allowedEqualBars, Integer.MAX_VALUE,
                ScoringWeights.defaultWeights());
    }

    /**
     * 使用自定义评分权重，从任意指标构建阻力趋势线，并采用系列中所有可用的 K 线数据。
     *
     * @param indicator          提供候选 Swing-High 值的指标。
     * @param precedingLowerBars 必须严格低于 Swing High 的、紧接在前的 K 线数量
     * @param followingLowerBars 必须严格低于最高价波段幅度的、紧接其后的 K 线图数量
     * @param allowedEqualBars   在平稳上涨的高位平台中，最大可增加的 K 线数量
     * @param scoringWeights     用于评估候选者的评分权重
     * @since 0.20
     */
    public TrendLineResistanceIndicator(Indicator<Num> indicator, int precedingLowerBars, int followingLowerBars,
            int allowedEqualBars, ScoringWeights scoringWeights) {
        this(indicator, precedingLowerBars, followingLowerBars, allowedEqualBars, Integer.MAX_VALUE, scoringWeights);
    }

    /**
     * 根据波段高指标的实现，构建阻力趋势线。
     *
     * @param recentSwingHighIndicator 要使用的 Swing-High 指标
     * @param precedingLowerBars       必须严格低于 Swing High 的、紧接在前的 K 线数量
     * @param followingLowerBars       必须严格低于最高价波段幅度的、紧接其后的 K 线图数量
     * @param barCount                 在选择趋势线的波段拐点时，用于回溯的 K 线数量
     * @since 0.20
     */
    public TrendLineResistanceIndicator(RecentSwingIndicator recentSwingHighIndicator, int precedingLowerBars,
            int followingLowerBars, int barCount, ScoringWeights scoringWeights) {
        super(recentSwingHighIndicator, barCount, TrendLineSide.RESISTANCE, scoringWeights);
    }

    /**
     * 构建了一个具有指定波段高点和 K 线参数的 TrendLineResistanceIndicator。
     *
     * @param recentSwingHighIndicator 识别近期波段高点的指标
     * @param precedingLowerBars       在确认趋势线之前，必须有多少根 K 线低于当前水平
     * @param followingLowerBars       在达到最高点之后，必须出现更多较低的 K 线，以确认趋势线。
     * @param barCount                 计算趋势线阻力时需要考虑的 K 线总数
     *
     * @since 0.20
     */
    public TrendLineResistanceIndicator(RecentSwingIndicator recentSwingHighIndicator, int precedingLowerBars,
            int followingLowerBars, int barCount) {
        this(recentSwingHighIndicator, precedingLowerBars, followingLowerBars, barCount,
                ScoringWeights.defaultWeights());
    }

    /**
     * 一种易于反序列化的构造方法，可以接受作为单独值的明确评分权重参数。
     *
     * @param swingHighIndicator     要使用的 Swing-High 指标
     * @param barCount               选择波段拐点时回溯的 K 线数量
     * @param touchCountWeight       波段拐点触碰次数权重
     * @param touchesExtremeWeight   极端点包含权重
     * @param outsideCountWeight     最小化外部波动的权重
     * @param averageDeviationWeight 用于最小化平均偏差的权重
     * @param anchorRecencyWeight    锚点最近性的权重
     * @since 0.20
     */
    public TrendLineResistanceIndicator(RecentSwingIndicator swingHighIndicator, int barCount, double touchCountWeight,
            double touchesExtremeWeight, double outsideCountWeight, double averageDeviationWeight,
            double anchorRecencyWeight) {
        super(swingHighIndicator, barCount, TrendLineSide.RESISTANCE, touchCountWeight, touchesExtremeWeight,
                outsideCountWeight, averageDeviationWeight, anchorRecencyWeight, ToleranceSettings.defaultSettings(),
                DEFAULT_MAX_SWING_POINTS_FOR_TRENDLINE, DEFAULT_MAX_CANDIDATE_PAIRS);
    }

    /**
     * 一个易于反序列化的构造方法，可以接受明确的评分权重、容忍度设置以及搜索上限。
     *
     * @param swingHighIndicator         要使用的 Swing-High 指标
     * @param barCount                   选择波段拐点时回溯的 K 线数量
     * @param touchCountWeight           波段拐点触碰次数权重
     * @param touchesExtremeWeight       极端点包含权重
     * @param outsideCountWeight         最小化外部波动的权重
     * @param averageDeviationWeight     用于最小化平均偏差的权重
     * @param anchorRecencyWeight        锚点最近性的权重
     * @param toleranceSettings          触摸检测的容忍度设置
     * @param maxSwingPointsForTrendline 需要考虑的最大波段拐点数。
     * @param maxCandidatePairs          需要评估的候选对的最大数量
     * @since 0.20
     */
    public TrendLineResistanceIndicator(RecentSwingIndicator swingHighIndicator, int barCount, double touchCountWeight,
            double touchesExtremeWeight, double outsideCountWeight, double averageDeviationWeight,
            double anchorRecencyWeight, ToleranceSettings toleranceSettings, int maxSwingPointsForTrendline,
            int maxCandidatePairs) {
        super(swingHighIndicator, barCount, TrendLineSide.RESISTANCE, touchCountWeight, touchesExtremeWeight,
                outsideCountWeight, averageDeviationWeight, anchorRecencyWeight, toleranceSettings,
                maxSwingPointsForTrendline, maxCandidatePairs);
    }

    /**
     * 一个易于反序列化的构造方法，可以接受以字符串/原语表示的显式评分权重和容忍度参数。
     *
     * @param swingHighIndicator     要使用的 Swing-High 指标
     * @param barCount               选择波段拐点时回溯的 K 线数量
     * @param touchCountWeight       波段拐点触碰次数权重
     * @param touchesExtremeWeight   极端点包含权重
     * @param outsideCountWeight     最小化外部波动的权重
     * @param averageDeviationWeight 用于最小化平均偏差的权重
     * @param anchorRecencyWeight    锚点最近性的权重
     * @param toleranceMode          容差模式为字符串（百分比、绝对值或 TICK_SIZE）
     * @param toleranceValue         容差值
     * @param toleranceMinimum       最低绝对容差
     * @since 0.20
     */
    public TrendLineResistanceIndicator(RecentSwingIndicator swingHighIndicator, int barCount, double touchCountWeight,
            double touchesExtremeWeight, double outsideCountWeight, double averageDeviationWeight,
            double anchorRecencyWeight, String toleranceMode, double toleranceValue, double toleranceMinimum) {
        super(swingHighIndicator, barCount, TrendLineSide.RESISTANCE, touchCountWeight, touchesExtremeWeight,
                outsideCountWeight, averageDeviationWeight, anchorRecencyWeight,
                ToleranceSettings.from(toleranceMode, toleranceValue, toleranceMinimum),
                DEFAULT_MAX_SWING_POINTS_FOR_TRENDLINE, DEFAULT_MAX_CANDIDATE_PAIRS);
    }

    /**
     * 一个易于反序列化的构造方法，可以接受以字符串/原语形式表示的评分权重、容忍度参数和搜索上限。
     *
     * @param swingHighIndicator         要使用的 Swing-High 指标
     * @param barCount                   选择波段拐点时回溯的 K 线数量
     * @param touchCountWeight           波段拐点触碰次数权重
     * @param touchesExtremeWeight       极端点包含权重
     * @param outsideCountWeight         最小化外部波动的权重
     * @param averageDeviationWeight     用于最小化平均偏差的权重
     * @param anchorRecencyWeight        锚点最近性的权重
     * @param toleranceMode              容差模式为字符串（百分比、绝对值或 TICK_SIZE）
     * @param toleranceValue             容差值
     * @param toleranceMinimum           最低绝对容差
     * @param maxSwingPointsForTrendline 需要考虑的最大波段拐点数。
     * @param maxCandidatePairs          需要评估的候选对的最大数量
     * @since 0.23.1
     */
    public TrendLineResistanceIndicator(RecentSwingIndicator swingHighIndicator, int barCount, double touchCountWeight,
            double touchesExtremeWeight, double outsideCountWeight, double averageDeviationWeight,
            double anchorRecencyWeight, String toleranceMode, double toleranceValue, double toleranceMinimum,
            int maxSwingPointsForTrendline, int maxCandidatePairs) {
        super(swingHighIndicator, barCount, TrendLineSide.RESISTANCE, touchCountWeight, touchesExtremeWeight,
                outsideCountWeight, averageDeviationWeight, anchorRecencyWeight,
                ToleranceSettings.from(toleranceMode, toleranceValue, toleranceMinimum), maxSwingPointsForTrendline,
                maxCandidatePairs);
    }

    /**
     * 一个易于反序列化的构造方法，可以接受以字符串/原语表示的显式评分权重、容忍度参数和搜索上限，并选择末端锚定或因果评估方式。
     *
     * @param swingHighIndicator         要使用的 Swing-High 指标
     * @param barCount                   选择波段拐点时回溯的 K 线数量
     * @param touchCountWeight           波段拐点触碰次数权重
     * @param touchesExtremeWeight       极端点包含权重
     * @param outsideCountWeight         最小化外部波动的权重
     * @param averageDeviationWeight     用于最小化平均偏差的权重
     * @param anchorRecencyWeight        锚点最近性的权重
     * @param toleranceMode              容差模式为字符串（百分比、绝对值或 TICK_SIZE）
     * @param toleranceValue             容差值
     * @param toleranceMinimum           最低绝对容差
     * @param maxSwingPointsForTrendline 需要考虑的最大波段拐点数。
     * @param maxCandidatePairs          需要评估的候选对的最大数量
     * @param causal                     {@code true}：仅适用于从 K 线到该索引的所有索引
     * @since 0.29.1
     */
    public TrendLineResistanceIndicator(RecentSwingIndicator swingHighIndicator, int barCount, double touchCountWeight,
            double touchesExtremeWeight, double outsideCountWeight, double averageDeviationWeight,
            double anchorRecencyWeight, String toleranceMode, double toleranceValue, double toleranceMinimum,
            int maxSwingPointsForTrendline, int maxCandidatePairs, boolean causal) {
        super(swingHighIndicator, barCount, TrendLineSide.RESISTANCE, touchCountWeight, touchesExtremeWeight,
                outsideCountWeight, averageDeviationWeight, anchorRecencyWeight,
                ToleranceSettings.from(toleranceMode, toleranceValue, toleranceMinimum), maxSwingPointsForTrendline,
                maxCandidatePairs, causal);
    }

    /**
     * 构建具有默认评分权重、容忍度和搜索上限的因果抵抗趋势线。每个索引的值是从 {@code barCount} 根 K
     * 线中拟合出的线，从确认后的波段高点开始，一直延续到该索引，因此当后续 K 线出现时，该值不会发生变化，除非有一个有界序列移除了它原本所在的 K 线。
     *
     * @param swingHighIndicator 要使用的 Swing-High 指标
     * @param barCount           每个索引的回溯窗口中的 K 线数量
     * @return 因果阻力趋势线
     * @since 0.29.1
     */
    public static TrendLineResistanceIndicator causal(RecentSwingIndicator swingHighIndicator, int barCount) {
        final ScoringWeights weights = ScoringWeights.defaultWeights();
        final ToleranceSettings tolerance = ToleranceSettings.defaultSettings();
        return new TrendLineResistanceIndicator(swingHighIndicator, barCount, weights.touchCountWeight,
                weights.touchesExtremeWeight, weights.outsideCountWeight, weights.averageDeviationWeight,
                weights.anchorRecencyWeight, tolerance.mode.name(), tolerance.value, tolerance.minimumAbsolute,
                DEFAULT_MAX_SWING_POINTS_FOR_TRENDLINE, DEFAULT_MAX_CANDIDATE_PAIRS, true);
    }

    /**
     * 根据波段高指标的实现，构建阻力趋势线。
     *
     * @param recentSwingHighIndicator 要使用的 Swing-High 指标
     * @param precedingLowerBars       必须严格低于 Swing High 的、紧接在前的 K 线数量
     * @param followingLowerBars       必须严格低于最高价波段幅度的、紧接其后的 K 线图数量
     * @since 0.20
     */
    public TrendLineResistanceIndicator(RecentSwingIndicator recentSwingHighIndicator, int precedingLowerBars,
            int followingLowerBars) {
        this(recentSwingHighIndicator, precedingLowerBars, followingLowerBars, Integer.MAX_VALUE);
    }

    /**
     * 通过使用对称的回溯窗口和展望窗口，分析每根 K 线的最高价，从而构建一条抵抗趋势线。
     *
     * @param series               要分析的系列
     * @param surroundingLowerBars 每一侧的 K 线数量必须严格低于波段高点
     * @param barCount             在选择趋势线的波段拐点时，用于回溯的 K 线数量
     * @since 0.20
     */
    /**
     * 通过使用对称的回溯窗口和回溯窗口，结合自定义的评分权重，分析每根 K 线的最高价，从而构建出抵抗趋势线。
     *
     * @param series               要分析的系列
     * @param surroundingLowerBars 每一侧的 K 线数量必须严格低于波段高点
     * @param barCount             在选择趋势线的波段拐点时，用于回溯的 K 线数量
     * @param scoringWeights       用于评估候选者的评分权重
     * @since 0.20
     */
    public TrendLineResistanceIndicator(BarSeries series, int surroundingLowerBars, int barCount,
            ScoringWeights scoringWeights) {
        this(new HighPriceIndicator(series), surroundingLowerBars, surroundingLowerBars, 0, barCount, scoringWeights);
    }

    public TrendLineResistanceIndicator(BarSeries series, int surroundingLowerBars, int barCount) {
        this(series, surroundingLowerBars, barCount, ScoringWeights.defaultWeights());
    }

    /**
     * 通过使用对称的回溯窗口和展望窗口，分析每根 K 线的最高价，从而构建一条抵抗趋势线。
     *
     * @param series               要分析的系列
     * @param surroundingLowerBars 每一侧的 K 线数量必须严格低于波段高点
     * @since 0.20
     */
    public TrendLineResistanceIndicator(BarSeries series, int surroundingLowerBars) {
        this(series, surroundingLowerBars, Integer.MAX_VALUE, ScoringWeights.defaultWeights());
    }

    /**
     * 构建使用默认的三根 K 线对称窗口的阻力趋势线。
     *
     * @param series 要分析的系列
     * @since 0.20
     */
    public TrendLineResistanceIndicator(BarSeries series) {
        this(series, 3, Integer.MAX_VALUE, ScoringWeights.defaultWeights());
    }
}
