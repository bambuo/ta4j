/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.ta4j.core.TestUtils.assertNumEquals;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.ReturnRepresentationPolicy;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;

/**
 * 在 {@link AbstractProfitLossPercentageCriterion} 中测试
 * {@link ReturnRepresentation} 功能。
 */
public class AbstractProfitLossPercentageCriterionReturnRepresentationTest {

    @Test
    public void calculatePositionWithRateOfReturn_Profit() {
        // 测试：100 -> 105 = 5% 收益
        // 比率：0.05，总收益率：1.05
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, position);

        assertNumEquals(0.05, result);
    }

    @Test
    public void calculatePositionWithTotalReturn_Profit() {
        // 测试：100 -> 105 = 5% 收益
        // 比率：0.05，总收益率：1.05
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var result = criterion.calculate(series, position);

        assertNumEquals(1.05, result);
    }

    @Test
    public void calculatePositionWithRateOfReturn_Loss() {
        // 测试：100 -> 95 = 负 5%的亏损
        // 比率：-0.05，总收益率：0.95
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 95)
                .build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, position);

        assertNumEquals(-0.05, result);
    }

    @Test
    public void calculatePositionWithTotalReturn_Loss() {
        // 测试：100 -> 95 = 负 5%的亏损
        // 比率：-0.05，总收益率：0.95
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 95)
                .build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var result = criterion.calculate(series, position);

        assertNumEquals(0.95, result);
    }

    @Test
    public void calculatePositionWithRateOfReturn_OpenPosition() {
        // 未平仓头寸应返回 0.0，表示中性状态
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var record = new BaseTradingRecord();
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        var position = record.getCurrentPosition();

        var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, position);

        assertNumEquals(0.0, result);
    }

    @Test
    public void calculatePositionWithTotalReturn_OpenPosition() {
        // 未平仓头寸的 MULTIPLICATIVE（中性）参数应返回 1.0。
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var record = new BaseTradingRecord();
        record.enter(0, series.getBar(0).getClosePrice(), series.numFactory().one());
        var position = record.getCurrentPosition();

        var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var result = criterion.calculate(series, position);

        assertNumEquals(1.0, result);
    }

    @Test
    public void calculateTradingRecordWithRateOfReturn_MultiplePositions() {
        // 测试：100->105（5%），100->110（10%）
        // 组合：(5+10)/200 = 7.5% = 0.075 的收益率，总收益率为 1.075
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105, 100, 110)
                .build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series), Trade.buyAt(2, series),
                Trade.sellAt(3, series));

        var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, record);

        assertNumEquals(0.075, result);
    }

    @Test
    public void calculateTradingRecordWithTotalReturn_MultiplePositions() {
        // 测试：100->105（5%），100->110（10%）
        // 组合：(5+10)/200 = 7.5% = 0.075 的收益率，总收益率为 1.075
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105, 100, 110)
                .build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series), Trade.buyAt(2, series),
                Trade.sellAt(3, series));

        var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var result = criterion.calculate(series, record);

        assertNumEquals(1.075, result);
    }

    @Test
    public void calculateTradingRecordWithRateOfReturn_NoPositions() {
        // 没有任何持仓的返回值应为 0.0，表示中性状态。
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var record = new BaseTradingRecord();

        var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, record);

        assertNumEquals(0.0, result);
    }

    @Test
    public void calculateTradingRecordWithTotalReturn_NoPositions() {
        // 没有位置应返回 1.0 作为乘法结果（中性）
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var record = new BaseTradingRecord();

        var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var result = criterion.calculate(series, record);

        assertNumEquals(1.0, result);
    }

    @Test
    public void calculateTradingRecordWithRateOfReturn_MixedProfitLoss() {
        // 测试结果：100->95（-5%），100->110（10%）
        // 组合：(-5+10)/200 = 2.5% = 0.025 收益率，1.025 总收益率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 95, 100, 110)
                .build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series), Trade.buyAt(2, series),
                Trade.sellAt(3, series));

        var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, record);

        assertNumEquals(0.025, result);
    }

    @Test
    public void calculateTradingRecordWithTotalReturn_MixedProfitLoss() {
        // 测试结果：100->95（-5%），100->110（10%）
        // 组合：(-5+10)/200 = 2.5% = 0.025 收益率，1.025 总收益率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 95, 100, 110)
                .build();
        var record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series), Trade.buyAt(2, series),
                Trade.sellAt(3, series));

        var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var result = criterion.calculate(series, record);

        assertNumEquals(1.025, result);
    }

    @Test
    public void grossProfitLossPercentageCriterionWithRateOfReturn() {
        // 测试 GrossProfitLossPercentageCriterion 的十进制精度
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        var criterion = new GrossProfitLossPercentageCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, position);

        assertNumEquals(0.05, result);
    }

    @Test
    public void grossProfitLossPercentageCriterionWithTotalReturn() {
        // 测试 GrossProfitLossPercentageCriterion，使用乘法方法
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 105)
                .build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        var criterion = new GrossProfitLossPercentageCriterion(ReturnRepresentation.MULTIPLICATIVE);
        var result = criterion.calculate(series, position);

        assertNumEquals(1.05, result);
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
            var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

            // 使用默认构造方法
            var criterion = new NetProfitLossPercentageCriterion();
            var result = criterion.calculate(series, position);

            // 应使用 DECIMAL (0.05，而非 1.05)
            assertNumEquals(0.05, result);

            // 更改默认设置并确认已使用
            ReturnRepresentationPolicy.setDefaultRepresentation(ReturnRepresentation.MULTIPLICATIVE);
            var criterion2 = new NetProfitLossPercentageCriterion();
            var result2 = criterion2.calculate(series, position);

            // 应使用乘法因子（1.05，而非 0.05）
            assertNumEquals(1.05, result2);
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
            var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

            // 明确使用 DECIMAL
            var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.DECIMAL);
            var result = criterion.calculate(series, position);

            // 应使用明确的 DECIMAL (0.05) 而不是默认的 MULTIPLICATIVE (1.05)
            assertNumEquals(0.05, result);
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
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        var criterion = new NetProfitLossPercentageCriterion(ReturnRepresentation.DECIMAL);
        var result = criterion.calculate(series, position);

        assertNumEquals(0.05, result);
    }

    @Test
    public void betterThanWorksWithBothRepresentations() {
        // 验证 betterThan()在两种表示方式下都能正确运行
        var criterionRate = new NetProfitLossPercentageCriterion(ReturnRepresentation.DECIMAL);
        var criterionTotal = new NetProfitLossPercentageCriterion(ReturnRepresentation.MULTIPLICATIVE);

        // 双方应正确识别 0.05 > 0.03（比率）或 1.05 > 1.03（总数）
        var factory = DoubleNumFactory.getInstance();
        assertEquals(true, criterionRate.betterThan(factory.numOf(0.05), factory.numOf(0.03)));
        assertEquals(true, criterionTotal.betterThan(factory.numOf(1.05), factory.numOf(1.03)));
        assertEquals(false, criterionRate.betterThan(factory.numOf(0.03), factory.numOf(0.05)));
        assertEquals(false, criterionTotal.betterThan(factory.numOf(1.03), factory.numOf(1.05)));
    }

    @Test
    public void zeroEntryValueReturnsZero() {
        // 特殊情况：无论如何表示，零进入价值应返回零。
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).withData(0, 105).build();
        // 使用零价格创建一个入口值为零的持仓
        var record = new BaseTradingRecord();
        record.enter(0, series.numFactory().zero(), series.numFactory().one());
        record.exit(1, series.getBar(1).getClosePrice(), series.numFactory().one());
        var position = record.getLastPosition();

        var criterionRate = new NetProfitLossPercentageCriterion(ReturnRepresentation.DECIMAL);
        var criterionTotal = new NetProfitLossPercentageCriterion(ReturnRepresentation.MULTIPLICATIVE);

        var resultRate = criterionRate.calculate(series, position);
        var resultTotal = criterionTotal.calculate(series, position);

        assertNumEquals(0.0, resultRate);
        assertNumEquals(0.0, resultTotal);
    }

    @Test
    public void largePercentageChange() {
        // 测试具有较大百分比变化的情况：100 -> 200 = 100% = 1.0 的速率，2.0 的总量
        // 返回
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 200)
                .build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        var criterionRate = new NetProfitLossPercentageCriterion(ReturnRepresentation.DECIMAL);
        var criterionTotal = new NetProfitLossPercentageCriterion(ReturnRepresentation.MULTIPLICATIVE);

        var resultRate = criterionRate.calculate(series, position);
        var resultTotal = criterionTotal.calculate(series, position);

        assertNumEquals(1.0, resultRate);
        assertNumEquals(2.0, resultTotal);
    }

    @Test
    public void largeLossPercentageChange() {
        // 测试亏损幅度：100 -> 50 = -50% = -0.5 的收益率，0.5 的总收益率
        var series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(100, 50)
                .build();
        var position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        var criterionRate = new NetProfitLossPercentageCriterion(ReturnRepresentation.DECIMAL);
        var criterionTotal = new NetProfitLossPercentageCriterion(ReturnRepresentation.MULTIPLICATIVE);

        var resultRate = criterionRate.calculate(series, position);
        var resultTotal = criterionTotal.calculate(series, position);

        assertNumEquals(-0.5, resultRate);
        assertNumEquals(0.5, resultTotal);
    }
}
