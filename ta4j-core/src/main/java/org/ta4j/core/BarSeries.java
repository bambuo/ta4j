/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.Serializable;
import java.io.Serial;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Supplier;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@code BarSeries} 由按预设周期（如 15 分钟或 1 天）排列的 {@link Bar K 线} 组成。
 *
 * 常见用途如下。
 *
 * <ul>
 * <li>为 {@link Indicator 指标} 计算提供基础数据
 * <li>限定起止索引，例如只回测某一段行情
 * <li>限制保留的 K 线数量，例如在实盘交易中使用滑动窗口
 * </ul>
 *
 * <p>
 * K 线序列是 ta4j 的核心数据集。它按时间顺序组织行情数据（OHLCV），为指标计算、回测和实盘交易提供统一的数据来源。
 * </p>
 */
public interface BarSeries extends Serializable {

    /**
     * 与缓存相关的 K 线序列变更视图，不可修改。
     *
     * @param revision             当前已发布数据的修订号。不支持修订跟踪时为 {@code -1}
     * @param earliestChangedIndex 指定修订号之后已发布值发生变化的最早索引。没有变化时为 {@code -1}
     * @param removedThroughIndex  已移除的最大序列索引。未移除任何索引时为 {@code -1}
     * @param maximumBarCount      当前最多保留的 K 线数量
     * @param endIndex             序列当前的结束索引
     * @since 0.24.1
     */
    record BarSeriesChangeSnapshot(long revision, int earliestChangedIndex, int removedThroughIndex,
            int maximumBarCount, int endIndex) implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;
    }

    /**
     * @return 用于生成与此 K 线序列兼容的数值的工厂
     */
    NumFactory numFactory();

    /**
     * @return 用于生成兼容 K 线的构建器
     */
    BarBuilder barBuilder();

    /**
     * @return 序列名称
     */
    String getName();

    /**
     * 从 {@link #getBarData()} 获取索引为 {@code i} 的 K 线。
     *
     * <p>
     * 受 {@link #setMaximumBarCount(int)} 影响，起始区间内不同的 {@code i} 可能返回同一根 K 线。例如，序列已有
     * 30 根 K 线，将 {@code maximumBarCount} 设为 10 后，最早的 20 根会被移除。索引仍为 0 至 29，其中 0 至 20
     * 都返回第一根保留的 K 线，21 起依次返回其余 9 根。
     *
     * @param i 索引
     * @return 索引 i 对应的 K 线
     */
    Bar getBar(int i);

    /**
     * @return 序列中的第一根 K 线
     */
    default Bar getFirstBar() {
        return getBar(getBeginIndex());
    }

    /**
     * @return 序列中的最后一根 K 线
     */
    default Bar getLastBar() {
        return getBar(getEndIndex());
    }

    /**
     * @return 序列中的 K 线数量
     */
    int getBarCount();

    /**
     * @return 若序列为空则返回 true，否则返回 false
     */
    default boolean isEmpty() {
        return getBarCount() == 0;
    }

    /**
     * 返回原始 K 线数据，即内部当前用于保存 {@link Bar K 线} 的列表对象。该列表可能：
     *
     * <ul>
     * <li>因设置了 {@code maximumBarCount} 而缩短。
     * <li>在序列的索引范围受限时包含该范围外的 K 线。
     * </ul>
     *
     * <p>
     * <b>注意：</b>请谨慎使用此方法！
     *
     * @return 原始 K 线数据
     */
    List<Bar> getBarData();

    /**
     * 在同一个一致性读取范围内执行只读操作，确保多次读取的边界、K 线和修订号都对应序列的同一状态。 {@link ConcurrentBarSeries}
     * 等并发实现会在操作期间持有读锁，其他实现直接执行操作。 指标返回的序列等视图将读取操作委托给源序列。同一线程内可以嵌套读取。
     *
     * <p>
     * 操作应简短且仅限读取 K 线数据。不要在其中计算指标、评估策略、调用回调或等待其他线程。指标缓存会先获取自己的锁，再读取 K
     * 线。如果持有序列锁时再获取缓存锁，一旦有写线程等待，就可能与其他读线程发生死锁。所有写线程也必须等到操作返回才能继续。
     * </p>
     *
     * @param action 只读操作
     * @since 0.25.1
     */
    default void withReadLock(Runnable action) {
        action.run();
    }

    /**
     * 在序列的一致性读取范围内执行只读计算。具体约定见 {@link #withReadLock(Runnable)}。
     *
     * @param action 只读计算
     * @param <T>    结果类型
     * @return 计算结果
     * @since 0.25.1
     */
    default <T> T withReadLock(Supplier<T> action) {
        return action.get();
    }

    /**
     * 返回单调递增的修订号，用于跟踪已发布 K 线数据的变更。
     *
     * <p>
     * 替换已有 K 线、通过序列修改当前 K 线或重置保留的历史数据时，修订号递增。追加新 K 线和移除过期 K 线不会改变修订号。不跟踪 K
     * 线数据变更的实现返回 {@code -1}。
     *
     * <p>
     * 直接通过保留的 {@link Bar} 引用修改数据时，行为由具体实现决定。能观察到修改的实现可能递增修订号。对于返回 {@code -1}
     * 的序列，调用方不能只依赖修订号检测变更。
     *
     * @return K 线数据修订号。不支持变更跟踪时为 {@code -1}
     * @since 0.23.1
     */
    default long getBarHistoryRevision() {
        return -1L;
    }

    /**
     * 返回指定已发布数据修订号之后与缓存相关的序列变更快照。
     *
     * <p>
     * 能精确跟踪变更索引的实现应重写此方法。 默认实现保持与第三方序列的源码兼容性。检测到修订号变化时，保守地将 {@code 0} 报告为最早变更索引。 若
     * {@link #getBarHistoryRevision()} 返回 {@code -1}，则沿用原有的尽力而为缓存策略。
     *
     * <p>
     * 返回的所有字段必须对应同一时刻。默认实现通过多次调用读取序列状态，因此允许并发修改的实现必须重写此方法，在持有自身锁时构建快照。
     *
     * @param sinceRevision 调用方上次观察到的修订号
     * @return 当前变更快照
     * @since 0.24.1
     */
    default BarSeriesChangeSnapshot getBarSeriesChangeSnapshot(long sinceRevision) {
        long currentRevision = getBarHistoryRevision();
        int earliestChangedIndex = currentRevision >= 0L && currentRevision != sinceRevision ? 0 : -1;
        return new BarSeriesChangeSnapshot(currentRevision, earliestChangedIndex, getRemovedBarsCount() - 1,
                getMaximumBarCount(), getEndIndex());
    }

    /**
     * 移除所有保留的 K 线，将序列索引重置为空序列的初始状态。
     *
     * <p>
     * 保留已配置的名称、数值工厂、K 线构建器和 K 线数量上限。下一根追加的 K 线索引为 {@code 0}。无法安全清空存储的实现可以沿用默认行为，抛出
     * {@link UnsupportedOperationException}。
     *
     * @since 0.22.9
     */
    default void clear() {
        throw new UnsupportedOperationException("This bar series does not support clearing");
    }

    /**
     * @return 序列的起始索引
     */
    int getBeginIndex();

    /**
     * @return 序列的结束索引
     */
    int getEndIndex();

    /**
     * @return 序列的时间范围说明，例如“从 2014-01-21T12:00:00Z 至 2014-01-21T12:15:00Z”，使用 UTC。
     */
    default String getSeriesPeriodDescription() {
        StringBuilder sb = new StringBuilder();
        if (!getBarData().isEmpty()) {
            var endTimeFirstBar = getFirstBar().getEndTime();
            var endTimeLastBar = getLastBar().getEndTime();
            DateTimeFormatter formatter = DateTimeFormatter.ISO_INSTANT;
            sb.append(formatter.format(endTimeFirstBar)).append(" - ").append(formatter.format(endTimeLastBar));
        }
        return sb.toString();
    }

    /**
     * @return 序列的时间范围说明，例如“从 12:00 21/01/2014 至 12:15 21/01/2014”，使用系统默认时区。
     */
    default String getSeriesPeriodDescriptionInSystemTimeZone() {
        StringBuilder sb = new StringBuilder();
        if (!getBarData().isEmpty()) {
            var endTimeFirstBar = getFirstBar().getSystemZonedEndTime();
            var endTimeLastBar = getLastBar().getSystemZonedEndTime();
            DateTimeFormatter formatter = DateTimeFormatter.ISO_DATE_TIME;
            sb.append(formatter.format(endTimeFirstBar)).append(" - ").append(formatter.format(endTimeLastBar));
        }
        return sb.toString();
    }

    /**
     * @return 最多保留的 K 线数量
     */
    int getMaximumBarCount();

    /**
     * 设置序列中最多保留的 K 线数量。
     * <p>
     * 追加 K 线后若数量超出上限，序列会自动移除最早的 K 线，使数量保持在上限以内。其余 K 线的索引保持不变。
     *
     * @param maximumBarCount K 线数量上限
     */
    void setMaximumBarCount(int maximumBarCount);

    /**
     * @return 已移除的 K 线数量
     */
    int getRemovedBarsCount();

    /**
     * 在序列末尾追加 {@code bar}。
     *
     * <p>
     * 若 {@code beginIndex} 尚未初始化，则设为 {@code 0}。<br>
     * 若 {@code endIndex} 尚未初始化，则设为 {@code 0}，若它指向原序列末尾，则递增。<br>
     * 移除超出数量上限的 K 线。
     *
     * @param bar 待添加的 K 线
     * @see BarSeries#setMaximumBarCount(int)
     */
    default void addBar(Bar bar) {
        addBar(bar, false);
    }

    /**
     * 在序列末尾追加 {@code bar}。
     *
     * <p>
     * 若 {@code beginIndex} 尚未初始化，则设为 {@code 0}。<br>
     * 若 {@code endIndex} 尚未初始化，则设为 {@code 0}，若它指向原序列末尾，则递增。<br>
     * 移除超出数量上限的 K 线。
     *
     * @param bar     待添加的 K 线
     * @param replace 为 true 时替换最后一根 K 线。部分交易所会在同一周期内持续推送更新，例如每秒更新一次 1 分钟 K
     *                线。替换后立即评估策略时，使用的是仍在形成中的实时 K 线。
     * @see BarSeries#setMaximumBarCount(int)
     */
    void addBar(Bar bar, boolean replace);

    /**
     * 添加一笔成交并更新最后一根 K 线的收盘价。
     *
     * @param tradeVolume 成交量
     * @param tradePrice  价格
     * @see Bar#addTrade(Num, Num)
     */
    default void addTrade(Number tradeVolume, Number tradePrice) {
        addTrade(numFactory().numOf(tradeVolume), numFactory().numOf(tradePrice));
    }

    /**
     * 添加一笔成交并更新最后一根 K 线的收盘价。
     *
     * @param tradeVolume 成交量
     * @param tradePrice  价格
     * @see Bar#addTrade(Num, Num)
     */
    void addTrade(Num tradeVolume, Num tradePrice);

    /**
     * 更新最后一根 K 线的收盘价，必要时同时更新开盘价、最高价和最低价。
     *
     * @param price K 线价格
     * @see Bar#addPrice(Num)
     */
    void addPrice(Num price);

    /**
     * 更新最后一根 K 线的收盘价，必要时同时更新开盘价、最高价和最低价。
     *
     * @param price K 线价格
     * @see Bar#addPrice(Num)
     */
    default void addPrice(Number price) {
        addPrice(numFactory().numOf(price));
    }

    /**
     * 返回 {@code this} 的子序列，即一个新的 {@link BarSeries} 实例。它复制 {@code this} 中从
     * {@code startIndex}（含）到 {@code endIndex}（不含）的所有 {@link Bar K 线}。子序列与
     * {@code this} 的索引可能不同，子序列索引 0 对应 {@code this} 的 {@code startIndex}。若
     * {@code startIndex} {@literal <} this.seriesBeginIndex，则从 {@code this} 中第一根可用
     * K 线开始。若 {@code endIndex} {@literal >} this.seriesEndIndex，则在 {@code this}
     * 中最后一根可用 K 线结束。
     *
     * @param startIndex 起始索引 startIndex（含）
     * @param endIndex   结束索引 endIndex（不含）
     * @return 包含 startIndex 到 endIndex-1 范围内 K 线的新 BarSeries
     * @throws IllegalArgumentException 当 endIndex {@literal <=} startIndex 或
     *                                  startIndex {@literal <} 0 时抛出
     */
    BarSeries getSubSeries(int startIndex, int endIndex);

}
