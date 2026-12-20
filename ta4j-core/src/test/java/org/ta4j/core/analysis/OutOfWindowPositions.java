/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.util.List;
import java.util.stream.IntStream;

import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.ConstrainedSeriesSupport;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 那些从未达到分析窗口的持仓，每个都由持仓成本模型进行定价，但在评估时该模型会失效，因此曲线可以证明它们在定价持仓的持仓成本之前会先检查窗口。
 */
final class OutOfWindowPositions {

    /** {@link #series(NumFactory)} 的最后一个逻辑索引 */
    static final int SERIES_END_INDEX = 4;

    private OutOfWindowPositions() {
    }

    /**
     * @return 一个逻辑窗口为 {@code [2, 4]}，基于 {@code [0, 4]} 的原始 K 线
     */
    static BarSeries series(NumFactory numFactory) {
        return ConstrainedSeriesSupport.offsetSeries("out-of-window", numFactory, 2, SERIES_END_INDEX, 0, 10d, 11d, 12d,
                13d, 14d);
    }

    /**
     * @return 一份仅在前窗口开始之前就平仓的记录
     */
    static TradingRecord closedBeforeTheWindow(NumFactory numFactory) {
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(), failingHoldingCost());
        record.enter(0, numFactory.hundred(), numFactory.one());
        record.exit(1, numFactory.hundred(), numFactory.one());
        return record;
    }

    /**
     * @return 在窗口开始之前平仓的持仓，通过窗口结束处标记
     */
    private static Position endsBeforeTheWindow(NumFactory numFactory) {
        return new Position(Trade.buyAt(0, numFactory.hundred(), numFactory.one()),
                Trade.sellAt(1, numFactory.hundred(), numFactory.one()), new ZeroCostModel(), failingHoldingCost());
    }

    /**
     * @return 在窗口末尾开仓、盯市截止索引早于开仓索引的持仓
     */
    private static Position entersAfterTheFinalIndex(NumFactory numFactory) {
        return new Position(Trade.buyAt(SERIES_END_INDEX, numFactory.hundred(), numFactory.one()), new ZeroCostModel(),
                failingHoldingCost());
    }

    /**
     * @return 在已获取的序列末尾之后开仓的持仓
     */
    private static Position entersAfterTheSeriesEnd(NumFactory numFactory) {
        return new Position(Trade.buyAt(SERIES_END_INDEX + 1, numFactory.hundred(), numFactory.one()),
                new ZeroCostModel(), failingHoldingCost());
    }

    /**
     * 每个窗口外的持仓都会运行 {@code calculatePosition}。
     */
    static void calculateAll(PerformanceIndicator curve) {
        NumFactory numFactory = curve.getBarSeries().numFactory();
        curve.calculatePosition(endsBeforeTheWindow(numFactory), SERIES_END_INDEX);
        curve.calculatePosition(entersAfterTheFinalIndex(numFactory), SERIES_END_INDEX - 1);
        curve.calculatePosition(entersAfterTheSeriesEnd(numFactory), SERIES_END_INDEX + 1);
    }

    /**
     * @return 曲线在其窗口内的值
     */
    static List<Num> values(PerformanceIndicator curve) {
        return IntStream.rangeClosed(curve.getBeginIndex(), curve.getEndIndex()).mapToObj(curve::getValue).toList();
    }

    private static CostModel failingHoldingCost() {
        return new CostModel() {
            @Override
            public Num calculate(Position position, int finalIndex) {
                throw new AssertionError("holding cost evaluated for a position outside the window");
            }

            @Override
            public Num calculate(Position position) {
                throw new AssertionError("holding cost evaluated for a position outside the window");
            }

            @Override
            public Num calculate(Num price, Num amount) {
                throw new AssertionError("holding cost evaluated for a position outside the window");
            }

            @Override
            public boolean equals(CostModel otherModel) {
                return otherModel == this;
            }
        };
    }
}
