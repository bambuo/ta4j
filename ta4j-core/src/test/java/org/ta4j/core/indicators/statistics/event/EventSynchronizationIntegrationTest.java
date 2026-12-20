/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator.Result;
import org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator.Result.Match;
import org.ta4j.core.indicators.NetMomentumIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.indicators.helpers.CrossIndicator;
import org.ta4j.core.indicators.helpers.PreviousValueIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.indicators.zigzag.ZigZagPivotHighIndicator;
import org.ta4j.core.indicators.zigzag.ZigZagPivotLowIndicator;
import org.ta4j.core.indicators.zigzag.ZigZagStateIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DoubleNumFactory;

/**
 * CF-453 工作流的集成覆盖：在确定性合成序列中，净动量零交叉点与因果 ZigZag 确认事件形成对比，但并未出现
 * {@link org.ta4j.core.TradingRecord} 现象。
 *
 * <p>
 * ZigZag 布尔指标标记的是确认 K 线（即第一个显示出反转趋势开始迹象的 K 线），而非历史转折点；所有断言均基于确认指数进行运算。
 * 在这个指标上，累积动量的滞后确认时间比领先确认时间多出 11 根 K 线，而领先确认时间则比滞后确认时间多出 9 根 K
 * 线。因此，这两种工作流分别体现了滞后和领先方面的容忍窗口，而确定性结果则完全符合预期。
 *
 * <p>
 * 每个窗口都是封闭的 trailing range {@code [index - barCount + 1, index]}；交叉指标显示有 6
 * 个不稳定的 K 线，因此一次性全序列评估使用稳定的窗口 {@code [6, BARS - 1]}（barCount 194），而不是从第 0 根 K
 * 线开始。
 */
@Tag("integration")
class EventSynchronizationIntegrationTest {

    private static final int BARS = 200;
    /** 交叉指标自身的不稳定边界：动量不稳定，5 + 1。 */
    private static final int STABLE_START = 6;
    private static final int FULL_BAR_COUNT = BARS - STABLE_START;

