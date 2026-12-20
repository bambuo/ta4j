/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.criteria.pnl.GrossReturnCriterion;
import org.ta4j.core.criteria.pnl.NetProfitLossCriterion;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.NumFactory;

public class VersusEnterAndHoldCriterionTest extends AbstractCriterionTest {

    public VersusEnterAndHoldCriterionTest(NumFactory numFactory) {
        super(params -> new VersusEnterAndHoldCriterion((AnalysisCriterion) params[0]), numFactory);
    }

    private static double xVsEnterAndHold(double x, double enterAndHold) {
        return (x - enterAndHold) / Math.abs(enterAndHold);
    }

    @Test
    public void calculateOnlyWithGainPositions() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 105, 110, 100, 95, 105)
                .build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(2, series),
                Trade.buyAt(3, series), Trade.sellAt(5, series));

        // firstTrade = +10%, secondTrade = +5 %

        // 交易收益：1.155 - 1 = 0.155 = 15.5%
        var tradingResult = 1.155 - 1;

        // 退出并持有的收益率为 1.05 - 1 = 0.5 = 5%
        var enterAndHoldResult = 1.05 - 1;

        // tradingResult 比“买入并持有”策略大约高出 210%
        var tradingVsEnterAndHold = xVsEnterAndHold(tradingResult, enterAndHoldResult);

        // 十进制表示：比率以原样返回（基于 0 的速率）
        var vsBuyAndHoldDecimal = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.DECIMAL), BigDecimal.ONE, ReturnRepresentation.DECIMAL);
        assertNumEquals(tradingVsEnterAndHold, vsBuyAndHoldDecimal.calculate(series, tradingRecord));

        // 百分比表示法：比率乘以 100
        var vsBuyAndHoldPercentage = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.PERCENTAGE), BigDecimal.ONE,
                ReturnRepresentation.PERCENTAGE);
        assertNumEquals(tradingVsEnterAndHold * 100, vsBuyAndHoldPercentage.calculate(series, tradingRecord));

        // 乘法表示：比率转换为 1 + 比率
        var vsBuyAndHoldMultiplicative = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.MULTIPLICATIVE), BigDecimal.ONE,
                ReturnRepresentation.MULTIPLICATIVE);
        assertNumEquals(1 + tradingVsEnterAndHold, vsBuyAndHoldMultiplicative.calculate(series, tradingRecord));
    }

    @Test
    public void calculateOnlyWithLossPositions() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 95, 100, 80, 85, 70).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(5, series));

        // firstTrade = -5%, secondTrade = -30 %
        // 每笔交易的收益率：firstTrade = -95%，secondTrade = -70%
        // 从交易中返回的结果：(-0.95) x (-0.7) = 0.665 = 66.5%（乘法）
        // 开仓并持有的收益率为 0.7，即 70%（乘法效应）
        //
        // 在比较之前，乘法值需被转换为比率：
        // tradingResult 比率 = 0.665 - 1 = -0.335
        // enterAndHoldResult 价格 = 0.7 - 1 = -0.3
        // 比率 = (-0.335 - (-0.3)) / abs(-0.3) = -0.035 / 0.3 = -0.1167
        var expectedRatio = -0.11666666666666675;

        // 十进制表示：比率以原样返回（基于 0 的速率）
        var vsBuyAndHoldDecimal = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.DECIMAL), BigDecimal.ONE, ReturnRepresentation.DECIMAL);
        assertNumEquals(expectedRatio, vsBuyAndHoldDecimal.calculate(series, tradingRecord));

        // 百分比表示法：比率乘以 100
        var vsBuyAndHoldPercentage = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.PERCENTAGE), BigDecimal.ONE,
                ReturnRepresentation.PERCENTAGE);
        assertNumEquals(expectedRatio * 100, vsBuyAndHoldPercentage.calculate(series, tradingRecord));

        // 乘法表示：比率转换为 1 + 比率
        var vsBuyAndHoldMultiplicative = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.MULTIPLICATIVE), BigDecimal.ONE,
                ReturnRepresentation.MULTIPLICATIVE);
        assertNumEquals(1 + expectedRatio, vsBuyAndHoldMultiplicative.calculate(series, tradingRecord));
    }

    @Test
    public void calculateWithOnlyOnePosition() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 95, 100, 80, 85, 70).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        // 持仓：以 100 的价格买入，以 95 的价格卖出 -> 收益 = 95/100 = 0.95（乘法方式计算）
        // 输入并保持键位：以 100 的价格买入（第一根 K 线），以 70 的价格卖出（最后一根 K 线） -> 收益 =
        // 70/100 = 0.7 (MULTIPLICATIVE)
        //
        // 在比较之前，乘法值需被转换为比率：
        // tradingResult 比率 = 0.95 - 1 = -0.05
        // enterAndHoldResult 价格 = 0.7 - 1 = -0.3
        // 比率 = (-0.05 - (-0.3)) / abs(-0.3) = 0.25 / 0.3 = 0.8333
        var expectedRatio = 0.8333333333333333;

        // 十进制表示：比率以原样返回（基于 0 的速率）
        var vsBuyAndHoldDecimal = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.DECIMAL), BigDecimal.ONE, ReturnRepresentation.DECIMAL);
        assertNumEquals(expectedRatio, vsBuyAndHoldDecimal.calculate(series, position));

        // 百分比表示法：比率乘以 100
        var vsBuyAndHoldPercentage = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.PERCENTAGE), BigDecimal.ONE,
                ReturnRepresentation.PERCENTAGE);
        assertNumEquals(expectedRatio * 100, vsBuyAndHoldPercentage.calculate(series, position));

        // 乘法表示：比率转换为 1 + 比率
        var vsBuyAndHoldMultiplicative = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.MULTIPLICATIVE), BigDecimal.ONE,
                ReturnRepresentation.MULTIPLICATIVE);
        assertNumEquals(1 + expectedRatio, vsBuyAndHoldMultiplicative.calculate(series, position));
    }

    @Test
    public void calculateWithNoPositions() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 95, 100, 80, 85, 70).build();

        // 无持仓：tradingResult = 1.0（乘法法，中性）
        // 输入并保持：0.7（乘法）
        //
        // 在比较之前，乘法值需被转换为比率：
        // tradingResult 的利率 = 1.0 - 1 = 0
        // enterAndHoldResult 价格 = 0.7 - 1 = -0.3
        // 比率 = (0 - (-0.3)) / abs(-0.3) = 0.3 / 0.3 = 1.0
        var expectedRatio = 1.0;

        // 十进制表示：比率以原样返回（基于 0 的速率）
        var vsBuyAndHoldDecimal = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.DECIMAL), BigDecimal.ONE, ReturnRepresentation.DECIMAL);
        assertNumEquals(expectedRatio, vsBuyAndHoldDecimal.calculate(series, new BaseTradingRecord()));

        // 百分比表示法：比率乘以 100
        var vsBuyAndHoldPercentage = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.PERCENTAGE), BigDecimal.ONE,
                ReturnRepresentation.PERCENTAGE);
        assertNumEquals(expectedRatio * 100, vsBuyAndHoldPercentage.calculate(series, new BaseTradingRecord()));

        // 乘法表示：比率转换为 1 + 比率
        var vsBuyAndHoldMultiplicative = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.MULTIPLICATIVE), BigDecimal.ONE,
                ReturnRepresentation.MULTIPLICATIVE);
        assertNumEquals(1 + expectedRatio, vsBuyAndHoldMultiplicative.calculate(series, new BaseTradingRecord()));
    }

    @Test
    public void calculateWithAverageProfit() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 95, 100, 80, 85, 130).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(5, series));

        // AverageReturnPerBarCriterion 默认使用乘法。
        // tradingResult= pow(95/100 * 130/100, 1/6) = pow(1.235, 1/6) ≈ 1.0359
        // enterAndHoldResult = pow(130/100, 1/6) = pow(1.3, 1/6) ≈ 1.0447
        //
        // 在比较之前，乘法值需被转换为比率：
        // tradingResult 价格 = 1.0359 - 1 = 0.0359
        // enterAndHoldResult 比率 = 1.0447 - 1 = 0.0447
        // 比率 = (0.0359 - 0.0447) / 0.0447 ≈ -0.197
        var vsBuyAndHold = new VersusEnterAndHoldCriterion(TradeType.BUY, new AverageReturnPerBarCriterion(),
                BigDecimal.ONE, ReturnRepresentation.DECIMAL);
        // 具体数值将由实现部分计算
        var result = vsBuyAndHold.calculate(series, tradingRecord);
        // 验证其为负值（低于“买入并持有”策略）且合理
        assertTrue(result.doubleValue() < 0);
        assertTrue(result.doubleValue() > -0.5); // 应约为 -0.197
    }

    @Test
    public void calculateWithNumberOfBars() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 95, 100, 80, 85, 130).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(5, series));

        var tradingResult = 6d;
        var enterAndHoldResult = 6d;
        // tradingResult 大约比“买入并持有”策略好或差 0%
        var tradingVsEnterAndHold = xVsEnterAndHold(tradingResult, enterAndHoldResult);

        // NumberOfBarsCriterion 不使用 ReturnRepresentation，因此比率需要按原样计算，然后再进行转换
        var vsBuyAndHold = new VersusEnterAndHoldCriterion(TradeType.BUY, new NumberOfBarsCriterion(), BigDecimal.ONE,
                ReturnRepresentation.DECIMAL);
        assertNumEquals(tradingVsEnterAndHold, vsBuyAndHold.calculate(series, tradingRecord));
    }

    @Test
    public void calculateWithAmount() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 105, 110, 100, 95, 105)
                .build();

        // 2 个盈利持仓
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(2, series),
                Trade.buyAt(3, series), Trade.sellAt(5, series));

        // 与买入并持有绩效指标相比，金额为 1 的 NetProfitLossCriterion 并未使用
        // ReturnRepresentation，因此比率按原样计算后进行转换。
        var vsBuyAndHoldPnl1 = new VersusEnterAndHoldCriterion(TradeType.BUY, new NetProfitLossCriterion(),
                BigDecimal.ONE, ReturnRepresentation.DECIMAL);
        var vsBuyAndHoldPnlValue1 = vsBuyAndHoldPnl1.calculate(series, tradingRecord);

        // 与买入并持有的收益相关，金额为 10
        var vsBuyAndHoldPnl2 = new VersusEnterAndHoldCriterion(TradeType.BUY, new NetProfitLossCriterion(),
                BigDecimal.TEN, ReturnRepresentation.DECIMAL);
        var vsBuyAndHoldPnlValue2 = vsBuyAndHoldPnl2.calculate(series, tradingRecord);

        assertNumEquals(2, vsBuyAndHoldPnlValue1);
        assertNumEquals(-0.7, vsBuyAndHoldPnlValue2);

        // 你需要实现的（绝对）利润越少越好。
        assertTrue(vsBuyAndHoldPnl1.betterThan(vsBuyAndHoldPnlValue1, vsBuyAndHoldPnlValue2));
        assertFalse(vsBuyAndHoldPnl2.betterThan(vsBuyAndHoldPnlValue2, vsBuyAndHoldPnlValue1));
    }

    @Test
    public void betterThan() {
        // 乘法表示法：2.0 的比例（比原值好 100%）与 1.5 的比例（比原值好 50%）
        var criterionMultiplicative = new VersusEnterAndHoldCriterion(TradeType.BUY, new GrossReturnCriterion(),
                BigDecimal.ONE, ReturnRepresentation.MULTIPLICATIVE);
        assertTrue(criterionMultiplicative.betterThan(numOf(2.0), numOf(1.5)));
        assertFalse(criterionMultiplicative.betterThan(numOf(1.5), numOf(2.0)));

        // 十进制表示：0.2 的比例（优于当前水平的 20%）与 0.15 的比例（优于当前水平的 15%）
        var criterionDecimal = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.DECIMAL), BigDecimal.ONE, ReturnRepresentation.DECIMAL);
        assertTrue(criterionDecimal.betterThan(numOf(0.2), numOf(0.15)));
        assertFalse(criterionDecimal.betterThan(numOf(0.15), numOf(0.2)));

        // PERCENTAGE 表示法下，比较 20.0（提高 20%）与 15.0（提高 15%）的比值
        var criterionPercentage = new VersusEnterAndHoldCriterion(TradeType.BUY,
                new GrossReturnCriterion(ReturnRepresentation.PERCENTAGE), BigDecimal.ONE,
                ReturnRepresentation.PERCENTAGE);
        assertTrue(criterionPercentage.betterThan(numOf(20.0), numOf(15.0)));
        assertFalse(criterionPercentage.betterThan(numOf(15.0), numOf(20.0)));
    }
}
