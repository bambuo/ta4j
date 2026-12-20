/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

import org.junit.jupiter.api.Test;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.AnalysisCriterion.PositionFilter;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.AnalysisContext;
import org.ta4j.core.analysis.AnalysisContext.PositionInclusionPolicy;
import org.ta4j.core.analysis.AnalysisWindow;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.NumFactory;

public class PositionsRatioCriterionTest extends AbstractCriterionTest {

    public PositionsRatioCriterionTest(NumFactory numFactory) {
        super(params -> new PositionsRatioCriterion((PositionFilter) params[0]), numFactory);
    }

    @Test
    public void factoriesCreateWinningAndLosingCriteria() {
        AnalysisCriterion winning = PositionsRatioCriterion.winningPositionsRatioCriterion();
        AnalysisCriterion losing = PositionsRatioCriterion.losingPositionsRatioCriterion();

        assertTrue(winning.betterThan(numOf(2), numOf(1)));
        assertTrue(losing.betterThan(numOf(1), numOf(2)));
    }

    @Test
    public void calculate() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 95d, 102d, 105d, 97d, 113d)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series), Trade.buyAt(4, series), Trade.sellAt(5, series));

        // 有 3 个持仓，其中 2 个盈利
        AnalysisCriterion winningPositionsRatio = getCriterion(PositionFilter.PROFIT);
        assertNumEquals(2d / 3, winningPositionsRatio.calculate(series, tradingRecord));

        // 有 3 个持仓，其中 1 个为亏损持仓
        AnalysisCriterion losingPositionsRatio = getCriterion(PositionFilter.LOSS);
        assertNumEquals(1d / 3, losingPositionsRatio.calculate(series, tradingRecord));

    }

    @Test
    public void calculateWithShortPositions() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 95d, 102d, 105d, 97d, 113d)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.sellAt(0, series), Trade.buyAt(2, series),
                Trade.sellAt(3, series), Trade.buyAt(4, series));

        // 有 3 个持仓，其中 1 个盈利
        AnalysisCriterion winningPositionsRatio = getCriterion(PositionFilter.PROFIT);
        assertNumEquals(0.5, winningPositionsRatio.calculate(series, tradingRecord));

        // 有 3 个持仓，其中 1 个为亏损持仓
        AnalysisCriterion losingPositionsRatio = getCriterion(PositionFilter.LOSS);
        assertNumEquals(0.5, losingPositionsRatio.calculate(series, tradingRecord));
    }

    @Test
    public void calculateWithOnePosition() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 95d, 102d, 105d, 97d, 113d)
                .build();
        Position position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));

        // 0 盈利持仓
        AnalysisCriterion winningPositionsRatio = getCriterion(PositionFilter.PROFIT);
        assertNumEquals(numOf(0), winningPositionsRatio.calculate(series, position));

        // 1 盈利持仓
        position = new Position(Trade.buyAt(1, series), Trade.sellAt(2, series));
        assertNumEquals(1, winningPositionsRatio.calculate(series, position));

        // 1 亏损仓位
        position = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));
        AnalysisCriterion losingPositionsRatio = getCriterion(PositionFilter.LOSS);
        assertNumEquals(numOf(1), losingPositionsRatio.calculate(series, position));

        // 0 亏损仓位
        position = new Position(Trade.buyAt(1, series), Trade.sellAt(2, series));
        assertNumEquals(0, losingPositionsRatio.calculate(series, position));

    }

    @Test
    public void betterThan() {
        AnalysisCriterion winningPositionsRatio = getCriterion(PositionFilter.PROFIT);
        assertTrue(winningPositionsRatio.betterThan(numOf(12), numOf(8)));
        assertFalse(winningPositionsRatio.betterThan(numOf(8), numOf(12)));

        AnalysisCriterion losingPositionsRatio = getCriterion(PositionFilter.LOSS);
        assertTrue(losingPositionsRatio.betterThan(numOf(8), numOf(12)));
        assertFalse(losingPositionsRatio.betterThan(numOf(12), numOf(8)));
    }

    @Test
    public void testCalculateOneOpenPositionShouldReturnZero() {
        openedPositionUtils.testCalculateOneOpenPositionShouldReturnExpectedValue(numFactory,
                getCriterion(PositionFilter.PROFIT), 0);
        openedPositionUtils.testCalculateOneOpenPositionShouldReturnExpectedValue(numFactory,
                getCriterion(PositionFilter.LOSS), 0);
    }

    @Test
    public void positionLevelResultFollowsReturnRepresentation() {
        var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 95d, 102d, 105d, 97d, 113d)
                .build();
        // 单一盈利持仓：102/95 > 1
        Position winningPosition = new Position(Trade.buyAt(1, series), Trade.sellAt(2, series));
        TradingRecord recordWithOneWinningPosition = new BaseTradingRecord(Trade.buyAt(1, series),
                Trade.sellAt(2, series));

        // 乘法结果：1 + 1 = 2.0，与同一记录级别的结果相等。
        // 持仓
        var multiplicativeCriterion = new PositionsRatioCriterion(PositionFilter.PROFIT,
                ReturnRepresentation.MULTIPLICATIVE);
        var positionResult = multiplicativeCriterion.calculate(series, winningPosition);
        assertNumEquals(numOf(2), positionResult);
        assertNumEquals(multiplicativeCriterion.calculate(series, recordWithOneWinningPosition), positionResult);

        // 百分比：1 * 100 = 100.0，相当于记录级别的结果
        var percentageCriterion = new PositionsRatioCriterion(PositionFilter.PROFIT, ReturnRepresentation.PERCENTAGE);
        var positionPercentage = percentageCriterion.calculate(series, winningPosition);
        assertNumEquals(numOf(100), positionPercentage);
        assertNumEquals(percentageCriterion.calculate(series, recordWithOneWinningPosition), positionPercentage);

        // DECIMAL 继续显示原始比例（0 或 1）
        var decimalCriterion = new PositionsRatioCriterion(PositionFilter.PROFIT, ReturnRepresentation.DECIMAL);
        assertNumEquals(numOf(1), decimalCriterion.calculate(series, winningPosition));
        assertNumEquals(numOf(0),
                decimalCriterion.calculate(series, new Position(Trade.buyAt(0, series), Trade.sellAt(1, series))));

        // 在倍数作用下亏损的持仓：1 + 0 = 1.0
        var losingPosition = new Position(Trade.buyAt(0, series), Trade.sellAt(1, series));
        assertNumEquals(numOf(1), multiplicativeCriterion.calculate(series, losingPosition));

        // LOG 表示法：获胜比例 1 -> ln(1 + 1) = ln(2)；失败比例 0 ->
        // ln(1 + 0) = 0
        var logCriterion = new PositionsRatioCriterion(PositionFilter.PROFIT, ReturnRepresentation.LOG);
        assertNumEquals(Math.log(2), logCriterion.calculate(series, winningPosition));
        assertNumEquals(numOf(0), logCriterion.calculate(series, losingPosition));
        assertNumEquals(logCriterion.calculate(series, recordWithOneWinningPosition),
                logCriterion.calculate(series, winningPosition));
    }

    @Test
    public void boundedRecordUsesSelectedPopulation() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 100, 110, 100, 120, 100, 95, 100, 110, 130)
                .build();
        TradingRecord record = boundedRecord(series, 2, 8);

        // 只有[20, -5]的利润被选中：两个订单中有一个是赢的。
        assertNumEquals(0.5, getCriterion(PositionFilter.PROFIT).calculate(series, record));
        assertNumEquals(0.5, getCriterion(PositionFilter.LOSS).calculate(series, record));
    }

    @Test
    public void directBoundsAndAnalysisWindowSelectTheSamePopulation() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 100, 110, 100, 120, 100, 95, 100, 110, 130)
                .build();
        TradingRecord bounded = boundedRecord(series, 2, 8);
        TradingRecord unbounded = new BaseTradingRecord(Trade.TradeType.BUY, new ZeroCostModel(), new ZeroCostModel());
        for (Position position : bounded.getPositions()) {
            unbounded.operate(position.getEntry());
            unbounded.operate(position.getExit());
        }
        AnalysisContext context = AnalysisContext.defaults()
                .withPositionInclusionPolicy(PositionInclusionPolicy.FULLY_CONTAINED);

        // 该比例与种群规模一起构成了一个获胜者的数量；无论范围来自记录边界还是某个窗口，两者都必须看到相同的情况。
        for (PositionFilter filter : PositionFilter.values()) {
            AnalysisCriterion criterion = getCriterion(filter);
            assertNumEquals(criterion.calculate(series, bounded),
                    criterion.calculate(series, unbounded, AnalysisWindow.barRange(2, 8), context));
        }
    }

    @Test
    public void emptySelectedPopulationPreservesEmptyRecordResult() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 100, 110, 100, 120, 100, 95, 100, 110, 130)
                .build();
        TradingRecord record = boundedRecord(series, 8, 8);

        // 源代码中保留了四个已平仓头寸，但没有任何一个属于[8, 8]。
        assertFalse(record.getPositions().isEmpty());
        assertTrue(getCriterion(PositionFilter.PROFIT).calculate(series, record).isNaN());
        assertTrue(getCriterion(PositionFilter.LOSS).calculate(series, record).isNaN());
    }

    private TradingRecord boundedRecord(BarSeries series, int startIndex, int endIndex) {
        TradingRecord record = new BaseTradingRecord(Trade.TradeType.BUY, startIndex, endIndex, new ZeroCostModel(),
                new ZeroCostModel());
        record.operate(Trade.buyAt(0, series, numFactory.one()));
        record.operate(Trade.sellAt(2, series, numFactory.one()));
        record.operate(Trade.buyAt(3, series, numFactory.one()));
        record.operate(Trade.sellAt(4, series, numFactory.one()));
        record.operate(Trade.buyAt(5, series, numFactory.one()));
        record.operate(Trade.sellAt(6, series, numFactory.one()));
        record.operate(Trade.buyAt(7, series, numFactory.one()));
        record.operate(Trade.sellAt(9, series, numFactory.one()));
        return record;
    }
}
