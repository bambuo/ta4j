/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.orderbook;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseOrderBook;
import org.ta4j.core.OrderBook;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.num.NumFactory;

/**
 * L2 的历史数据根据可用时间与 K 线时间轴结合。每次查询都会选择所选 K
 * 线边界处最新的可用观测值，包括时间戳相同的最新输入观测值。事件时间不被视为有效时间。未同步的新的观测值仍然可见；没有任何查询会跳过时间间隙。
 *
 * <p>
 * 历史数据要么提前提供（通过研究和回测），要么在 {@link #addObservation(OrderBook)} 期间实时生成，而 K
 * 线、指标、索引和持仓数据则随着 K 线序列的更新而不断演变，例如，这些数据来自用
 * {@link org.ta4j.core.BaseOrderBookBuilder} 维护的交易所L2
 * 数据源。这两种方式都采用相同的验证和查找机制，因此实时运行和记录下来的观察结果会选取相同的数据。
 *
 * <p>
 * 就像 K 线一样，在评估所服务的 K 线之前，必须先有相应的观测数据：将存储在 K
 * 线边界处的数据追加到数据集中，然后再进行评估。查找操作总是会读取当前的历史数据，但基于该数据的缓存指标会保留在后续追加的数据中计算出的结果，就像任何数据源一样。
 *
 * <p>
 * 存储成本为O(保留的观测值 × 保留的深度)；查找操作需要O(对数观测值)次比较。 在节奏查询中需要追加数据（例如，每根 K
 * 线边界对应一个快照），而不是在每次交易所更新时追加。 没有任何东西会自动掉落，因为被替换或后来出现的 K
 * 线可能会将边界向后移动；一个只知道自己的边界的实时数据会向前移动，并用
 * {@link #discardObservationsBefore(Instant)} 标记边界内存。 每次调用时都会读取 K 线的边界。 配置
 * JSON/表达式重构无法绑定此外部数据集。
 *
 * @since 0.28.1
 */
public final class OrderBookIndicator extends AbstractIndicator<Optional<OrderBook>> {

    /**
     * 决策边界。END 模型在 K 线结束时才发出信号，而不是在实际成交时。
     *
     * @since 0.28.1
     */
    public enum BarTime {
        /**
         * K 线开盘价。
         * 
         * @since 0.28.1
         */
        BEGIN,
        /**
         * K 线收盘边界。
         * 
         * @since 0.28.1
         */
        END
    }

    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private final List<OrderBook> observations;
    private final Duration maximumAge;
    private final BarTime barTime;

    /**
     * 为某个市场启动一个空白的实时历史记录，该历史记录将包含 {@link #addObservation(OrderBook)}。
     *
     * @param series     决策时间线
     * @param maximumAge 非负包含年龄限制；零需要精确匹配
     * @param barTime    明确的开仓或平仓决策边界
     * @throws IllegalArgumentException 对于负的 maximumAge
     * @since 0.30.2
     */
    public OrderBookIndicator(BarSeries series, Duration maximumAge, BarTime barTime) {
        this(series, List.of(), maximumAge, barTime);
    }

    /**
     * 从单一市场的非递减可用性历史开始。不可变的 BaseOrderBook 实例被重复使用；外部实现被复制。调用者明确将市场与系列绑定，而不考虑名称。
     *
     * @param series       决策时间线
     * @param observations 按到达顺序记录历史；具有相同时间戳的记录保持顺序
     * @param maximumAge   非负包含年龄限制；零需要精确匹配
     * @param barTime      明确的开仓或平仓决策边界
     * @throws IllegalArgumentException 对于降低的可用性、混合市场或不兼容的数值，或者负的 maximumAge
     * @since 0.28.1
     */
    public OrderBookIndicator(BarSeries series, List<? extends OrderBook> observations, Duration maximumAge,
            BarTime barTime) {
        this(freeze(series, observations, maximumAge, barTime), series, maximumAge, barTime);
    }

    private OrderBookIndicator(List<OrderBook> observations, BarSeries series, Duration maximumAge, BarTime barTime) {
        super(series);
        this.observations = new ArrayList<>(observations);
        this.maximumAge = maximumAge;
        this.barTime = barTime;
    }

