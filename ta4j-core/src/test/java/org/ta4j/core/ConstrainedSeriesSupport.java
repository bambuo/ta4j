/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.analysis.EquityCurveMode;
import org.ta4j.core.bars.TimeBarBuilderFactory;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.mocks.MockBarBuilderFactory;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 测试那些保留或逻辑边界需要包级私有构造方法的序列。分析测试会共享这些构造方法，而不会暴露额外的生产构造方法。
 */
public final class ConstrainedSeriesSupport {

    public record CriterionWindowFixture(String name, BarSeries series, TradingRecord tradingRecord, Position position,
            BarSeries equivalentSeries, TradingRecord equivalentRecord, Position equivalentPosition,
            TradingRecord markedEquivalentRecord, Position markedEquivalentPosition) {

        public TradingRecord equivalentRecord(EquityCurveMode mode) {
            return mode == EquityCurveMode.MARK_TO_MARKET ? markedEquivalentRecord : equivalentRecord;
        }

        public Position equivalentPosition(EquityCurveMode mode) {
            return mode == EquityCurveMode.MARK_TO_MARKET ? markedEquivalentPosition : equivalentPosition;
        }
    }

    private ConstrainedSeriesSupport() {
    }

    /** 构建一个由提供的读写锁支持的保留系列。 */
    public static ConcurrentBarSeries seriesWithReadWriteLock(BarSeries source, ReadWriteLock readWriteLock) {
        ConcurrentBarSeries series = new ConcurrentBarSeries("observed-read-lease",
                new ArrayList<>(source.getBarData()), source.getBeginIndex(), source.getEndIndex(), false,
                source.numFactory(), new MockBarBuilderFactory(), readWriteLock);
        series.setMaximumBarCount(source.getBarCount());
        return series;
    }

    /**
     * 构建一个由提供的读写锁支持的保留系列，该系列在每次 {@link BarSeries#getBar(int)} 调用之前都会以请求的索引运行
     * {@code beforeBarRead}，从而在指标评估过程中可以暂停读取器。
     */
    public static ConcurrentBarSeries seriesWithReadWriteLock(BarSeries source, ReadWriteLock readWriteLock,
            IntConsumer beforeBarRead) {
        ConcurrentBarSeries series = new ConcurrentBarSeries("observed-bar-reads", new ArrayList<>(source.getBarData()),
                source.getBeginIndex(), source.getEndIndex(), false, source.numFactory(), new MockBarBuilderFactory(),
                readWriteLock) {
            @Override
            public Bar getBar(int i) {
                beforeBarRead.accept(i);
                return super.getBar(i);
            }
        };
        series.setMaximumBarCount(source.getBarCount());
        return series;
    }

    /**
     * 构建一个受限序列，在原始存储中持有每个 {@code closes} K 线，同时仅显示逻辑窗口
     * {@code [0, endIndex]}。{@code endIndex} 之后的尾随 K 线仍然可寻址，因此可以分析超出窗口的平仓价。
     *
     * @param name       系列名称
     * @param numFactory 数值工厂
     * @param endIndex   暴露的逻辑窗口的最后一个索引
     * @param closes     原始收盘价，至少要有 {@code endIndex + 1} 个成交记录
     * @return 受限制的序列
     */
    public static BarSeries trailingConstrainedSeries(String name, NumFactory numFactory, int endIndex,
            double... closes) {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(closes).build();
        return new BaseBarSeries(name, List.copyOf(source.getBarData()), 0, endIndex, true, numFactory,
                new TimeBarBuilderFactory());
    }

    /**
     * 构建一个序列，其原始 K 线被保留，而逻辑窗口为空。原始索引零仍然可以寻址，适用于直接交易平仓操作。
     *
     * @param name       系列名称
     * @param numFactory 数值工厂
     * @param closes     保留的原始收盘价，
     * @return 一个具有空逻辑窗口的受限序列
     */
    public static BarSeries emptyLogicalSeries(String name, NumFactory numFactory, double... closes) {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(closes).build();
        return new BaseBarSeries(name, List.copyOf(source.getBarData()), 0, -1, true, numFactory,
                new TimeBarBuilderFactory());
    }

