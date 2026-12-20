/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.drawdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.ConstrainedSeriesSupport;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.num.Num;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.EquityCurveMode;
import org.ta4j.core.analysis.OpenPositionHandling;
import org.ta4j.core.criteria.AbstractCriterionTest;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.NumFactory;

import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.analysis.cost.LinearTransactionCostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;

public class ReturnOverMaxDrawdownCriterionTest extends AbstractCriterionTest {

    private AnalysisCriterion returnOverMaxDrawDown;

    public ReturnOverMaxDrawdownCriterionTest(NumFactory numFactory) {
        super(params -> new ReturnOverMaxDrawdownCriterion(), numFactory);
    }

    @BeforeEach
    public void setUp() {
        this.returnOverMaxDrawDown = getCriterion();
    }

    @Test
    public void rewardRiskRatioCriterion() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 105, 95, 100, 90, 95, 80, 120)
                .build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(4, series), Trade.buyAt(5, series), Trade.sellAt(7, series));

        var netProfit = (105d / 100) * (90d / 95d) * (120d / 95) - 1;
        var peak = (105d / 100) * (100d / 95);
        var low = (105d / 100) * (90d / 95) * (80d / 95);

        var result = returnOverMaxDrawDown.calculate(series, tradingRecord);

        assertNumEquals(netProfit / ((peak - low) / peak), result);
    }

    @Test
    public void rewardRiskRatioCriterionOnlyWithGain() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 6, 8, 20, 3).build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(5, series));

        var result = returnOverMaxDrawDown.calculate(series, tradingRecord);

        // 总收益率 = (2/1) * (20/3) = 40/3，收益率 = 40/3 - 1 = 37/3
        // 如果没有清算，结果 = 收益率
        var totalReturn = 2d * (20d / 3d);
        var rateOfReturn = totalReturn - 1;
        assertNumEquals(rateOfReturn, result);
    }

    @Test
    public void rewardRiskRatioCriterionWithNoPositions() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 6, 8, 20, 3).build();

        var result = returnOverMaxDrawDown.calculate(series, new BaseTradingRecord());

        assertNumEquals(0, result);
    }

    @Test
    public void withOnePosition() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 95, 95, 100, 90, 95, 80, 120)
                .build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));
        var ratioCriterion = getCriterion();

        var result = ratioCriterion.calculate(series, position);

        // 收益率 = (95/100) - 1 = -0.05，亏损额 = 0.05
        // 结果 = -0.05 / 0.05 = -1
        assertNumEquals(-1d, result);

        var ratioCriterionMultiplicative = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var resultMultiplicative = ratioCriterionMultiplicative.calculate(series, position);
        // 收益率 = -0.05（以 0 为基础），回撤率 = 0.05
        // 结果 = -0.05 / 0.05 = -1.0
        // MULTIPLICATIVE 是一个基于 1 的增长因子：1 + (-1.0) = 0.0
        assertNumEquals(0.0, resultMultiplicative);

        var ratioCriterionPercentage = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
        var resultPercentage = ratioCriterionPercentage.calculate(series, position);
        // 收益率 = -5.0（百分比），回撤率 = 0.05（始终为小数形式）
        // 结果 = -5.0 / 0.05 = -100.0
        assertNumEquals(-100.0, resultPercentage);
    }

    @Test
    public void betterThan() {
        var criterion = getCriterion();
        assertTrue(criterion.betterThan(numOf(3.5), numOf(2.2)));
        assertFalse(criterion.betterThan(numOf(1.5), numOf(2.7)));
    }

    @Test
    public void testNoDrawDownForTradingRecord() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 105, 95, 100, 90, 95, 80, 120)
                .build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        var result = returnOverMaxDrawDown.calculate(series, tradingRecord);

        // 总收益率 = (105/100) * (100/95) = 105/95，收益率 = 105/95 - 1 =
        // 10/95
        // 无需清算，因此结果等于收益率
        assertNumEquals((105d / 95d) - 1, result);

        var criterionMultiplicative = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var resultMultiplicative = criterionMultiplicative.calculate(series, tradingRecord);
        // 总收益率 = 105/95，无回撤，因此结果为总收益率
        assertNumEquals(105d / 95d, resultMultiplicative);

        var criterionPercentage = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
        var resultPercentage = criterionPercentage.calculate(series, tradingRecord);
        // 收益率 = (105/95 - 1) * 100，没有回撤，因此结果即为收益率。
        assertNumEquals(((105d / 95d) - 1) * 100, resultPercentage);
    }

    @Test
    public void testNoDrawDownForPosition() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 105, 95, 100, 90, 95, 80, 120)
                .build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        var result = returnOverMaxDrawDown.calculate(series, position);

        // 总收益率 = 105/100 = 1.05，收益率 = 0.05
        // 无需清算，因此结果等于收益率
        assertNumEquals(0.05, result);

        var criterionMultiplicative = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var resultMultiplicative = criterionMultiplicative.calculate(series, position);
        // 总收益率为 1.05，没有亏损，因此结果即为总收益率
        assertNumEquals(1.05, resultMultiplicative);

        var criterionPercentage = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
        var resultPercentage = criterionPercentage.calculate(series, position);
        // 收益率 = 5.0，无亏损，因此结果 = 收益率
        assertNumEquals(5.0, resultPercentage);
    }

    @Test
    public void testNoDrawDownForOpenPosition() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 105, 95, 100, 90, 95, 80, 120)
                .build();
        var position = new Position();
        position.operate(0, numFactory.hundred(), numFactory.one());

        var result = returnOverMaxDrawDown.calculate(series, position);

        assertNumEquals(0, result);
    }

    @Test
    public void testNeutralValueForOpenPositionFollowsRepresentation() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 105, 95, 100, 90, 95, 80, 120)
                .build();
        var position = new Position();
        position.operate(0, numFactory.hundred(), numFactory.one());

        // 未平仓头寸没有完成权益变化路径；乘法是一种基于 1 的增长因子，因此其中性值为 1 而不是 0。
        var multiplicative = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);

        assertNumEquals(numFactory.one(), multiplicative.calculate(series, position));
    }

    @Test
    public void nullTradingRecordReturnsTheRepresentationNeutralValue() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 90, 120).build();
        TradingRecord noRecord = null;

        assertNumEquals(numFactory.zero(),
                new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL).calculate(series, noRecord));
        assertNumEquals(numFactory.one(),
                new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE).calculate(series, noRecord));
    }

    @Test
    public void includesOpenPositionWhenMarkToMarket() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 110, 90).build();
        var tradingRecord = new BaseTradingRecord();
        tradingRecord.enter(series.getBeginIndex(), series.getBar(series.getBeginIndex()).getClosePrice(),
                numFactory.one());

        var criterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);
        var result = criterion.calculate(series, tradingRecord);

        var entryPrice = series.getBar(series.getBeginIndex()).getClosePrice();
        var peak = series.getBar(series.getBeginIndex() + 1).getClosePrice().dividedBy(entryPrice);
        var trough = series.getBar(series.getBeginIndex() + 2).getClosePrice().dividedBy(entryPrice);
        var maxDrawdown = peak.minus(trough).dividedBy(peak);
        var netReturn = trough.minus(numFactory.one());
        var expected = netReturn.dividedBy(maxDrawdown);

        assertNumEquals(expected, result);
    }

    @Test
    public void scoresAnExitAfterTheWindowAsOpenAtTheWindowEnd() {
        BarSeries series = ConstrainedSeriesSupport.trailingConstrainedSeries("romad-trailing-exit", numFactory, 1,
                100d, 110d, 55d);
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(2, series));
        BarSeries truncated = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 110d).build();
        TradingRecord openAtWindowEnd = new BaseTradingRecord(Trade.buyAt(0, truncated));
        ReturnOverMaxDrawdownCriterion criterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL);

        Num result = criterion.calculate(series, tradingRecord);

        // 在窗口关闭时获得+10%的收益，且没有亏损；而之后的平仓损失（-45%）则难以察觉。
        assertNumEquals(0.1, result);
        assertNumEquals(criterion.calculate(truncated, openAtWindowEnd), result);
    }

    @Test
    public void ignoresOpenPositionWhenConfigured() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 110, 90).build();
        var tradingRecord = new BaseTradingRecord();
        tradingRecord.enter(series.getBeginIndex(), series.getBar(series.getBeginIndex()).getClosePrice(),
                numFactory.one());

        var ignoreOpen = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL,
                EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.IGNORE);
        var realized = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL, EquityCurveMode.REALIZED,
                OpenPositionHandling.MARK_TO_MARKET);

        assertNumEquals(0, ignoreOpen.calculate(series, tradingRecord));
        assertNumEquals(0, realized.calculate(series, tradingRecord));
    }

    @Test
    public void testReturnRepresentationIsCorrectlyStored() {
        var decimalCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL);
        assertTrue(decimalCriterion.getReturnRepresentation().isPresent());
        assertEquals(ReturnRepresentation.DECIMAL, decimalCriterion.getReturnRepresentation().get());

        var multiplicativeCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        assertTrue(multiplicativeCriterion.getReturnRepresentation().isPresent());
        assertEquals(ReturnRepresentation.MULTIPLICATIVE, multiplicativeCriterion.getReturnRepresentation().get());

        var percentageCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
        assertTrue(percentageCriterion.getReturnRepresentation().isPresent());
        assertEquals(ReturnRepresentation.PERCENTAGE, percentageCriterion.getReturnRepresentation().get());
    }

    @Test
    public void testPositiveReturnWithDrawdownAllRepresentations() {
        // 持仓：在 100 处买入，价格升至 110，然后降至 105，最后在 110 处卖出。
        // 净收益率：(110/100) - 1 = 0.10
        // 回撤：从峰值 110 降至谷值 105 = (110-105)/110 = 0.04545...
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 110, 105, 110).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(3, series));

        var decimalCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL);
        var decimalResult = decimalCriterion.calculate(series, position);
        // 应该有一个正的收益比率（收益率大于回撤）
        assertTrue(decimalResult.isGreaterThan(numFactory.zero()));

        var multiplicativeCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var multiplicativeResult = multiplicativeCriterion.calculate(series, position);
        // 对于正比率：1 + decimalResult
        var expectedMultiplicative = decimalResult.plus(numFactory.one());
        assertNumEquals(expectedMultiplicative, multiplicativeResult);

        var percentageCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
        var percentageResult = percentageCriterion.calculate(series, position);
        // 比率 * 100
        var expectedPercentage = decimalResult.multipliedBy(numFactory.numOf(100));
        assertNumEquals(expectedPercentage, percentageResult);
    }

    @Test
    public void testNegativeReturnWithDrawdownAllRepresentations() {
        // 持仓：以 100 买入，以 90 卖出（10%的亏损）
        // 回撤：从 100 降至 90（10%的回撤）
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 90, 95, 100).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        // 收益率 = (90/100) - 1 = -0.10，亏损额 = 0.10
        // 比率 = -0.10 / 0.10 = -1.0

        var decimalCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL);
        var decimalResult = decimalCriterion.calculate(series, position);
        assertNumEquals(-1.0, decimalResult);

        var multiplicativeCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var multiplicativeResult = multiplicativeCriterion.calculate(series, position);
        // 对于负比率：1 + (-1.0) = 0.0（乘法以 1 为基础）
        assertNumEquals(0.0, multiplicativeResult);

        var percentageCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
        var percentageResult = percentageCriterion.calculate(series, position);
        // 比率 * 100 = -1.0 * 100 = -100.0
        assertNumEquals(-100.0, percentageResult);
    }

    @Test
    public void testZeroReturnWithDrawdown() {
        // 持仓：以 100 买入，以 100 卖出（0%收益率）
        // 回撤情况：从 100 降至 95（即 5%的回撤）。
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 95, 100, 100).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(2, series));

        // 收益率 = (100/100) - 1 = 0.0，回撤率 = 0.05
        // 比率 = 0.0 / 0.05 = 0.0

        var decimalCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL);
        var decimalResult = decimalCriterion.calculate(series, position);
        assertNumEquals(0.0, decimalResult);

        var multiplicativeCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var multiplicativeResult = multiplicativeCriterion.calculate(series, position);
        // 对于零比率：1 + 0.0 = 1.0
        assertNumEquals(1.0, multiplicativeResult);

        var percentageCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
        var percentageResult = percentageCriterion.calculate(series, position);
        // 比率 * 100 = 0.0 * 100 = 0.0
        assertNumEquals(0.0, percentageResult);
    }

    @Test
    public void testMultiplicativeUsesZeroBasedReturnInternally() {
        // 此测试专门用于验证以下修复：乘法表示法在内部应使用基于 0 的返回值，而非基于 1 的 Position：以 100 买入，以 95
        // 卖出（5%的亏损）亏损幅度：5%
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 95, 95, 100).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        // 如果使用以 1 为基础的收益率（buggy）：0.95 / 0.05 = 19.0
        // 如果使用基于 0 的收益率（正确）：-0.05 / 0.05 = -1.0
        // 以负比率进行乘法：1 + (-1.0) = 0.0

        var multiplicativeCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        Num result = multiplicativeCriterion.calculate(series, position);
        // 应显示为 0.0（1 + -1.0），而非 19.0（那将是错误的结果）。
        assertNumEquals(0.0, result);
        // 明确验证这不是有缺陷的值
        assertFalse(result.isEqual(numFactory.numOf(19.0)));
    }

    @Test
    public void testLargePositiveRatioAllRepresentations() {
        // 持仓：在 100 处买入，价格升至 200，然后降至 190，最后在 200 处卖出。
        // 净收益率：(200/100) - 1 = 1.0
        // 回撤率：从峰值 200 到谷底 190 = (200-190)/200 = 0.05
        // 比率 = 1.0 / 0.05 = 20.0
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 200, 190, 200).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(3, series));

        var decimalCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL);
        var decimalResult = decimalCriterion.calculate(series, position);
        // 应该有一个较大的正比率，
        assertTrue(decimalResult.isGreaterThan(numFactory.numOf(10)));

        var multiplicativeCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var multiplicativeResult = multiplicativeCriterion.calculate(series, position);
        // 对于正比率：1 + decimalResult
        var expectedMultiplicative = decimalResult.plus(numFactory.one());
        assertNumEquals(expectedMultiplicative, multiplicativeResult);

        var percentageCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
        var percentageResult = percentageCriterion.calculate(series, position);
        // 比率 * 100
        var expectedPercentage = decimalResult.multipliedBy(numFactory.numOf(100));
        assertNumEquals(expectedPercentage, percentageResult);
    }

    @Test
    public void testSmallPositiveRatioAllRepresentations() {
        // 持仓：在 100 点买入，价格升至 101 点，然后降至 100.5 点，最后在此时卖出
        // 101
        // 净收益率：(101/100) - 1 = 0.01
        // 回撤：从峰值 101 下降到谷值 100.5 = (101-100.5)/101 ≈ 0.00495
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 101, 100.5, 101).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(3, series));

        var decimalCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL);
        var decimalResult = decimalCriterion.calculate(series, position);
        // 应该有一个正的比例
        assertTrue(decimalResult.isGreaterThan(numFactory.zero()));

        var multiplicativeCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var multiplicativeResult = multiplicativeCriterion.calculate(series, position);
        // 对于正比率：1 + decimalResult
        var expectedMultiplicative = decimalResult.plus(numFactory.one());
        assertNumEquals(expectedMultiplicative, multiplicativeResult);

        var percentageCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
        var percentageResult = percentageCriterion.calculate(series, position);
        // 比率 * 100
        var expectedPercentage = decimalResult.multipliedBy(numFactory.numOf(100));
        assertNumEquals(expectedPercentage, percentageResult);
    }

    @Test
    public void carriedPreWindowProfitDoesNotAffectWindowReturn() {
        BarSeries pruned = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 1000, 100, 110, 100, 80, 100, 105)
                .build();
        TradingRecord prunedRecord = new BaseTradingRecord(Trade.buyAt(0, pruned), Trade.sellAt(1, pruned),
                Trade.buyAt(2, pruned), Trade.sellAt(3, pruned), Trade.buyAt(4, pruned), Trade.sellAt(5, pruned),
                Trade.buyAt(6, pruned), Trade.sellAt(7, pruned));
        pruned.setMaximumBarCount(6);

        BarSeries fresh = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 110, 100, 80, 100, 105)
                .build();
        TradingRecord freshRecord = new BaseTradingRecord(Trade.buyAt(0, fresh), Trade.sellAt(1, fresh),
                Trade.buyAt(2, fresh), Trade.sellAt(3, fresh), Trade.buyAt(4, fresh), Trade.sellAt(5, fresh));

        assertNumEquals(returnOverMaxDrawDown.calculate(fresh, freshRecord),
                returnOverMaxDrawDown.calculate(pruned, prunedRecord));
    }

    @Test
    public void sameBarRoundTripInASingleBarWindowKeepsItsRealizedReturn() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d).build();
        BaseTradingRecord gain = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(), new ZeroCostModel());
        gain.enter(0, numFactory.hundred(), numFactory.one());
        gain.exit(0, numFactory.numOf(110), numFactory.one());

        // 已实现的比率填满了唯一的空位；没有更早的空位可以重新合并。
        assertNumEquals(0.1, returnOverMaxDrawDown.calculate(series, gain));
    }

    @Test
    public void exitSeededAtTheConstrainedBeginCountsAsWindowReturn() {
        BarSeries series = ConstrainedSeriesSupport.offsetSeries("romad-seeded-begin", numFactory, 1, 3, 0, 100d, 100d,
                100d, 110d);
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(), new ZeroCostModel());
        record.enter(0, numFactory.hundred(), numFactory.one());
        record.exit(1, numFactory.numOf(105), numFactory.one());

        // 在第一个保留的 K 线（收盘价为 100）以 105 的价格卖出，实现 5%的盈利。
        // 窗口期间没有进行任何修剪操作，因此这并不计入窗口前的持仓。
        assertNumEquals(0.05, returnOverMaxDrawDown.calculate(series, record));
    }

    @Test
    public void testTradingRecordWithMultiplePositionsAllRepresentations() {
        // 多种持仓策略，包括获利和亏损的情况
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 110, 105, 115, 110, 120)
                .build();
        var tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series), Trade.buyAt(4, series), Trade.sellAt(5, series));

        // 总收益率 = (110/100) * (115/105) * (120/110) = 1.1 * 1.095... * 1.091...
        // ≈ 1.315 收益率 ≈ 0.315 最大回撤发生在 110 到 105 之间，之后会恢复，因此亏损约为 0.045 比率 ≈ 0.315 /
        // 0.045 ≈ 7.0

        var decimalCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL);
        var decimalResult = decimalCriterion.calculate(series, tradingRecord);
        // 验证这是一个正的比例
        assertTrue(decimalResult.isGreaterThan(numFactory.zero()));

        var multiplicativeCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var multiplicativeResult = multiplicativeCriterion.calculate(series, tradingRecord);
        // 应该是 1 + decimalResult，表示正的比例
        var expectedMultiplicative = decimalResult.plus(numFactory.one());
        assertNumEquals(expectedMultiplicative, multiplicativeResult);

        var percentageCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
        var percentageResult = percentageCriterion.calculate(series, tradingRecord);
        // 应该是 decimalResult * 100
        var expectedPercentage = decimalResult.multipliedBy(numFactory.numOf(100));
        assertNumEquals(expectedPercentage, percentageResult);
    }

    @Test
    public void testNoDrawdownReturnsNetReturnInCorrectRepresentation() {
        // 无亏损的持仓：以 100 的价格买入，以 110 的价格卖出，不会造成亏损
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 110, 115, 120).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        // 收益率 = (110/100) - 1 = 0.10

        var decimalCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL);
        var decimalResult = decimalCriterion.calculate(series, position);
        assertNumEquals(0.10, decimalResult);

        var multiplicativeCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var multiplicativeResult = multiplicativeCriterion.calculate(series, position);
        // 应将 0.10 的汇率转换为乘法形式：1 + 0.10 = 1.10
        assertNumEquals(1.10, multiplicativeResult);

        var percentageCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
        var percentageResult = percentageCriterion.calculate(series, position);
        // 应将 0.10 转换为百分比：0.10 * 100 = 10.0
        assertNumEquals(10.0, percentageResult);
    }

    @Test
    public void testNegativeReturnWithDrawdown() {
        // 持仓：以 100 买入，以 90 卖出（10%的亏损）
        // 回撤：从 100 降至 90 = 10% = 0.10
        // 当回撤等于亏损率时，比率 = -0.10 / 0.10 = -1.0
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 90, 95, 100).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        // 收益率 = (90/100) - 1 = -0.10
        // 回撤率 = 0.10（从进入到平仓）
        // 比率 = -0.10 / 0.10 = -1.0

        var decimalCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL);
        var decimalResult = decimalCriterion.calculate(series, position);
        assertNumEquals(-1.0, decimalResult);

        var multiplicativeCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var multiplicativeResult = multiplicativeCriterion.calculate(series, position);
        // 对于负比率：1 + (-1.0) = 0.0（乘法以 1 为基础）
        assertNumEquals(0.0, multiplicativeResult);

        var percentageCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
        var percentageResult = percentageCriterion.calculate(series, position);
        // 比率 * 100 = -1.0 * 100 = -100.0
        assertNumEquals(-100.0, percentageResult);
    }

    @Test
    public void testBoundaryCaseZeroRatio() {
        // 持仓：在 100 买入，价格涨至 105，然后跌至 100，最后在 105 卖出
        // 净收益率：(105/100) - 1 = 0.05
        // 回撤率：从峰值 105 降至谷值 100 = (105-100)/105 ≈ 0.0476
        // 比率 ≈ 0.05 / 0.0476 ≈ 1.05（接近 1.0）
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 105, 100, 105).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(3, series));

        var decimalCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL);
        var decimalResult = decimalCriterion.calculate(series, position);
        // 关闭后，比率应接近 1.0
        assertTrue(decimalResult.isGreaterThan(numFactory.zero()));
        assertTrue(decimalResult.isLessThanOrEqual(numFactory.numOf(2.0)));

        var multiplicativeCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var multiplicativeResult = multiplicativeCriterion.calculate(series, position);
        // 对于正比率：1 + decimalResult
        var expectedMultiplicative = decimalResult.plus(numFactory.one());
        assertNumEquals(expectedMultiplicative, multiplicativeResult);

        var percentageCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
        var percentageResult = percentageCriterion.calculate(series, position);
        // 比率 * 100
        var expectedPercentage = decimalResult.multipliedBy(numFactory.numOf(100));
        assertNumEquals(expectedPercentage, percentageResult);
    }

    @Test
    public void testNegativeRatioMultiplicativeUsesSharedConversion() {
        // 持仓：以 100 的价格买入，以 90 的价格卖出（10%的亏损），亏损额 = 10%
        // 收益率 = (90/100) - 1 = -0.10，回撤率 = 0.10，比率 = -1.0
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 90, 95, 100).build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        var rawRatio = numFactory.numOf(-0.10).dividedBy(numFactory.numOf(0.10));
        var multiplicativeCriterion = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.MULTIPLICATIVE);
        Num multiplicativeResult = multiplicativeCriterion.calculate(series, position);

        // MULTIPLICATIVE 是一个基于 1 的增长因子：1 加上比率，也适用于负比率，并且与其他分析指标使用的共享转换方式一致
        assertNumEquals(numFactory.one().plus(rawRatio), multiplicativeResult);
        assertNumEquals(ReturnRepresentation.MULTIPLICATIVE.toRepresentationFromRateOfReturn(rawRatio),
                multiplicativeResult);

        // 百分比、小数和对数保持原有的对应关系。
        Num decimalResult = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.DECIMAL).calculate(series,
                position);
        assertNumEquals(ReturnRepresentation.DECIMAL.toRepresentationFromRateOfReturn(rawRatio), decimalResult);
        assertNumEquals(-1.0, decimalResult);

        Num percentageResult = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE).calculate(series,
                position);
        assertNumEquals(ReturnRepresentation.PERCENTAGE.toRepresentationFromRateOfReturn(rawRatio), percentageResult);
        assertNumEquals(-100.0, percentageResult);

        Num logResult = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.LOG).calculate(series, position);
        assertNumEquals(ReturnRepresentation.LOG.toRepresentationFromRateOfReturn(rawRatio), logResult);
    }

    @Test
    public void matchesFreshSeriesAcrossWindowShapesAndPositionBoundaries() {
        for (ConstrainedSeriesSupport.CriterionWindowFixture fixture : ConstrainedSeriesSupport
                .criterionWindowFixtures(numFactory)) {
            for (EquityCurveMode mode : EquityCurveMode.values()) {
                for (OpenPositionHandling handling : OpenPositionHandling.values()) {
                    for (ReturnRepresentation representation : ReturnRepresentation.values()) {
                        var criterion = new ReturnOverMaxDrawdownCriterion(representation, mode, handling);
                        Num actual = criterion.calculate(fixture.series(), fixture.tradingRecord());
                        Num expected = criterion.calculate(fixture.equivalentSeries(), fixture.equivalentRecord(mode));
                        assertEquals(expected.doubleValue(), actual.doubleValue(), 1e-10,
                                fixture.name() + ": " + mode + "/" + handling + "/" + representation);
                        Position expectedPosition = fixture.equivalentPosition(mode);
                        if (fixture.position() != null && expectedPosition != null) {
                            Num actualPosition = criterion.calculate(fixture.series(), fixture.position());
                            Num expectedPositionValue = !fixture.position().isOpened() && expectedPosition.isOpened()
                                    ? criterion.calculate(fixture.equivalentSeries(), fixture.equivalentRecord(mode))
                                    : criterion.calculate(fixture.equivalentSeries(), expectedPosition);
                            assertEquals(expectedPositionValue.doubleValue(), actualPosition.doubleValue(), 1e-10,
                                    fixture.name() + ": position " + mode + "/" + handling + "/" + representation);
                        }
                    }
                }
            }
        }
    }
}