    private static List<OrderBook> freeze(BarSeries series, List<? extends OrderBook> observations, Duration maximumAge,
            BarTime barTime) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(observations, "observations");
        Objects.requireNonNull(maximumAge, "maximumAge");
        Objects.requireNonNull(barTime, "barTime");
        if (maximumAge.isNegative()) {
            throw new IllegalArgumentException("maximumAge must be nonnegative");
        }
        List<OrderBook> frozen = new ArrayList<>(observations.size());
        NumFactory numFactory = series.numFactory();
        OrderBook previous = null;
        for (OrderBook observation : observations) {
            BaseOrderBook book = validated(numFactory, previous, observation);
            previous = book;
            frozen.add(book);
        }
        return frozen;
    }

    private static BaseOrderBook validated(NumFactory numFactory, OrderBook previous, OrderBook observation) {
        BaseOrderBook book = BaseOrderBook.copyOf(observation);
        OrderBook.Metadata metadata = book.getMetadata();
        if (previous != null) {
            OrderBook.Metadata last = previous.getMetadata();
            if (metadata.availableTime().isBefore(last.availableTime())) {
                throw new IllegalArgumentException("observations must have nondecreasing availableTime");
            }
            if (!last.venue().equals(metadata.venue()) || !last.instrument().equals(metadata.instrument())
                    || !last.quantityUnit().equals(metadata.quantityUnit())) {
                throw new IllegalArgumentException(
                        "observations must belong to one venue, instrument and quantity unit");
            }
        }
        if (!numFactory.produces(book.numFactory().zero())) {
            throw new IllegalArgumentException("book numeric factory must be compatible with series");
        }
        return book;
    }

    /**
     * 添加该指标的最新市场观测结果，通常是一个由维护方 {@link org.ta4j.core.BaseOrderBookBuilder}
     * 发布的不可更改的快照。该观测结果会像构造方法历史记录一样进行验证，并在下一次查询中可见。可以在一个数据流线程中调用，同时其他线程也可以读取数值。
     *
     * @param observation 下一个观测点；其 availableTime 不得早于前一个观测点的时间
     * @throws NullPointerException     如果观察值为空
     * @throws IllegalArgumentException 对于降低的可用性、不同的市场或不兼容的数值，历史数据保持不变
     * @since 0.30.2
     */
    public void addObservation(OrderBook observation) {
        Objects.requireNonNull(observation, "observation");
        // 在锁定之前读取：这里的 ConcurrentBarSeries 会占用自己的锁，而读者在等待此历史的锁时可能会持有该锁。
        NumFactory numFactory = getBarSeries().numFactory();
        lock.writeLock().lock();
        try {
            OrderBook previous = observations.isEmpty() ? null : observations.getLast();
            observations.add(validated(numFactory, previous, observation));
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * 删除在 {@code boundary} 或之后进行查找时无法选出的观测值： 在最新可用数据之前的所有观测值。在 {@code boundary}
     * 或之后的边界处，查找操作保持不变；更早的观测值可能会变为空。实时数据会以其将仍然会评估的最早边界来定义这一点，例如，仅保留的第一根 K 线的结束时间，因为
     * K 线是以向前推进的方式结束的。
     *
     * @param boundary 最早的决策边界，后续的查找操作
     * @return 被丢弃的观测值数量
     * @throws NullPointerException 如果边界为 null
     * @since 0.30.2
     */
    public int discardObservationsBefore(Instant boundary) {
        Objects.requireNonNull(boundary, "boundary");
        lock.writeLock().lock();
        try {
            int keepFrom = 0;
            while (keepFrom + 1 < observations.size()
                    && !observations.get(keepFrom + 1).getMetadata().availableTime().isAfter(boundary)) {
                keepFrom++;
            }
            observations.subList(0, keepFrom).clear();
            return keepFrom;
        } finally {
            lock.writeLock().unlock();
        }
    }

    private Instant boundary(Bar bar) {
        return barTime == BarTime.BEGIN ? bar.getBeginTime() : bar.getEndTime();
    }

    /**
     * 返回一个最新的观测值，在历史数据结束或到期之前则为空。保留的范围和决策边界被记录在一个序列中，因此并发的驱逐操作不能替代后来时间段的标记。被驱逐的索引是空的，而不是重新锚定，后者会显示后来时间段的标记。
     *
     * @throws IndexOutOfBoundsException 对于负索引或超出序列末尾的索引
     * @since 0.28.1
     */
    @Override
    public Optional<OrderBook> getValue(int index) {
        BarSeries series = getBarSeries();
        Instant cutoff = series.withReadLock(() -> {
            if (index < 0 || index > series.getEndIndex()) {
                throw new IndexOutOfBoundsException("bar index outside series range: " + index);
            }
            if (series.isEmpty() || index < series.getBeginIndex()) {
                return null;
            }
            return boundary(series.getBar(index));
        });
        if (cutoff == null) {
            return Optional.empty();
        }
        OrderBook selected;
        lock.readLock().lock();
        try {
            int low = 0;
            int high = observations.size();
            while (low < high) {
                int middle = low + (high - low) / 2;
                if (observations.get(middle).getMetadata().availableTime().isAfter(cutoff)) {
                    high = middle;
                } else {
                    low = middle + 1;
                }
            }
            if (low == 0) {
                return Optional.empty();
            }
            selected = observations.get(low - 1);
        } finally {
            lock.readLock().unlock();
        }
        return Duration.between(selected.getMetadata().availableTime(), cutoff).compareTo(maximumAge) <= 0
                ? Optional.of(selected)
                : Optional.empty();
    }

    /**
     * 没有固定的预热期；零值并不意味着每个索引都存在观测值。
     *
     * @return 零
     * @since 0.28.1
     */
    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}
