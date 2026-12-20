/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules.orderbook;

import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.Indicator;
import org.ta4j.core.OrderBook;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.rules.AbstractRule;

/**
 * 需要一种同步的、双向的、不交叉的观察，并且双方都有已知的覆盖范围。锁定报价已准备就绪。一个完整的方面可能在要求的深度之前就结束。自定义来源必须确保信息的可用性和新鲜度，并将不可变的观察结果固定在历史索引上。将“NOT（不可用的比较）”排除在外，这不是准备就绪的证据。
 *
 * @since 0.28.1
 */
public final class OrderBookReadyRule extends AbstractRule {
    private final Indicator<Optional<OrderBook>> source;
    private final int requiredLevelsPerSide;

    /**
     * @param source                可用性/新鲜度过滤后的观测数据
     * @param requiredLevelsPerSide 每侧要求的积极覆盖度。
     * @since 0.28.1
     */
    public OrderBookReadyRule(Indicator<Optional<OrderBook>> source, int requiredLevelsPerSide) {
        this(requiredLevelsPerSide, validate(source, requiredLevelsPerSide));
    }

    private OrderBookReadyRule(int requiredLevelsPerSide, Indicator<Optional<OrderBook>> source) {
        this.source = source;
        this.requiredLevelsPerSide = requiredLevelsPerSide;
    }

    private static Indicator<Optional<OrderBook>> validate(Indicator<Optional<OrderBook>> source, int levels) {
        Objects.requireNonNull(source, "source");
        if (levels <= 0) {
            throw new IllegalArgumentException("requiredLevelsPerSide must be positive");
        }
        return source;
    }

    /**
     * 检查一个观测值；交易记录不影响准备状态。
     *
     * @since 0.28.1
     */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        boolean satisfied = false;
        if (index >= source.getCountOfUnstableBars()) {
            Optional<OrderBook> observation = Objects.requireNonNull(source.getValue(index), "source result");
            if (observation.isPresent()) {
                OrderBook book = observation.get();
                satisfied = book.getMetadata().state() == OrderBook.State.SYNCHRONIZED && !book.getBids().isEmpty()
                        && !book.getAsks().isEmpty()
                        && (book.getBids().getFirst().price().isZero() && book.getAsks().getFirst().price().isZero()
                                || book.getBids()
                                        .getFirst()
                                        .price()
                                        .isLessThanOrEqual(book.getAsks().getFirst().price()))
                        && book.hasDepth(OrderBook.Side.BID, requiredLevelsPerSide)
                        && book.hasDepth(OrderBook.Side.ASK, requiredLevelsPerSide);
            }
        }
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }
}
