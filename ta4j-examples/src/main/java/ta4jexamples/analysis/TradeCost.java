/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis;

import java.text.DecimalFormat;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseStrategy;
import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.Strategy;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.LinearBorrowingCostModel;
import org.ta4j.core.analysis.cost.LinearTransactionCostModel;
import org.ta4j.core.backtest.BarSeriesManager;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.OverIndicatorRule;
import org.ta4j.core.rules.UnderIndicatorRule;

import ta4jexamples.datasources.BitStampCsvTradesFileBarSeriesDataSource;

/**
 * 此类显示交易和借贷成本。传统的借贷估算方法是用进入价值乘以指数距离再乘以每个指数期间的费用。它不计算经过的日历时间，也不对借贷资产进行重新估值。基于日历/标记的借贷需要单独的成本模型，并在相同的管理持仓成本字段中提供明确限定的历史输入数据。
 * 不要将此示例中的系数解释为年度或日历利率。 公平价值标记不包括假设的清算费用；实际交易费用和应计利息仍属于单独的成本。
 */
public class TradeCost {

    private static final Logger LOG = LogManager.getLogger(TradeCost.class);

    public static void main(String[] args) {

        // 获取 K 线序列
        BarSeries series = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();
        // 制定卖空交易策略
        Strategy strategy = buildShortSellingMomentumStrategy(series);

        // 设置交易成本模型
        double feePerTrade = 0.0005;
        double borrowingFeePerIndexPeriod = 0.00001;
        CostModel transactionCostModel = new LinearTransactionCostModel(feePerTrade);
        CostModel borrowingCostModel = new LinearBorrowingCostModel(borrowingFeePerIndexPeriod);

        // 运行策略
        BarSeriesManager seriesManager = new BarSeriesManager(series, transactionCostModel, borrowingCostModel);
        Trade.TradeType entryTrade = Trade.TradeType.SELL;
        TradingRecord tradingRecord = seriesManager.run(strategy, entryTrade);

        DecimalFormat df = new DecimalFormat("##.##");
        LOG.debug("------------ Borrowing Costs ------------");
        tradingRecord.getPositions()
                .forEach(position -> LOG.debug("Borrowing cost for {} index periods is: {}",
                        df.format(position.getExit().getIndex() - position.getEntry().getIndex()),
                        df.format(position.getHoldingCost().doubleValue())));
        LOG.debug("------------ Transaction Costs ------------");
        tradingRecord.getPositions()
                .forEach(position -> LOG.debug("Transaction cost for selling: {} -- Transaction cost for buying: {}",
                        df.format(position.getEntry().getCost().doubleValue()),
                        df.format(position.getExit().getCost().doubleValue())));
    }

    private static Strategy buildShortSellingMomentumStrategy(BarSeries series) {
        Indicator<Num> closingPrices = new ClosePriceIndicator(series);
        SMAIndicator shortEma = new SMAIndicator(closingPrices, 10);
        SMAIndicator longEma = new SMAIndicator(closingPrices, 50);
        Rule shortOverLongRule = new OverIndicatorRule(shortEma, longEma);
        Rule shortUnderLongRule = new UnderIndicatorRule(shortEma, longEma);

        String strategyName = "Momentum short-selling strategy";
        return new BaseStrategy(strategyName, shortOverLongRule, shortUnderLongRule);
    }
}
