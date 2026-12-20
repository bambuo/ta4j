/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.ExecutionSide;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.TradeFill;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 抽象分析指标。
 */
public abstract class AbstractAnalysisCriterion implements AnalysisCriterion {

    /**
     * 如果适用，则返回此分析指标所使用的收益率表示方式。
     * <p>
     * 使用 {@link ReturnRepresentation}
     * 的分析指标应该覆盖此方法以返回其表示形式。不使用收益率表示方式的分析指标不应覆盖此方法（它默认为空）。
     *
     * @return 收益表示，如果此分析指标不使用收益表示，则为空
     */
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        return Optional.empty();
    }

    /**
     * 返回交易记录中实际开仓的持仓，适用于考虑敞口情况的分析指标。
     *
     * <p>
     * 对于具有明确开始或结束索引的记录，指的是在 {@code [getStartIndex(series), getEndIndex(series)]}
     * 期间进入的所有持仓，在记录结束时仍然处于开放状态：记录中在结束时间后平仓的持仓（作为其开仓时的开放视图），以及记录的未平仓头寸数量（{@link TradingRecord#getOpenPositions()}，或没有持仓的记录中的当前持仓）。
     * 当一笔交易在多个平仓点进行分割时，会创建多个单笔交易，这些单笔交易被合并回一个未平仓头寸，因此每笔交易的成本只收取一次。
     * 这些持仓仅因在结束时仍处于开放状态而被 {@link TradingRecord#getContainedPositions(BarSeries)}
     * 排除在外。 如果没有明确限制，则返回当前持仓情况（如果有的话）。
     * </p>
     *
     * @param series        用于确定逻辑范围的 K 线序列。
     * @param tradingRecord 交易记录
     * @return 未平仓头寸，可能为空
     * @since 0.26.1
     */
    protected static List<Position> positionsOpenAtEnd(BarSeries series, TradingRecord tradingRecord) {
        Position current = tradingRecord.getCurrentPosition();
        boolean currentOpened = current != null && current.isOpened();
        if (tradingRecord.getStartIndex() == null && tradingRecord.getEndIndex() == null) {
            return currentOpened ? List.of(current) : List.of();
        }
        int startIndex = tradingRecord.getStartIndex(series);
        int endIndex = tradingRecord.getEndIndex(series);
        Map<EntryKey, List<Position>> slicesByEntry = new LinkedHashMap<>();
        for (Position position : tradingRecord.getPositions()) {
            if (position != null && position.isClosed() && position.getExit().getIndex() > endIndex) {
                addOpenSlice(slicesByEntry, new Position(position.getEntry(), position.getTransactionCostModel(),
                        position.getHoldingCostModel()), startIndex, endIndex);
            }
        }
        List<Position> openLots = tradingRecord.getOpenPositions();
        if (openLots.isEmpty() && currentOpened) {
            openLots = List.of(current);
        }
        for (Position openLot : openLots) {
            if (openLot != null && openLot.isOpened()) {
                addOpenSlice(slicesByEntry, openLot, startIndex, endIndex);
            }
        }
        List<Position> openPositions = new ArrayList<>(slicesByEntry.size());
        for (List<Position> slices : slicesByEntry.values()) {
            openPositions.add(slices.size() == 1 ? slices.get(0) : mergeSlices(slices));
        }
        return openPositions;
    }

    private static void addOpenSlice(Map<EntryKey, List<Position>> slicesByEntry, Position slice, int startIndex,
            int endIndex) {
        Trade entry = slice.getEntry();
        if (entry.getIndex() < startIndex || entry.getIndex() > endIndex) {
            return;
        }
        slicesByEntry.computeIfAbsent(EntryKey.of(entry), key -> new ArrayList<>(1)).add(slice);
    }

    private static Position mergeSlices(List<Position> slices) {
        Position first = slices.get(0);
        Trade entry = first.getEntry();
        Num amount = entry.getAmount();
        Num fee = entry.getCost();
        for (int i = 1; i < slices.size(); i++) {
            Trade slice = slices.get(i).getEntry();
            amount = amount.plus(slice.getAmount());
            fee = fee.plus(slice.getCost());
        }
        ExecutionSide side = entry.isBuy() ? ExecutionSide.BUY : ExecutionSide.SELL;
        Trade merged = Trade.fromFills(entry.getType(), List.of(new TradeFill(entry.getIndex(), entry.getTime(),
                entry.getPricePerAsset(), amount, fee, side, entry.getOrderId(), entry.getCorrelationId())),
                entry.getCostModel());
        return new Position(merged, first.getTransactionCostModel(), first.getHoldingCostModel());
    }

    /**
     * 当一笔交易通过多次平仓操作关闭时，由多个切片共同分享的开仓交易身份记录会创建出来。
     */
    private record EntryKey(int index, Trade.TradeType type, Num price, Instant time, String orderId,
            String correlationId) {

        static EntryKey of(Trade entry) {
            return new EntryKey(entry.getIndex(), entry.getType(), entry.getPricePerAsset(), entry.getTime(),
                    entry.getOrderId(), entry.getCorrelationId());
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof EntryKey key && index == key.index && type == key.type && price.isEqual(key.price)
                    && Objects.equals(time, key.time) && Objects.equals(orderId, key.orderId)
                    && Objects.equals(correlationId, key.correlationId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(index, type, time, orderId, correlationId);
        }
    }

    @Override
    public String toString() {
        String[] tokens = getClass().getSimpleName().split("(?=\\p{Lu})", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tokens.length - 1; i++) {
            sb.append(tokens[i]).append(' ');
        }
        return sb.toString().trim();
    }
}
