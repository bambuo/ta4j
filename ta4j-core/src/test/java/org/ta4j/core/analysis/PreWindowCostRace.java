/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBar;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 持仓在分析窗口 {@code [2, 4]} 开始前已开仓。持仓成本模型读取开仓 K 线的收盘价进行估值，而该 K 线位于窗口之外。
 * 首次求值时，模型直接更新这个收盘价且不发布变更通知，因此只有比较该 K 线的实际值才能发现变化。
 */
final class PreWindowCostRace {

    /** 分析窗口中的第一个索引。 */
    static final int WINDOW_BEGIN = 2;
    /** 分析窗口的最后一个索引。 */
    static final int WINDOW_END = 4;
    private static final int ENTRY_INDEX = 1;

    private final NumFactory numFactory;
    private final BarSeries series;
    private final Num[] entryClose;
    private final AtomicBoolean updateOnNextCost = new AtomicBoolean(true);

    PreWindowCostRace(NumFactory numFactory) {
        this.numFactory = numFactory;
        List<Bar> bars = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100d, 110d, 120d, 130d, 140d)
                .build()
                .getBarData();
        Bar entryBar = bars.get(ENTRY_INDEX);
        entryClose = new Num[] { entryBar.getClosePrice() };
        // 一个自定义 K 线，其收盘位置发生变动，但并未发布相关变更信息，因此系列修订不会显示这一变化。
        Bar mutableEntryBar = new BaseBar(entryBar.getTimePeriod(), entryBar.getBeginTime(), entryBar.getEndTime(),
                entryBar.getOpenPrice(), entryBar.getHighPrice(), entryBar.getLowPrice(), entryBar.getClosePrice(),
                entryBar.getVolume(), entryBar.getAmount(), entryBar.getTrades()) {
            @Override
            public Num getClosePrice() {
                return entryClose[0];
            }
        };
        series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withBars(List.of(bars.get(0), mutableEntryBar, bars.get(2), bars.get(3), bars.get(4)))
                .build();
    }

    BarSeries series() {
        return series;
    }

    /** @return 一个被限制在 {@code [2, 5]} 中的记录窗口，用于保存该持仓信息 */
    BaseTradingRecord recordWithPosition() {
        BaseTradingRecord record = new BaseTradingRecord(TradeType.BUY, WINDOW_BEGIN, WINDOW_END + 1,
                new ZeroCostModel(), new EntryCloseCost());
        record.enter(ENTRY_INDEX, numFactory.numOf(110d), numFactory.one());
        record.exit(3, numFactory.numOf(130d), numFactory.one());
        return record;
    }

    /** @return 在相同的窗口内没有持仓的记录 */
    BaseTradingRecord emptyRecord() {
        return new BaseTradingRecord(TradeType.BUY, WINDOW_BEGIN, WINDOW_END + 1, new ZeroCostModel(),
                new ZeroCostModel());
    }

    /** @return 由赛车持仓成本模型计算出的持仓价格 */
    Position position() {
        return new Position(Trade.buyAt(ENTRY_INDEX, numFactory.numOf(110d), numFactory.one()),
                Trade.sellAt(3, numFactory.numOf(130d), numFactory.one()), new ZeroCostModel(), new EntryCloseCost());
    }

    /** @return 在每次模型评估完成后，头寸将关闭 */
    Num entryClose() {
        return series.getBar(ENTRY_INDEX).getClosePrice();
    }

    private final class EntryCloseCost implements CostModel {

        @Override
        public Num calculate(Position position, int finalIndex) {
            Num cost = series.getBar(ENTRY_INDEX).getClosePrice().multipliedBy(numFactory.numOf(0.1d));
            if (updateOnNextCost.compareAndSet(true, false)) {
                entryClose[0] = numFactory.numOf(150d);
            }
            return cost;
        }

        @Override
        public Num calculate(Position position) {
            return calculate(position, position.getExit().getIndex());
        }

        @Override
        public Num calculate(Num price, Num amount) {
            return numFactory.zero();
        }

        @Override
        public boolean equals(CostModel otherModel) {
            return otherModel == this;
        }
    }
}