    /**
     * 构建一个具有明确逻辑/原始索引偏移的系列。
     *
     * @param name             系列名称
     * @param numFactory       数值工厂
     * @param beginIndex       第一个逻辑索引
     * @param endIndex         最后一个逻辑索引
     * @param removedBarsCount 领先原始指数的数量，
     * @param closes           原始收盘价
     * @return 偏移序列
     */
    public static BarSeries offsetSeries(String name, NumFactory numFactory, int beginIndex, int endIndex,
            int removedBarsCount, double... closes) {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(closes).build();
        return new BaseBarSeries(name, List.copyOf(source.getBarData()), beginIndex, endIndex, removedBarsCount, false,
                numFactory, new TimeBarBuilderFactory());
    }

    /**
     * 将完全保留的序列限制在一个合理的窗口内，保留其 K 线及其时间。
     *
     * @param name       系列名称
     * @param source     那些被重复使用的 K 线，从索引 0 开始
     * @param beginIndex 第一个逻辑索引
     * @param endIndex   最后一个逻辑索引
     * @return 偏移序列
     */
    public static BarSeries offsetSeries(String name, BarSeries source, int beginIndex, int endIndex) {
        return new BaseBarSeries(name, List.copyOf(source.getBarData()), beginIndex, endIndex, 0, false,
                source.numFactory(), new TimeBarBuilderFactory());
    }

    /**
     * 将保留的 K 线复制到一个无边界的序列中，而不改变它们的绝对索引或恢复已移除的历史数据。
     *
     * @param name   参考系列名称
     * @param source 已筛选的序列
     * @return 独立的保留历史序列
     */
    public static BarSeries retainedCopy(String name, BarSeries source) {
        return new BaseBarSeries(name, new ArrayList<>(source.getBarData()), source.getBeginIndex(),
                source.getEndIndex(), source.getRemovedBarsCount(), false, source.numFactory(),
                new TimeBarBuilderFactory());
    }

    /**
     * 构建一个受限制的单根 K 线序列，该序列中的唯一 K 线位于 {@link Integer#MAX_VALUE}
     * 位置，使终端指数能够承受在最后一个可表示指数上的循环运算分析。
     *
     * @param name       系列名称
     * @param numFactory 数值工厂
     * @param close      最后一根 K 线的原始收盘价
     * @return 受限终端序列
     */
    public static BarSeries terminalOneBarSeries(String name, NumFactory numFactory, double close) {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(close).build();
        return new BaseBarSeries(name, List.copyOf(source.getBarData()), Integer.MAX_VALUE, Integer.MAX_VALUE,
                Integer.MAX_VALUE, true, numFactory, new TimeBarBuilderFactory());
    }

    /**
     * 构建一个滚动窗口，包含除最后一个收盘价之外的所有价格数据。当启用此功能时，下一次读取操作会立即获取最后一根 K 线，并在获取锁定时同步保留数据的推进。
     */
    public static ConcurrentBarSeries rollingSeriesWithAppendBeforeReadLock(NumFactory numFactory,
            AtomicBoolean appendBeforeLock, double... closes) {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(closes).build();
        int initialSize = source.getBarCount() - 1;
        ConcurrentBarSeries series = new ConcurrentBarSeries("rolling-read-lease",
                new ArrayList<>(source.getBarData().subList(0, initialSize)), 0, initialSize - 1, false, numFactory,
                new MockBarBuilderFactory()) {
            @Override
            public void withReadLock(Runnable action) {
                appendBeforeLease();
                super.withReadLock(action);
            }

            @Override
            public <T> T withReadLock(Supplier<T> action) {
                appendBeforeLease();
                return super.withReadLock(action);
            }

            private void appendBeforeLease() {
                if (appendBeforeLock.compareAndSet(true, false)) {
                    addBar(source.getBar(initialSize));
                }
            }
        };
        series.setMaximumBarCount(initialSize);
        return series;
    }

    /**
     * 在下一个最外层的读取租约之后立即添加最后收盘价，当调用者未能持有一个连续的租约时，在呈现和消耗之间复制保留的推进。
     */
    public static ConcurrentBarSeries rollingSeriesWithAppendAfterReadLock(NumFactory numFactory,
            AtomicBoolean appendAfterLock, double... closes) {
        BarSeries source = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(closes).build();
        int initialSize = source.getBarCount() - 1;
        ConcurrentBarSeries series = new ConcurrentBarSeries("rolling-read-lease",
                new ArrayList<>(source.getBarData().subList(0, initialSize)), 0, initialSize - 1, false, numFactory,
                new MockBarBuilderFactory()) {
            private int readDepth;

            @Override
            public void withReadLock(Runnable action) {
                readDepth++;
                try {
                    super.withReadLock(action);
                } finally {
                    appendAfterOutermostLease();
                }
            }

            @Override
            public <T> T withReadLock(Supplier<T> action) {
                readDepth++;
                try {
                    return super.withReadLock(action);
                } finally {
                    appendAfterOutermostLease();
                }
            }

            private void appendAfterOutermostLease() {
                if (--readDepth == 0 && appendAfterLock.compareAndSet(true, false)) {
                    addBar(source.getBar(initialSize));
                }
            }
        };
        series.setMaximumBarCount(initialSize);
        return series;
    }

