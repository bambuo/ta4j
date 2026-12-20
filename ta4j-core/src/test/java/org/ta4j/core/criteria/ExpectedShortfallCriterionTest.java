/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.ta4j.core.ConstrainedSeriesSupport;
import org.ta4j.core.num.Num;
import org.junit.jupiter.api.Test;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NumFactory;

public class ExpectedShortfallCriterionTest {
    private BarSeries series;

    private NumFactory numFactory = DoubleNumFactory.getInstance();

    private ExpectedShortfallCriterion getCriterion() {
        return new ExpectedShortfallCriterion(0.95);
    }

    @Test
    public void calculateOnlyWithGainPositions() {
        series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 105d, 106d, 107d, 108d, 115d)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(2, series),
                Trade.buyAt(3, series), Trade.sellAt(5, series));
        AnalysisCriterion varCriterion = getCriterion();
        assertNumEquals(numFactory.one(), varCriterion.calculate(series, tradingRecord));
    }

    @Test
    public void calculateWithASimplePosition() {
        // 如果尾部只有一个持仓，VaR = ES
        series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 104d, 90d, 100d, 95d, 105d)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(2, series));
        AnalysisCriterion esCriterion = getCriterion();
        assertNumEquals(numFactory.numOf(90d / 104), esCriterion.calculate(series, tradingRecord));
    }

    @Test
    public void calculateOnlyWithLossPosition() {
        // 价格定期下降
        List<Double> prices = IntStream.rangeClosed(1, 100)
                .asDoubleStream()
                .boxed()
                .sorted(Collections.reverseOrder())
                .collect(Collectors.toList());
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(prices).build();
        Position position = new Position(Trade.buyAt(series.getBeginIndex(), series),
                Trade.sellAt(series.getEndIndex(), series));
        AnalysisCriterion esCriterion = getCriterion();
        assertNumEquals(numFactory.numOf(0.6988271187715792), esCriterion.calculate(series, position));
    }

    @Test
    public void calculateWithNoBarsShouldReturn0() {
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 95d, 100d, 80d, 85d, 70d).build();
        AnalysisCriterion varCriterion = getCriterion();
        assertNumEquals(numFactory.numOf(1), varCriterion.calculate(series, new BaseTradingRecord()));
    }

    @Test
    public void calculateWithNoBarsShouldReturnZeroRateOfReturn() {
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 95d, 100d, 80d, 85d, 70d).build();
        AnalysisCriterion varCriterion = new ExpectedShortfallCriterion(0.95, ReturnRepresentation.DECIMAL);
        assertNumEquals(numFactory.zero(), varCriterion.calculate(series, new BaseTradingRecord()));

        AnalysisCriterion esCriterionMultiplicative = new ExpectedShortfallCriterion(0.95,
                ReturnRepresentation.MULTIPLICATIVE);
        assertNumEquals(numFactory.one(), esCriterionMultiplicative.calculate(series, new BaseTradingRecord()));

        AnalysisCriterion esCriterionPercentage = new ExpectedShortfallCriterion(0.95, ReturnRepresentation.PERCENTAGE);
        assertNumEquals(numFactory.zero(), esCriterionPercentage.calculate(series, new BaseTradingRecord()));
    }

    @Test
    public void calculateWithBuyAndHold() {
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 99d).build();
        Position position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));
        AnalysisCriterion varCriterion = getCriterion();
        assertNumEquals(numFactory.numOf(0.99), varCriterion.calculate(series, position));

        AnalysisCriterion esCriterionDecimal = new ExpectedShortfallCriterion(0.95, ReturnRepresentation.DECIMAL);
        assertNumEquals(numFactory.numOf(0.99 - 1), esCriterionDecimal.calculate(series, position));

        AnalysisCriterion esCriterionPercentage = new ExpectedShortfallCriterion(0.95, ReturnRepresentation.PERCENTAGE);
        assertNumEquals(numFactory.numOf((0.99 - 1) * 100), esCriterionPercentage.calculate(series, position));
    }

    @Test
    public void calculateRateOfReturnRepresentation() {
        // 如果尾部只有一个持仓，VaR = ES
        series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 104d, 90d, 100d, 95d, 105d)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(2, series));
        AnalysisCriterion esCriterion = new ExpectedShortfallCriterion(0.95, ReturnRepresentation.DECIMAL);
        assertNumEquals(numFactory.numOf((90d / 104) - 1), esCriterion.calculate(series, tradingRecord));

        AnalysisCriterion esCriterionMultiplicative = new ExpectedShortfallCriterion(0.95,
                ReturnRepresentation.MULTIPLICATIVE);
        assertNumEquals(numFactory.numOf(90d / 104), esCriterionMultiplicative.calculate(series, tradingRecord));

        AnalysisCriterion esCriterionPercentage = new ExpectedShortfallCriterion(0.95, ReturnRepresentation.PERCENTAGE);
        assertNumEquals(numFactory.numOf(((90d / 104) - 1) * 100),
                esCriterionPercentage.calculate(series, tradingRecord));
    }

    @Test
    public void calculateWithUndefinedFirstRetainedReturnDoesNotSlicePastRawValues() {
        // 窗口前的条目以第一个保留的收盘价 0 作为价值，并在该位置以 0 结束：未定义的 0/0 返回值占据第一个原始位置，不得将切片移出原始数值范围。
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.setMaximumBarCount(2);
        series.barBuilder().closePrice(10d).add();
        Trade entry = Trade.buyAt(0, series);
        series.barBuilder().closePrice(0d).add();
        Trade exit = Trade.sellAt(1, series);
        series.barBuilder().closePrice(30d).add();
        TradingRecord tradingRecord = new BaseTradingRecord(entry, exit);

        Num result = getCriterion().calculate(series, tradingRecord);

        assertTrue(result.isNaN());
    }

    @Test
    public void betterThan() {
        AnalysisCriterion criterion = getCriterion();
        assertTrue(criterion.betterThan(numFactory.numOf(-0.1), numFactory.numOf(-0.2)));
        assertFalse(criterion.betterThan(numFactory.numOf(-0.1), numFactory.numOf(0.0)));
    }

    @Test
    public void shortfallIgnoresAnExitAfterTheWindow() {
        // 在窗口之后，平仓点落在了 K 线上；其-50%的收益率不应与尾部分布重合。
        BarSeries series = ConstrainedSeriesSupport.trailingConstrainedSeries("tail", numFactory, 1, 100d, 110d, 55d);
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(2, series));
        BarSeries truncated = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 110d).build();
        TradingRecord openAtWindowEnd = new BaseTradingRecord(Trade.buyAt(0, truncated));

        Num es = getCriterion().calculate(series, tradingRecord);

        assertNumEquals(getCriterion().calculate(truncated, openAtWindowEnd), es);
        assertNotEquals(numFactory.numOf(55d / 110d), es);
    }

    @Test
    public void shortfallIncludesFirstRetainedExitLoss() {
        // 该入场操作发生在保留窗口之前，并在第 25 个K 线时首次开仓。该股票的收盘价为其价值的
        // 50%，但出现了-50%的亏损。这种亏损是一个真实的观察结果，必须被纳入尾部分布中，而不是被无条件的占位符修剪掉。在 50
        // 的位置再次入场后，收益为+140%。
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        rolling.setMaximumBarCount(2);
        rolling.barBuilder().closePrice(100d).add();
        Trade entry = Trade.buyAt(0, rolling);
        rolling.barBuilder().closePrice(50d).add();
        rolling.barBuilder().closePrice(120d).add();
        TradingRecord tradingRecord = new BaseTradingRecord(entry,
                Trade.sellAt(1, numFactory.numOf(25d), numFactory.one()), Trade.buyAt(1, rolling),
                Trade.sellAt(2, rolling));

        Num es = getCriterion().calculate(rolling, tradingRecord);

        // 利率：第一个保留的 K 线为-50%，之后的利率为+140%；.95 尾线保持不变
        // 最糟糕的收益率，其对数平均值转换后等于 25/50。
        assertNumEquals(numFactory.numOf(0.5d), es);
    }

    @Test
    public void matchesFreshSeriesAcrossWindowShapesAndPositionBoundaries() {
        for (ConstrainedSeriesSupport.CriterionWindowFixture fixture : ConstrainedSeriesSupport
                .criterionWindowFixtures(numFactory)) {
            for (ReturnRepresentation representation : ReturnRepresentation.values()) {
                ExpectedShortfallCriterion criterion = new ExpectedShortfallCriterion(0.95, representation);
                Num actual = criterion.calculate(fixture.series(), fixture.tradingRecord());
                Num expected = criterion.calculate(fixture.equivalentSeries(), fixture.markedEquivalentRecord());
                assertEquals(expected.doubleValue(), actual.doubleValue(), 1e-10,
                        fixture.name() + ": trading-record return window");
                if (fixture.position() != null && fixture.markedEquivalentPosition() != null) {
                    Num actualPosition = criterion.calculate(fixture.series(), fixture.position());
                    Num expectedPosition = criterion.calculate(fixture.equivalentSeries(),
                            fixture.markedEquivalentPosition());
                    assertEquals(expectedPosition.doubleValue(), actualPosition.doubleValue(), 1e-10,
                            fixture.name() + ": position return window");
                }
            }
        }
    }

}
