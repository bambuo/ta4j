/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.serializationSeries;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.stableIndexes;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class PiercingLineIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    public PiercingLineIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    private static void addBar(BarSeries series, double open, double close, double high, double low) {
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
    }

    // 5 个基线 K 线，主体部分在 10/范围 10（开盘价 0，收盘价 10），然后是长周期的逆势第一主体，位于 5 点（30..10，低点
    // 10），以及位于 6 点的看涨第二主体。
    // 低于该低点的开盘价，且收盘价超过前一支撑体的 50%；
    // 在默认周期和渗透率下，第一个稳定指数为 6。
    private BarSeries piercingSeries(double firstOpen, double firstClose, double secondOpen, double secondClose) {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        addBar(series, firstOpen, firstClose, Math.max(firstOpen, firstClose), Math.min(firstOpen, firstClose));
        addBar(series, secondOpen, secondClose, Math.max(secondOpen, secondClose) + 1,
                Math.min(secondOpen, secondClose) - 1);
        return series;
    }

    @Test
    public void shouldDetectPatternWhenAllConditionsAreSatisfied() {
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(30, 10, 8, 24));
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldCountUnstableBars() {
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(30, 10, 8, 24));
        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(6);
    }

    @Test
    public void shouldReturnFalseBeforeStableBoundary() {
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(30, 10, 8, 24));
        for (int i = 0; i < 6; i++) {
            assertThat(indicator.getValue(i)).isFalse();
        }
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldNotDetectPatternWhenFirstCandleIsBullish() {
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(10, 30, 8, 24));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenFirstBodyIsNotLong() {
        // 第一个实体的尺寸与之前的平均尺寸完全一致（10）：严格标准 > 要求标准
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(30, 20, 8, 24));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenSecondCandleIsBearish() {
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(30, 10, 8, 4));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenOpenDoesNotGapBelowFirstLow() {
        // 第二次开盘价（10）等于第一次低点（10）：严格小于要求
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(30, 10, 10, 24));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void missingFirstCandleLowDoesNotMatch() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        // 第一根阴线的低点缺失：无法评估这一缺口，因此应拒绝该模式，而不是进行交易。
        series.barBuilder().openPrice(30).closePrice(10).highPrice(30).add();
        series.barBuilder().openPrice(8).closePrice(24).highPrice(24).lowPrice(7).add();

        assertThat(new PiercingLineIndicator(series).getValue(6)).isFalse();
    }

    @Test
    public void shouldNotCountSignedZeroGapBelowFirstLow() {
        // 第一个低值和第二个开放值分别为+0.0 和-0.0：无论 num 工厂如何设置，符号位都不应被视为第一个低值以下的严格间隙。
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(20, +0.0, -0.0, 10));
        assertThat(indicator.getValue(6)).isFalse();

        // 控制：真正的突破低于第一个低点，仍然符合预期。
        PiercingLineIndicator control = new PiercingLineIndicator(piercingSeries(20, +0.0, -5, 10));
        assertThat(control.getValue(6)).isTrue();
    }

    @Test
    public void shouldNotDetectPatternWhenCloseDoesNotReachPenetration() {
        // 要求的收盘位为 10 + 0.5 * 20 = 20；19 不够深
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(30, 10, 8, 19));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldDetectPatternWhenCloseIsExactlyOnPenetration() {
        // 穿透性包含在内：恰好在 20 点的收盘价仍然有效
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(30, 10, 8, 20));
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldDetectPatternWhenClosePenetratesDeeper() {
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(30, 10, 8, 26));
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldAcceptSignedZeroCloseExactlyOnPenetration() {
        // DoubleNum 订单 -0.0 以下 +0.0：-0.0 的中位收盘价在数值上等同于 +0.0 要求的收盘价，包含性边界必须接受这一结果，无论 num
        // factory 如何。
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(20, -20, -40, -0.0));
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldNotDetectPatternWhenCloseEngulfsFirstOpen() {
        // 关闭部分必须严格保持在第一开放部分的下方，否则第二个主体会吞没第一个主体，图案就不会是一条贯穿的线。
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(30, 10, 8, 30));
        assertThat(indicator.getValue(6)).isFalse();
        assertThat(new PiercingLineIndicator(piercingSeries(30, 10, 8, 31)).getValue(6)).isFalse();
    }

    @Test
    public void detectsFiniteExtremePenetrationWithoutOverflow() {
        // 第一个体的有限跨度在相减后超过 DoubleNum，但其半途穿透点恰好为零。
        PiercingLineIndicator indicator = new PiercingLineIndicator(
                piercingSeries(9e307, -9e307, -Double.MAX_VALUE, 0));

        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void signedZeroCloseCannotSatisfyAntiEngulfing() {
        // DoubleNum 订单的上下限分别为-0.0 和+0.0，但两种关闭/开启数值相等，因此不符合严格的防重叠条款要求。
        PiercingLineIndicator indicator = new PiercingLineIndicator(piercingSeries(+0.0, -20, -25, -0.0));

        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldRespectConfiguredPenetration() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        addBar(series, 30, 10, 30, 10);
        addBar(series, 8, 16, 17, 7);
        // 要求收盘位且收盘位低于基线 0.25 的收盘位为 10 + 0.25 * 20 = 15
        assertThat(new PiercingLineIndicator(series, 5, 0.25).getValue(6)).isTrue();
        // 要求的关闭价格为 0.5，穿透率为 20
        assertThat(new PiercingLineIndicator(series).getValue(6)).isFalse();
    }

    @Test
    public void contextOutsidePatternAndBaselineWindowsDoesNotChangeResult() {
        BarSeries downtrend = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries uptrend = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 6; i++) {
            addBar(downtrend, 60 - i, 52 - i, 61 - i, 51 - i);
            addBar(uptrend, i, i + 8, i + 10, i);
        }
        for (int i = 0; i < 5; i++) {
            addBar(downtrend, 0, 10, 10, 0);
            addBar(uptrend, 0, 10, 10, 0);
        }
        addBar(downtrend, 30, 10, 30, 10);
        addBar(downtrend, 8, 24, 25, 7);
        addBar(uptrend, 30, 10, 30, 10);
        addBar(uptrend, 8, 24, 25, 7);
        // 第 0 至 5 根 K 线位于模式窗口之外（11, 12），并且处于阈值位置。
        // 基线窗口[6..10]和[7..11]；调整这些参数并不重要。
        assertThat(new PiercingLineIndicator(downtrend).getValue(12)).isTrue();
        assertThat(new PiercingLineIndicator(uptrend).getValue(12)).isTrue();
    }

    @Test
    public void rollingSeriesAdvancesBeginIndexWithoutChangingBoundary() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 10; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0); // 基线在 10..14
        }
        addBar(series, 30, 10, 30, 10); // 第一根 K 线在指数 15 处
        addBar(series, 8, 24, 25, 7); // 索引 16 处的第二根 K 线
        for (int i = 0; i < 7; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        series.setMaximumBarCount(14); // beginIndex 上升至 10
        PiercingLineIndicator indicator = new PiercingLineIndicator(series);
        assertThat(indicator.getValue(15)).isFalse();
        assertThat(indicator.getValue(16)).isTrue();
    }

    @Test
    public void cachedMatchIsInvalidatedWhenBaselineWindowRollsPast() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 10; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0); // 基线在 10..14
        }
        addBar(series, 30, 10, 30, 10); // 第一根 K 线在指数 15 处
        addBar(series, 8, 24, 25, 7); // 索引 16 处的第二根 K 线
        for (int i = 0; i < 7; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        PiercingLineIndicator indicator = new PiercingLineIndicator(series);
        assertThat(indicator.getValue(16)).isTrue();
        series.setMaximumBarCount(9); // beginIndex 突破基线窗口
        assertThat(indicator.getValue(16)).isFalse();
    }

    @Test
    public void shouldRespectCustomAveragePeriodAndPenetration() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(series, 0, 10, 10, 0);
        addBar(series, 0, 10, 10, 0);
        addBar(series, 0, 10, 10, 0);
        addBar(series, 30, 10, 30, 10); // 第一根 K 线图位于 index 3
        addBar(series, 8, 24, 25, 7); // 第二根 K 线的索引为 4
        PiercingLineIndicator indicator = new PiercingLineIndicator(series, 3, 0.25);
        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(4);
        assertThat(indicator.getValue(3)).isFalse();
        assertThat(indicator.getValue(4)).isTrue();
    }

    @Test
    public void shouldRejectInvalidConstructorArguments() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        assertThrows(NullPointerException.class, () -> new PiercingLineIndicator(null));
        assertThrows(IllegalArgumentException.class, () -> new PiercingLineIndicator(series, 0, 0.5));
        assertThrows(IllegalArgumentException.class, () -> new PiercingLineIndicator(series, -1, 0.5));
        assertThrows(IllegalArgumentException.class, () -> new PiercingLineIndicator(series, 5, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new PiercingLineIndicator(series, 5, -0.5));
        assertThrows(IllegalArgumentException.class, () -> new PiercingLineIndicator(series, 5, 1.5));
        assertThrows(IllegalArgumentException.class, () -> new PiercingLineIndicator(series, 5, Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> new PiercingLineIndicator(series, 5, Double.POSITIVE_INFINITY));
        // 全身穿透力能完全吞噬第一个实体，因此没有任何接近能满足防吞噬条款，而 1.0 则被直接拒绝。
        assertThrows(IllegalArgumentException.class, () -> new PiercingLineIndicator(series, 5, 1.0));
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new PiercingLineIndicator(series), stableIndexes(series)),
                serializationFixture(series, new PiercingLineIndicator(series, 3, 0.25), stableIndexes(series)));
    }
}
