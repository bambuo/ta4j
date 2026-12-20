/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.research;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.research.ParameterResearch;
import org.ta4j.core.research.ParameterResearch.ObjectiveEvaluation;
import org.ta4j.core.research.ParameterResearch.ParameterResearchReport;
import org.ta4j.core.research.ParameterResearch.RankedCandidate;
import org.ta4j.core.research.ParameterResearch.ResearchWindow;
import org.ta4j.core.research.ParameterResearch.SearchPlan;

import ta4jexamples.datasources.CsvFileBarSeriesDataSource;

/**
 * 关于一个相关目标的参数研究工作流示例。
 *
 * <p>
 * 这个示例调整了动量零交叉信号的回顾时间，使其事件最好与短期趋势事件同步（在接下来的 {@value #FORECAST_BARS} 根 K
 * 线中，收盘价至少上涨 {@value #RISE_THRESHOLD_PERCENT}%）。候选指标通过
 * {@link EventSynchronizationIndicator} 终端窗口的F1
 * 功能进行评分，然后筛选出最佳训练指标，并在保留窗口中重新进行评分。
 * </p>
 *
 * <p>
 * 每个指标都是仅基于评估窗口构建的，因此训练得分中不会显示保留的 K 线；切换引擎在 {@link #main(String[])} 中是一个在
 * {@code SearchPlan.grid(...)}、{@code SearchPlan.genetic(...)} 和
 * {@code SearchPlan.particleSwarm(...)} 之间的单线变化。
 * </p>
 *
 * <p>
 * 由于 Maven {@code exec:java} 工作流会反射调用 class 和 {@link #main(String[])}，因此它们会保持在
 * {@code public} 状态。
 * </p>
 */
public class RelationshipObjectiveSearchExample {

    private static final Logger LOG = LogManager.getLogger(RelationshipObjectiveSearchExample.class);
    private static final String LOOKBACK = "lookback";
    private static final String F1 = "F1";
    private static final String PRECISION = "Precision";
    private static final String RECALL = "Recall";
    // 封装级别，以便回归测试能够验证同步评估的语义。
    static final int FORECAST_BARS = 5;
    private static final double RISE_THRESHOLD_PERCENT = 1.5;
    static final int SYNC_WINDOW_BARS = 120;
    static final int TOLERANCE_BARS = 2;
    private static final int DEFAULT_VALIDATION_BARS = 63;
    private static final int DEFAULT_TOP_CANDIDATES = 3;

    public static void main(String[] args) {
        BarSeries series = CsvFileBarSeriesDataSource.loadSeriesFromFile();
        // 29 个回顾候选项 + topK(3)保留名额。
        ParameterResearchReport report = runRelationshipResearch(series, SearchPlan.grid(29 + DEFAULT_TOP_CANDIDATES),
                DEFAULT_VALIDATION_BARS);

        LOG.info(System.lineSeparator() + formatResearchNarrative(report, DEFAULT_TOP_CANDIDATES));
    }

    /**
     * 运行动量/反弹同步参数研究工作流。搜索计划包括单一引擎切换：穷尽式 {@code SearchPlan.grid(32)}、种子式
     * {@code SearchPlan.genetic(29, 42L)} 或种子式
     * {@code SearchPlan.particleSwarm(29, 42L)}。网格预算涵盖了完整的 29 个回顾空间，以及
     * topK(3)的保留区域。
     *
     * @param series         完整系列
     * @param plan           搜索引擎与评估预算
     * @param validationBars 为验证而保留的最终 K 线
     * @return 结构化研究报告
     */
    static ParameterResearchReport runRelationshipResearch(BarSeries series, SearchPlan plan, int validationBars) {
        Objects.requireNonNull(series, "series cannot be null");
        Objects.requireNonNull(plan, "plan cannot be null");
        return ParameterResearch.builder(series)
                .integer(LOOKBACK, 2, 30)
                .candidate(
                        (window, parameters) -> momentumCrossUpEvents(window.series(), parameters.intValue(LOOKBACK)))
                .maximize(RelationshipObjectiveSearchExample::scoreSynchronization)
                .search(plan)
                .holdoutBarCount(validationBars)
                .topK(DEFAULT_TOP_CANDIDATES)
                .run();
    }

