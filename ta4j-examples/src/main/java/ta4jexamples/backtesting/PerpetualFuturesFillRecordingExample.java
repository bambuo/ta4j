/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.backtesting;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.ExecutionMatchPolicy;
import org.ta4j.core.ExecutionSide;
import org.ta4j.core.Position;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.TradeFill;
import org.ta4j.core.analysis.cost.RecordedTradeCostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.criteria.commissions.TotalFeesCriterion;
import org.ta4j.core.criteria.pnl.GrossProfitLossCriterion;
import org.ta4j.core.criteria.pnl.NetProfitLossCriterion;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 记录经确认的交易场所中的线性永续合约成交和资金结算情况，包括基础资产金额、报价货币价格、费用以及资金状况。
 *
 * @since 0.30.2
 */
public class PerpetualFuturesFillRecordingExample {

    private static final Logger LOG = LogManager.getLogger(PerpetualFuturesFillRecordingExample.class);
    static final BarSeries ANALYSIS_SERIES = new BaseBarSeriesBuilder().withName("perpetual-fill-analysis").build();

    /**
     * 显示已完成的离线序列中已协调的组成部分。
     *
     * @param args 未使用
     * @since 0.30.2
     */
    public static void main(String[] args) {
        BaseTradingRecord record = buildRecord();
        Num gross = new GrossProfitLossCriterion().calculate(ANALYSIS_SERIES, record);
        Num fees = new TotalFeesCriterion().calculate(ANALYSIS_SERIES, record);
        Num holding = record.getPositions()
                .stream()
                .map(Position::getHoldingCost)
                .reduce(ANALYSIS_SERIES.numFactory().zero(), Num::plus);
        Num net = new NetProfitLossCriterion().calculate(ANALYSIS_SERIES, record);
        LOG.info("Gross profit: {}", gross);
        LOG.info("Recorded fees: {}", fees);
        LOG.info("Net recorded holding costs: {}", holding);
        LOG.info("Net profit: {}", net);
    }

    static BaseTradingRecord buildRecord() {
        NumFactory nums = ANALYSIS_SERIES.numFactory();
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, ExecutionMatchPolicy.FIFO,
                RecordedTradeCostModel.INSTANCE, new ZeroCostModel(), null, null);

        record.operate(new TradeFill(0, null, nums.numOf(100), nums.numOf(2), nums.numOf(2), ExecutionSide.BUY,
                "entry-1", "lot-1"));
        record.operate(
                new TradeFill(1, null, nums.numOf(105), nums.one(), nums.one(), ExecutionSide.BUY, "entry-2", "lot-2"));
        record.recordHoldingCost(3, nums.numOf(6)); // 已支付，分配 4 和 2

        record.operate(
                new TradeFill(4, null, nums.numOf(110), nums.one(), nums.one(), ExecutionSide.SELL, "exit-1", null));
        record.recordHoldingCost(5, nums.numOf(-2)); // 已接收，分配给剩余持仓
        record.operate(new TradeFill(6, null, nums.numOf(110), nums.numOf(2), nums.numOf(2), ExecutionSide.SELL,
                "exit-2", null));
        return record;
    }
}
