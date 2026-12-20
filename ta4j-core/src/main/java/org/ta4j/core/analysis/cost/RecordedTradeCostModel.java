/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.cost;

import java.util.List;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.TradeFill;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 这是一种成本模型，它使用记录的交易成本（费用），而不是重新计算这些成本。
 *
 * <p>
 * 指数计算仅包括在观察指数当天或之前进行的开仓和平仓费用，使用可见执行价格、金额和费用的数值精度进行计算。
 * 只有当费用被明确显示时，其影响才会对结果产生作用。 一旦一项交易的全部成交记录可见，其总成本将被保留。
 * 原始记录的成交记录能够确保可见性，同时不会分配模型费用。
 * 一笔遗留交易仅记录已出口的成交记录，其全窗口成本得以保留，但当记录费用不可用时，其部分窗口成本则无法明确。
 * </p>
 *
 * @since 0.22.2
 */
public final class RecordedTradeCostModel implements CostModel {

    /** 共享实例。 */
    public static final RecordedTradeCostModel INSTANCE = new RecordedTradeCostModel();

    private RecordedTradeCostModel() {
    }

    @Override
    public Num calculate(Position position, int finalIndex) {
        Trade entry = position == null ? null : position.getEntry();
        Trade exit = position == null ? null : position.getExit();
        Num zero = zeroFor(entry, exit);
        if (entry == null) {
            return zero;
        }
        Num total = visibleTradeCost(entry, finalIndex);
        if (exit != null && exit.getIndex() <= finalIndex) {
            total = total.plus(visibleTradeCost(exit, finalIndex));
        }
        return total;
    }

    @Override
    public Num calculate(Position position) {
        Trade entry = position == null ? null : position.getEntry();
        Trade exit = position == null ? null : position.getExit();
        Num zero = zeroFor(entry, exit);
        if (entry == null) {
            return zero;
        }
        if (exit == null) {
            return entry.getCost();
        }
        return entry.getCost().plus(exit.getCost());
    }

    @Override
    public Num calculate(Num price, Num amount) {
        return price == null ? DoubleNumFactory.getInstance().zero() : price.getNumFactory().zero();
    }

    @Override
    public boolean equals(CostModel otherModel) {
        return otherModel instanceof RecordedTradeCostModel;
    }

    private static Num visibleTradeCost(Trade trade, int finalIndex) {
        List<TradeFill> recordedFills = trade.getRecordedFills();
        if (trade.getIndex() > finalIndex) {
            return numericZero(trade, recordedFills);
        }
        List<TradeFill> fills = recordedFills;
        if (fills == null) {
            try {
                // 传统出口仅建立可见性；其费用可以进行建模。
                fills = trade.getFills();
            } catch (ArithmeticException e) {
                return NaN.NaN;
            }
        }
        if (fills == null) {
            return NaN.NaN;
        }
        int lastFillIndex = trade.getIndex();
        for (TradeFill fill : fills) {
            lastFillIndex = Math.max(lastFillIndex, fill.index());
        }
        if (lastFillIndex <= finalIndex) {
            return trade.getCost();
        }
        if (recordedFills == null) {
            return NaN.NaN;
        }
        Num visible = null;
        for (TradeFill fill : recordedFills) {
            if (fill.index() <= finalIndex) {
                visible = mergeExecutionZero(visible, fill.price());
                visible = mergeExecutionZero(visible, fill.amount());
            }
        }
        for (TradeFill fill : recordedFills) {
            if (fill.index() <= finalIndex && fill.fee() != null) {
                visible = visible == null ? fill.fee() : visible.plus(fill.fee());
            }
        }
        return visible == null ? numericZero(trade, recordedFills) : visible;
    }

    /**
     * 重现可见前缀的聚合执行价格的数值工厂，无需计算加权平均值（这可能需要四舍五入）。 自定义交易中的未知执行值不会删除已记录的费用。
     */
    private static Num mergeExecutionZero(Num accumulated, Num value) {
        if (!isKnown(value)) {
            return accumulated;
        }
        Num zero = value.getNumFactory().zero();
        return accumulated == null ? zero : accumulated.plus(zero);
    }

    /**
     * 返回一个与未知值无关的零值。当成本已知时，使用记录的成本工厂；否则，使用第一个已知的价格、数量或成交值。当没有任何信息时，则回退到成本工厂。
     */
    private static Num numericZero(Trade trade, List<TradeFill> recordedFills) {
        Num cost = trade.getCost();
        if (isKnown(cost)) {
            return cost.getNumFactory().zero();
        }
        if (isKnown(trade.getPricePerAsset())) {
            return trade.getPricePerAsset().getNumFactory().zero();
        }
        if (isKnown(trade.getAmount())) {
            return trade.getAmount().getNumFactory().zero();
        }
        if (recordedFills != null) {
            for (TradeFill fill : recordedFills) {
                if (isKnown(fill.fee())) {
                    return fill.fee().getNumFactory().zero();
                }
                if (isKnown(fill.price())) {
                    return fill.price().getNumFactory().zero();
                }
            }
        }
        return cost.getNumFactory().zero();
    }

    private static boolean isKnown(Num value) {
        return value != null && !value.isNaN();
    }

    private Num zeroFor(Trade entry, Trade exit) {
        if (entry != null) {
            return entry.getCost().getNumFactory().zero();
        }
        if (exit != null) {
            return exit.getCost().getNumFactory().zero();
        }
        return DoubleNumFactory.getInstance().zero();
    }
}
