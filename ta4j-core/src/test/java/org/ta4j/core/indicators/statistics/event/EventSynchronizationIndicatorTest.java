/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.util.ConcurrentModificationException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.DoubleStream;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator.Result;
import org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator.Result.Match;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.indicators.helpers.CrossIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.serialization.IndicatorSerialization;

/**
 * {@link EventSynchronizationIndicator} 的滚动窗口语义：关闭的后续窗口、边界审查、在窗口完全可用之前使用
 * {@code NaN}、事件索引缓存扩展以及构造方法验证。
 */
public class EventSynchronizationIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private static final int SERIES_BARS = 40;

    public EventSynchronizationIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    private BarSeries series() {
        return series(SERIES_BARS);
    }

    private BarSeries series(int barCount) {
        double[] prices = DoubleStream.iterate(1.0, d -> d + 1.0).limit(barCount).toArray();
        return new MockBarSeriesBuilder().withNumFactory(numFactory).withData(prices).build();
    }

    private Indicator<Boolean> events(BarSeries series, int unstableBars, int... indexes) {
        boolean[] mask = new boolean[series.getBarCount() == 0 ? 0 : series.getEndIndex() + 1];
        for (int index : indexes) {
            mask[index] = true;
        }
        return new CachedIndicator<Boolean>(series) {
            @Override
            protected Boolean calculate(int index) {
                return mask[index];
            }

            @Override
            public int getCountOfUnstableBars() {
                return unstableBars;
            }
        };
    }

    private Indicator<Boolean> thresholdSignal(BarSeries series, double threshold) {
        return new AbstractIndicator<Boolean>(series) {
            @Override
            public Boolean getValue(int index) {
                return series.getBar(index).getClosePrice().isGreaterThan(series.numFactory().numOf(threshold));
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
    }

    private EventSynchronizationIndicator indicator(Indicator<Boolean> predicted, Indicator<Boolean> reference,
            int barCount, int maxLeadBars, int maxLagBars) {
        return new EventSynchronizationIndicator(predicted, reference, barCount, maxLeadBars, maxLagBars);
    }

    @Test
    public void constructorValidationRejectsInvalidInputs() {
        BarSeries first = series();
        BarSeries second = series();
        Indicator<Boolean> signal = events(first, 0, 5);
        assertThrows(NullPointerException.class, () -> new EventSynchronizationIndicator(null, signal, 5, 0));
        assertThrows(NullPointerException.class, () -> new EventSynchronizationIndicator(signal, null, 5, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new EventSynchronizationIndicator(signal, events(second, 0, 5), 5, 0));
        assertThrows(IllegalArgumentException.class, () -> new EventSynchronizationIndicator(signal, signal, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new EventSynchronizationIndicator(signal, signal, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new EventSynchronizationIndicator(signal, signal, 5, -1));
        assertThrows(IllegalArgumentException.class, () -> new EventSynchronizationIndicator(signal, signal, 5, 0, -1));
        assertThrows(IllegalArgumentException.class, () -> new EventSynchronizationIndicator(signal, signal, 5, -1, 0));
    }

    @Test
    public void unstableBoundaryCombinesSourceBoundariesAndWindow() {
        BarSeries series = series();
        Indicator<Boolean> predicted = events(series, 3, 10);
        Indicator<Boolean> reference = events(series, 1, 10);
        assertEquals(3 + 20 - 1, indicator(predicted, reference, 20, 0, 0).getCountOfUnstableBars());
        assertEquals(3 + 5 - 1, indicator(predicted, reference, 5, 1, 1).getCountOfUnstableBars());
    }

    @Test
    public void valueIsNaNUntilTheWindowIsFullyStable() {
        BarSeries series = series();
        Indicator<Boolean> signal = events(series, 0, 3);
        EventSynchronizationIndicator indicator = indicator(signal, signal, 5, 0, 0);
        assertEquals(4, indicator.getCountOfUnstableBars());
        // 在边界以下，窗口[index - 4, index]包含不稳定的 K 线。
        assertNumEquals(Double.NaN, indicator.getValue(3));
        Result unstable = indicator.getResult(3);
        assertNumEquals(Double.NaN, unstable.f1Score());
        assertEquals(0, unstable.predictedCount());
        assertEquals(-1, unstable.windowStartIndex());
        assertFalse(unstable.windowAvailable());
        // 在边界处，完整的窗口[0, 4]被评估：第 3 个位置的两个事件完全重合。
        assertNumEquals(1.0, indicator.getValue(4));
        Result stable = indicator.getResult(4);
        assertEquals(0, stable.windowStartIndex());
        assertEquals(4, stable.windowEndIndex());
        assertTrue(stable.windowAvailable());
        assertEquals(List.of(new Match(3, 3)), stable.matches());
    }

    @Test
    public void cachedValueDoesNotOutliveWindowAfterHeadRemoval() {
        BarSeries series = series(20);
        Indicator<Boolean> predicted = events(series, 0, 15);
        Indicator<Boolean> reference = events(series, 0, 15);
        EventSynchronizationIndicator indicator = indicator(predicted, reference, 10, 0, 0);

        // 索引 19 在窗口[10, 19]完全可用时进行评估。
        assertNumEquals(1.0, indicator.getValue(19));

        series.setMaximumBarCount(5); // 开始索引进展至 15

        // 索引 19 仍然在域内，但其窗口现在低于保留的头部：缓存的F1 必须不会超过其计算出的窗口时间，并且 getResult 必须保持一致。
        assertTrue(indicator.getValue(19).isNaN());
        assertFalse(indicator.getResult(19).windowAvailable());
    }

    @Test
    public void unstableWindowNeverReadsTheSourceBelowItsBoundary() {
        BarSeries series = series();
        Indicator<Boolean> predicted = new AbstractIndicator<Boolean>(series) {
            @Override
            public Boolean getValue(int index) {
                if (index < 4) {
                    throw new AssertionError("indicator must not read below the unstable boundary");
                }
                return index == 4;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 4;
            }
        };
        Indicator<Boolean> reference = events(series, 0, 4);
        // 边界 = 4 + 5 - 1 = 8：所有低于 8 的指标必须转换为 NaN，而无需进行复杂的处理。
        // 曾咨询过投掷来源。
        EventSynchronizationIndicator indicator = indicator(predicted, reference, 5, 0, 0);
        for (int i = 0; i < 8; i++) {
            assertNumEquals(Double.NaN, indicator.getValue(i));
        }
        assertNumEquals(1.0, indicator.getValue(8));
    }

    @Test
    public void windowIsTheClosedTrailingRangeAndCensorsBoundaryEvents() {
        BarSeries series = series();
        // 位于窗口端附近的预测结果不得与窗口端之后的参考结果相匹配，即使容忍窗口能够覆盖到该参考结果也是如此。
        Indicator<Boolean> predicted = events(series, 0, 9);
        Indicator<Boolean> reference = events(series, 0, 11);

        EventSynchronizationIndicator.Result before = indicator(predicted, reference, 5, 5, 5).getResult(10);
        assertEquals(6, before.windowStartIndex());
        assertEquals(10, before.windowEndIndex());
        assertEquals(1, before.predictedCount());
        assertEquals(0, before.referenceCount());
        assertEquals(0, before.matchedCount());
        assertEquals(List.of(9), before.unmatchedPredictedIndexes());

        // 再等一个时间条，同一个窗口长度现在包含了参考事件。
        EventSynchronizationIndicator.Result after = indicator(predicted, reference, 5, 5, 5).getResult(11);
        assertEquals(7, after.windowStartIndex());
        assertEquals(1, after.matchedCount());
        assertEquals(List.of(new Match(9, 11)), after.matches());
        assertEquals(2, after.matches().get(0).offsetBars());
    }

    @Test
    public void eventsOutsideTheWindowDoNotParticipate() {
        BarSeries series = series();
        Indicator<Boolean> predicted = events(series, 0, 0, 9);
        Indicator<Boolean> reference = events(series, 0, 9);
        // 窗口[5, 9]：在 0 位置预测的事件在范围之外，因此分母不应被放大。
        Result result = indicator(predicted, reference, 5, 0, 0).getResult(9);
        assertEquals(5, result.windowStartIndex());
        assertEquals(1, result.predictedCount());
        assertEquals(1, result.referenceCount());
        assertEquals(1, result.matchedCount());
        assertTrue(result.unmatchedPredictedIndexes().isEmpty());
        assertNumEquals(1.0, result.f1Score());
    }

    @Test
    public void referenceBeforeWindowStartIsCensored() {
        BarSeries series = series();
        Indicator<Boolean> predicted = events(series, 0, 7);
        Indicator<Boolean> reference = events(series, 0, 3);
        // 窗口[6, 10]：在 3 处的参考事件位于窗口之前，既不被视为匹配，也不被视为假阴性。
        Result result = indicator(predicted, reference, 5, 5, 5).getResult(10);
        assertEquals(1, result.predictedCount());
        assertEquals(0, result.referenceCount());
        assertEquals(0, result.matchedCount());
        assertEquals(0, result.falseNegatives());
        assertNumEquals(0.0, result.f1Score());
    }

    @Test
    public void windowReachingBelowTheSeriesBeginIsUndefined() {
        BarSeries series = series(40);
        series.setMaximumBarCount(30);
        assertEquals(10, series.getBeginIndex());
        Indicator<Boolean> signal = events(series, 0, 12);
        EventSynchronizationIndicator indicator = indicator(signal, signal, 20, 0, 0);
        // 窗口[1, 20]低于保留的起始索引 10。
        Result undefined = indicator.getResult(20);
        assertNumEquals(Double.NaN, undefined.f1Score());
        assertEquals(0, undefined.predictedCount());
        // 窗口[10, 29]完全可用。
        Result defined = indicator.getResult(29);
        assertEquals(10, defined.windowStartIndex());
        assertEquals(1, defined.matchedCount());
        assertNumEquals(1.0, defined.f1Score());
    }

    @Test
    public void evaluationBeyondTheSeriesEndIsUndefined() {
        BarSeries series = series();
        Indicator<Boolean> signal = events(series, 0, 38);
        EventSynchronizationIndicator indicator = indicator(signal, signal, 5, 0, 0);
        assertNumEquals(1.0, indicator.getValue(39));
        assertNumEquals(Double.NaN, indicator.getValue(40));
        Result undefined = indicator.getResult(40);
        assertEquals(36, undefined.windowStartIndex());
        assertEquals(40, undefined.windowEndIndex());
        assertNumEquals(Double.NaN, undefined.f1Score());
        assertEquals(0, undefined.predictedCount());
    }

    @Test
    public void rollingSeriesWindowReachingDroppedBarsIsUndefined() {
        BarSeries series = series(40);
        series.setMaximumBarCount(20);
        assertEquals(20, series.getBeginIndex());
        Indicator<Boolean> signal = events(series, 0, 25);
        // 窗口[15, 39]低于保留的起始索引 20。
        assertNumEquals(Double.NaN, indicator(signal, signal, 25, 0, 0).getValue(39));
        // 窗口[20, 39]完全可用。
        assertNumEquals(1.0, indicator(signal, signal, 20, 0, 0).getValue(39));
    }

    @Test
    public void prunedScalarIndexesStayUndefinedAfterHeadDrop() {
        // 继承的 CachedIndicator 合约重新映射了以下索引：
        // 保留到第一个被保留的条目的起始索引；此指标的窗口语义会保持它们未定义状态，以匹配 getResult 的可用性门限。
        BarSeries series = series(40);
        Indicator<Boolean> signal = events(series, 0, 12, 25);
        EventSynchronizationIndicator indicator = indicator(signal, signal, 1, 0, 0);
        assertNumEquals(1.0, indicator.getValue(12));
        series.setMaximumBarCount(15); // 索引开始上升至 25，修剪掉 12
        assertEquals(25, series.getBeginIndex());
        assertNumEquals(Double.NaN, indicator.getValue(12));
        assertNumEquals(1.0, indicator.getValue(25));
        assertFalse(indicator.getResult(12).windowAvailable());
    }

    @Test
    public void eventCacheExtendsWhenBarsAreAdded() {
        BarSeries series = series(20);
        Indicator<Boolean> predicted = new AbstractIndicator<Boolean>(series) {
            @Override
            public Boolean getValue(int index) {
                return index == 5;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        Indicator<Boolean> reference = new AbstractIndicator<Boolean>(series) {
            @Override
            public Boolean getValue(int index) {
                return index == 5 || index == 22;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EventSynchronizationIndicator indicator = indicator(predicted, reference, 20, 0, 0);
        Result before = indicator.getResult(19);
        assertEquals(1, before.referenceCount());
        assertEquals(1, before.matchedCount());
        assertNumEquals(1.0, before.f1Score());

        // 扩展该系列；事件缓存必须在 22 处获取新的引用事件，而不是提供已过期的扫描结果。
        Instant endTime = Instant.EPOCH.plus(Duration.ofDays(20));
        for (int i = 20; i <= 24; i++) {
            endTime = endTime.plus(Duration.ofDays(1));
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(endTime)
                    .openPrice(1d)
                    .closePrice(1d)
                    .highPrice(1d)
                    .lowPrice(1d)
                    .volume(1d)
                    .add();
        }
        Result after = indicator.getResult(24);
        assertEquals(5, after.windowStartIndex());
        assertEquals(2, after.referenceCount());
        assertEquals(1, after.matchedCount());
        assertEquals(List.of(22), after.unmatchedReferenceIndexes());
        assertNumEquals(2.0 / 3.0, after.f1Score());
    }

    @Test
    public void replacedEndBarIsRescanned() {
        BarSeries series = series(20);
        Indicator<Boolean> signal = new AbstractIndicator<Boolean>(series) {
            @Override
            public Boolean getValue(int index) {
                return series.getBar(index).getClosePrice().isGreaterThan(series.numFactory().numOf(19.5));
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EventSynchronizationIndicator indicator = indicator(signal, signal, 20, 0, 0);
        // 窗口[0, 19]：最后一个关闭事件（20）超过了阈值，因此两个流都在 19 处触发，并且匹配成功。
        Result before = indicator.getResult(19);
        assertEquals(1, before.matchedCount());
        assertNumEquals(1.0, before.f1Score());

        // 实时形成的 K 线会被就地修改，而不是追加：替换末尾的 K 线必须重新读取其事件状态，而不是使用过期的扫描结果。
        series.addBar(series.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(Instant.EPOCH.plus(Duration.ofDays(19)))
                .closePrice(10d)
                .build(), true);
        Result after = indicator.getResult(19);
        assertEquals(0, after.predictedCount());
        assertEquals(0, after.referenceCount());
        assertEquals(0, after.matchedCount());
        assertNumEquals(Double.NaN, after.f1Score());
    }

    @Test
    public void repeatedEvaluationIsDeterministicAndEqualsTheCachedValue() {
        BarSeries series = series();
        Indicator<Boolean> predicted = events(series, 0, 4, 9, 14);
        Indicator<Boolean> reference = events(series, 0, 5, 10, 15);
        EventSynchronizationIndicator indicator = indicator(predicted, reference, 20, 1, 0);
        Result first = indicator.getResult(19);
        Result second = indicator.getResult(19);
        assertEquals(first, second);
        assertEquals(0, first.windowStartIndex());
        assertNumEquals(1.0, indicator.getValue(19));
        assertEquals(indicator.getValue(19), first.f1Score());
    }

    @Test
    public void bothEmptyWindowYieldsUndefinedMetrics() {
        BarSeries series = series();
        Indicator<Boolean> empty = events(series, 0);
        Result result = indicator(empty, empty, 5, 0, 0).getResult(9);
        assertEquals(0, result.predictedCount());
        assertEquals(0, result.referenceCount());
        assertNumEquals(Double.NaN, result.precision());
        assertNumEquals(Double.NaN, result.recall());
        assertNumEquals(Double.NaN, result.f1Score());
        assertTrue(result.windowAvailable());
    }

    @Test
    public void partiallyEmptyWindowKeepsTheDocumentedSemantics() {
        BarSeries series = series();
        Indicator<Boolean> empty = events(series, 0);
        Indicator<Boolean> reference = events(series, 0, 5);
        Result result = indicator(empty, reference, 5, 0, 0).getResult(5);
        assertNumEquals(Double.NaN, result.precision());
        assertNumEquals(0.0, result.recall());
        assertNumEquals(0.0, result.f1Score());
    }

    @Test
    public void resultListsAreImmutable() {
        BarSeries series = series();
        Indicator<Boolean> signal = events(series, 0, 5);
        Result result = indicator(signal, signal, 5, 0, 0).getResult(9);
        assertThrows(UnsupportedOperationException.class, () -> result.matches().add(new Match(0, 0)));
        assertThrows(UnsupportedOperationException.class, () -> result.unmatchedPredictedIndexes().add(1));
        assertThrows(UnsupportedOperationException.class, () -> result.unmatchedReferenceIndexes().add(1));
    }

    @Test
    public void historicalReplaceInvalidatesTheEventIndexCache() {
        BarSeries series = series(); // 收盘价 1..40
        Indicator<Boolean> predicted = thresholdSignal(series, 15.5); // 事件发生在 15..39 之间
        Indicator<Boolean> reference = events(series, 0, 15, 16, 17, 18, 19);
        EventSynchronizationIndicator indicator = indicator(predicted, reference, 20, 0, 0);
        // 窗口[0, 19]：预测和参考都包含事件 15..19。
        Result before = indicator.getResult(19);
        assertEquals(5, before.predictedCount());
        assertEquals(5, before.matchedCount());
        assertNumEquals(1.0, before.f1Score());
        assertNumEquals(1.0, indicator.getValue(19));

        // 替换扫描范围内已保留的 K 线，并翻转其预测的事件成员身份。事件索引缓存必须观察已发布的修订变更，并重新扫描，而不是在 16 号时提供过期的事件。
        ((BaseBarSeries) series).replaceBar(16,
                series.barBuilder()
                        .timePeriod(Duration.ofDays(1))
                        .endTime(Instant.EPOCH.plus(Duration.ofDays(17)))
                        .closePrice(10d)
                        .build());

        Result after = indicator.getResult(19);
        assertEquals(4, after.predictedCount());
        assertEquals(4, after.matchedCount());
        assertEquals(1, after.falseNegatives());
        assertEquals(List.of(16), after.unmatchedReferenceIndexes());
        assertEquals(List.of(15, 17, 18, 19), after.matches().stream().map(Match::referenceIndex).toList());
        assertNumEquals(8d / 9d, after.f1Score());
        assertNumEquals(8d / 9d, indicator.getValue(19));
    }

    @Test
    public void clearAndRebuildInvalidatesTheEventIndexCache() {
        BarSeries series = series(); // 收盘价 1..40
        Indicator<Boolean> signal = thresholdSignal(series, 15.5);
        EventSynchronizationIndicator indicator = indicator(signal, signal, 20, 0, 0);
        // 窗口为[0, 19]，包含事件 15..19。
        Result before = indicator.getResult(19);
        assertEquals(5, before.predictedCount());
        assertNumEquals(1.0, before.f1Score());

        // 从索引零开始，采用不同的事件模式进行清理和重建。新的 K 线会重用绝对索引 0 到 24，因此只有基于修订的无效化才能防止旧的缓存事件泄露。
        series.clear();
        Instant endTime = Instant.EPOCH;
        for (int i = 0; i < 25; i++) {
            endTime = endTime.plus(Duration.ofDays(1));
            double close = i < 10 ? 5d : 22d;
            series.addBar(
                    series.barBuilder().timePeriod(Duration.ofDays(1)).endTime(endTime).closePrice(close).build());
        }

        // 窗口[5, 24]包含 10..24 的时间段内的事件，共 15 个事件。
        Result after = indicator.getResult(24);
        assertEquals(15, after.predictedCount());
        assertEquals(15, after.matchedCount());
        assertEquals(5, after.windowStartIndex());
        assertEquals(24, after.windowEndIndex());
        assertNumEquals(1.0, after.f1Score());
        assertNumEquals(1.0, indicator.getValue(24));
    }

    @Test
    public void windowAvailableDistinguishesUnavailableFromEmptyWindows() {
        BarSeries series = series();
        Indicator<Boolean> signal = events(series, 0, 5);
        EventSynchronizationIndicator indicator = indicator(signal, signal, 5, 0, 0);
        // 在不稳定边界之前，窗口[ -1, 3]不可用。
        assertFalse(indicator.getResult(3).windowAvailable());
        // 已评估的包含事件的窗口可用。
        assertTrue(indicator.getResult(9).windowAvailable());
        // 一个可用的窗口，其流中没有任何事件，计数为零，指标为 NaN，但仍然处于可用状态。
        Result empty = indicator(events(series, 0), events(series, 0), 5, 0, 0).getResult(9);
        assertTrue(empty.windowAvailable());
        assertEquals(0, empty.predictedCount());
        assertEquals(0, empty.referenceCount());
        assertNumEquals(Double.NaN, empty.f1Score());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void jsonRoundTripRestoresAnEquivalentIndicator() {
        BarSeries series = series();
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        Indicator<Boolean> predicted = new CrossIndicator(
                new ConstantIndicator<>(series, series.numFactory().numOf(10)), close);
        Indicator<Boolean> reference = new CrossIndicator(
                new ConstantIndicator<>(series, series.numFactory().numOf(12)), close);
        EventSynchronizationIndicator indicator = indicator(predicted, reference, 20, 5, 5);

        Indicator<?> descriptorCopy = IndicatorSerialization.fromDescriptor(series, indicator.toDescriptor());
        Indicator<?> jsonCopy = Indicator.fromJson(series, indicator.toJson());

        assertEquals(indicator.toDescriptor(), descriptorCopy.toDescriptor());
        assertEquals(indicator.toDescriptor(), jsonCopy.toDescriptor());
        assertTrue(descriptorCopy instanceof EventSynchronizationIndicator);
        EventSynchronizationIndicator descriptorRestored = (EventSynchronizationIndicator) descriptorCopy;
        assertTrue(jsonCopy instanceof EventSynchronizationIndicator);
        EventSynchronizationIndicator restored = (EventSynchronizationIndicator) jsonCopy;
        // 在 10 点（预测）和 12 点（参考）之间的交叉点，在发布内容中有所体现
        // 容忍度窗口；两种重建结果必须在不可用的（稳定性测试前和空窗口期间）和可用的索引上与原始数据一致。
        for (int index : new int[] { 3, 9, 14, 20, 21, 25 }) {
            assertNumEquals(indicator.getValue(index), restored.getValue(index));
            assertEquals(indicator.getResult(index), restored.getResult(index));
            assertNumEquals(indicator.getValue(index), descriptorRestored.getValue(index));
            assertEquals(indicator.getResult(index), descriptorRestored.getResult(index));
        }
        assertTrue(indicator.getResult(3).windowAvailable() == restored.getResult(3).windowAvailable());
        assertFalse(indicator.getResult(3).windowAvailable());
        assertTrue(indicator.getResult(25).windowAvailable());
        assertNumEquals(1.0, indicator.getValue(25));
        assertNumEquals(1.0, restored.getValue(25));
    }

    @Test
    public void unstableBoundarySaturationDoesNotLeakPastIntOverflow() {
        // 来源不稳定，通过 Integer.MAX_VALUE - 1 饱和处理
        // 边界为整数 MAX_VALUE；其中 barCount=2，真正的边界是
        // MAX_VALUE + 1，这个数值无法被任何整数索引表示。可用性检查必须确保饱和计数不会使得位于 MAX_VALUE 位置的窗口看起来是完整的。
        BarSeries series = series(1);
        BarSeries atMaxSeries = new BaseBarSeries(series.getName(), series.getBarData()) {
            @Override
            public int getBeginIndex() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getEndIndex() {
                return Integer.MAX_VALUE;
            }
        };
        Indicator<Boolean> unstable = new AbstractIndicator<Boolean>(atMaxSeries) {
            @Override
            public Boolean getValue(int index) {
                return index == Integer.MAX_VALUE;
            }

            @Override
            public int getCountOfUnstableBars() {
                return Integer.MAX_VALUE;
            }
        };
        EventSynchronizationIndicator indicator = indicator(unstable, unstable, 2, 0, 0);
        // 合并的边界溢出并饱和了 int 和 saturates...
        assertEquals(Integer.MAX_VALUE, indicator.getCountOfUnstableBars());
        // ...但窗口[MAX_VALUE - 1, MAX_VALUE]中仍包含不稳定的 K 线 MAX_VALUE - 1，不得进行评估。
        Result result = indicator.getResult(Integer.MAX_VALUE);
        assertEquals(Integer.MAX_VALUE - 1, result.windowStartIndex());
        assertNumEquals(Double.NaN, result.f1Score());
        assertEquals(0, result.predictedCount());
        assertFalse(result.windowAvailable());
        assertNumEquals(Double.NaN, indicator.getValue(Integer.MAX_VALUE));
    }

    @Test
    public void eventCacheStaysBoundedByTheRollingWindow() {
        // 在足够长的历史记录中，每个时间段内出现一次事件，并且该事件的时间跨度超过了滚动驱逐的阈值：如果没有窗口驱逐机制，事件缓存会无限增长，最终会超出匹配器的容量限制。
        int barCount = 100;
        BarSeries series = series(barCount);
        Indicator<Boolean> everyBar = new AbstractIndicator<Boolean>(series) {
            @Override
            public Boolean getValue(int index) {
                return Boolean.TRUE;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EventSynchronizationIndicator indicator = indicator(everyBar, everyBar, 10, 0, 0);
        for (int i = 0; i < barCount; i++) {
            indicator.getValue(i);
        }
        // 滚动评估会移除最后一个窗口以下的所有数据。
        assertTrue(indicator.predictedEvents.size <= 10, "predictedEvents.size=" + indicator.predictedEvents.size);
        assertTrue(indicator.referenceEvents.size <= 10, "referenceEvents.size=" + indicator.referenceEvents.size);
        assertNumEquals(1.0, indicator.getValue(barCount - 1));
        // 在淘汰边界以下进行反向评估，可以重置缓存
        // 并且能够从零开始重新扫描；结果保持正确，界限也得到维护。
        assertNumEquals(1.0, indicator.getResult(barCount - 21).f1Score());
        assertTrue(indicator.predictedEvents.size <= 10, "predictedEvents.size=" + indicator.predictedEvents.size);
        assertTrue(indicator.referenceEvents.size <= 10, "referenceEvents.size=" + indicator.referenceEvents.size);
    }

    @Test
    public void firstRequestAtDistantIndexKeepsCacheBounded() {
        // 在首次评估中，如果评估结果远超当前的扫描边界，那么需要在一个比要求的窗口宽度更低的范围内进行数据提取，同时还需要进行追赶：如果信号每 bar
        // 触发一次，那么即使要求的窗口宽度只有 10bar，100bar 的追赶仍会保留 100 个事件。
        int barCount = 100;
        BarSeries series = series(barCount);
        Indicator<Boolean> everyBar = new AbstractIndicator<Boolean>(series) {
            @Override
            public Boolean getValue(int index) {
                return Boolean.TRUE;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EventSynchronizationIndicator indicator = indicator(everyBar, everyBar, 10, 0, 0);
        assertNumEquals(1.0, indicator.getResult(barCount - 1).f1Score());
        assertTrue(indicator.predictedEvents.size <= 10, "predictedEvents.size=" + indicator.predictedEvents.size);
        assertTrue(indicator.referenceEvents.size <= 10, "referenceEvents.size=" + indicator.referenceEvents.size);
    }

    @Test
    public void transientSourceFailureIsUncachedNaN() {
        BarSeries series = series();
        Indicator<Boolean> stable = events(series, 0, 8, 11);
        AtomicInteger failures = new AtomicInteger(1);
        Indicator<Boolean> flaky = new AbstractIndicator<Boolean>(series) {
            @Override
            public Boolean getValue(int index) {
                if (index == 10 && failures.getAndDecrement() > 0) {
                    throw new IllegalArgumentException("transient source failure");
                }
                return stable.getValue(index);
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EventSynchronizationIndicator indicator = indicator(flaky, stable, 5, 1, 1);
        Num expected = indicator(stable, stable, 5, 1, 1).getValue(12);

        assertTrue(indicator.getValue(12).isNaN());
        assertNumEquals(expected, indicator.getValue(12));
        assertFalse(expected.isNaN());
    }

    @Test
    public void transientFalseEventIsNotCommittedToTheScan() {
        BarSeries series = series();
        Indicator<Boolean> stable = events(series, 0, 8, 10, 11);
        AtomicInteger transientReads = new AtomicInteger(1);
        CachedIndicator<Boolean> flaky = new CachedIndicator<Boolean>(series) {
            @Override
            protected Boolean calculate(int index) {
                if (index == 10 && transientReads.getAndDecrement() > 0) {
                    markResultTransient();
                    return false;
                }
                return stable.getValue(index);
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EventSynchronizationIndicator indicator = indicator(flaky, stable, 5, 1, 1);
        Num expected = indicator(stable, stable, 5, 1, 1).getValue(12);

        assertTrue(indicator.getValue(12).isNaN());
        assertFalse(expected.isNaN());
        assertNumEquals(expected, indicator.getValue(12));
    }

    @Test
    public void transientSourceFailureIsNotCachedByWrappingIndicators() {
        BarSeries series = series();
        Indicator<Boolean> stable = events(series, 0, 8, 11);
        AtomicInteger failures = new AtomicInteger(1);
        Indicator<Boolean> flaky = new AbstractIndicator<Boolean>(series) {
            @Override
            public Boolean getValue(int index) {
                if (index == 10 && failures.getAndDecrement() > 0) {
                    throw new IllegalStateException("transient source failure");
                }
                return stable.getValue(index);
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        SMAIndicator sma = new SMAIndicator(indicator(flaky, stable, 5, 1, 1), 1);
        Num expected = new SMAIndicator(indicator(stable, stable, 5, 1, 1), 1).getValue(12);

        assertTrue(sma.getValue(12).isNaN());
        assertFalse(expected.isNaN());
        assertNumEquals(expected, sma.getValue(12));
    }

    @Test
    public void denseWindowBeyondMatcherCapacityIsNaN() {
        int windowSize = 3_000;
        BarSeries series = series(1);
        BaseBarSeries proxy = new BaseBarSeries(series.getName(), series.getBarData()) {
            @Override
            public int getBeginIndex() {
                return 0;
            }

            @Override
            public int getEndIndex() {
                return windowSize - 1;
            }
        };
        Indicator<Boolean> always = new AbstractIndicator<Boolean>(proxy) {
            @Override
            public Boolean getValue(int index) {
                return true;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EventSynchronizationIndicator indicator = indicator(always, always, windowSize, 0, 0);
        assertThrows(IllegalArgumentException.class, () -> indicator.getResult(windowSize - 1));
        assertTrue(indicator.getValue(windowSize - 1).isNaN());
    }

    @Test
    public void windowWiderThanHalfTheMatcherCapacityStillBoundsTheCache() {
        // 这种驱逐限制使得该方案成本较低（补检的结果远低于数组的顶端值），因此它能够同时处理多个数值工厂，而不是默默地跳过其中一个参数化步骤。
        // 一个宽度超过匹配器容量一半的窗口（8,000,000 个单元）会导致滚动淘汰的阈值超过事件数组的增长上限：如果不对阈值进行限制，那么超过
        // 4,194,304 个事件（这些事件都早于该窗口）将会填满数组，并在第一次淘汰之前就触发异常。设置上限后，缓存就能得到保护。
        // 有边界的且无事件的窗口也可评估。
        int windowSize = 2_097_153;
        int lastEventIndex = 4_194_304;
        BarSeries series = series(1);
        BaseBarSeries proxy = new BaseBarSeries(series.getName(), series.getBarData()) {
            @Override
            public int getBeginIndex() {
                return 0;
            }

            @Override
            public int getEndIndex() {
                return lastEventIndex + windowSize;
            }
        };
        Indicator<Boolean> earlyOnly = new AbstractIndicator<Boolean>(proxy) {
            @Override
            public Boolean getValue(int index) {
                return index <= lastEventIndex;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EventSynchronizationIndicator indicator = indicator(earlyOnly, earlyOnly, windowSize, 0, 0);
        // 所请求的窗口 lastEventIndex+1，lastEventIndex+windowSize
        // 中没有事件，且远高于初始扫描边界：必须执行“清除”操作，而不是继续累积之前有 4,194,305 个事件。
        indicator.getResult(lastEventIndex + windowSize);
        // 每个缓存的事件都早于该窗口，因此缓存最终为空；
        // 后备数组必须缩小到初始容量，而不是在运行结束前保留约 32 个 MiB 的无效存储空间。
        assertEquals(0, indicator.predictedEvents.size);
        assertEquals(16, indicator.predictedEvents.events.length);
        assertEquals(0, indicator.referenceEvents.size);
        assertEquals(16, indicator.referenceEvents.events.length);
    }

    @Test
    public void minimalEventCacheIsReusedAcrossRollingEvictions() {
        // 一个没有最新交易记录的一根 K 线窗口，逐渐消失。
        // 每次评估时；缓存之前会为每根 K 线分配一个新的 16 个元素的后备数组（在热滚动路径上的分配变化）。
        // 必须重新使用已经最小的数组。
        BarSeries series = series();
        Indicator<Boolean> signal = events(series, 0, 0, 1, 2);
        EventSynchronizationIndicator indicator = indicator(signal, signal, 1, 0, 0);
        indicator.getValue(2);
        int[] backing = indicator.predictedEvents.events;
        assertEquals(16, backing.length);
        for (int i = 3; i < 40; i++) {
            indicator.getValue(i);
            assertSame(backing, indicator.predictedEvents.events,
                    "minimal cache must not be reallocated on rolling evictions");
            assertEquals(0, indicator.predictedEvents.size);
        }
    }

    @Test
    public void failedScanRollsBackSoARetryNeverAppendsEventsTwice() {
        // 在补补过程中，一个信号会抛出，导致缓存部分被移除
        // 附加；不回滚的情况下，重试操作会再次扫描相同的范围，并且每个失败前的事件会被重复添加两次，从而使匹配次数翻倍。
        // 在失败尝试之后，结果必须等于一次干净的通过。
        BarSeries series = series();
        Indicator<Boolean> predicted = events(series, 0, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15);
        Indicator<Boolean> reference = new AbstractIndicator<Boolean>(series) {
            private boolean threw;

            @Override
            public Boolean getValue(int index) {
                if (index == 13 && !threw) {
                    threw = true;
                    throw new IllegalStateException("boom");
                }
                return index <= 15;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EventSynchronizationIndicator failing = indicator(predicted, reference, 5, 0, 0);
        assertTrue(failing.getValue(15).isNaN());
        Result afterRetry = failing.getResult(15);

        EventSynchronizationIndicator clean = indicator(predicted,
                events(series, 0, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15), 5, 0, 0);
        assertEquals(clean.getResult(15), afterRetry);
    }

    @Test
    public void concurrentRandomAccessEvaluationMatchesSequentialResults() throws Exception {
        // 对于不同的索引，同时进行的评估在重置/淘汰操作与下一次重新扫描之间绝不应访问事件缓存：这两个事件窗口都在协调锁的保护下，因此每个同时进行的评估结果都与顺序执行时的结果相同。
        int barCount = 1_200;
        BarSeries series = series(barCount);
        Indicator<Boolean> everyBar = new AbstractIndicator<Boolean>(series) {
            @Override
            public Boolean getValue(int index) {
                return Boolean.TRUE;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EventSynchronizationIndicator indicator = indicator(everyBar, everyBar, 10, 0, 0);
        int[] indexes = new int[500];
        Random rnd = new Random(42L);
        for (int i = 0; i < indexes.length; i++) {
            indexes[i] = 9 + rnd.nextInt(barCount - 18);
        }
        Map<Integer, ResultSnapshot> baseline = new HashMap<>();
        for (int index : indexes) {
            baseline.put(index, new ResultSnapshot(indicator.getResult(index)));
        }
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < 4; t++) {
                final long seed = 1000L + t;
                futures.add(pool.submit(() -> {
                    Random random = new Random(seed);
                    for (int i = 0; i < 400; i++) {
                        int index = indexes[random.nextInt(indexes.length)];
                        ResultSnapshot expected = baseline.get(index);
                        ResultSnapshot actual = new ResultSnapshot(indicator.getResult(index));
                        if (!expected.equals(actual)) {
                            throw new AssertionError(
                                    "index " + index + ": expected " + expected + " but was " + actual);
                        }
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private record ResultSnapshot(int windowStartIndex, int predictedCount, int referenceCount, int matchedCount,
            double f1Score) {

        ResultSnapshot(Result result) {
            this(result.windowStartIndex(), result.predictedCount(), result.referenceCount(), result.matchedCount(),
                    result.f1Score().doubleValue());
        }
    }

    @Test
    public void evaluationAtMaximumBarIndexTerminatesWithoutOverflow() {
        // 滚动序列允许出现 getEndIndex() == Integer.MAX_VALUE 的情况。
        // 该指标必须评估该单根 K 线，并终止操作。
        BarSeries series = series(1);
        BarSeries atMaxSeries = new BaseBarSeries(series.getName(), series.getBarData()) {
            @Override
            public int getBeginIndex() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getEndIndex() {
                return Integer.MAX_VALUE;
            }
        };
        Indicator<Boolean> atMax = new AbstractIndicator<Boolean>(atMaxSeries) {
            @Override
            public Boolean getValue(int index) {
                return index == Integer.MAX_VALUE;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        Result result = indicator(atMax, atMax, 1, 0, 0).getResult(Integer.MAX_VALUE);
        assertEquals(Integer.MAX_VALUE, result.windowStartIndex());
        assertEquals(1, result.predictedCount());
        assertEquals(1, result.referenceCount());
        assertEquals(1, result.matchedCount());
        assertEquals(List.of(new Match(Integer.MAX_VALUE, Integer.MAX_VALUE)), result.matches());
        assertEquals(0, result.matches().get(0).offsetBars());
        assertNumEquals(1.0, result.f1Score());
    }

    @Test
    public void farOutOfRangeIndexesReportUnavailableWithoutWrapping() {
        BarSeries bars = series();
        EventSynchronizationIndicator indicator = indicator(events(bars, 0, 5), events(bars, 0, 7), 4, 1, 1);

        // 整数 MIN_VALUE 用于将窗口起始位置转换为一个较大的正索引，该索引通过所有可用性检查，并在事件切片中触发操作，而不是报告窗口不可用。
        assertFalse(indicator.getResult(Integer.MIN_VALUE).windowAvailable());
        assertFalse(indicator.getResult(-1).windowAvailable());
        assertFalse(indicator.getResult(bars.getEndIndex() + 1).windowAvailable());
    }

    @Test
    public void rollingSeriesScansSourcesOnlyAfterRetainedHeadWarmUp() {
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
                .withMaxBarCount(6)
                .build();
        Indicator<Boolean> reference = events(rolling, 0);
        Indicator<Boolean> predicted = new AbstractIndicator<Boolean>(rolling) {
            @Override
            public Boolean getValue(int index) {
                if (index < rolling.getBeginIndex() + 2) {
                    throw new IllegalStateException("lookback below the retained-head warm-up");
                }
                return false;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 2;
            }
        };

        EventSynchronizationIndicator indicator = indicator(predicted, reference, 3, 0, 0);

        // 扫描必须从 beginIndex + unstableBars = 8 开始；处理时需要注意这一点。
        // 将“不稳定计数”作为一个绝对索引，会在第 6-7 根 K 线上显示，并触发动作。
        assertTrue(indicator.getResult(11).windowAvailable());
        assertFalse(indicator.getResult(9).windowAvailable());
    }

    @Test
    public void snapshotGateRechecksAnchoredBoundaryAfterMidEvaluationHeadAdvance() {
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
                .withMaxBarCount(6)
                .build();
        AtomicInteger sourceReads = new AtomicInteger();
        Indicator<Boolean> reference = events(rolling, 0);
        Indicator<Boolean> predicted = new AbstractIndicator<Boolean>(rolling) {
            @Override
            public Boolean getValue(int index) {
                if (index < rolling.getBeginIndex() + 2) {
                    throw new IllegalStateException("lookback below the retained-head warm-up");
                }
                // 在评估过程中提前保留部分，方法是减少最大 K 线的数量：第一个被保留的 K 线会被移除，同时系列修订也会在计算结果计算的同时进行。
                if (sourceReads.incrementAndGet() == 3) {
                    rolling.setMaximumBarCount(5);
                }
                return false;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 2;
            }
        };

        EventSynchronizationIndicator indicator = indicator(predicted, reference, 4, 0, 0);

        // 窗口[8..11]通过外部可用门，头部为 6，其中锚定边界为 8。扫描过程会将窗口起点前移到 7，并将稳定边界移动到
        // 9，因此协调快照的重新检查必须屏蔽该窗口，而不是报告包括现在已加热的窗口 8 在内的计数。
        assertFalse(indicator.getResult(11).windowAvailable());
    }

    @Test
    public void cachedScalarRejectsWindowsBelowAdvancedStabilityBoundary() {
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
                .withMaxBarCount(8)
                .build();
        EventSynchronizationIndicator indicator = indicator(events(rolling, 2, 10), events(rolling, 2, 10), 3, 0, 0);
        // 头部 4：稳定性边界为 6；窗口[9..11]完全可用，而索引 11 的F1 标量缓存了定义好的数值。
        assertTrue(indicator.getResult(11).windowAvailable());
        assertFalse(indicator.getValue(11).isNaN());

        // 减少最大 K 线数量会将保留的头部提升为 8，而无需修剪索引 11：稳定性边界升至 10，同时窗口起始值保持为
        // 9。诊断和缓存的标量都必须报告窗口不可用，而不是提供存储在较小边界处的过时得分。
        for (int maxBarCount = 7; maxBarCount >= 4; maxBarCount--) {
            rolling.setMaximumBarCount(maxBarCount);
        }
        assertEquals(8, rolling.getBeginIndex());
        assertFalse(indicator.getResult(11).windowAvailable());
        assertTrue(indicator.getValue(11).isNaN());
    }

    @Test
    public void snapshotGateCensorsWindowWhenSeriesIsClearedDuringEvaluation() {
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
                .withMaxBarCount(8)
                .build();
        AtomicInteger sourceReads = new AtomicInteger();
        Indicator<Boolean> reference = events(rolling, 0);
        Indicator<Boolean> predicted = new AbstractIndicator<Boolean>(rolling) {
            @Override
            public Boolean getValue(int index) {
                // 清除系列中期评估：在计算出这个结果时，结束索引值低于要求的 K 线。
                if (sourceReads.incrementAndGet() == 3) {
                    rolling.clear();
                }
                // 一个具有 K 线背景的源在清除后读取实时序列，该序列必须以不可用的窗口形式呈现，而不是作为传播的扫描异常。
                rolling.getBar(index);
                return false;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 2;
            }
        };

        EventSynchronizationIndicator indicator = indicator(predicted, reference, 4, 0, 0);

        // 窗口[8..11]通过了外部域检查，但扫描过程本身存在问题
        // 清除系列；协调的快照重新检查必须筛选窗口，而不是在源代码中查找域外的索引。
        assertFalse(indicator.getResult(11).windowAvailable());
    }

    @Test
    public void boundedRetriesReportUnavailableWhenTheSeriesMutatesOnEveryRead() {
        BaseBarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
                .withMaxBarCount(8)
                .build();
        AtomicInteger reads = new AtomicInteger();
        Indicator<Boolean> mutating = new AbstractIndicator<Boolean>(rolling) {
            @Override
            public Boolean getValue(int index) {
                if (reads.incrementAndGet() > 1) {
                    // 在第一次阅读之后，每次阅读都会对修订内容进行更新，因此每次
                    // 协调的迭代过程会观察一个移动的序列；如果没有重试预算，这种评估永远无法终止。
                    rolling.replaceBar(rolling.getEndIndex(), rolling.getBar(rolling.getEndIndex()));
                }
                return false;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 2;
            }
        };

        EventSynchronizationIndicator indicator = indicator(mutating, events(rolling, 0), 4, 0, 0);
        // 异常情况应以例外形式出现，而不是作为缓存不可用结果：缓存的 NaN 将在后续的操作中继续存在，而这些操作不会触及这个窗口。
        ConcurrentModificationException exhausted = assertThrows(ConcurrentModificationException.class,
                () -> indicator.getResult(11));
        assertTrue(exhausted.getMessage().contains("retry budget exhausted"));
        // 窗口实际上必须已经被扫描（存根发生了变异）
        // 每个读取操作); 如果外部域的拒绝结果为零，则读取结果为 0。
        assertTrue(reads.get() > 2);
    }

    @Test
    public void exhaustedRetriesAreNaNThatNoWrapperCaches() {
        BaseBarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
                .withMaxBarCount(8)
                .build();
        AtomicBoolean mutate = new AtomicBoolean(true);
        Indicator<Boolean> predicted = new AbstractIndicator<Boolean>(rolling) {
            @Override
            public Boolean getValue(int index) {
                if (mutate.get()) {
                    rolling.replaceBar(rolling.getEndIndex(), rolling.getBar(rolling.getEndIndex()));
                }
                return index == 10;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 2;
            }
        };
        Indicator<Boolean> reference = events(rolling, 0, 10);
        EventSynchronizationIndicator indicator = indicator(predicted, reference, 4, 0, 0);

        SMAIndicator sma = new SMAIndicator(indicator, 1);

        assertTrue(sma.getValue(10).isNaN());
        mutate.set(false);
        Num expected = indicator(events(rolling, 0, 10), reference, 4, 0, 0).getValue(10);
        assertFalse(expected.isNaN());
        assertNumEquals(expected, indicator.getValue(10));
        assertNumEquals(expected, sma.getValue(10));
    }

    @Test
    public void rawSignalSyncKeepsExtremeWarmUpOutOfTheIntDomain() {
        BarSeries series = series(1);
        BaseBarSeries proxy = new BaseBarSeries(series.getName(), series.getBarData()) {
            @Override
            public int getBeginIndex() {
                return 1;
            }

            @Override
            public int getEndIndex() {
                return Integer.MAX_VALUE;
            }
        };
        AtomicInteger reads = new AtomicInteger();
        EventSignal extreme = new EventSignal() {
            @Override
            public boolean isEvent(int index) {
                reads.incrementAndGet();
                return false;
            }

            @Override
            public BarSeries getBarSeries() {
                return proxy;
            }

            @Override
            public int getCountOfUnstableBars() {
                return Integer.MAX_VALUE;
            }
        };

        // 开始 1 + 不稳定 MAX_VALUE 超出整数域；无法读取信号条，有效范围必须解析为空。
        EventSynchronizationResult result = EventSynchronizationSupport.synchronize(extreme, extreme, 1,
                Integer.MAX_VALUE, 0, 0);
        assertEquals(0, reads.get());
        assertEquals(0, result.predictedCount());
        assertEquals(0, result.referenceCount());
        // 溢出的预热数据没有可评估的窗口：不可用，不是可用的空结果。
        assertFalse(result.windowAvailable());
    }

    @Test
    public void emptyEffectiveRangeAtIntMaxEndDoesNotWrapIntoAFullScan() {
        // begin == end == 整数.MAX_VALUE 带有超出其范围的预热：编码
        // 空范围，即 end+1 会扩展到整数域 MIN_VALUE，并且会扫描整个整数域。这些信号根本不应该被读取。
        AtomicInteger reads = new AtomicInteger();
        BarSeries base = series(1);
        // begin == end == 整数.MAX_VALUE：整个领域位于整数位置
        // 上限，因此任何被包裹的空范围标记都会替代一个真实的索引。
        BaseBarSeries domain = new BaseBarSeries(base.getName(), base.getBarData()) {
            @Override
            public int getBeginIndex() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getEndIndex() {
                return Integer.MAX_VALUE;
            }
        };
        EventSignal strict = new EventSignal() {
            @Override
            public boolean isEvent(int index) {
                reads.incrementAndGet();
                throw new IllegalStateException("no signal bar may be read");
            }

            @Override
            public BarSeries getBarSeries() {
                return domain;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 5;
            }
        };

        EventSynchronizationResult result = EventSynchronizationSupport.synchronize(strict, strict, Integer.MAX_VALUE,
                Integer.MAX_VALUE, 0, 0);
        assertFalse(result.windowAvailable());
        assertEquals(0, reads.get());
    }

    @Test
    public void emptySeriesEndSentinelReportsUnavailableWithoutScanning() {
        // 一个空的序列报告开始 == 结束 == -1：原始过载必须
        // 将那个哨兵视为领域，而不是读取 K 线 -1。
        BarSeries base = series(1);
        BarSeries emptyProxy = new BaseBarSeries(base.getName(), base.getBarData()) {
            @Override
            public int getBeginIndex() {
                return -1;
            }

            @Override
            public int getEndIndex() {
                return -1;
            }
        };
        AtomicInteger reads = new AtomicInteger();
        EventSignal strict = new EventSignal() {
            @Override
            public boolean isEvent(int index) {
                reads.incrementAndGet();
                throw new IllegalStateException("no bar of an empty series may be read");
            }

            @Override
            public BarSeries getBarSeries() {
                return emptyProxy;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };

        EventSynchronizationResult result = EventSynchronizationSupport.synchronize(strict, strict,
                emptyProxy.getEndIndex(), emptyProxy.getEndIndex(), 0, 0);
        assertFalse(result.windowAvailable());
        assertEquals(0, reads.get());
    }

    @Test
    public void rawSignalSyncAnchorsSourceWarmUpAtTheRetainedHead() {
        BarSeries rolling = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
                .withMaxBarCount(8)
                .build();
        // 原始信号过载必须使源不稳定性的指标达到 beginIndex + unstableBars：在这个滚动序列中（保留头 4 个，不稳定 2 个），低于索引
        // 6 的数据将无法读取。
        AtomicInteger warmUpReads = new AtomicInteger();
        EventSignal strict = new EventSignal() {
            @Override
            public boolean isEvent(int index) {
                if (index < rolling.getBeginIndex() + 2) {
                    warmUpReads.incrementAndGet();
                    throw new IllegalStateException("read below the retained-head warm-up");
                }
                return false;
            }

            @Override
            public BarSeries getBarSeries() {
                return rolling;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 2;
            }
        };

        // 在源代码的预热部分，前置部分会显示第 4 条和第 5 根 K 线。
        // 严格的信号抛出；固定的过载永远不会触及它们。
        EventSynchronizationResult result = EventSynchronizationSupport.synchronize(strict, strict, 0, 11, 0, 0);
        assertEquals(0, warmUpReads.get());
        assertFalse(result.predictedCount() > 0 || result.referenceCount() > 0);
    }

}
