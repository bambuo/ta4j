/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.ta4j.core.TestUtils.assertNumEquals;
import static org.ta4j.core.criteria.RatioCriterionTestSupport.alwaysInvested;
import static org.ta4j.core.criteria.RatioCriterionTestSupport.buildDailySeries;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.ConcurrentBarSeries;
import org.ta4j.core.ConcurrentBarSeriesBuilder;
import org.ta4j.core.ConstrainedSeriesSupport;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.EquityCurveMode;
import org.ta4j.core.analysis.OpenPositionHandling;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class OmegaRatioCriterionTest extends AbstractCriterionTest {

    public OmegaRatioCriterionTest(NumFactory numFactory) {
        super(params -> new OmegaRatioCriterion((double) params[0]), numFactory);
    }

    @Test
    public void countsAnOpenPositionMarkedOnTheBoundedStartBar() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 100d, 100d).build();
        BaseTradingRecord record = new BaseTradingRecord(Trade.TradeType.BUY, 1, 1, new ZeroCostModel(),
                new ZeroCostModel());
        record.enter(1, numFactory.numOf(90d), numFactory.one());

        Num ratio = new OmegaRatioCriterion(0d).calculate(series, record);

        // 在 90 的位置进行开仓，收盘时标记为 100K 线：盈利且无亏损（NaN）。如果跳过这一根 K 线，则不会有任何记录（零）。
        assertTrue(ratio.isNaN());
    }

    @Test
    public void explicitRecordEndExcludesFlatReturnSuffix() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 90d, 121d, 121d, 121d, 121d)
                .build();
        BaseTradingRecord record = new BaseTradingRecord(Trade.TradeType.BUY, 0, 2, new ZeroCostModel(),
                new ZeroCostModel());
        record.operate(Trade.buyAt(0, series));
        record.operate(Trade.sellAt(2, series));

        Num actual = new OmegaRatioCriterion(0.05).calculate(series, record);

        // 返回值为-10%，然后为+34.4%；如果正常，记录结束后的横条会额外增加 3 x 0.05 的亏损，低于阈值。
        double expected = (121d / 90d - 1d - 0.05d) / (0.10d + 0.05d);
        assertNumEquals(numFactory.numOf(expected), actual, 1e-12);
    }

    @Test
    public void calculatesExpectedValueForMixedReturnsTradingRecord() {
        double[] closes = new double[] { 100d, 120d, 90d, 99d };
        BarSeries series = buildSeries("omega_mixed", closes);
        TradingRecord tradingRecord = alwaysInvested(series);

        OmegaRatioCriterion criterion = (OmegaRatioCriterion) getCriterion(0d);
        Num actual = criterion.calculate(series, tradingRecord);
        double expected = referenceOmega(returnsFromCloses(closes), 0d);

        assertNumEquals(numFactory.numOf(expected), actual, 1e-12);
    }

    @Test
    public void calculatesExpectedValueForCustomThreshold() {
        double threshold = 0.05d;
        double[] closes = new double[] { 100d, 120d, 90d, 99d };
        BarSeries series = buildSeries("omega_threshold", closes);
        TradingRecord tradingRecord = alwaysInvested(series);

        OmegaRatioCriterion criterion = new OmegaRatioCriterion(threshold);
        Num actual = criterion.calculate(series, tradingRecord);
        double expected = referenceOmega(returnsFromCloses(closes), threshold);

        assertNumEquals(numFactory.numOf(expected), actual, 1e-12);
    }

    @Test
    public void skipsUnseededRecordStartPlaceholderAtNonzeroThreshold() {
        BarSeries series = buildSeries("omega_record_window", new double[] { 100d, 100d, 120d });
        BaseTradingRecord tradingRecord = new BaseTradingRecord(Trade.TradeType.BUY, 1, 2, null, null);
        tradingRecord.enter(1, series.getBar(1).getClosePrice(), numFactory.one());
        tradingRecord.exit(2, series.getBar(2).getClosePrice(), numFactory.one());

        Num actual = new OmegaRatioCriterion(0.05d).calculate(series, tradingRecord);

        assertTrue(actual.isNaN());
    }

    @Test
    public void includesSameBarExitAtBoundedRecordingStart() {
        BarSeries series = buildSeries("omega_same_bar", new double[] { 100d, 100d, 100d });
        BaseTradingRecord record = new BaseTradingRecord(Trade.TradeType.BUY, 1, 2, null, null);
        record.enter(1, numFactory.numOf(100), numFactory.one());
        record.exit(1, numFactory.numOf(90), numFactory.one());
        record.enter(2, numFactory.numOf(100), numFactory.one());
        record.exit(2, numFactory.numOf(120), numFactory.one());

        assertNumEquals(numFactory.two(), new OmegaRatioCriterion().calculate(series, record), 1e-12);
    }

    @Test
    public void returnsPercentageRepresentation() {
        double[] closes = new double[] { 100d, 120d, 90d, 99d };
        BarSeries series = buildSeries("omega_percentage", closes);
        TradingRecord tradingRecord = alwaysInvested(series);

        OmegaRatioCriterion criterion = new OmegaRatioCriterion(ReturnRepresentation.PERCENTAGE);
        Num actual = criterion.calculate(series, tradingRecord);
        double expected = referenceOmega(returnsFromCloses(closes), 0d);

        assertNumEquals(numFactory.numOf(expected * 100d), actual, 1e-12);
    }

    @Test
    public void returnsMultiplicativeRepresentation() {
        double[] closes = new double[] { 100d, 120d, 90d, 99d };
        BarSeries series = buildSeries("omega_multiplicative", closes);
        TradingRecord tradingRecord = alwaysInvested(series);

        OmegaRatioCriterion criterion = new OmegaRatioCriterion(ReturnRepresentation.MULTIPLICATIVE);
        Num actual = criterion.calculate(series, tradingRecord);
        double expected = referenceOmega(returnsFromCloses(closes), 0d);

        assertNumEquals(numFactory.numOf(1d + expected), actual, 1e-12);
    }

    @Test
    public void validateThresholdMustBeFinite() {
        assertThrows(IllegalArgumentException.class, () -> new OmegaRatioCriterion(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new OmegaRatioCriterion(Double.NaN));
    }

    @Test
    public void rejectsNullReturnRepresentation() {
        assertThrows(NullPointerException.class, () -> new OmegaRatioCriterion((ReturnRepresentation) null));
    }

    @Test
    public void returnsNaNWhenTradingRecordHasOnlyUpsideReturns() {
        BarSeries series = buildSeries("omega_positive_only", new double[] { 100d, 110d, 121d });
        TradingRecord tradingRecord = alwaysInvested(series);

        OmegaRatioCriterion criterion = (OmegaRatioCriterion) getCriterion(0d);
        Num actual = criterion.calculate(series, tradingRecord);

        assertTrue(actual.isNaN());
    }

    @Test
    public void returnsZeroWhenTradingRecordHasOnlyDownsideReturns() {
        BarSeries series = buildSeries("omega_negative_only", new double[] { 100d, 90d, 81d });
        TradingRecord tradingRecord = alwaysInvested(series);

        OmegaRatioCriterion criterion = (OmegaRatioCriterion) getCriterion(0d);
        Num actual = criterion.calculate(series, tradingRecord);

        assertNumEquals(numFactory.zero(), actual, 0d);
    }

    @Test
    public void returnsZeroWhenTradingRecordHasNoPositions() {
        BarSeries series = buildSeries("omega_no_positions", new double[] { 100d, 120d, 90d, 99d });
        OmegaRatioCriterion criterion = (OmegaRatioCriterion) getCriterion(0d);

        Num actual = criterion.calculate(series, new BaseTradingRecord());

        assertNumEquals(numFactory.zero(), actual, 0d);
    }

    @Test
    public void returnsZeroWhenThereAreNoReturnObservations() {
        BarSeries series = buildSeries("omega_one_bar", new double[] { 100d });
        OmegaRatioCriterion criterion = (OmegaRatioCriterion) getCriterion(0d);

        Num actual = criterion.calculate(series, new BaseTradingRecord());

        assertNumEquals(numFactory.zero(), actual, 0d);
    }

    @Test
    public void singleRetainedExitReturnParticipatesInRatio() {
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d).build();
        rolling.setMaximumBarCount(1);
        Trade entry = Trade.buyAt(0, rolling);
        rolling.barBuilder().closePrice(110d).add();
        TradingRecord atClose = new BaseTradingRecord(entry, Trade.sellAt(1, rolling));
        TradingRecord aboveClose = new BaseTradingRecord(entry,
                Trade.sellAt(1, numFactory.numOf(121d), numFactory.one()));

        OmegaRatioCriterion criterion = (OmegaRatioCriterion) getCriterion(0d);

        // 该头寸的估值基于唯一的保留收盘价（110）：在此处退出时，该窗口无利可图（100 到 110 的变动早于此情况），因此
        // 没有上升或下降的迹象。
        assertNumEquals(numFactory.zero(), criterion.calculate(rolling, atClose));
        // 在 121 点平仓时，仅保留的 K 线能带来+10%的收益率：上涨趋势
        // 不会造成任何不足（NaN）；放弃它不会留下任何观察结果（零）。
        assertTrue(criterion.calculate(rolling, aboveClose).isNaN());
        assertNumEquals(numFactory.zero(), ((OmegaRatioCriterion) getCriterion(0.15d)).calculate(rolling, aboveClose));
    }

    @Test
    public void keepsReturnsAnchoredWhenRetentionAdvancesAfterMaterialization() {
        AtomicBoolean appendAfterLock = new AtomicBoolean();
        ConcurrentBarSeries rolling = ConstrainedSeriesSupport.rollingSeriesWithAppendAfterReadLock(numFactory,
                appendAfterLock, 100d, 120d, 90d, 99d, 50d);
        BaseTradingRecord record = new BaseTradingRecord(Trade.TradeType.BUY, 0, 3, null, null);
        record.enter(0, rolling.getBar(0).getClosePrice(), numFactory.one());
        record.exit(3, rolling.getBar(3).getClosePrice(), numFactory.one());
        appendAfterLock.set(true);

        Num actual = new OmegaRatioCriterion().calculate(rolling, record);

        // Retention 在窗口捕捉后立即移除开仓信号，因此收益率会重新捕捉到[1, 3]区间，而分析指标则取该窗口的范围，而非记录开始的 0
        // 点。该开仓信号的价值为……
        // 120 收盘：索引 1 是占位符，那么 90/120 - 1 = -25%
        // 99/90 - 1 = +10%，Ω值为 0.1 / 0.25。
        assertNumEquals(numFactory.numOf(0.4d), actual, 1e-12);
        assertEquals(1, rolling.getBeginIndex());
    }

    @Test
    public void returnsZeroWhenTradingRecordIsNull() {
        BarSeries series = buildSeries("omega_null_record", new double[] { 100d, 110d });
        OmegaRatioCriterion criterion = (OmegaRatioCriterion) getCriterion(0d);

        Num actual = criterion.calculate(series, (TradingRecord) null);

        assertNumEquals(numFactory.zero(), actual, 0d);
    }

    @Test
    public void calculatesExpectedValueForClosedPosition() {
        double[] closes = new double[] { 100d, 120d, 90d, 99d };
        BarSeries series = buildSeries("omega_closed_position", closes);

        BaseTradingRecord tradingRecord = new BaseTradingRecord();
        tradingRecord.enter(series.getBeginIndex(), series.getBar(series.getBeginIndex()).getClosePrice(),
                numFactory.one());
        tradingRecord.exit(series.getEndIndex(), series.getBar(series.getEndIndex()).getClosePrice(), numFactory.one());
        Position position = tradingRecord.getPositions().getFirst();

        OmegaRatioCriterion criterion = (OmegaRatioCriterion) getCriterion(0d);
        Num actual = criterion.calculate(series, position);
        double expected = referenceOmega(returnsFromCloses(closes), 0d);

        assertNumEquals(numFactory.numOf(expected), actual, 1e-12);
    }

    @Test
    public void openPositionHandlingIgnoreReturnsZeroForOpenPosition() {
        BarSeries series = buildSeries("omega_open_position", new double[] { 100d, 120d, 80d });
        BaseTradingRecord tradingRecord = new BaseTradingRecord();
        tradingRecord.enter(series.getBeginIndex(), series.getBar(series.getBeginIndex()).getClosePrice(),
                numFactory.one());

        OmegaRatioCriterion markToMarket = new OmegaRatioCriterion(0d, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);
        OmegaRatioCriterion ignoreOpen = new OmegaRatioCriterion(0d, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.IGNORE);
        OmegaRatioCriterion realized = new OmegaRatioCriterion(0d, EquityCurveMode.REALIZED,
                OpenPositionHandling.MARK_TO_MARKET);

        Num markToMarketValue = markToMarket.calculate(series, tradingRecord);
        Num ignoreOpenValue = ignoreOpen.calculate(series, tradingRecord);
        Num realizedValue = realized.calculate(series, tradingRecord);

        assertNumEquals(numFactory.numOf(0.6d), markToMarketValue, 1e-12);
        assertNumEquals(numFactory.zero(), ignoreOpenValue, 0d);
        assertNumEquals(numFactory.zero(), realizedValue, 0d);
    }

    @Test
    public void ignoresNeutralPlaceholderAtSingleBarWindow() {
        BarSeries series = buildSeries("omega_ignored_single_bar", new double[] { 100d, 110d });
        BaseTradingRecord tradingRecord = new BaseTradingRecord(Trade.TradeType.BUY, 1, 1, null, null);
        tradingRecord.enter(1, series.getBar(1).getClosePrice(), numFactory.one());
        OmegaRatioCriterion ignoreOpen = new OmegaRatioCriterion(-0.1d, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.IGNORE);
        OmegaRatioCriterion realized = new OmegaRatioCriterion(-0.1d, EquityCurveMode.REALIZED,
                OpenPositionHandling.MARK_TO_MARKET);

        assertNumEquals(numFactory.zero(), ignoreOpen.calculate(series, tradingRecord), 0d);
        assertNumEquals(numFactory.zero(), realized.calculate(series, tradingRecord), 0d);
    }

    @Test
    public void betterThanUsesHigherValuesAsBetter() {
        OmegaRatioCriterion criterion = (OmegaRatioCriterion) getCriterion(0d);

        assertTrue(criterion.betterThan(numFactory.one(), numFactory.zero()));
        assertFalse(criterion.betterThan(numFactory.zero(), numFactory.one()));
    }

    @Test
    public void exposesReturnRepresentation() {
        OmegaRatioCriterion criterion = new OmegaRatioCriterion(ReturnRepresentation.PERCENTAGE);

        assertEquals(Optional.of(ReturnRepresentation.PERCENTAGE), criterion.getReturnRepresentation());
    }

    private BarSeries buildSeries(String name, double[] closes) {
        return buildDailySeries(getBarSeries(name), closes, Instant.parse("2024-01-01T00:00:00Z"));
    }

    private double[] returnsFromCloses(double[] closes) {
        double[] returns = new double[Math.max(closes.length - 1, 0)];
        for (int i = 1; i < closes.length; i++) {
            returns[i - 1] = (closes[i] / closes[i - 1]) - 1d;
        }
        return returns;
    }

    private double referenceOmega(double[] returns, double threshold) {
        double upsideExcess = 0d;
        double downsideShortfall = 0d;

        for (double value : returns) {
            double excess = value - threshold;
            if (excess > 0d) {
                upsideExcess += excess;
            } else if (excess < 0d) {
                downsideShortfall += -excess;
            }
        }

        if (downsideShortfall == 0d) {
            return upsideExcess == 0d ? 0d : Double.NaN;
        }
        return upsideExcess / downsideShortfall;
    }

    @Test
    public void scansTerminalWindowWithoutIndexWrap() {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 12d, 11d).build();
        BarSeries terminal = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withBars(source.getBarData())
                .withBeginIndex(Integer.MAX_VALUE - 2)
                .build();
        var record = new BaseTradingRecord(Trade.buyAt(Integer.MAX_VALUE - 2, terminal),
                Trade.sellAt(Integer.MAX_VALUE, terminal));

        Num ratio = new OmegaRatioCriterion(ReturnRepresentation.DECIMAL, OpenPositionHandling.MARK_TO_MARKET)
                .calculate(terminal, record);

        // 在终端指数附近，当收益率超过+20%时，则减少 1/12：0.2 / (1/12)。
        assertNumEquals(numFactory.numOf(2.4), ratio, 1e-12);
    }

    @Test
    public void indexesReturnsFromRetainedWindowOffsets() {
        BarSeries full = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10d, 12d, 11d).build();
        // 保留窗口起始位置比原位置多一个栏：返回的槽必须映射到 getBeginIndex()，而不是绝对索引。
        BarSeries live = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withBars(full.getBarData().subList(1, 3))
                .withBeginIndex(1)
                .build();
        var record = new BaseTradingRecord(Trade.buyAt(1, live), Trade.sellAt(2, live));

        Num ratio = new OmegaRatioCriterion(ReturnRepresentation.DECIMAL, OpenPositionHandling.MARK_TO_MARKET)
                .calculate(live, record);

        // 单个保留的收益率（11 / 12 - 1）是负数，因此没有加权收益，比率降为零。
        assertNumEquals(0, ratio);
    }

    @Test
    public void scoresAnExitAfterTheWindowAsOpenAtTheWindowEnd() {
        BarSeries series = ConstrainedSeriesSupport.trailingConstrainedSeries("omega-trailing-exit", numFactory, 1,
                100d, 110d, 55d);
        TradingRecord record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(2, series));
        BarSeries truncated = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100d, 110d).build();
        TradingRecord openAtWindowEnd = new BaseTradingRecord(Trade.buyAt(0, truncated));
        OmegaRatioCriterion criterion = new OmegaRatioCriterion(0.15d);

        Num ratio = criterion.calculate(series, record);

        // 只有+10%的窗口收益率才计入统计：低于 15%的亏损阈值时，亏损为 0.05，且不会出现上涨。而后期的-50%退出收益率则无法看到。
        assertNumEquals(numFactory.zero(), ratio);
        assertNumEquals(criterion.calculate(truncated, openAtWindowEnd), ratio);
    }

    @Test
    public void omegaIncludesFirstRetainedExitReturn() {
        // 该交易点发生在保留窗口之前，并在第 1 根 K 线时即于 25 处平仓，其收盘价的
        // 50%即-50%的亏损是一个真实的负面观察结果，尽管它落在了第一个交易时段。
        // 在 50 的位置重新进入，收益为 120 / 50 - 1 = +140%。
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        rolling.setMaximumBarCount(2);
        rolling.barBuilder().closePrice(100d).add();
        Trade entry = Trade.buyAt(0, rolling);
        rolling.barBuilder().closePrice(50d).add();
        rolling.barBuilder().closePrice(120d).add();
        var record = new BaseTradingRecord(entry, Trade.sellAt(1, numFactory.numOf(25d), numFactory.one()),
                Trade.buyAt(1, rolling), Trade.sellAt(2, rolling));

        Num ratio = new OmegaRatioCriterion(ReturnRepresentation.DECIMAL, OpenPositionHandling.MARK_TO_MARKET)
                .calculate(rolling, record);

        // 上升幅度超过 1.4，而下降幅度为 0.5。
        assertNumEquals(numFactory.numOf(2.8d), ratio);
    }

    @Test
    public void includesClosedReturnSeededAtBoundedStartRegardlessOfOpenPositionPolicy() {
        BarSeries series = buildSeries("omega_closed_start", new double[] { 100d, 100d, 100d });
        BaseTradingRecord record = new BaseTradingRecord(Trade.TradeType.BUY, 1, 2, null, null);
        record.enter(1, numFactory.numOf(100d), numFactory.one());
        record.exit(1, numFactory.numOf(90d), numFactory.one());
        record.enter(2, numFactory.numOf(100d), numFactory.one());
        record.exit(2, numFactory.numOf(120d), numFactory.one());

        Num realized = new OmegaRatioCriterion(0d, EquityCurveMode.REALIZED, OpenPositionHandling.MARK_TO_MARKET)
                .calculate(series, record);
        Num ignoredOpen = new OmegaRatioCriterion(0d, EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.IGNORE)
                .calculate(series, record);

        assertNumEquals(numFactory.two(), realized, 1e-12);
        assertNumEquals(numFactory.two(), ignoredOpen, 1e-12);
    }

    @Test
    public void matchesFreshSeriesAcrossWindowShapesAndPositionBoundaries() {
        for (ConstrainedSeriesSupport.CriterionWindowFixture fixture : ConstrainedSeriesSupport
                .criterionWindowFixtures(numFactory)) {
            for (EquityCurveMode mode : EquityCurveMode.values()) {
                for (OpenPositionHandling handling : OpenPositionHandling.values()) {
                    for (ReturnRepresentation representation : ReturnRepresentation.values()) {
                        OmegaRatioCriterion criterion = new OmegaRatioCriterion(representation, 0d, mode, handling);
                        Num actual = criterion.calculate(fixture.series(), fixture.tradingRecord());
                        Num expected = criterion.calculate(fixture.equivalentSeries(), fixture.equivalentRecord(mode));
                        assertEquals(expected.doubleValue(), actual.doubleValue(), 1e-10,
                                fixture.name() + ": " + mode + "/" + handling + "/" + representation);
                        Position expectedPosition = fixture.equivalentPosition(mode);
                        if (fixture.position() != null && expectedPosition != null) {
                            Num actualPosition = criterion.calculate(fixture.series(), fixture.position());
                            Num expectedPositionValue = criterion.calculate(fixture.equivalentSeries(),
                                    expectedPosition);
                            assertEquals(expectedPositionValue.doubleValue(), actualPosition.doubleValue(), 1e-10,
                                    fixture.name() + ": position " + mode + "/" + handling + "/" + representation);
                        }
                    }
                }
            }
        }
    }
}