    /**
     * 等待五秒钟以验证锁闩，如果锁闩未被释放则测试失败。
     *
     * @param latch 等待的锁扣
     */
    public static void awaitLatch(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("latch was not released");
            }
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interruption);
        }
    }

    /**
     * 关闭价格指标，其第一次缓存缺失时暂停，同时仍保持缓存锁的锁定状态，因此锁定顺序测试可以确定性地保持该锁定状态。
     */
    public static final class PausingCloseIndicator extends CachedIndicator<Num> {

        private final CountDownLatch holdingCache;
        private final CountDownLatch release;

        /**
         * @param series       序列
         * @param holdingCache 在第一次失败后，会释放缓存锁
         * @param release      在错过之前等待，然后读取其 K 线。
         */
        public PausingCloseIndicator(BarSeries series, CountDownLatch holdingCache, CountDownLatch release) {
            super(series);
            this.holdingCache = holdingCache;
            this.release = release;
        }

        @Override
        protected Num calculate(int index) {
            if (holdingCache.getCount() > 0) {
                holdingCache.countDown();
                awaitLatch(release);
            }
            return getBarSeries().getBar(index).getClosePrice();
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    /** 为每种窗口形状和边缘位置返回配对的标准输入。 */
    public static List<CriterionWindowFixture> criterionWindowFixtures(NumFactory numFactory) {
        double[] closes = { 100d, 80d, 120d, 90d, 110d, 55d };
        BarSeries fullSource = yearlySeries(numFactory, closes);
        List<Bar> fullBars = fullSource.getBarData();
        List<CriterionWindowFixture> fixtures = new ArrayList<>();
        String[] shapes = { "constrained-begin", "pruned", "bounded-record", "constrained-end" };
        String[] placements = { "before-begin", "straddling-begin", "same-bar-at-begin", "same-bar-at-end",
                "exit-after-end", "open-at-end", "entry-after-end" };
        int noExit = Integer.MIN_VALUE;

        for (String shape : shapes) {
            int begin = shape.equals("constrained-end") ? 0 : 2;
            int end = 4;
            boolean boundedRecord = shape.equals("bounded-record");
            BarSeries windowedSeries;
            if (shape.equals("constrained-begin")) {
                windowedSeries = new BaseBarSeries(shape, new ArrayList<>(fullBars), begin, end, true, numFactory,
                        new TimeBarBuilderFactory());
            } else if (shape.equals("pruned")) {
                windowedSeries = yearlySeries(numFactory, 100d, 80d, 120d, 90d, 110d);
                windowedSeries.setMaximumBarCount(3);
            } else if (boundedRecord) {
                windowedSeries = new BaseBarSeries(shape, new ArrayList<>(fullBars), 0, 5, false, numFactory,
                        new TimeBarBuilderFactory());
            } else {
                windowedSeries = new BaseBarSeries(shape, new ArrayList<>(fullBars), begin, end, true, numFactory,
                        new TimeBarBuilderFactory());
            }

            int windowSize = end - begin + 1;
            List<Bar> logicalBars = shape.equals("constrained-end") ? fullBars.subList(0, windowSize)
                    : shape.equals("pruned") ? windowedSeries.getBarData() : fullBars.subList(begin, end + 1);
            BarSeries equivalentSeries;
            if (shape.equals("pruned")) {
                equivalentSeries = new BaseBarSeries(shape + "-equivalent",
                        new ArrayList<>(windowedSeries.getBarData()), begin, end, begin, false, numFactory,
                        new TimeBarBuilderFactory());
            } else {
                equivalentSeries = new BaseBarSeries(shape + "-equivalent", new ArrayList<>(logicalBars), 0,
                        windowSize - 1, false, numFactory, new TimeBarBuilderFactory());
            }
            int[] entries = { begin - 2, begin - 1, begin, end, end - 1, end - 1, end + 1 };
            int[] exits = { begin - 1, begin + 1, begin, end, end + 1, noExit, noExit };

            for (int i = 0; i < placements.length; i++) {
                if (begin == 0 && i < 2) {
                    continue;
                }
                boolean beforeBegin = i == 0;
                boolean carriesPrunedHistory = shape.equals("pruned");
                int entryIndex = entries[i];
                int exitIndex = exits[i];
                double entryPrice = closeAt(entryIndex, closes);
                double exitPrice = exitIndex == noExit ? entryPrice : closeAt(exitIndex, closes);
                BaseTradingRecord record = criterionRecord(numFactory, entryIndex, entryPrice, exitIndex, exitPrice,
                        boundedRecord ? begin : null, boundedRecord ? end : null);
                int shiftedEntry = Math.max(0, entryIndex - begin);
                double shiftedEntryPrice = entryIndex < begin ? closeAt(begin, closes) : entryPrice;
                int shiftedExit = exitIndex == noExit ? noExit : exitIndex - begin;
                if (shiftedExit >= windowSize) {
                    shiftedExit = noExit;
                }
                int equivalentEntry = carriesPrunedHistory ? entryIndex : shiftedEntry;
                int equivalentExit = carriesPrunedHistory ? exitIndex : shiftedExit;
                double equivalentEntryPrice = carriesPrunedHistory ? entryPrice : shiftedEntryPrice;
                BaseTradingRecord equivalentRecord;
                BaseTradingRecord markedEquivalentRecord;
                if (beforeBegin && !carriesPrunedHistory) {
                    equivalentRecord = boundedRecord
                            ? new BaseTradingRecord(TradeType.BUY, 0, windowSize - 1, new ZeroCostModel(),
                                    new ZeroCostModel())
                            : new BaseTradingRecord();
                    markedEquivalentRecord = equivalentRecord;
                } else {
                    equivalentRecord = criterionRecord(numFactory, equivalentEntry, entryPrice, equivalentExit,
                            exitPrice, boundedRecord ? 0 : null, boundedRecord ? windowSize - 1 : null);
                    markedEquivalentRecord = criterionRecord(numFactory, equivalentEntry, equivalentEntryPrice,
                            equivalentExit, exitPrice, boundedRecord ? 0 : null, boundedRecord ? windowSize - 1 : null);
                }
                Position position = boundedRecord ? null
                        : record.getPositions().isEmpty() ? record.getCurrentPosition() : record.getPositions().get(0);
                Position equivalentPosition = boundedRecord || (beforeBegin && !carriesPrunedHistory) ? null
                        : equivalentRecord.getPositions().isEmpty() ? equivalentRecord.getCurrentPosition()
                                : equivalentRecord.getPositions().get(0);
                Position markedEquivalentPosition = boundedRecord || (beforeBegin && !carriesPrunedHistory) ? null
                        : markedEquivalentRecord.getPositions().isEmpty() ? markedEquivalentRecord.getCurrentPosition()
                                : markedEquivalentRecord.getPositions().get(0);
                fixtures.add(new CriterionWindowFixture(shape + "/" + placements[i], windowedSeries, record, position,
                        equivalentSeries, equivalentRecord, equivalentPosition, markedEquivalentRecord,
                        markedEquivalentPosition));
            }
        }
        return List.copyOf(fixtures);
    }

    private static BaseTradingRecord criterionRecord(NumFactory numFactory, int entryIndex, double entryPrice,
            int exitIndex, double exitPrice, Integer startIndex, Integer endIndex) {
        BaseTradingRecord record = startIndex == null
                ? new BaseTradingRecord(TradeType.BUY, new ZeroCostModel(), new ZeroCostModel())
                : new BaseTradingRecord(TradeType.BUY, startIndex, endIndex, new ZeroCostModel(), new ZeroCostModel());
        record.enter(entryIndex, numFactory.numOf(entryPrice), numFactory.one());
        if (exitIndex != Integer.MIN_VALUE) {
            record.exit(exitIndex, numFactory.numOf(exitPrice), numFactory.one());
        }
        return record;
    }

    private static double closeAt(int index, double[] closes) {
        return index < 0 ? closes[0] : closes[Math.min(index, closes.length - 1)];
    }

    private static BarSeries yearlySeries(NumFactory numFactory, double... closes) {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        Instant start = Instant.parse("2020-01-01T00:00:00Z");
        for (int i = 0; i < closes.length; i++) {
            double close = closes[i];
            series.addBar(series.barBuilder()
                    .timePeriod(Duration.ofDays(365))
                    .endTime(start.plus(Duration.ofDays(365L * i)))
                    .openPrice(close)
                    .highPrice(close)
                    .lowPrice(close)
                    .closePrice(close)
                    .volume(1)
                    .build());
        }
        return series;
    }

}
