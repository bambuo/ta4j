/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.orderbook;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.Indicator;
import org.ta4j.core.OrderBook;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 报价中的卖出价减去买入价。锁定报价没有波动幅度。每次调用时读取一个来源数据；无法获取的测量数据则返回
 * NaN。自定义来源必须确保数据的因果相关性、新鲜度以及历史索引的不可变性。来源数据为空则属于编程错误。
 *
 * @since 0.28.1
 */
public final class OrderBookSpreadIndicator extends AbstractIndicator<Num> {
    private final Indicator<Optional<OrderBook>> source;

    /**
     * @param source 可用性/新鲜度过滤后的观测数据
     * @since 0.28.1
     */
    public OrderBookSpreadIndicator(Indicator<Optional<OrderBook>> source) {
        super(Objects.requireNonNull(source, "source").getBarSeries());
        this.source = source;
    }

    /**
     * {@inheritDoc}
     * 
     * @since 0.28.1
     */
    @Override
    public Num getValue(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Optional<OrderBook> book = Objects.requireNonNull(source.getValue(index), "source result");
        return book.isPresent() ? book.get().getSpread() : NaN.NaN;
    }

    /**
     * {@inheritDoc}
     * 
     * @since 0.28.1
     */
    @Override
    public int getCountOfUnstableBars() {
        return source.getCountOfUnstableBars();
    }

    /**
     * {@inheritDoc}
     * 
     * @since 0.28.1
     */
    @Override
    public List<Indicator<?>> getDependencies() {
        return List.of(source);
    }
}
