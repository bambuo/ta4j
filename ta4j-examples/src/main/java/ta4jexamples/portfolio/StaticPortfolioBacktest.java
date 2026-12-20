/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.portfolio;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.analysis.cost.LinearTransactionCostModel;
import org.ta4j.core.criteria.EnterAndHoldCriterion;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.drawdown.MaximumDrawdownCriterion;
import org.ta4j.core.criteria.pnl.NetReturnCriterion;
import org.ta4j.core.portfolio.PortfolioAllocation;
import org.ta4j.core.portfolio.PortfolioExecutionResult;
import org.ta4j.core.portfolio.PortfolioSeries;
import org.ta4j.core.portfolio.PortfolioSeriesManager;
import org.ta4j.core.portfolio.PortfolioSnapshot.RebalanceStatus;
import org.ta4j.core.portfolio.RebalancePolicy;

/**
 * 静态目标权重投资组合回测：对于 60%股票/30%债券/10%现金的配置，比较了买入并持有的策略与每月和波段再平衡策略的优劣。
 *
 * <p>
 * 会计假设：仅限做多的部分持仓、在匹配的交易结束时间进行交易和估值、使用统一的报价货币（在源头进行价格调整）、未投入的权重以现金形式持有，以及严格匹配结束时间，不采用前向成交。价格数据为确定性合成数据，因此输出结果具有可重复性。
 * </p>
 */
public final class StaticPortfolioBacktest {

    private static final Logger LOG = LogManager.getLogger(StaticPortfolioBacktest.class);

    private StaticPortfolioBacktest() {
    }

    public static void main(String[] args) {
        PortfolioSeries portfolio = new PortfolioSeries(series("EQUITY", 100, 0.004, 0.08),
                series("BONDS", 50, 0.0005, 0.01));
        PortfolioSeriesManager manager = new PortfolioSeriesManager(portfolio, new LinearTransactionCostModel(0.001));
        Map<String, Double> targetWeights = new LinkedHashMap<>(); // 剩余的 10% 以现金形式保留
        targetWeights.put("EQUITY", 0.6);
        targetWeights.put("BONDS", 0.3);
        PortfolioAllocation allocation = new PortfolioAllocation(targetWeights);
        LOG.info("{}", portfolio);
        LOG.info("{}", allocation);

        // 没有策略的买入操作就是持有：在第一个符合趋势的 K 线出现时进行投资，然后继续持有。
        PortfolioExecutionResult buyAndHold = manager.run(allocation, 10_000);
        // 一项策略会为每一笔交易安排时间，包括初始投资；firstBarOf 也会选择第 0 根 K 线。
        PortfolioExecutionResult monthly = manager.run(allocation, 10_000,
                RebalancePolicy.firstBarOf(ChronoUnit.MONTHS, ZoneOffset.UTC));
        // 阈值再平衡：只有当权重波动超过 3 点时才进行交易。
        PortfolioExecutionResult banded = manager.run(allocation, 10_000, RebalancePolicy.whenDriftExceeds(0.03));
        LOG.info("Buy and hold: {}", buyAndHold);
        LOG.info("Monthly:      {}", monthly);
        LOG.info("Drift band:   {}", banded);
        monthly.getSnapshots(RebalanceStatus.COMPLETED)
                .forEach(snapshot -> LOG.info("Rebalanced {}: turnover={}, cost={}", snapshot.getEndTime(),
                        snapshot.getTurnover(), snapshot.getTransactionCost()));

        // 数值序列从初始资金开始计算，因此现有的分析指标包括初始费用。
        BarSeries equityCurve = monthly.toPortfolioValueSeries("Monthly 60/30/10");
        LOG.info("Net return from criteria: {} (result: {})",
                new EnterAndHoldCriterion(new NetReturnCriterion(ReturnRepresentation.DECIMAL)).calculate(equityCurve,
                        new BaseTradingRecord()),
                monthly.getTotalReturn());
        LOG.info("Maximum drawdown: {}", new EnterAndHoldCriterion(new MaximumDrawdownCriterion())
                .calculate(equityCurve, new BaseTradingRecord()));
    }

    /** 在连续三个月内，每日收盘价都位于一个波动平缓的正弦波之上。 */
    private static BarSeries series(String name, double start, double dailyDrift, double amplitude) {
        BarSeries series = new BaseBarSeriesBuilder().withName(name).build();
        Instant firstEnd = Instant.parse("2026-01-02T00:00:00Z");
        for (int day = 0; day < 90; day++) {
            double close = start * (1 + dailyDrift * day + amplitude * Math.sin(day / 9.0));
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(firstEnd.plus(Duration.ofDays(day)))
                    .openPrice(close)
                    .highPrice(close)
                    .lowPrice(close)
                    .closePrice(close)
                    .volume(0)
                    .add();
        }
        return series;
    }
}
