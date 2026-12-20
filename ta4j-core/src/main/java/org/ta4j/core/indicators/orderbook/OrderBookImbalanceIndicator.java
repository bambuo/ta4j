/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.orderbook;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.OrderBook;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 在[-1, 1]区间内的无量纲买方侧数量优势，而非概率。 每次调用读取一个源观测值；无法获得的测量值返回 NaN。
 * 自定义来源必须确保因果相关性、新鲜度以及不可变的历史索引含义。无效的来源结果属于编程错误。
 *
 * @since 0.28.1
 */
public final class OrderBookImbalanceIndicator extends AbstractIndicator<Num> {
    private final Indicator<Optional<OrderBook>> source;
    private final int levelCount;

    /**
     * @param source     可用性/新鲜度过滤后的观测数据
     * @param levelCount 正数级
     * @since 0.28.1
     */
    public OrderBookImbalanceIndicator(Indicator<Optional<OrderBook>> source, int levelCount) {
        super(validate(source, levelCount));
        this.source = source;
        this.levelCount = levelCount;
    }

    private static BarSeries validate(Indicator<Optional<OrderBook>> source, int levelCount) {
        Objects.requireNonNull(source, "source");
        if (levelCount <= 0) {
            throw new IllegalArgumentException("levelCount must be positive");
        }
        return source.getBarSeries();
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
        return book.isPresent() ? book.get().getImbalance(levelCount) : NaN.NaN;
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
