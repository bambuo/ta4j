/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.time.Instant;
import java.util.List;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;

import org.ta4j.core.OrderBook.Metadata;
import org.ta4j.core.OrderBook.Side;
import org.ta4j.core.OrderBook.State;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 线程限制的规范化书籍构建。每个成功的变异都会发布一个连贯且不可更改的快照；失败的批次则保持先前的观察结果不变。源适配器负责连续性验证、无效消息的拒绝以及原生排序/校验和。该构建器不会从不透明的序列值中推断出空缺。
 *
 * <pre>{@code
 * BaseOrderBookBuilder builder = new BaseOrderBookBuilder(factory, "venue", "BTC-USD", "BTC");
 * builder.replace(metadata, bids, asks);
 * OrderBook snapshot = builder.build();
 * builder.apply(nextMetadata, bidUpdates, askUpdates);
 * }</pre>
 *
 * @since 0.27.1
 */
public final class BaseOrderBookBuilder {
    private final NumFactory numFactory;
    private final String venue;
    private final String instrument;
    private final String quantityUnit;
    private BaseOrderBook snapshot;

    /**
     * 创建一个未初始化的构建器，该构建器与某个数字领域和市场相关联。在构建/应用/无效化之前调用 replace 方法。
     *
     * @param numFactory   数值工厂的拥有权
     * @param venue        非空白的场地
     * @param instrument   非空白工具
     * @param quantityUnit 未显示的量化数据单位
     * @since 0.27.1
     */
    public BaseOrderBookBuilder(NumFactory numFactory, String venue, String instrument, String quantityUnit) {
        this.numFactory = Objects.requireNonNull(numFactory, "numFactory");
        this.venue = Objects.requireNonNull(venue, "venue");
        this.instrument = Objects.requireNonNull(instrument, "instrument");
        this.quantityUnit = Objects.requireNonNull(quantityUnit, "quantityUnit");
        if (venue.isBlank() || instrument.isBlank() || quantityUnit.isBlank()) {
            throw new IllegalArgumentException("venue, instrument and quantityUnit must be nonblank");
        }
    }

    /**
     * Atomically 初始化/替换双方，清除过时的价格。
     * 替换可能包含不完整的前缀，并且是无效后唯一的恢复方式。替换并不能证明整个市场深度的完整性：元数据必须声明实际覆盖范围。
     *
     * @param metadata 受限市场的新观测元数据
     * @param bids     新买入方
     * @param asks     新卖方
     * @return 当前构建器
     * @since 0.27.1
     */
    public BaseOrderBookBuilder replace(Metadata metadata, List<OrderBookLevel> bids, List<OrderBookLevel> asks) {
        validateIdentity(metadata);
        BaseOrderBook replacement = new BaseOrderBook(numFactory, metadata, bids, asks);
        snapshot = replacement;
        return this;
    }

    /**
     * 在已存储的完整数据面上应用绝对数值。正数会替换零值，而零值则会被删除（包括无害的缺失价格删除）。空更新列表则不会对该数据面产生影响，并可能伴随适配器的验证连续性确认。数据面上重复出现的数值将不会被处理。
     *
     * <p>
     * 新旧状态必须同步。覆盖标志必须保持不变：差异不能形成未知的尾部。对于新的前缀/覆盖或重新同步，请使用
     * replace。这里不推断时间或顺序；适配器仅允许因果有效的标准化观测结果。
     *
     * @param metadata   新的观测/验证过的连续性元数据
     * @param bidUpdates 绝对买入量
     * @param askUpdates 绝对卖出量
     * @return 当前构建器
     * @throws IllegalStateException    在初始化之前或无效化之后
     * @throws IllegalArgumentException 对于无效的元数据、不支持的部分更新或格式错误的批次，此功能不适用。
     * @since 0.27.1
     */
    public BaseOrderBookBuilder apply(Metadata metadata, List<OrderBookLevel> bidUpdates,
            List<OrderBookLevel> askUpdates) {
        BaseOrderBook current = build();
        if (current.getMetadata().state() != State.SYNCHRONIZED) {
            throw new IllegalStateException("replace is required after invalidation");
        }
        validateIdentity(metadata);
        Metadata previous = current.getMetadata();
        if (metadata.state() != State.SYNCHRONIZED || metadata.completeBids() != previous.completeBids()
                || metadata.completeAsks() != previous.completeAsks()) {
            throw new IllegalArgumentException("apply requires synchronized metadata and unchanged depth coverage");
        }
        List<OrderBookLevel> bids = BaseOrderBook.normalize(numFactory, bidUpdates, Side.BID, true);
        List<OrderBookLevel> asks = BaseOrderBook.normalize(numFactory, askUpdates, Side.ASK, true);
        if (!previous.completeBids() && !bids.isEmpty() || !previous.completeAsks() && !asks.isEmpty()) {
            throw new IllegalArgumentException("incremental updates require a complete stored side; use replace");
        }
        BaseOrderBook updated = new BaseOrderBook(numFactory, metadata, applySide(current.getBids(), bids),
                applySide(current.getAsks(), asks));
        snapshot = updated;
        return this;
    }

    /**
     * 适配器报告的连续性故障后，保留的引用将无法使用。 保留原始的时间/顺序和覆盖范围；availableTime
     * 是条件被知晓的时刻。之后只需替换允许同步更新的内容即可。
     *
     * @param availableTime 故障被知晓的时间
     * @return 当前构建器
     * @throws IllegalStateException 初始化之前
     * @since 0.27.1
     */
    public BaseOrderBookBuilder invalidate(Instant availableTime) {
        BaseOrderBook current = build();
        Metadata old = current.getMetadata();
        Metadata invalid = new Metadata(venue, instrument, quantityUnit, old.eventTime(), availableTime,
                old.sourceSequence(), State.UNSYNCHRONIZED, old.completeBids(), old.completeAsks());
        snapshot = new BaseOrderBook(numFactory, invalid, current.getBids(), current.getAsks());
        return this;
    }

    /**
     * @return 一种不可改变的观察结果，与后续的构建变化无关； 未更改的构建在不改变可用性或源时间的情况下重复使用
     * @throws IllegalStateException 初始化之前
     * @since 0.27.1
     */
    public BaseOrderBook build() {
        if (snapshot == null) {
            throw new IllegalStateException("replace must initialize the builder");
        }
        return snapshot;
    }

    private void validateIdentity(Metadata metadata) {
        Objects.requireNonNull(metadata, "metadata");
        if (!venue.equals(metadata.venue()) || !instrument.equals(metadata.instrument())
                || !quantityUnit.equals(metadata.quantityUnit())) {
            throw new IllegalArgumentException(
                    "metadata must describe the builder's venue, instrument and quantity unit");
        }
    }

    private static List<OrderBookLevel> applySide(List<OrderBookLevel> current, List<OrderBookLevel> updates) {
        NavigableMap<Num, OrderBookLevel> levels = new TreeMap<>(BaseOrderBook::comparePrices);
        for (OrderBookLevel level : current) {
            levels.put(level.price(), level);
        }
        for (OrderBookLevel level : updates) {
            if (level.amount().isZero()) {
                levels.remove(level.price());
            } else {
                levels.put(level.price(), level);
            }
        }
        return List.copyOf(levels.values());
    }
}
