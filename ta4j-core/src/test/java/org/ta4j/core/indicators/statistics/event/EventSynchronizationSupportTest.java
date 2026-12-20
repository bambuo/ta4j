/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.DoubleStream;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator.Result.Match;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.NetMomentumIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.indicators.helpers.CrossIndicator;
import org.ta4j.core.indicators.helpers.PreviousValueIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@link EventSynchronizationSupport} 的确定性匹配和评分功能，是
 * {@link EventSynchronizationIndicator} 背后使用的包级私有引擎。
 */
public class EventSynchronizationSupportTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private static final int SERIES_BARS = 40;

    public EventSynchronizationSupportTest(NumFactory numFactory) {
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

    private EventSynchronizationResult evaluate(Indicator<Boolean> predicted, Indicator<Boolean> reference,
            int maxLeadBars, int maxLagBars, int start, int end) {
        return EventSynchronizationSupport.synchronize(EventSignals.fromIndicator(predicted),
                EventSignals.fromIndicator(reference), start, end, maxLeadBars, maxLagBars);
    }

    private static Match match(int predictedIndex, int referenceIndex) {
        return new Match(predictedIndex, referenceIndex);
    }

    @Test
    public void exactCoincidenceProducesPerfectMetrics() {
        BarSeries series = series();
        EventSynchronizationResult result = evaluate(events(series, 0, 5, 10, 15), events(series, 0, 5, 10, 15), 0, 0,
                0, 19);
        assertEquals(3, result.predictedCount());
        assertEquals(3, result.referenceCount());
        assertEquals(3, result.matchedCount());
        assertEquals(0, result.falsePositives());
        assertEquals(0, result.falseNegatives());
        assertEquals(3, result.exactMatchCount());
        assertNumEquals(1.0, result.precision());
        assertNumEquals(1.0, result.recall());
        assertNumEquals(1.0, result.f1Score());
        assertEquals(List.of(match(5, 5), match(10, 10), match(15, 15)), result.matches());
        assertNumEquals(0.0, result.meanSignedOffset());
        assertNumEquals(0.0, result.meanAbsoluteOffset());
        assertNumEquals(0.0, result.medianSignedOffset());
        assertNumEquals(0.0, result.minSignedOffset());
        assertNumEquals(0.0, result.maxSignedOffset());
    }

    @Test
    public void leadingPredictionsMatchWithinMaxLeadBars() {
        BarSeries series = series();
        EventSynchronizationResult result = evaluate(events(series, 0, 4, 9, 14), events(series, 0, 5, 10, 15), 1, 0, 0,
                19);
        assertEquals(3, result.matchedCount());
        assertEquals(List.of(match(4, 5), match(9, 10), match(14, 15)), result.matches());
        assertNumEquals(1.0, result.precision());
        assertNumEquals(1.0, result.recall());
        assertNumEquals(1.0, result.f1Score());
    }

    @Test
    public void laggingPredictionsMatchOnlyWithinMaxLagBars() {
        BarSeries series = series();
        EventSynchronizationResult result = evaluate(events(series, 0, 6, 11, 16), events(series, 0, 5, 10, 15), 0, 1,
                0, 19);
        assertEquals(3, result.matchedCount());
        assertEquals(List.of(match(6, 5), match(11, 10), match(16, 15)), result.matches());
        assertNumEquals(1.0, result.precision());
        assertNumEquals(1.0, result.recall());
        assertNumEquals(1.0, result.f1Score());
    }

    @Test
    public void asymmetricLeadLagWindowsAreHonored() {
        BarSeries series = series();
        // p=3 使r=4 滞后 1，而r=7 则滞后 4；p=8 使r=7 滞后 1，而r=10 则领先 2。
        EventSynchronizationResult result = evaluate(events(series, 0, 3, 8), events(series, 0, 4, 7, 10), 2, 1, 0, 19);
        assertEquals(2, result.matchedCount());
        assertEquals(List.of(match(3, 4), match(8, 7)), result.matches());
        assertNumEquals(1.0, result.meanAbsoluteOffset());
    }

    @Test
    public void eventsJustOutsideWindowRemainUnmatched() {
        BarSeries series = series();
        EventSynchronizationResult result = evaluate(events(series, 0, 3, 9), events(series, 0, 5), 1, 1, 0, 19);
        assertEquals(0, result.matchedCount());
        assertEquals(2, result.falsePositives());
        assertEquals(1, result.falseNegatives());
        assertEquals(List.of(3, 9), result.unmatchedPredictedIndexes());
        assertEquals(List.of(5), result.unmatchedReferenceIndexes());
        assertNumEquals(0.0, result.precision());
        assertNumEquals(0.0, result.recall());
        assertNumEquals(0.0, result.f1Score());
    }

    @Test
    public void twoPredictionsCannotBothConsumeOneReferenceEvent() {
        BarSeries series = series();
        EventSynchronizationResult result = evaluate(events(series, 0, 4, 6), events(series, 0, 5), 1, 1, 0, 19);
        assertEquals(1, result.matchedCount());
        assertEquals(List.of(match(4, 5)), result.matches());
        assertEquals(1, result.falsePositives());
        assertEquals(0, result.falseNegatives());
    }

    @Test
    public void onePredictionCannotConsumeTwoReferenceEvents() {
        BarSeries series = series();
        EventSynchronizationResult result = evaluate(events(series, 0, 5), events(series, 0, 4, 6), 1, 1, 0, 19);
        assertEquals(1, result.matchedCount());
        assertEquals(List.of(match(5, 4)), result.matches());
        assertEquals(0, result.falsePositives());
        assertEquals(1, result.falseNegatives());
    }

    @Test
    public void competingAssignmentsSelectMaximumCardinality() {
        BarSeries series = series();
        // 有两个不相交的对可供选择；采用简单的最近邻方法只会匹配到一个。
        EventSynchronizationResult result = evaluate(events(series, 0, 2, 5), events(series, 0, 3, 4), 1, 1, 0, 19);
        assertEquals(2, result.matchedCount());
        assertEquals(List.of(match(2, 3), match(5, 4)), result.matches());
    }

    @Test
    public void equalCardinalityAssignmentsMinimizeTotalAbsoluteOffset() {
        BarSeries series = series();
        // 存在两种两对赋值方式：(0,1)+(3,2)，其总|偏移|为 2；以及(0,2)+(3,1)，其总为 4。
        EventSynchronizationResult result = evaluate(events(series, 0, 0, 3), events(series, 0, 1, 2), 2, 2, 0, 19);
        assertEquals(2, result.matchedCount());
        assertEquals(List.of(match(0, 1), match(3, 2)), result.matches());
        assertNumEquals(1.0, result.meanAbsoluteOffset());
    }

    @Test
    public void finalTieIsDeterministicAndIndexOrdered() {
        BarSeries series = series();
        EventSynchronizationResult result = evaluate(events(series, 0, 4, 6), events(series, 0, 5), 1, 1, 0, 19);
        assertEquals(List.of(match(4, 5)), result.matches());

        // 重复评估后，结构上的结果始终相同。
        EventSynchronizationResult again = evaluate(events(series, 0, 4, 6), events(series, 0, 5), 1, 1, 0, 19);
        assertEquals(result, again);
    }

    @Test
    public void lexicographicTieBreakSurvivesDominantPrefixOffsets() {
        BarSeries series = series();
        // 两个 3 对分配在以下位置重合：(对=3, totalAbs=4, 最差=2)：
        // X=[(3,1,-2),(16,18,2),(19,19,0)] and Y=[(3,1,-2),(19,18,-1),(20,19,-1)].
        // 第二对股票的预测指数在字典顺序上必须占优。
        EventSynchronizationResult result = evaluate(events(series, 0, 3, 16, 19, 20), events(series, 0, 1, 18, 19, 25),
                2, 3, 0, 25);
        assertEquals(List.of(match(3, 1), match(16, 18), match(19, 19)), result.matches());
        assertEquals(1, result.exactMatchCount());
        assertEquals(List.of(20), result.unmatchedPredictedIndexes());
        assertNumEquals(0.0, result.meanSignedOffset());
    }

    @Test
    public void lexicographicallyEarliestSequenceAmongTiedOptima() {
        BarSeries series = series();
        // A: (4,6),(8,10),(11,11),(17,16) 以及 B: (4,6),(11,10),(12,11),(17,16)
        // 两者都达成（对数为 4，totalAbs 为 5，最差者为 2）；A 在第二个对数中字典顺序更靠前。
        EventSynchronizationResult result = evaluate(events(series, 0, 4, 8, 11, 12, 17),
                events(series, 0, 6, 10, 11, 16), 2, 1, 0, 19);
        assertEquals(List.of(match(4, 6), match(8, 10), match(11, 11), match(17, 16)), result.matches());
        assertEquals(1, result.exactMatchCount());
        assertEquals(List.of(12), result.unmatchedPredictedIndexes());
    }

    @Test
    public void lexicographicTieBreakKeepsEarliestPredictedMatched() {
        BarSeries series = series();
        // 两个 3 对分配在以下情况下重合：(对=3, totalAbs=8, 最差=4)
        // [(0,4),(14,17),(19,18)] 是标准选择
        // [(0,4),(19,17),(20,18)].
        EventSynchronizationResult result = evaluate(events(series, 0, 0, 14, 19, 20), events(series, 0, 4, 17, 18), 7,
                7, 0, 20);
        assertEquals(List.of(match(0, 4), match(14, 17), match(19, 18)), result.matches());
        assertEquals(List.of(20), result.unmatchedPredictedIndexes());
    }

    @Test
    public void denseEventStreamsBeyondMemorySafeCapacityFailWithDocumentedException() {
        BarSeries series = series(5000);
        Indicator<Boolean> dense = events(series, 0, allIndexes(5000));
        assertThrows(IllegalArgumentException.class, () -> evaluate(dense, dense, 0, 0, 0, 4999));
    }

    @Test
    public void benchmarkEnvelopeRemainsComputable() {
        BarSeries series = series(1000);
        EventSynchronizationResult result = evaluate(events(series, 0, allIndexes(1000)),
                events(series, 0, allIndexes(1000)), 0, 0, 0, 999);
        assertEquals(1000, result.matchedCount());
    }

    @Test
    public void matchesBruteForceOracleOnLargerRandomCases() {
        // 该比较在两种情况下对相同整数事件计数进行了对比。
        // 运行 2,000 次试验性的结构预言机一次，可以在不重复对 DecimalNum 进行相同试验的情况下保持覆盖率。
        if (!(numFactory instanceof DoubleNumFactory)) {
            return;
        }
        Random random = new Random(20260809L);
        for (int trial = 0; trial < 2000; trial++) {
            int predictedSize = random.nextInt(9);
            int referenceSize = random.nextInt(9);
            int[] predicted = sortedDistinct(random, predictedSize, 30);
            int[] reference = sortedDistinct(random, referenceSize, 30);
            int maxLead = random.nextInt(10);
            int maxLag = random.nextInt(10);

            BarSeries series = series(30);
            EventSynchronizationResult actual = evaluate(events(series, 0, predicted), events(series, 0, reference),
                    maxLead, maxLag, 0, 29);
            BruteForceResult expected = bruteForce(predicted, reference, maxLead, maxLag);

            assertEquals(expected.matches.size(), actual.matchedCount(),
                    "trial " + trial + " p=" + Arrays.toString(predicted) + " r=" + Arrays.toString(reference)
                            + " lead=" + maxLead + " lag=" + maxLag);
            assertEquals(expected.totalAbsoluteOffset,
                    actual.matches().stream().mapToLong(Match::offsetBars).map(Math::abs).sum());
            assertEquals(expected.worstAbsoluteOffset,
                    actual.matches().stream().mapToLong(Match::offsetBars).map(Math::abs).max().orElse(-1));
            for (int i = 0; i < expected.matches.size(); i++) {
                assertEquals(expected.matches.get(i).predictedIndex(), actual.matches().get(i).predictedIndex());
                assertEquals(expected.matches.get(i).referenceIndex(), actual.matches().get(i).referenceIndex());
            }
        }
    }

    @Test
    public void evaluationAtMaximumBarIndexTerminatesWithoutOverflow() {
        // 滚动序列允许出现 getEndIndex() == Integer.MAX_VALUE 的情况。
        // 提取循环必须处理该范围，并终止而不是无限递增到末尾。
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
        EventSynchronizationResult result = EventSynchronizationSupport.synchronize(
                EventSignals.fromPredicate(atMaxSeries, 0, i -> i == Integer.MAX_VALUE),
                EventSignals.fromPredicate(atMaxSeries, 0, i -> i == Integer.MAX_VALUE), Integer.MAX_VALUE,
                Integer.MAX_VALUE, 0, 0);
        assertEquals(1, result.predictedCount());
        assertEquals(1, result.referenceCount());
        assertEquals(1, result.matchedCount());
        assertEquals(List.of(match(Integer.MAX_VALUE, Integer.MAX_VALUE)), result.matches());
        assertEquals(0, result.matches().get(0).offsetBars());
    }

    @Test
    public void unstableBoundaryIsRespectedBySupport() {
        BarSeries series = series(10);
        EventSynchronizationResult result = EventSynchronizationSupport.synchronize(
                EventSignals.fromPredicate(series, 6, i -> i == 5 || i == 7),
                EventSignals.fromPredicate(series, 0, i -> i == 7), 0, 9, 0, 0);
        assertEquals(6, result.effectiveStartIndex());
        assertEquals(1, result.predictedCount());
        assertEquals(1, result.matchedCount());
    }

    @Test
    public void crossingIndicatorKeepsItsOwnUnstableBoundary() {
        // CrossIndicator 报告最大值为最大子不稳定 K 线数+1：当动量信号与 5 个不稳定 K 线发生交叉时，仅从索引 6
        // 开始才具有可信性，而子边界 K 线（5）上的参考事件绝不能进入分母。
        BarSeries series = series(40);
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        NetMomentumIndicator momentum = new NetMomentumIndicator(
                NumericIndicator.of(close).minus(new PreviousValueIndicator(close, 1)), 5, 0);
        assertEquals(5, momentum.getCountOfUnstableBars());
        Indicator<Boolean> crossing = new CrossIndicator(momentum,
                new ConstantIndicator<>(series, series.numFactory().zero()));
        assertEquals(6, crossing.getCountOfUnstableBars());

        // 在子图边界的 K 线上发生的参考事件应位于交叉边界以下，必须完全排除这种情况（无误报）。
        EventSynchronizationResult excluded = evaluate(crossing, events(series, 0, 5), 12, 12, 0, 39);
        assertEquals(6, excluded.effectiveStartIndex());
        assertEquals(0, excluded.referenceCount());
        assertEquals(0, excluded.falseNegatives());
        // 在交叉口的边界处发生的参考事件，是第一个被评估的 K 线，并且会被计数。
        EventSynchronizationResult counted = evaluate(crossing, events(series, 0, 6), 12, 12, 0, 39);
        assertEquals(6, counted.effectiveStartIndex());
        assertEquals(1, counted.referenceCount());
    }

    private static int[] allIndexes(int barCount) {
        int[] indexes = new int[barCount];
        for (int i = 0; i < barCount; i++) {
            indexes[i] = i;
        }
        return indexes;
    }

    @Test
    public void extractionBoundsBeforeAllocatingOversizedArrays() {
        BarSeries small = series(20);
        BarSeries hugeEnd = (BarSeries) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { BarSeries.class }, (proxy, method, args) -> {
                    switch (method.getName()) {
                    case "getBeginIndex":
                        return 0;
                    case "getEndIndex":
                        return 9_000_000;
                    case "getBarCount":
                        return 9_000_001;
                    default:
                        return method.invoke(small, args);
                    }
                });
        // 在 9MK 线范围内，每一根 K 线上的信号在提取过程中必须失败，并且要有详细的异常记录。在分配可能耗尽内存的数组之前，这种情况必须得到处理。
        assertThrows(IllegalArgumentException.class,
                () -> EventSynchronizationSupport.synchronize(EventSignals.fromPredicate(hugeEnd, 0, i -> true),
                        EventSignals.fromPredicate(hugeEnd, 0, i -> true), 0, 9_000_000, 0, 0));
    }

    @Test
    public void bothEmptyAndPartialEmptySemanticsAreDocumented() {
        BarSeries series = series();
        Indicator<Boolean> empty = events(series, 0);
        Indicator<Boolean> nonEmpty = events(series, 0, 5);

        // 两个流都为空：未定义，无法获得完美评分。
        EventSynchronizationResult bothEmpty = evaluate(empty, empty, 1, 1, 0, 19);
        assertNumEquals(Double.NaN, bothEmpty.precision());
        assertNumEquals(Double.NaN, bothEmpty.recall());
        assertNumEquals(Double.NaN, bothEmpty.f1Score());

        // 仅有一个流为空：空侧的度量值为 NaN，F1 为 0。
        EventSynchronizationResult emptyPredictions = evaluate(empty, nonEmpty, 1, 1, 0, 19);
        assertNumEquals(Double.NaN, emptyPredictions.precision());
        assertNumEquals(0.0, emptyPredictions.recall());
        assertNumEquals(0.0, emptyPredictions.f1Score());

        EventSynchronizationResult emptyReferences = evaluate(nonEmpty, empty, 1, 1, 0, 19);
        assertNumEquals(0.0, emptyReferences.precision());
        assertNumEquals(Double.NaN, emptyReferences.recall());
        assertNumEquals(0.0, emptyReferences.f1Score());

        // 两个流都不为空，但没有任何匹配：F1 为 0。
        EventSynchronizationResult noMatch = evaluate(events(series, 0, 3), events(series, 0, 9), 1, 1, 0, 19);
        assertNumEquals(0.0, noMatch.precision());
        assertNumEquals(0.0, noMatch.recall());
        assertNumEquals(0.0, noMatch.f1Score());
    }

    @Test
    public void unstableBarsAreExcludedFromEvaluation() {
        BarSeries series = series();
        Indicator<Boolean> predicted = new AbstractIndicator<Boolean>(series) {
            @Override
            public Boolean getValue(int index) {
                if (index < 4) {
                    throw new AssertionError("evaluator must not read below the unstable boundary");
                }
                return index == 5 || index == 8;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 4;
            }
        };
        Indicator<Boolean> reference = events(series, 0, 5);
        EventSynchronizationResult result = evaluate(predicted, reference, 0, 0, 0, 19);
        assertEquals(4, result.effectiveStartIndex());
        assertEquals(2, result.predictedCount());
        assertEquals(1, result.referenceCount());
        assertEquals(1, result.matchedCount());
        assertEquals(List.of(8), result.unmatchedPredictedIndexes());
    }

    @Test
    public void rangesStartingBelowUnstableBoundaryAreClamped() {
        BarSeries series = series();
        Indicator<Boolean> predicted = events(series, 10, 12);
        Indicator<Boolean> reference = events(series, 0, 12);

        // 当请求的数量低于不稳定边界时，请求会在边界处无声地开始，而不是立即失败。
        EventSynchronizationResult clamped = evaluate(predicted, reference, 0, 0, 0, 19);
        assertEquals(10, clamped.effectiveStartIndex());
        assertEquals(1, clamped.matchedCount());
        // 完全低于边界的请求会匹配到一个不可用的窗口，该窗口会原样报告所请求的边界（不会出现反转或包裹的范围）。
        EventSynchronizationResult empty = evaluate(predicted, reference, 0, 0, 0, 9);
        assertFalse(empty.windowAvailable());
        assertEquals(0, empty.effectiveStartIndex());
        assertEquals(9, empty.effectiveEndIndex());
        assertEquals(0, empty.predictedCount());
        assertEquals(0, empty.matchedCount());
        // 在边界处或之后的请求将保持不变进行评估。
        EventSynchronizationResult valid = evaluate(predicted, reference, 0, 0, 10, 19);
        assertEquals(10, valid.effectiveStartIndex());
        assertEquals(1, valid.matchedCount());
    }

    @Test
    public void unavailableRangesReportRequestedBoundsAsUnavailable() {
        BarSeries series = series(40);
        series.setMaximumBarCount(30);
        Indicator<Boolean> predicted = events(series, 0, 12);
        Indicator<Boolean> reference = events(series, 0, 12);
        // 一个不可用的窗口报告其请求的边界保持不变：在 IntegerMAX_VALUE 处没有反转的配对，也没有包裹的标记。
        EventSynchronizationResult beforeHistory = evaluate(predicted, reference, 0, 0, 0, 8);
        assertFalse(beforeHistory.windowAvailable());
        assertEquals(0, beforeHistory.effectiveStartIndex());
        assertEquals(8, beforeHistory.effectiveEndIndex());
        assertEquals(0, beforeHistory.predictedCount());

        EventSynchronizationResult afterEnd = evaluate(predicted, reference, 0, 0, 45, 50);
        assertFalse(afterEnd.windowAvailable());
        assertEquals(45, afterEnd.effectiveStartIndex());
        assertEquals(50, afterEnd.effectiveEndIndex());
        assertEquals(0, afterEnd.predictedCount());

        EventSynchronizationResult unstableGap = evaluate(events(series, 40), events(series, 0, 12), 0, 0, 0, 30);
        assertFalse(unstableGap.windowAvailable());
        assertEquals(0, unstableGap.effectiveStartIndex());
        assertEquals(30, unstableGap.effectiveEndIndex());
        assertEquals(0, unstableGap.predictedCount());
    }

    @Test
    public void rangesAreClampedToAvailableHistory() {
        BarSeries series = series(40);
        series.setMaximumBarCount(30);
        assertEquals(10, series.getBeginIndex());
        assertEquals(39, series.getEndIndex());

        Indicator<Boolean> predicted = events(series, 0, 12);
        Indicator<Boolean> reference = events(series, 0, 12);
        // 任何低于现有历史的请求都将从起始索引开始计算。
        EventSynchronizationResult below = evaluate(predicted, reference, 0, 0, 0, 19);
        assertEquals(10, below.effectiveStartIndex());
        assertEquals(1, below.matchedCount());
        // 超过系列末尾的请求会在索引处停止。
        EventSynchronizationResult above = evaluate(predicted, reference, 0, 0, 10, 45);
        assertEquals(39, above.effectiveEndIndex());
        assertEquals(1, above.matchedCount());
        // 完全可用的请求将保持不变进行评估。
        EventSynchronizationResult valid = evaluate(predicted, reference, 0, 0, 12, 20);
        assertEquals(1, valid.matchedCount());
    }

    @Test
    public void rangesIntersectWithAvailableHistory() {
        BarSeries series = series(40);
        series.setMaximumBarCount(30);
        Indicator<Boolean> predicted = events(series, 0, 12, 20);
        Indicator<Boolean> reference = events(series, 0, 12);

        EventSynchronizationResult result = evaluate(predicted, reference, 0, 0, 0, 45);
        assertEquals(10, result.effectiveStartIndex());
        assertEquals(39, result.effectiveEndIndex());
        assertEquals(2, result.predictedCount());
        assertEquals(1, result.referenceCount());
        assertEquals(1, result.matchedCount());
    }

    @Test
    public void differentSeriesInputsAreRejected() {
        BarSeries first = series();
        BarSeries second = series();
        assertThrows(IllegalArgumentException.class,
                () -> evaluate(events(first, 0, 5), events(second, 0, 5), 0, 0, 0, 19));
        assertThrows(NullPointerException.class, () -> EventSynchronizationSupport.synchronize(null,
                EventSignals.fromIndicator(events(first, 0, 5)), 0, 19, 0, 0));
        assertThrows(NullPointerException.class, () -> EventSynchronizationSupport
                .synchronize(EventSignals.fromIndicator(events(first, 0, 5)), null, 0, 19, 0, 0));
    }

    @Test
    public void invertedRequestedRangeIsRejected() {
        BarSeries series = series();
        assertThrows(IllegalArgumentException.class,
                () -> evaluate(events(series, 0, 5), events(series, 0, 5), 0, 0, 10, 5));
    }

    @Test
    public void negativeTolerancesAreRejected() {
        BarSeries series = series();
        Indicator<Boolean> signal = events(series, 0, 5);
        assertThrows(IllegalArgumentException.class, () -> EventSynchronizationSupport
                .synchronize(EventSignals.fromIndicator(signal), EventSignals.fromIndicator(signal), 0, 19, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> EventSynchronizationSupport
                .synchronize(EventSignals.fromIndicator(signal), EventSignals.fromIndicator(signal), 0, 19, 0, -1));
    }

    @Test
    public void extremeToleranceWindowsAreOverflowSafe() {
        BarSeries series = series();
        EventSynchronizationResult result = evaluate(events(series, 0, 0, 19), events(series, 0, 5, 10),
                Integer.MAX_VALUE, Integer.MAX_VALUE, 0, 19);
        assertEquals(2, result.matchedCount());
        assertEquals(List.of(match(0, 5), match(19, 10)), result.matches());
    }

    @Test
    public void emptySeriesEvaluationIsSafe() {
        BarSeries empty = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        Indicator<Boolean> signal = new AbstractIndicator<Boolean>(empty) {
            @Override
            public Boolean getValue(int index) {
                return Boolean.FALSE;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EventSynchronizationResult clamped = evaluate(signal, signal, 1, 1, 0, 9);
        assertEquals(0, clamped.predictedCount());
        assertEquals(0, clamped.referenceCount());
        assertFalse(clamped.windowAvailable());
        assertEquals(0, clamped.effectiveStartIndex());
        assertEquals(9, clamped.effectiveEndIndex());
        assertNumEquals(Double.NaN, clamped.f1Score());
    }

    @Test
    public void sanityCheckOnBothFactories() {
        // 参数化执行已经在 Num 工厂下的所有测试中运行；
        // 这确保了各工厂之间的均值/中位数诊断结果的准确性。
        BarSeries series = series();
        EventSynchronizationResult result = evaluate(events(series, 0, 4, 9, 14), events(series, 0, 5, 10, 15), 1, 0, 0,
                19);
        assertNumEquals(1.0, result.meanSignedOffset());
        assertNumEquals(1.0, result.meanAbsoluteOffset());
        assertNumEquals(1.0, result.medianSignedOffset());
        assertNumEquals(1.0, result.minSignedOffset());
        assertNumEquals(1.0, result.maxSignedOffset());
    }

    private static int[] sortedDistinct(Random random, int size, int bound) {
        int[] values = new int[size];
        int cursor = 0;
        while (cursor < size) {
            int candidate = random.nextInt(bound);
            boolean duplicate = false;
            for (int i = 0; i < cursor; i++) {
                if (values[i] == candidate) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                values[cursor++] = candidate;
            }
        }
        Arrays.sort(values);
        return values;
    }

    private static final class BruteForceResult {
        final List<Match> matches;
        final long totalAbsoluteOffset;
        final long worstAbsoluteOffset;

        BruteForceResult(List<Match> matches, long totalAbsoluteOffset, long worstAbsoluteOffset) {
            this.matches = matches;
            this.totalAbsoluteOffset = totalAbsoluteOffset;
            this.worstAbsoluteOffset = worstAbsoluteOffset;
        }
    }

    private static BruteForceResult bruteForce(int[] predicted, int[] reference, int maxLead, int maxLag) {
        List<Match> best = new ArrayList<>();
        search(predicted, reference, 0, 0, maxLead, maxLag, new ArrayList<>(), best);
        long total = 0;
        long worst = -1;
        for (Match match : best) {
            long absolute = Math.abs((long) match.offsetBars());
            total += absolute;
            worst = Math.max(worst, absolute);
        }
        return new BruteForceResult(best, total, worst);
    }

    private static void search(int[] predicted, int[] reference, int predictedPosition, int referencePosition,
            int maxLead, int maxLag, List<Match> current, List<Match> best) {
        if (predictedPosition == predicted.length) {
            if (isBetter(current, best)) {
                best.clear();
                best.addAll(current);
            }
            return;
        }
        // 跳过当前预测的事件。
        search(predicted, reference, predictedPosition + 1, referencePosition, maxLead, maxLag, current, best);
        // 在之前的匹配结果之后，将其与任何符合条件的参考事件进行匹配。
        for (int l = referencePosition; l < reference.length; l++) {
            long offset = (long) reference[l] - predicted[predictedPosition];
            if (offset < -maxLag) {
                continue;
            }
            if (offset > maxLead) {
                break;
            }
            current.add(match(predicted[predictedPosition], reference[l]));
            search(predicted, reference, predictedPosition + 1, l + 1, maxLead, maxLag, current, best);
            current.remove(current.size() - 1);
        }
    }

    private static boolean isBetter(List<Match> candidate, List<Match> incumbent) {
        if (candidate.size() != incumbent.size()) {
            return candidate.size() > incumbent.size();
        }
        long candidateTotal = candidate.stream().mapToLong(m -> Math.abs((long) m.offsetBars())).sum();
        long incumbentTotal = incumbent.stream().mapToLong(m -> Math.abs((long) m.offsetBars())).sum();
        if (candidateTotal != incumbentTotal) {
            return candidateTotal < incumbentTotal;
        }
        long candidateWorst = candidate.stream().mapToLong(m -> Math.abs((long) m.offsetBars())).max().orElse(-1);
        long incumbentWorst = incumbent.stream().mapToLong(m -> Math.abs((long) m.offsetBars())).max().orElse(-1);
        if (candidateWorst != incumbentWorst) {
            return candidateWorst < incumbentWorst;
        }
        for (int i = 0; i < candidate.size(); i++) {
            Match a = candidate.get(i);
            Match b = incumbent.get(i);
            if (a.predictedIndex() != b.predictedIndex()) {
                return a.predictedIndex() < b.predictedIndex();
            }
            if (a.referenceIndex() != b.referenceIndex()) {
                return a.referenceIndex() < b.referenceIndex();
            }
        }
        return false;
    }
}