    /**
     * 为一个评估窗口构建零交叉上升的动量事件。
     *
     * @param series   窗口序列（不包括完整的数据集）
     * @param lookback 以 K 线表示的动量回查
     * @return 在那些动量超过 {@code lookback} 根 K 线且超过零点的 K 线中，该事件指标为 true
     */
    static Indicator<Boolean> momentumCrossUpEvents(BarSeries series, int lookback) {
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        int begin = series.getBeginIndex();
        int end = series.getEndIndex();
        int barCount = end - begin + 1;
        // 以有限的局部偏移量进行迭代：在整数 MAX_VALUE 处出现终端 K 线时，包含性索引++循环会导致索引为负数，并读取无效的 K 线。
        Boolean[] events = new Boolean[barCount];
        for (int localIndex = 0; localIndex < barCount; localIndex++) {
            int index = begin + localIndex;
            if (localIndex - lookback - 1 < 0) {
                events[localIndex] = false;
                continue;
            }
            Num momentum = close.getValue(index).minus(close.getValue(index - lookback));
            Num previousMomentum = close.getValue(index - 1).minus(close.getValue(index - lookback - 1));
            events[localIndex] = momentum.isPositive() && !previousMomentum.isPositive();
        }
        return new BeginTranslatedBooleanIndicator(series, events, begin);
    }

    /**
     * 将预测的事件流与同一窗口中的上涨事件进行对比。参考数据仅读取该窗口的数据，因此没有持仓信息泄露到训练评分中。最终的
     * {@value #FORECAST_BARS} 根 K 线无法被标记，因此两条数据流仅通过最后一条可评估的 K 线进行评估，同步窗口的大小由可评估的 K
     * 线数量决定。
     */
    static ObjectiveEvaluation scoreSynchronization(Indicator<Boolean> predicted, ResearchWindow window) {
        BarSeries series = window.series();
        Indicator<Boolean> reference = rallyAheadEvents(series);
        int evaluableEndIndex = series.getEndIndex() - FORECAST_BARS;
        int evaluableBarCount = evaluableEndIndex - series.getBeginIndex() + 1;
        if (evaluableBarCount <= 0) {
            return ObjectiveEvaluation.failed("window too short to evaluate event synchronization");
        }
        int syncWindowBars = Math.min(SYNC_WINDOW_BARS, evaluableBarCount);
        EventSynchronizationIndicator synchronization = new EventSynchronizationIndicator(predicted, reference,
                syncWindowBars, TOLERANCE_BARS);
        EventSynchronizationIndicator.Result result = synchronization.getResult(evaluableEndIndex);
        Num f1Score = result.f1Score();
        if (!Num.isFinite(f1Score)) {
            return ObjectiveEvaluation.failed("no events in the evaluation window");
        }
        // 单边事件流会导致精确度或召回率不是有限的：
        // 仅发布有限的诊断结果，因此没有 NaN 指标的零-F1 候选项仍然具有排名资格。
        Map<String, Num> metrics = new LinkedHashMap<>();
        if (Num.isFinite(result.precision())) {
            metrics.put(PRECISION, result.precision());
        }
        if (Num.isFinite(result.recall())) {
            metrics.put(RECALL, result.recall());
        }
        return ObjectiveEvaluation.of(f1Score, metrics);
    }

    static Indicator<Boolean> rallyAheadEvents(BarSeries series) {
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        int begin = series.getBeginIndex();
        int end = series.getEndIndex();
        double threshold = RISE_THRESHOLD_PERCENT / 100.0;
        int barCount = end - begin + 1;
        // 有限局部偏移循环：参见 momentumCrossUpEvents。
        Boolean[] events = new Boolean[barCount];
        for (int localIndex = 0; localIndex < barCount; localIndex++) {
            int index = begin + localIndex;
            events[localIndex] = localIndex + FORECAST_BARS <= barCount - 1 && close.getValue(index + FORECAST_BARS)
                    .minus(close.getValue(index))
                    .dividedBy(close.getValue(index))
                    .doubleValue() > threshold;
        }
        return new BeginTranslatedBooleanIndicator(series, events, begin);
    }

