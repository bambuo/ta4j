/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.Serial;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import javax.annotation.concurrent.Immutable;

import org.ta4j.core.num.NumFactory;
import org.ta4j.core.num.Num;

/**
 * 不可变、可序列化的L2
 * 快照，具有数值唯一性、最佳优先性。该构造方式能够规范化无序输入，同时不会改变锁定/交叉引用。使用身份相等性，与其他核心支持对象相同；不暗示在任意
 * OrderBook 实现中需要定义相等性契约。
 *
 * @since 0.27.1
 */
@Immutable
public final class BaseOrderBook implements OrderBook {
    @Serial
    private static final long serialVersionUID = 1L;

    private final NumFactory numFactory;
    private final Metadata metadata;
    private final List<OrderBookLevel> bids;
    private final List<OrderBookLevel> asks;

    /**
     * @param numFactory 拥有工厂；兼容性遵循 NumFactory.产生（数字实现，并非相同的十进制精度）； 数值在无需转换的情况下被保留。
     * @param metadata   不可变的观察标识、可用性和覆盖范围
     * @param bids       具有正金额的无序买卖报价水平
     * @param asks       具有正金额的无序卖价水平
     * @throws IllegalArgumentException 对于重复的数字价格、零金额或不兼容的数字值
     * @since 0.27.1
     */
    public BaseOrderBook(NumFactory numFactory, Metadata metadata, List<OrderBookLevel> bids,
            List<OrderBookLevel> asks) {
        this.numFactory = Objects.requireNonNull(numFactory, "numFactory");
        this.metadata = Objects.requireNonNull(metadata, "metadata");
        this.bids = List.copyOf(normalize(numFactory, bids, Side.BID, false));
        this.asks = List.copyOf(normalize(numFactory, asks, Side.ASK, false));
    }

    /**
     * 呈现了外部实现的不可更改的快照。
     * 
     * @param book 遵守不可更改的 OrderBook 协议的来源
     * @return 如果源文件已经是 BaseOrderBook 格式，则使用分离的快照；否则使用原始文件。
     * @since 0.27.1
     */
    public static BaseOrderBook copyOf(OrderBook book) {
        Objects.requireNonNull(book, "book");
        return book instanceof BaseOrderBook base ? base
                : new BaseOrderBook(book.numFactory(), book.getMetadata(), book.getBids(), book.getAsks());
    }

    static List<OrderBookLevel> normalize(NumFactory factory, List<OrderBookLevel> levels, Side side, boolean updates) {
        List<OrderBookLevel> sorted = new ArrayList<>(Objects.requireNonNull(levels, "levels"));
        for (OrderBookLevel level : sorted) {
            Objects.requireNonNull(level, "level");
            if (!factory.produces(level.price()) || !factory.produces(level.amount())) {
                throw new IllegalArgumentException("level values must be compatible with numFactory");
            }
            if (!updates && level.amount().isZero()) {
                throw new IllegalArgumentException("snapshot amounts must be positive");
            }
        }
        Comparator<OrderBookLevel> comparator = (left, right) -> comparePrices(left.price(), right.price());
        sorted.sort(side == Side.BID ? comparator.reversed() : comparator);
        for (int i = 1; i < sorted.size(); i++) {
            if (comparePrices(sorted.get(i - 1).price(), sorted.get(i).price()) == 0) {
                throw new IllegalArgumentException("duplicate numeric price on " + side);
            }
        }
        return sorted;
    }

    static int comparePrices(Num left, Num right) {
        return left.isZero() && right.isZero() ? 0 : left.compareTo(right);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public NumFactory numFactory() {
        return numFactory;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public Metadata getMetadata() {
        return metadata;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public List<OrderBookLevel> getBids() {
        return bids;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public List<OrderBookLevel> getAsks() {
        return asks;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    public String toString() {
        return "BaseOrderBook[" + metadata.venue() + "/" + metadata.instrument() + ", " + metadata.availableTime()
                + ", " + metadata.state() + ", bestBid=" + getBestBid() + ", bestAsk=" + getBestAsk() + ", bids="
                + bids.size() + ", asks=" + asks.size() + "]";
    }

    @Serial
    private Object writeReplace() {
        return new SerializationProxy(numFactory, metadata, bids, asks);
    }

    @Serial
    private void readObject(ObjectInputStream input) throws InvalidObjectException {
        throw new InvalidObjectException("serialization proxy required");
    }

    private record SerializationProxy(NumFactory numFactory, Metadata metadata, List<OrderBookLevel> bids,
            List<OrderBookLevel> asks) implements Serializable {
        @Serial
        private Object readResolve() {
            return new BaseOrderBook(numFactory, metadata, bids, asks);
        }
    }
}
