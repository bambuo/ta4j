/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.reports;

import com.google.gson.Gson;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.Strategy;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

import java.util.Map;

/**
 * {@link TradingStatement} 的基实现包含持仓统计、绩效指标、交易记录以及策略信息。
 *
 * @since 0.19
 */
public class BaseTradingStatement implements TradingStatement {

    public final PositionStatsReport positionStatsReport;
    public final BasePerformanceReport performanceReport;
    public final TradingRecord tradingRecord;
    public final Strategy strategy;
    private final Map<AnalysisCriterion, Num> criterionScores;

    /**
     * 构建一个包含策略、交易记录、持仓统计和业绩报告的交易报告。
     *
     * @param strategy            用于生成该语句的交易策略
     * @param tradingRecord       所有交易操作的记录
     * @param positionStatsReport 包含与持仓相关的统计信息的报告
     * @param performanceReport   包含绩效指标的报告
     */
    public BaseTradingStatement(Strategy strategy, TradingRecord tradingRecord, PositionStatsReport positionStatsReport,
            BasePerformanceReport performanceReport) {
        this(strategy, tradingRecord, positionStatsReport, performanceReport, null);
    }

    /**
     * 构建一个包含策略、交易记录、持仓统计、业绩报告以及可选的指标得分的交易报告。
     *
     * @param strategy            用于生成该语句的交易策略
     * @param tradingRecord       所有交易操作的记录
     * @param positionStatsReport 包含与持仓相关的统计信息的报告
     * @param performanceReport   包含绩效指标的报告
     * @param criterionScores     可选的分析指标评分表（可能为空或为空）
     */
    public BaseTradingStatement(Strategy strategy, TradingRecord tradingRecord, PositionStatsReport positionStatsReport,
            BasePerformanceReport performanceReport, Map<AnalysisCriterion, Num> criterionScores) {
        this.positionStatsReport = positionStatsReport;
        this.performanceReport = performanceReport;
        this.tradingRecord = tradingRecord;
        this.strategy = strategy;
        this.criterionScores = criterionScores == null || criterionScores.isEmpty() ? Map.of()
                : Map.copyOf(criterionScores);
    }

    /**
     * 构建一个包含策略、持仓统计和业绩报告的交易记录。该交易记录被设置为空。
     *
     * @param strategy            用于生成该语句的交易策略
     * @param positionStatsReport 包含与持仓相关的统计信息的报告
     * @param performanceReport   包含绩效指标的报告
     */
    public BaseTradingStatement(Strategy strategy, PositionStatsReport positionStatsReport,
            BasePerformanceReport performanceReport) {
        this(strategy, null, positionStatsReport, performanceReport);
    }

    /**
     * 返回交易策略。
     *
     * @return 用于生成此语句的策略
     */
    public Strategy getStrategy() {
        return strategy;
    }

    /**
     * 返回持仓统计报告。
     *
     * @return 持仓统计报告
     */
    @Override
    public PositionStatsReport getPositionStatsReport() {
        return positionStatsReport;
    }

    /**
     * 返回性能报告。
     *
     * @return 业绩报告
     */
    @Override
    public BasePerformanceReport getPerformanceReport() {
        return performanceReport;
    }

    /**
     * 返回交易记录。
     *
     * @return 交易记录，或未提供则填为空
     */
    @Override
    public TradingRecord getTradingRecord() {
        return tradingRecord;
    }

    @Override
    public Map<AnalysisCriterion, Num> getCriterionScores() {
        return Map.copyOf(criterionScores);
    }

    @Override
    public String toString() {
        return new Gson().toJson(this);
    }
}