    /**
     * 将布尔值固定为与窗口的开始索引对齐的状态。绝对序列索引在读取时会被转换为本地数组的相应位置。
     */
    private static final class BeginTranslatedBooleanIndicator extends AbstractIndicator<Boolean> {
        private final Boolean[] values;
        private final int begin;

        BeginTranslatedBooleanIndicator(BarSeries series, Boolean[] values, int begin) {
            super(series);
            this.values = values;
            this.begin = begin;
        }

        @Override
        public Boolean getValue(int index) {
            return values[index - begin];
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    static String formatResearchNarrative(ParameterResearchReport report, int maxRows) {
        Objects.requireNonNull(report, "report cannot be null");
        StringBuilder builder = new StringBuilder();
        builder.append("Momentum/rally synchronization parameter research")
                .append(System.lineSeparator())
                .append("Candidate space: ")
                .append(report.counts().proposed())
                .append(" proposals, ")
                .append(report.counts().rejected())
                .append(" rejected, ")
                .append(report.counts().attempted())
                .append(" evaluated (")
                .append(report.terminationReason())
                .append(")")
                .append(System.lineSeparator())
                .append("Training top candidates:")
                .append(System.lineSeparator());
        appendRows(builder, report.trainingLeaderboard(), true, maxRows);
        builder.append("Validation top candidates:").append(System.lineSeparator());
        appendRows(builder, report.holdoutLeaderboard(), false, maxRows);
        builder.append("Takeaway: ").append(holdoutTakeaway(report));
        return builder.toString();
    }

    private static void appendRows(StringBuilder builder, List<RankedCandidate> leaderboard, boolean training,
            int maxRows) {
        if (leaderboard.isEmpty()) {
            builder.append("  (none)").append(System.lineSeparator());
            return;
        }
        int rows = Math.min(maxRows, leaderboard.size());
        for (int i = 0; i < rows; i++) {
            RankedCandidate candidate = leaderboard.get(i);
            Num score = training ? candidate.trainingScore() : candidate.holdoutScore();
            Map<String, Num> metrics = training ? candidate.trainingMetrics() : candidate.holdoutMetrics();
            builder.append("  #")
                    .append(i + 1)
                    .append(" ")
                    .append(candidate.candidateId())
                    .append(" ")
                    .append(F1)
                    .append("=")
                    .append(score)
                    .append(" ")
                    .append(PRECISION)
                    .append("=")
                    .append(Objects.toString(metrics.get(PRECISION), "undefined"))
                    .append(" ")
                    .append(RECALL)
                    .append("=")
                    .append(Objects.toString(metrics.get(RECALL), "undefined"))
                    .append(System.lineSeparator());
        }
    }

    private static String holdoutTakeaway(ParameterResearchReport report) {
        if (report.trainingLeaderboard().isEmpty()) {
            return "No valid training candidates were produced; inspect the failed evaluations before trusting this "
                    + "run.";
        }
        if (report.holdoutLeaderboard().isEmpty()) {
            return "No holdout scores were produced; increase validationBars before trusting the selection.";
        }

        RankedCandidate selected = report.trainingLeaderboard().getFirst();
        RankedCandidate holdoutWinner = report.holdoutLeaderboard().getFirst();
        RankedCandidate selectedOnHoldout = null;
        for (RankedCandidate candidate : report.holdoutLeaderboard()) {
            if (candidate.candidateId().equals(selected.candidateId())) {
                selectedOnHoldout = candidate;
                break;
            }
        }
        if (selectedOnHoldout == null) {
            return "The selected training candidate did not rank on the holdout; inspect failed evaluations before "
                    + "promoting a lookback.";
        }
        if (holdoutWinner.candidateId().equals(selected.candidateId())) {
            return "The selected training lookback also led the holdout window (" + selected.candidateId()
                    + "), so this run shows stable in-sample and out-of-sample synchronization.";
        }
        return "The selected training lookback ranked #" + selectedOnHoldout.holdoutRank() + " on holdout; the "
                + "holdout winner was " + holdoutWinner.candidateId()
                + ". Treat the training winner as a candidate for more validation, not a finished signal.";
    }
}
