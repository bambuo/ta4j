/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

import org.apache.commons.math3.stat.regression.SimpleRegression;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.statistics.SimpleLinearRegressionIndicator.SimpleLinearRegressionType;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class SimpleLinearRegressionIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private Indicator<Num> closePrice;

    public SimpleLinearRegressionIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @BeforeEach
    public void setUp() {
        double[] data = { 10, 20, 30, 40, 30, 40, 30, 20, 30, 50, 60, 70, 80 };
        closePrice = new ClosePriceIndicator(
                new MockBarSeriesBuilder().withNumFactory(numFactory).withData(data).build());
    }

    @Test
    public void notComputedLinearRegression() {

        var linearReg = new SimpleLinearRegressionIndicator(closePrice, 0);
        assertTrue(linearReg.getValue(0).isNaN());
        assertTrue(linearReg.getValue(1).isNaN());
        assertTrue(linearReg.getValue(2).isNaN());

        linearReg = new SimpleLinearRegressionIndicator(closePrice, 1);
        assertTrue(linearReg.getValue(0).isNaN());
        assertTrue(linearReg.getValue(1).isNaN());
        assertTrue(linearReg.getValue(2).isNaN());
    }

    @Test
    public void calculateLinearRegressionWithLessThan2ObservationsReturnsNaN() {
        var reg = new SimpleLinearRegressionIndicator(closePrice, 0);
        assertTrue(reg.getValue(0).isNaN());
        assertTrue(reg.getValue(3).isNaN());
        assertTrue(reg.getValue(6).isNaN());
        assertTrue(reg.getValue(9).isNaN());
        reg = new SimpleLinearRegressionIndicator(closePrice, 1);
        assertTrue(reg.getValue(0).isNaN());
        assertTrue(reg.getValue(3).isNaN());
        assertTrue(reg.getValue(6).isNaN());
        assertTrue(reg.getValue(9).isNaN());
    }

    @Test
    public void calculateLinearRegressionOn4Observations() {

        var reg = new SimpleLinearRegressionIndicator(closePrice, 4);
        assertNumEquals(20, reg.getValue(1));
        assertNumEquals(30, reg.getValue(2));

        SimpleRegression origReg = buildSimpleRegression(10, 20, 30, 40);
        assertNumEquals(40, reg.getValue(3));
        assertNumEquals(origReg.predict(3), reg.getValue(3));

        origReg = buildSimpleRegression(30, 40, 30, 40);
        assertNumEquals(origReg.predict(3), reg.getValue(5));

        origReg = buildSimpleRegression(30, 20, 30, 50);
        assertNumEquals(origReg.predict(3), reg.getValue(9));
    }

    @Test
    public void calculateLinearRegression() {
        double[] values = { 1, 2, 1.3, 3.75, 2.25 };
        var indicator = new ClosePriceIndicator(
                new MockBarSeriesBuilder().withNumFactory(numFactory).withData(values).build());
        var reg = new SimpleLinearRegressionIndicator(indicator, 5);

        SimpleRegression origReg = buildSimpleRegression(values);
        assertNumEquals(origReg.predict(4), reg.getValue(4));
    }

    @Test
    public void anchorsWindowAtBeginIndexAfterRemoval() {
        // 提取前四个收盘价（1..4），使得 beginIndex = 4；保留的收盘价
        // [5,6,7,8,9,10] 在 y = x + 1 的直线上，绝对索引为 4..9。
        BarSeries pruned = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
                .withMaxBarCount(6)
                .build();
        var reg = new SimpleLinearRegressionIndicator(new ClosePriceIndicator(pruned), 6);

        // 窗口[4..4]只有一个保留的观测值 -> 不足以构成一条记录
        assertTrue(reg.getValue(4).isNaN());
        // 窗口[4..7]、[4..8]和[4..9]都恰好位于y = x + 1 上
        assertNumEquals(8, reg.getValue(7));
        assertNumEquals(9, reg.getValue(8));
        assertNumEquals(10, reg.getValue(9));
    }

    @Test
    public void historicalReplacementAndExpirationUpdateAllRegressionOutputs() {
        BaseBarSeries series = (BaseBarSeries) new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6)
                .build();
        var close = new ClosePriceIndicator(series);
        var predicted = new SimpleLinearRegressionIndicator(close, 3, SimpleLinearRegressionType.Y);
        var slope = new SimpleLinearRegressionIndicator(close, 3, SimpleLinearRegressionType.SLOPE);
        var intercept = new SimpleLinearRegressionIndicator(close, 3, SimpleLinearRegressionType.INTERCEPT);
        for (int index = 0; index <= 3; index++) {
            predicted.getValue(index);
            slope.getValue(index);
            intercept.getValue(index);
        }
        Bar old = series.getBar(1);
        series.replaceBar(1,
                series.barBuilder()
                        .timePeriod(old.getTimePeriod())
                        .endTime(old.getEndTime())
                        .openPrice(20)
                        .highPrice(20)
                        .lowPrice(20)
                        .closePrice(20)
                        .volume(old.getVolume())
                        .build());

        assertNumEquals(1.0, predicted.getValue(3));
        assertNumEquals(-8.0, slope.getValue(3));
        assertNumEquals(25.0, intercept.getValue(3));
        assertNumEquals(5.0, predicted.getValue(4));
        assertNumEquals(1.0, slope.getValue(4));
        assertNumEquals(1.0, intercept.getValue(4));
    }

    /**
     * @param values 数值
     * @return 基于提供的数据进行简单的线性回归分析
     */
    private static SimpleRegression buildSimpleRegression(double... values) {
        SimpleRegression simpleReg = new SimpleRegression();
        for (int i = 0; i < values.length; i++) {
            simpleReg.addData(i, values[i]);
        }
        return simpleReg;
    }
}
