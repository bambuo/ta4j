/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Strategy;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;
import org.ta4j.core.reports.TradingStatement;
import org.ta4j.core.walkforward.WalkForwardConfig;
import org.ta4j.core.walkforward.WalkForwardRunResult;
import org.ta4j.core.walkforward.WalkForwardRuntimeReport;
import org.ta4j.core.walkforward.WalkForwardSplit;

/**
 * 为一项策略输出滚动前推执行结果。
 *
 * @param barSeries     用于执行的系列窗口的不可变、保持偏移量的快照
 * @param strategy      评估策略
 * @param config        滚动前推配置
 * @param folds         fold 级别的执行结果
 * @param runtimeReport 跨轮次的总运行时间报告
 * @param foldFailures  运行期间遇到的每次开单执行失败次数； 在 {@code folds} 中，健康的组合仍然具有完全的代表性
 * @since 0.22.4
 */
public record StrategyWalkForwardExecutionResult(BarSeries barSeries, Strategy strategy, WalkForwardConfig config,
        List<FoldResult> folds, WalkForwardRuntimeReport runtimeReport,
        List<WalkForwardRunResult.FoldFailure> foldFailures)
        implements
            TradingStatementExecutionResult<WalkForwardRuntimeReport> {

    /**
     * 创建了一个无记录失败验证的结果。
     *
     * @param barSeries     用于执行的系列数据；其保留的窗口在存储之前会被复制到一个不可更改、具有偏移量保持功能的快照中
     * @param strategy      评估策略
     * @param config        滚动前推配置
     * @param folds         fold 级别的执行结果
     * @param runtimeReport 跨轮次的总运行时间报告
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult(BarSeries barSeries, Strategy strategy, WalkForwardConfig config,
            List<FoldResult> folds, WalkForwardRuntimeReport runtimeReport) {
        this(barSeries, strategy, config, folds, runtimeReport, List.of());
    }

    /**
     * 生成经过验证的结果
     *
     * @param barSeries     用于执行的系列数据；其保留的窗口在存储之前会被复制到一个不可更改、具有偏移量保持功能的快照中
     * @param strategy      评估策略
     * @param config        滚动前推配置
     * @param folds         fold 级别的执行结果
     * @param runtimeReport 跨轮次的总运行时间报告
     * @param foldFailures  运行期间遇到的每折执行失败次数
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult {
        barSeries = BacktestExecutionResult.snapshot(Objects.requireNonNull(barSeries, "barSeries must not be null"));
        strategy = StrategySnapshots.copy(strategy);
        config = Objects.requireNonNull(config, "config");
        folds = List.copyOf(Objects.requireNonNull(folds, "folds"));
        runtimeReport = Objects.requireNonNull(runtimeReport, "runtimeReport");
        foldFailures = foldFailures == null ? List.of() : List.copyOf(foldFailures);
    }

    /**
     * 返回由该结果所拥有的、不可修改且保留偏移量的序列快照。
     *
     * @return 为此次执行而捕获的不可更改的系列快照
     */
    @Override
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "Returns the immutable, offset-preserving series snapshot owned by this result.")
    public BarSeries barSeries() {
        return barSeries;
    }

    @Override
    public Strategy strategy() {
        return StrategySnapshots.copy(strategy);
    }

    /**
     * @return 可选的等待期执行结果
     * @since 0.22.4
     */
    public Optional<FoldResult> holdoutFold() {
        return folds.stream().filter(fold -> fold.split().holdout()).findFirst();
    }

    /**
     * @return 除留出折以外的所有折
     * @since 0.22.4
     */
    public List<FoldResult> inSampleFolds() {
        return folds.stream().filter(fold -> !fold.split().holdout()).toList();
    }

    /**
     * @return 所有留出折
     * @since 0.22.4
     */
    public List<FoldResult> outOfSampleFolds() {
        return folds.stream().filter(fold -> fold.split().holdout()).toList();
    }

    /**
     * @return 按执行顺序排列的交易报告
     * @since 0.22.4
     */
    @Override
    public List<TradingStatement> tradingStatements() {
        return folds.stream().map(FoldResult::tradingStatement).toList();
    }

    /**
     * @return 按执行顺序整理交易记录
     * @since 0.22.4
     */
    @Override
    public List<TradingRecord> tradingRecords() {
        return TradingStatementExecutionResult.super.tradingRecords();
    }

    /**
     * 为每个交易记录评估一个分析指标
     *
     * @param criterion 分析指标
     * @return 按各折执行顺序排列的分析指标值
     * @since 0.22.4
     */
    @Override
    public List<Num> criterionValues(AnalysisCriterion criterion) {
        return TradingStatementExecutionResult.super.criterionValues(criterion);
    }

    /**
     * 在每个样本内折上计算一个分析指标。
     *
     * @param criterion 分析指标
     * @return 按各折执行顺序排列的分析指标值
     * @since 0.22.4
     */
    public List<Num> inSampleCriterionValues(AnalysisCriterion criterion) {
        return criterionValuesFor(criterion, inSampleFolds());
    }

    /**
     * 针对每个样本外周期，评估一个分析指标。
     *
     * @param criterion 分析指标
     * @return 按各折执行顺序排列的分析指标值
     * @since 0.22.4
     */
    public List<Num> outOfSampleCriterionValues(AnalysisCriterion criterion) {
        return criterionValuesFor(criterion, outOfSampleFolds());
    }

    /**
     * 若存在留出折，则在该折上计算一个分析指标。
     *
     * @param criterion 分析指标
     * @return 保留策略组合的可选指标值
     * @since 0.22.4
     */
    public Optional<Num> holdoutCriterionValue(AnalysisCriterion criterion) {
        Objects.requireNonNull(criterion, "criterion");
        return holdoutFold().map(fold -> criterion.calculate(barSeries, fold.tradingRecord()));
    }

    /**
     * 评估一个分析指标，并返回以 fold id 为键的值。
     *
     * @param criterion 分析指标
     * @return 从折 ID 到分析指标值的有序映射
     * @since 0.22.4
     */
    public Map<String, Num> criterionValuesByFold(AnalysisCriterion criterion) {
        Objects.requireNonNull(criterion, "criterion");
        Map<String, Num> values = new LinkedHashMap<>();
        for (FoldResult fold : folds) {
            values.put(fold.split().foldId(), criterion.calculate(barSeries, fold.tradingRecord()));
        }
        return Collections.unmodifiableMap(values);
    }

    private List<Num> criterionValuesFor(AnalysisCriterion criterion, List<FoldResult> selectedFolds) {
        Objects.requireNonNull(criterion, "criterion");
        return selectedFolds.stream().map(fold -> criterion.calculate(barSeries, fold.tradingRecord())).toList();
    }

    /**
     * 滚动前推测试中单折的执行结果。
     *
     * @param split            该折的边界元数据
     * @param tradingRecord    为该测试窗口生成交易记录
     * @param tradingStatement 为该折的测试窗口生成的交易报告
     * @param runtime          该折的运行时长
     * @since 0.22.4
     */
    public record FoldResult(WalkForwardSplit split, TradingRecord tradingRecord, TradingStatement tradingStatement,
            Duration runtime) {

        /**
         * 创建已验证的平仓结果。
         *
         * @param split            该折的边界元数据
         * @param tradingRecord    该折生成的交易记录
         * @param tradingStatement 该折生成的交易报告
         * @param runtime          该折的运行时长
         * @since 0.22.4
         */
        public FoldResult {
            split = Objects.requireNonNull(split, "split");
            tradingRecord = Objects.requireNonNull(tradingRecord, "tradingRecord");
            tradingStatement = Objects.requireNonNull(tradingStatement, "tradingStatement");
            runtime = Objects.requireNonNull(runtime, "runtime");
            if (runtime.isNegative()) {
                throw new IllegalArgumentException("runtime must be >= 0");
            }
        }
    }
}
