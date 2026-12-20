/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.ta4j.core.TestUtils.assertNumEquals;

import org.junit.jupiter.api.Test;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class ReturnRepresentationTest {

    @Test
    public void toRepresentationFromTotalReturn_Multiplicative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(1.12); // +12% 收益

        Num result = ReturnRepresentation.MULTIPLICATIVE.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(1.12, result);
    }

    @Test
    public void toRepresentationFromTotalReturn_Decimal() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(1.12); // +12% 收益

        Num result = ReturnRepresentation.DECIMAL.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(0.12, result);
    }

    @Test
    public void toRepresentationFromRateOfReturn_Multiplicative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num rateOfReturn = factory.numOf(0.12); // +12% 收益

        Num result = ReturnRepresentation.MULTIPLICATIVE.toRepresentationFromRateOfReturn(rateOfReturn);
        assertNumEquals(1.12, result);
    }

    @Test
    public void toRepresentationFromRateOfReturn_Decimal() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num rateOfReturn = factory.numOf(0.12); // +12% 收益

        Num result = ReturnRepresentation.DECIMAL.toRepresentationFromRateOfReturn(rateOfReturn);
        assertNumEquals(0.12, result);
    }

    @Test
    public void toRepresentationFromLogReturn_Multiplicative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num logReturn = factory.numOf(Math.log(1.12)); // +12%的涨幅记录

        Num result = ReturnRepresentation.MULTIPLICATIVE.toRepresentationFromLogReturn(logReturn);
        assertNumEquals(1.12, result);
    }

    @Test
    public void toRepresentationFromLogReturn_Decimal() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num logReturn = factory.numOf(Math.log(1.12)); // +12%的涨幅记录

        Num result = ReturnRepresentation.DECIMAL.toRepresentationFromLogReturn(logReturn);
        assertNumEquals(0.12, result);
    }

    @Test
    public void toTotalReturn_Multiplicative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num representedReturn = factory.numOf(1.12);

        Num result = ReturnRepresentation.MULTIPLICATIVE.toTotalReturn(representedReturn);
        assertNumEquals(1.12, result);
    }

    @Test
    public void toTotalReturn_Decimal() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num representedReturn = factory.numOf(0.12);

        Num result = ReturnRepresentation.DECIMAL.toTotalReturn(representedReturn);
        assertNumEquals(1.12, result);
    }

    @Test
    public void toRateOfReturn_Multiplicative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num representedReturn = factory.numOf(1.12);

        Num result = ReturnRepresentation.MULTIPLICATIVE.toRateOfReturn(representedReturn);
        assertNumEquals(0.12, result);
    }

    @Test
    public void toRateOfReturn_Decimal() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num representedReturn = factory.numOf(0.12);

        Num result = ReturnRepresentation.DECIMAL.toRateOfReturn(representedReturn);
        assertNumEquals(0.12, result);
    }

    @Test
    public void toTotalReturnFromLogReturn() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num logReturn = factory.numOf(Math.log(1.12));

        Num result = ReturnRepresentation.MULTIPLICATIVE.toTotalReturnFromLogReturn(logReturn);
        assertNumEquals(1.12, result);
    }

    @Test
    public void roundTripConversion_Multiplicative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num original = factory.numOf(1.12);

        // 转换为小数并反向转换
        Num rateOfReturn = ReturnRepresentation.MULTIPLICATIVE.toRateOfReturn(original);
        Num backToMultiplicative = ReturnRepresentation.DECIMAL.toTotalReturn(rateOfReturn);

        assertNumEquals(original, backToMultiplicative);
    }

    @Test
    public void roundTripConversion_Decimal() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num original = factory.numOf(0.1200000000000001);

        // 转换为乘法后，再转换回来。
        Num totalReturn = ReturnRepresentation.DECIMAL.toTotalReturn(original);
        Num backToDecimal = ReturnRepresentation.MULTIPLICATIVE.toRateOfReturn(totalReturn);

        assertNumEquals(original, backToDecimal);
    }

    @Test
    public void worksWithDecimalNumFactory() {
        NumFactory factory = DecimalNumFactory.getInstance();
        Num totalReturn = factory.numOf(1.12);

        Num result = ReturnRepresentation.DECIMAL.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(0.12, result);

        // 验证它使用的是相同的工厂
        assertEquals(factory.getClass(), result.getNumFactory().getClass());
    }

    @Test
    public void negativeReturns() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(0.85); // -15% 损失

        Num decimalResult = ReturnRepresentation.DECIMAL.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(-0.15, decimalResult);

        Num backToTotal = ReturnRepresentation.DECIMAL.toTotalReturn(decimalResult);
        assertNumEquals(0.85, backToTotal);
    }

    @Test
    public void zeroReturn() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(1.0); // 0% 变化

        Num decimalResult = ReturnRepresentation.DECIMAL.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(0.0, decimalResult);

        Num backToTotal = ReturnRepresentation.DECIMAL.toTotalReturn(decimalResult);
        assertNumEquals(1.0, backToTotal);
    }

    @Test
    public void toRepresentationFromTotalReturn_Percentage() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(1.05); // +5% 收益

        Num result = ReturnRepresentation.PERCENTAGE.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(5.0, result);
    }

    @Test
    public void toRepresentationFromTotalReturn_Percentage_100PercentGain() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(2.0); // +100%的涨幅

        Num result = ReturnRepresentation.PERCENTAGE.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(100.0, result);
    }

    @Test
    public void toRepresentationFromTotalReturn_Percentage_Negative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(0.85); // -15% 损失

        Num result = ReturnRepresentation.PERCENTAGE.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(-15.0, result);
    }

    @Test
    public void toRepresentationFromRateOfReturn_Percentage() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num rateOfReturn = factory.numOf(0.05); // +5% 收益

        Num result = ReturnRepresentation.PERCENTAGE.toRepresentationFromRateOfReturn(rateOfReturn);
        assertNumEquals(5.0, result);
    }

    @Test
    public void toRepresentationFromRateOfReturn_Percentage_Negative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num rateOfReturn = factory.numOf(-0.15); // -15% 损失

        Num result = ReturnRepresentation.PERCENTAGE.toRepresentationFromRateOfReturn(rateOfReturn);
        assertNumEquals(-15.0, result);
    }

    @Test
    public void toRepresentationFromLogReturn_Percentage() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num logReturn = factory.numOf(Math.log(1.12)); // +12%的涨幅记录

        Num result = ReturnRepresentation.PERCENTAGE.toRepresentationFromLogReturn(logReturn);
        assertNumEquals(12.0, result);
    }

    @Test
    public void toTotalReturn_Percentage() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num representedReturn = factory.numOf(5.0); // 5%的涨幅

        Num result = ReturnRepresentation.PERCENTAGE.toTotalReturn(representedReturn);
        assertNumEquals(1.05, result);
    }

    @Test
    public void toTotalReturn_Percentage_100PercentGain() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num representedReturn = factory.numOf(100.0); // 100%收益。

        Num result = ReturnRepresentation.PERCENTAGE.toTotalReturn(representedReturn);
        assertNumEquals(2.0, result);
    }

    @Test
    public void toTotalReturn_Percentage_Negative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num representedReturn = factory.numOf(-15.0); // -15% 损失

        Num result = ReturnRepresentation.PERCENTAGE.toTotalReturn(representedReturn);
        assertNumEquals(0.85, result);
    }

    @Test
    public void toRateOfReturn_Percentage() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num representedReturn = factory.numOf(5.0); // 5%的涨幅

        Num result = ReturnRepresentation.PERCENTAGE.toRateOfReturn(representedReturn);
        assertNumEquals(0.05, result);
    }

    @Test
    public void toRateOfReturn_Percentage_Negative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num representedReturn = factory.numOf(-15.0); // -15% 损失

        Num result = ReturnRepresentation.PERCENTAGE.toRateOfReturn(representedReturn);
        assertNumEquals(-0.15, result);
    }

    @Test
    public void roundTripConversion_Percentage() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num original = factory.numOf(5.000000000000004); // 5%的涨幅

        // 转换为总收益率再返回
        Num totalReturn = ReturnRepresentation.PERCENTAGE.toTotalReturn(original);
        Num backToPercentage = ReturnRepresentation.PERCENTAGE.toRepresentationFromTotalReturn(totalReturn);

        assertNumEquals(original, backToPercentage);
    }

    @Test
    public void roundTripConversion_Percentage_FromTotalReturn() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num original = factory.numOf(1.05); // +5%的收益作为总收益率

        // 转换为百分比并反向转换。
        Num percentage = ReturnRepresentation.PERCENTAGE.toRepresentationFromTotalReturn(original);
        Num backToTotal = ReturnRepresentation.PERCENTAGE.toTotalReturn(percentage);

        assertNumEquals(original, backToTotal);
    }

    @Test
    public void roundTripConversion_Percentage_FromRateOfReturn() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num original = factory.numOf(0.05); // +5%的收益作为收益率

        // 转换为百分比并反向转换。
        Num percentage = ReturnRepresentation.PERCENTAGE.toRepresentationFromRateOfReturn(original);
        Num backToRate = ReturnRepresentation.PERCENTAGE.toRateOfReturn(percentage);

        assertNumEquals(original, backToRate);
    }

    @Test
    public void percentageWorksWithDecimalNumFactory() {
        NumFactory factory = DecimalNumFactory.getInstance();
        Num totalReturn = factory.numOf(1.05); // +5% 收益

        Num result = ReturnRepresentation.PERCENTAGE.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(5.0, result);

        // 验证它使用的是相同的工厂
        assertEquals(factory.getClass(), result.getNumFactory().getClass());
    }

    @Test
    public void percentageNegativeReturns() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(0.85); // -15% 损失

        Num percentageResult = ReturnRepresentation.PERCENTAGE.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(-15.0, percentageResult);

        Num backToTotal = ReturnRepresentation.PERCENTAGE.toTotalReturn(percentageResult);
        assertNumEquals(0.85, backToTotal);
    }

    @Test
    public void percentageZeroReturn() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(1.0); // 0% 变化

        Num percentageResult = ReturnRepresentation.PERCENTAGE.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(0.0, percentageResult);

        Num backToTotal = ReturnRepresentation.PERCENTAGE.toTotalReturn(percentageResult);
        assertNumEquals(1.0, backToTotal);
    }

    @Test
    public void toRepresentationFromTotalReturn_Log() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(1.12); // +12% 收益

        Num result = ReturnRepresentation.LOG.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(Math.log(1.12), result);
    }

    @Test
    public void toRepresentationFromTotalReturn_Log_100PercentGain() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(2.0); // +100%的涨幅

        Num result = ReturnRepresentation.LOG.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(Math.log(2.0), result);
    }

    @Test
    public void toRepresentationFromTotalReturn_Log_Negative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(0.85); // -15% 损失

        Num result = ReturnRepresentation.LOG.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(Math.log(0.85), result);
    }

    @Test
    public void toRepresentationFromRateOfReturn_Log() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num rateOfReturn = factory.numOf(0.12); // +12% 收益

        Num result = ReturnRepresentation.LOG.toRepresentationFromRateOfReturn(rateOfReturn);
        assertNumEquals(Math.log(1.12), result);
    }

    @Test
    public void toRepresentationFromRateOfReturn_Log_Negative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num rateOfReturn = factory.numOf(-0.15); // -15% 损失

        Num result = ReturnRepresentation.LOG.toRepresentationFromRateOfReturn(rateOfReturn);
        assertNumEquals(Math.log(0.85), result);
    }

    @Test
    public void toRepresentationFromLogReturn_Log() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num logReturn = factory.numOf(Math.log(1.12)); // +12%的涨幅记录

        Num result = ReturnRepresentation.LOG.toRepresentationFromLogReturn(logReturn);
        assertNumEquals(Math.log(1.12), result);
    }

    @Test
    public void toTotalReturn_Log() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num logReturn = factory.numOf(Math.log(1.12)); // +12%的涨幅记录

        Num result = ReturnRepresentation.LOG.toTotalReturn(logReturn);
        assertNumEquals(1.12, result);
    }

    @Test
    public void toTotalReturn_Log_100PercentGain() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num logReturn = factory.numOf(Math.log(2.0)); // +100% 收益记录

        Num result = ReturnRepresentation.LOG.toTotalReturn(logReturn);
        assertNumEquals(2.0, result);
    }

    @Test
    public void toTotalReturn_Log_Negative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num logReturn = factory.numOf(Math.log(0.85)); // -15% 损失的记录

        Num result = ReturnRepresentation.LOG.toTotalReturn(logReturn);
        assertNumEquals(0.85, result);
    }

    @Test
    public void toRateOfReturn_Log() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num logReturn = factory.numOf(Math.log(1.12)); // +12%的涨幅记录

        Num result = ReturnRepresentation.LOG.toRateOfReturn(logReturn);
        assertNumEquals(0.12, result);
    }

    @Test
    public void toRateOfReturn_Log_Negative() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num logReturn = factory.numOf(Math.log(0.85)); // -15% 损失的记录

        Num result = ReturnRepresentation.LOG.toRateOfReturn(logReturn);
        assertNumEquals(-0.15, result);
    }

    @Test
    public void roundTripConversion_Log() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num original = factory.numOf(Math.log(1.12)); // +12%的涨幅记录

        // 转换为总收益率再返回
        Num totalReturn = ReturnRepresentation.LOG.toTotalReturn(original);
        Num backToLog = ReturnRepresentation.LOG.toRepresentationFromTotalReturn(totalReturn);

        assertNumEquals(original, backToLog);
    }

    @Test
    public void roundTripConversion_Log_FromTotalReturn() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num original = factory.numOf(1.12); // +12%的收益作为总收益率

        // 将数据转换为对数形式并反向转换
        Num logReturn = ReturnRepresentation.LOG.toRepresentationFromTotalReturn(original);
        Num backToTotal = ReturnRepresentation.LOG.toTotalReturn(logReturn);

        assertNumEquals(original, backToTotal);
    }

    @Test
    public void roundTripConversion_Log_FromRateOfReturn() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num original = factory.numOf(0.1200000000000001); // +12%的收益作为收益率

        // 将数据转换为对数形式并反向转换
        Num logReturn = ReturnRepresentation.LOG.toRepresentationFromRateOfReturn(original);
        Num backToRate = ReturnRepresentation.LOG.toRateOfReturn(logReturn);

        assertNumEquals(original, backToRate);
    }

    @Test
    public void logWorksWithDecimalNumFactory() {
        NumFactory factory = DecimalNumFactory.getInstance();
        Num totalReturn = factory.numOf(1.12); // +12% 收益

        Num result = ReturnRepresentation.LOG.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(Math.log(1.12), result);

        // 验证它使用的是相同的工厂
        assertEquals(factory.getClass(), result.getNumFactory().getClass());
    }

    @Test
    public void logNegativeReturns() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(0.85); // -15% 损失

        Num logResult = ReturnRepresentation.LOG.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(Math.log(0.85), logResult);

        Num backToTotal = ReturnRepresentation.LOG.toTotalReturn(logResult);
        assertNumEquals(0.85, backToTotal);
    }

    @Test
    public void logZeroReturn() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num totalReturn = factory.numOf(1.0); // 0% 变化

        Num logResult = ReturnRepresentation.LOG.toRepresentationFromTotalReturn(totalReturn);
        assertNumEquals(0.0, logResult);

        Num backToTotal = ReturnRepresentation.LOG.toTotalReturn(logResult);
        assertNumEquals(1.0, backToTotal);
    }
}
