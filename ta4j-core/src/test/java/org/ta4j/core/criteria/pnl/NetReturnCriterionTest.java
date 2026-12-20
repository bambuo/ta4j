/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.ta4j.core.TestUtils.assertNumEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Trade;
import org.ta4j.core.analysis.cost.FixedTransactionCostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.ReturnRepresentationPolicy;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class NetReturnCriterionTest extends AbstractPnlCriterionTest {

    public NetReturnCriterionTest(NumFactory numFactory) {
        super(params -> new NetReturnCriterion(), numFactory);
    }

    @Override
    protected void handleCalculateWithProfits(Num result) {
        assertNumEquals(1.2132143907, result);
    }

    @Override
    protected void handleCalculateWithLosses(Num result) {
        assertNumEquals(0.6389241251, result);
    }

    @Override
    protected void handleCalculateOnlyWithProfitPositions(Num result) {
        assertNumEquals(1.155, result);
    }

    @Override
    protected void handleCalculateOnlyWithProfitPositions2(Num result) {
        assertNumEquals(1.26, result);
    }

    @Override
    protected void handleCalculateOnlyWithLossPositions(Num result) {
        assertNumEquals(0.665, result);
    }

    @Override
    protected void handleCalculateProfitWithShortPositions(Num result) {
        assertNumEquals(0.5413533835, result);
    }

    @Override
    protected void handleBetterThan(AnalysisCriterion criterion) {
        assertTrue(criterion.betterThan(numOf(2.0), numOf(1.5)));
        assertFalse(criterion.betterThan(numOf(1.5), numOf(2.0)));
    }

    @Override
    protected void handleCalculateOneOpenPositionShouldReturnZero() {
        openedPositionUtils.testCalculateOneOpenPositionShouldReturnExpectedValue(numFactory, getCriterion(), 1);
    }

    @Override
    protected void handleCalculateWithOpenedPosition(Num result) {
        assertNumEquals(1.10, result);
    }

    @Override
    protected void handleCalculateWithNoPositions(Num result) {
        assertNumEquals(1, result);
    }

    @Test
    public void calculatePositionWithDecimal_Profit() {
        // 测试：100 -> 105，每笔交易的交易成本 = 1
        // 进入：netPrice = 100 + 1/1 = 101，entryValue = 101
        // 平仓：netPrice = 105 - 1/1 = 104，exitValue = 104
        // 净利润 = 104 - 101 = 3
        // 净收益率 = 3/101 = 0.02970297... 比率，1.02970297... 总收益率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var cost = new FixedTransactionCostModel(1);
        var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
        var position = record.getLastPosition();

        var criterion = new NetReturnCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, position);

        assertNumEquals(0.02970297029702973, result);
    }

    @Test
    public void calculatePositionWithMultiplicative_Profit() {
        // 测试：100 -> 105，每笔交易的交易成本 = 1
        // 进入：netPrice = 100 + 1/1 = 101，entryValue = 101
        // 平仓：netPrice = 105 - 1/1 = 104，exitValue = 104
        // 净利润 = 104 - 101 = 3
        // 净收益率 = 3/101 = 0.02970297... 比率，1.02970297... 总收益率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var cost = new FixedTransactionCostModel(1);
        var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
        var position = record.getLastPosition();

        var criterion = new NetReturnCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var result = criterion.calculate(series, position);

        assertNumEquals(1.0297029702970297, result);
    }

    @Test
    public void calculatePositionWithPercentage_Profit() {
        // 测试：100 -> 105，每笔交易的交易成本 = 1
        // 进入：netPrice = 100 + 1/1 = 101，entryValue = 101
        // 平仓：netPrice = 105 - 1/1 = 104，exitValue = 104
        // 净利润 = 104 - 101 = 3
        // 净收益率 = 3/101 = 0.02970297... 比率，1.02970297... 总收益率，
        // 2.970297% 百分比
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var cost = new FixedTransactionCostModel(1);
        var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
        var position = record.getLastPosition();

        var criterion = new NetReturnCriterion(ReturnRepresentation.PERCENTAGE);
        var result = criterion.calculate(series, position);

        assertNumEquals(2.970297029702973, result);
    }

    @Test
    public void calculatePositionWithLog_Profit() {
        // 测试：100 -> 105，每笔交易的交易成本 = 1
        // 进入：netPrice = 100 + 1/1 = 101，entryValue = 101
        // 平仓：netPrice = 105 - 1/1 = 104，exitValue = 104
        // 净利润 = 104 - 101 = 3
        // 净收益率 = 3/101 = 0.02970297... 比率，1.02970297... 总收益率，
        // ln(1.02970297...)的对数收益率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var cost = new FixedTransactionCostModel(1);
        var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
        var position = record.getLastPosition();

        var criterion = new NetReturnCriterion(ReturnRepresentation.LOG);
        var result = criterion.calculate(series, position);

        assertNumEquals(Math.log(1.0297029702970297), result);
    }

    @Test
    public void calculatePositionWithDecimal_Loss() {
        // 测试：从 100 降至 95，每笔交易的成本为 1
        // 进入：netPrice = 100 + 1/1 = 101，entryValue = 101
        // 平仓条件：netPrice = 95 - 1/1 = 94，exitValue = 94
        // 净损失 = 94 - 101 = -7
        // 净收益率 = -7/101 = -0.06930693... 比率，0.93069306... 总收益率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 95)
                .build();
        var cost = new FixedTransactionCostModel(1);
        var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
        var position = record.getLastPosition();

        var criterion = new NetReturnCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, position);

        assertNumEquals(-0.06930693069306937, result);
    }

    @Test
    public void calculatePositionWithMultiplicative_Loss() {
        // 测试：从 100 降至 95，每笔交易的成本为 1
        // 进入：netPrice = 100 + 1/1 = 101，entryValue = 101
        // 平仓条件：netPrice = 95 - 1/1 = 94，exitValue = 94
        // 净损失 = 94 - 101 = -7
        // 净收益率 = -7/101 = -0.06930693... 比率，0.93069306... 总收益率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 95)
                .build();
        var cost = new FixedTransactionCostModel(1);
        var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
        var position = record.getLastPosition();

        var criterion = new NetReturnCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var result = criterion.calculate(series, position);

        assertNumEquals(0.9306930693069306, result);
    }

    @Test
    public void calculatePositionWithDecimal_OpenPosition() {
        // 未平仓头寸应返回 0.0，表示中性状态
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var record = new BaseTradingRecord();
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        var position = record.getCurrentPosition();

        var criterion = new NetReturnCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, position);

        assertNumEquals(0.0, result);
    }

    @Test
    public void calculatePositionWithMultiplicative_OpenPosition() {
        // 未平仓头寸的 MULTIPLICATIVE（中性）参数应返回 1.0。
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var record = new BaseTradingRecord();
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        var position = record.getCurrentPosition();

        var criterion = new NetReturnCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var result = criterion.calculate(series, position);

        assertNumEquals(1.0, result);
    }

    @Test
    public void calculateTradingRecordWithDecimal_MultiplePositions() {
        // 测试：100->105 和 100->110，每笔交易的交易成本为 1
        // 持仓 1：开仓价=101，平仓价=104，收益率=3/101=0.02970297...
        // 总数=1.02970297...
        // 持仓 2：进入=101，平仓=109，收益率=8/101=0.07920792...
        // 总计=1.07920792...
        // 计算结果：1.02970297... * 1.07920792... = 1.11126360... 总收益率，
        // 0.11126360... 比率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105, 100, 110)
                .build();
        var cost = new FixedTransactionCostModel(1);
        var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
        record.enter(2, series.getBar(2).getClosePrice(), series.numFactory().one());
        record.exit(3, series.getBar(3).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());

        var criterion = new NetReturnCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, record);

        assertEquals(0.11126360160768556, result.doubleValue(), 0.0001);
    }

    @Test
    public void calculateTradingRecordWithMultiplicative_MultiplePositions() {
        // 测试：100->105 和 100->110，每笔交易的交易成本为 1
        // 持仓 1：开仓价=101，平仓价=104，收益率=3/101=0.02970297...
        // 总数=1.02970297...
        // 持仓 2：进入=101，平仓=109，收益率=8/101=0.07920792...
        // 总计=1.07920792...
        // 组合结果：1.02970297... * 1.07920792... = 1.11126360... 总收益率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105, 100, 110)
                .build();
        var cost = new FixedTransactionCostModel(1);
        var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
        record.enter(2, series.getBar(2).getClosePrice(), series.numFactory().one());
        record.exit(3, series.getBar(3).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());

        var criterion = new NetReturnCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var result = criterion.calculate(series, record);

        assertEquals(1.1112636016076856, result.doubleValue(), 0.0001);
    }

    @Test
    public void calculateTradingRecordWithDecimal_NoPositions() {
        // 没有任何持仓的返回值应为 0.0，表示中性状态。
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var record = new BaseTradingRecord();

        var criterion = new NetReturnCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, record);

        assertNumEquals(0.0, result);
    }

    @Test
    public void calculateTradingRecordWithMultiplicative_NoPositions() {
        // 没有位置应返回 1.0 作为乘法结果（中性）
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var record = new BaseTradingRecord();

        var criterion = new NetReturnCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var result = criterion.calculate(series, record);

        assertNumEquals(1.0, result);
    }

    @Test
    public void calculateTradingRecordWithDecimal_MixedProfitLoss() {
        // 测试：100->95 和 100->110，每笔交易的交易成本为 1
        // 持仓 1：开仓价=101，平仓价=94，收益率=-7/101=-0.06930693...，
        // 总数=0.93069306...
        // 持仓 2：进入=101，平仓=109，收益率=8/101=0.07920792...
        // 总计=1.07920792...
        // 计算结果：0.93069306... * 1.07920792... = 1.00435643... 总收益率
        // 0.00435643... 比率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 95, 100, 110)
                .build();
        var cost = new FixedTransactionCostModel(1);
        var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
        record.enter(2, series.getBar(2).getClosePrice(), series.numFactory().one());
        record.exit(3, series.getBar(3).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());

        var criterion = new NetReturnCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, record);

        assertEquals(0.00435643, result.doubleValue(), 0.0001);
    }

    @Test
    public void calculateTradingRecordWithMultiplicative_MixedProfitLoss() {
        // 测试：100->95 和 100->110，每笔交易的交易成本为 1
        // 持仓 1：开仓价=101，平仓价=94，收益率=-7/101=-0.06930693...，
        // 总数=0.93069306...
        // 持仓 2：进入=101，平仓=109，收益率=8/101=0.07920792...
        // 总计=1.07920792...
        // 组合结果：0.93069306... * 1.07920792... = 1.00435643... 总收益率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 95, 100, 110)
                .build();
        var cost = new FixedTransactionCostModel(1);
        var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
        record.enter(2, series.getBar(2).getClosePrice(), series.numFactory().one());
        record.exit(3, series.getBar(3).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());

        var criterion = new NetReturnCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var result = criterion.calculate(series, record);

        assertEquals(1.00435643, result.doubleValue(), 0.0001);
    }

    @Test
    public void defaultConstructorUsesGlobalDefault() {
        // 请确认默认构造方法是否使用了 ReturnRepresentationPolicy.getDefaultRepresentation()。
        var originalDefault = ReturnRepresentationPolicy.getDefaultRepresentation();

        try {
            // 设置已知的默认参数
            ReturnRepresentationPolicy.setDefaultRepresentation(ReturnRepresentation.DECIMAL);

            var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                    .withData(100, 105)
                    .build();
            var cost = new FixedTransactionCostModel(1);
            var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
            record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
            record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
            var position = record.getLastPosition();

            // 使用默认构造方法
            var criterion = new NetReturnCriterion();
            var result = criterion.calculate(series, position);

            // 应使用 DECIMAL 类型（0.02970297...，而非 1.02970297...）来表示数据。
            assertNumEquals(0.02970297029702973, result);

            // 更改默认设置并确认已使用
            ReturnRepresentationPolicy.setDefaultRepresentation(ReturnRepresentation.MULTIPLICATIVE);
            var criterion2 = new NetReturnCriterion();
            var result2 = criterion2.calculate(series, position);

            // 应使用乘法（1.02970297…，而不是 0.02970297…）进行计算。
            assertNumEquals(1.0297029702970297, result2);
        } finally {
            // 恢复默认设置
            ReturnRepresentationPolicy.setDefaultRepresentation(originalDefault);
        }
    }

    @Test
    public void explicitRepresentationOverridesDefault() {
        // 确认在构造方法重写中显式表示，以覆盖全局默认值。
        var originalDefault = ReturnRepresentationPolicy.getDefaultRepresentation();

        try {
            // 将全局默认值设置为乘法
            ReturnRepresentationPolicy.setDefaultRepresentation(ReturnRepresentation.MULTIPLICATIVE);

            var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                    .withData(100, 105)
                    .build();
            var cost = new FixedTransactionCostModel(1);
            var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
            record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
            record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
            var position = record.getLastPosition();

            // 明确使用 DECIMAL
            var criterion = new NetReturnCriterion(ReturnRepresentation.DECIMAL);
            var result = criterion.calculate(series, position);

            // 应使用明确的 DECIMAL (0.02970297...)，而不是默认的 MULTIPLICATIVE (1.02970297...)
            assertNumEquals(0.02970297029702973, result);
        } finally {
            // 恢复默认设置
            ReturnRepresentationPolicy.setDefaultRepresentation(originalDefault);
        }
    }

    @Test
    public void worksWithDecimalNumFactory() {
        // 验证其适用于 DecimalNumFactory 版本（不仅限于 DoubleNumFactory 版本）
        var series = new MockBarSeriesBuilder().withNumFactory(DecimalNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var cost = new FixedTransactionCostModel(1);
        var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
        var position = record.getLastPosition();

        var criterion = new NetReturnCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, position);

        assertNumEquals(0.02970297029702973, result);
    }

    @Test
    public void betterThanWorksWithBothRepresentations() {
        // 验证 betterThan()在两种表示方式下都能正确运行
        var criterionRate = new NetReturnCriterion(ReturnRepresentation.DECIMAL);
        var criterionTotal = new NetReturnCriterion(ReturnRepresentation.MULTIPLICATIVE);

        // 双方应正确识别 0.05 > 0.03（比率）或 1.05 > 1.03（总数）
        var factory = DoubleNumFactory.getInstance();
        assertEquals(true, criterionRate.betterThan(factory.numOf(0.05), factory.numOf(0.03)));
        assertEquals(true, criterionTotal.betterThan(factory.numOf(1.05), factory.numOf(1.03)));
        assertEquals(false, criterionRate.betterThan(factory.numOf(0.03), factory.numOf(0.05)));
        assertEquals(false, criterionTotal.betterThan(factory.numOf(1.03), factory.numOf(1.05)));
    }

    @Test
    public void zeroEntryValueReturnsOne() {
        // 边缘情况：无论如何表示，零进入值应返回 1.0（中性值）。
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).withData(0, 105).build();
        // 使用零价格创建一个入口值为零的持仓
        var record = new BaseTradingRecord();
        record.enter(0, series.numFactory().zero(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), series.numFactory().one());
        var position = record.getLastPosition();

        var criterionRate = new NetReturnCriterion(ReturnRepresentation.DECIMAL);
        var criterionTotal = new NetReturnCriterion(ReturnRepresentation.MULTIPLICATIVE);

        var resultRate = criterionRate.calculate(series, position);
        var resultTotal = criterionTotal.calculate(series, position);

        // 当输入值为零时，calculateReturn 返回 1.0（中性）。十进制：1.0 -> 0.0，乘法：1.0 -> 1.0
        assertNumEquals(0.0, resultRate);
        assertNumEquals(1.0, resultTotal);
    }

    @Test
    public void largePercentageChange() {
        // 测试具有较大百分比变化的情况：100 -> 200，交易成本=1
        // 交易
        // 进入：netPrice = 100 + 1/1 = 101，entryValue = 101
        // 平仓点：netPrice = 200 - 1/1 = 199，exitValue = 199
        // 净利润 = 199 - 101 = 98
        // 净收益率 = 98/101 = 0.97029702... 比率，1.97029702... 总收益率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 200)
                .build();
        var cost = new FixedTransactionCostModel(1);
        var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
        var position = record.getLastPosition();

        var criterionRate = new NetReturnCriterion(ReturnRepresentation.DECIMAL);
        var criterionTotal = new NetReturnCriterion(ReturnRepresentation.MULTIPLICATIVE);

        var resultRate = criterionRate.calculate(series, position);
        var resultTotal = criterionTotal.calculate(series, position);

        assertNumEquals(0.9702970297029703, resultRate);
        assertNumEquals(1.9702970297029703, resultTotal);
    }

    @Test
    public void largeLossPercentageChange() {
        // 测试大损失情况：100 -> 50，每笔交易的交易成本为 1
        // 进入：netPrice = 100 + 1/1 = 101，entryValue = 101
        // 平仓：netPrice = 50 - 1/1 = 49，exitValue = 49
        // 净损失 = 49 - 101 = -52
        // 净收益率 = -52/101 = -0.51485148... 比率，0.48514851... 总收益率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 50)
                .build();
        var cost = new FixedTransactionCostModel(1);
        var record = new BaseTradingRecord(Trade.TradeType.BUY, cost, new ZeroCostModel());
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), record.getCurrentPosition().getEntry().getAmount());
        var position = record.getLastPosition();

        var criterionRate = new NetReturnCriterion(ReturnRepresentation.DECIMAL);
        var criterionTotal = new NetReturnCriterion(ReturnRepresentation.MULTIPLICATIVE);

        var resultRate = criterionRate.calculate(series, position);
        var resultTotal = criterionTotal.calculate(series, position);

        assertNumEquals(-0.5148514851485149, resultRate);
        assertNumEquals(0.48514851485148514, resultTotal);
    }
}
