/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.reports;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.Strategy;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;

/**
 * 表示一种交易报告，该声明提供了对持仓统计、性能指标、交易记录以及交易过程中使用的策略的访问权限。
 * 此接口定义了用于检索交易报告的关键组成部分的方法，以便于分析和报告。
 *
 * @since 0.19
 */
public interface TradingStatement {

    /**
     * 返回持仓统计报告。
     *
     * @return 持仓统计报告
     */
    public PositionStatsReport getPositionStatsReport();

    /**
     * 返回性能报告。
     *
     * @return 业绩报告
     */
    public BasePerformanceReport getPerformanceReport();

    /**
     * 返回交易记录。
     *
     * @return 交易记录，或未提供则填为空
     */
    public TradingRecord getTradingRecord();

    /**
     * 返回交易策略。
     *
     * @return 用于生成此语句的策略
     */
    public Strategy getStrategy();

    /**
     * 如果可用，返回指定分析指标的分析指标得分。
     * <p>
     * 当使用
     * {@link org.ta4j.core.backtest.BacktestExecutionResult#getTopStrategies(int, AnalysisCriterion...)}、{@link org.ta4j.core.backtest.BacktestExecutionResult#getTopStrategiesWeighted(int, org.ta4j.core.backtest.TradingStatementExecutionResult.WeightedCriterion...)}
     * 或类似的方法来计算并存储指标值以用于排名时，通常会填充分析指标分数。
     *
     * @param criterion 获取得分的分析指标
     * @return 如果可用，请包含“criterion score”，否则为空。
     * @since 0.19
     */
    default Optional<Num> getCriterionScore(AnalysisCriterion criterion) {
        Map<AnalysisCriterion, Num> scores = getCriterionScores();
        return Optional.ofNullable(scores.get(criterion));
    }

    /**
     * 返回所有存储的分析指标评分的不可修改映射。
     * <p>
     * 当使用
     * {@link org.ta4j.core.backtest.BacktestExecutionResult#getTopStrategies(int, AnalysisCriterion...)}、{@link org.ta4j.core.backtest.BacktestExecutionResult#getTopStrategiesWeighted(int, org.ta4j.core.backtest.TradingStatementExecutionResult.WeightedCriterion...)}
     * 或类似的方法来计算并存储指标值以用于排名时，通常会填充分析指标分数。
     *
     * @return 一个不可修改的映射表，用于存储评分分析指标，如果未存储任何评分，则表为空。
     * @since 0.19
     */
    default Map<AnalysisCriterion, Num> getCriterionScores() {
        return Collections.emptyMap();
    }
}