    private BarSeries sineSeries() {
        double[] closes = new double[BARS];
        for (int i = 0; i < BARS; i++) {
            closes[i] = 1000.0 + 100.0 * Math.sin(2.0 * Math.PI * i / 20.0);
        }
        return new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).withData(closes).build();
    }

    private NetMomentumIndicator momentum(BarSeries series) {
        // 通过累积动量实现单根 K 线的快速变化；在合成图表上，每次极端行情之后会有 5 根 K 线表示确定的零交叉点。
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        return new NetMomentumIndicator(NumericIndicator.of(close).minus(new PreviousValueIndicator(close, 1)), 5, 0);
    }

    private Indicator<Boolean> highPredictions(NetMomentumIndicator momentum) {
        return new CrossIndicator(momentum,
                new ConstantIndicator<>(momentum.getBarSeries(), momentum.getBarSeries().numFactory().zero()));
    }

    private Indicator<Boolean> lowPredictions(NetMomentumIndicator momentum) {
        return new CrossIndicator(
                new ConstantIndicator<>(momentum.getBarSeries(), momentum.getBarSeries().numFactory().zero()),
                momentum);
    }

    @Test
    void momentumZeroCrossesScoreAgainstCausalZigZagConfirmations() {
        BarSeries series = sineSeries();
        NetMomentumIndicator momentum = momentum(series);
        ZigZagStateIndicator state = new ZigZagStateIndicator(new ClosePriceIndicator(series), 60);

        // 波动高点：在 20..180 处出现的低于零的穿越，会延迟高点的确认
        // 在 9.189 的位置，恰好在 11 根 K 线上；而 189 点的确认是没有对手的。
        Result swingHighs = new EventSynchronizationIndicator(highPredictions(momentum),
                new ZigZagPivotHighIndicator(state), FULL_BAR_COUNT, 5, 12).getResult(BARS - 1);
        assertEquals(STABLE_START, swingHighs.windowStartIndex());
        assertEquals(9, swingHighs.predictedCount());
        assertEquals(10, swingHighs.referenceCount());
        assertEquals(9, swingHighs.matchedCount());
        List<Match> expectedHighs = List.of(new Match(20, 9), new Match(40, 29), new Match(60, 49), new Match(80, 69),
                new Match(100, 89), new Match(120, 109), new Match(140, 129), new Match(160, 149), new Match(180, 169));
        assertEquals(expectedHighs, swingHighs.matches());
        assertEquals(List.of(189), swingHighs.unmatchedReferenceIndexes());
        assertEquals(0, swingHighs.exactMatchCount());
        assertEquals(1.0, swingHighs.precision().doubleValue(), 1e-12);
        assertEquals(0.9, swingHighs.recall().doubleValue(), 1e-12);
        assertEquals(18.0 / 19.0, swingHighs.f1Score().doubleValue(), 1e-12);

        // Swing 低点：在 10..190 区间出现零交叉时，低点的确认信号出现。
        // 在 19..199 处，恰好有 9 根 K 线；索引为 3 的确认点位于动量不稳定边界以下，且不在评估窗口内。
        Result swingLows = new EventSynchronizationIndicator(lowPredictions(momentum),
                new ZigZagPivotLowIndicator(state), FULL_BAR_COUNT, 12, 5).getResult(BARS - 1);
        assertEquals(10, swingLows.predictedCount());
        assertEquals(10, swingLows.referenceCount());
        assertEquals(10, swingLows.matchedCount());
        List<Match> expectedLows = List.of(new Match(10, 19), new Match(30, 39), new Match(50, 59), new Match(70, 79),
                new Match(90, 99), new Match(110, 119), new Match(130, 139), new Match(150, 159), new Match(170, 179),
                new Match(190, 199));
        assertEquals(expectedLows, swingLows.matches());
        assertTrue(swingLows.unmatchedReferenceIndexes().isEmpty());
        assertEquals(0, swingLows.exactMatchCount());
        assertEquals(1.0, swingLows.precision().doubleValue(), 1e-12);
        assertEquals(1.0, swingLows.recall().doubleValue(), 1e-12);
        assertEquals(1.0, swingLows.f1Score().doubleValue(), 1e-12);

        // 重复评估在结构上是一致的（确定性匹配）。
        Result again = new EventSynchronizationIndicator(highPredictions(momentum), new ZigZagPivotHighIndicator(state),
                FULL_BAR_COUNT, 5, 12).getResult(BARS - 1);
        assertEquals(swingHighs, again);
    }

    @Test
    void trainingAndValidationWindowsDoNotMatchAcrossBoundary() {
        BarSeries series = sineSeries();
        NetMomentumIndicator momentum = momentum(series);
        ZigZagStateIndicator state = new ZigZagStateIndicator(new ClosePriceIndicator(series), 60);
        // 该固定点将零轴交叉点设定在 80/100，并且有一个高确认点出现在 89/109。如果允许事件在窗口之间传递，那么 11 根 K 线窗口将跨越 98
        // 的边界。
        int boundary = 98;

        Result train = new EventSynchronizationIndicator(highPredictions(momentum), new ZigZagPivotHighIndicator(state),
                boundary - STABLE_START + 1, 5, 12).getResult(boundary);
        Result validation = new EventSynchronizationIndicator(highPredictions(momentum),
                new ZigZagPivotHighIndicator(state), BARS - 1 - boundary, 5, 12).getResult(BARS - 1);

        // 该测试夹具的确定性分割方式：训练窗口包含 (20..80) x (9..69) 对样本，而验证窗口则包含 (120..180) x
        // (109..169) 对（偏移 -11；100 点的交叉没有符合条件的
        // 在 5 根 K 线窗口内确认信号）；没有任何信号突破 98 的边界。
        assertEquals(STABLE_START, train.windowStartIndex());
        assertEquals(boundary, train.windowEndIndex());
        assertEquals(List.of(new Match(20, 9), new Match(40, 29), new Match(60, 49), new Match(80, 69)),
                train.matches());
        assertEquals(boundary + 1, validation.windowStartIndex());
        assertEquals(List.of(new Match(120, 109), new Match(140, 129), new Match(160, 149), new Match(180, 169)),
                validation.matches());
    }
}
