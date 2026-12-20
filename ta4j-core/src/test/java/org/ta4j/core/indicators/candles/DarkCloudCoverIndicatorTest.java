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

public class DarkCloudCoverIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    public DarkCloudCoverIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    private static void addBar(BarSeries series, double open, double close, double high, double low) {
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
    }

    // 5 个基线 K 线，主体长度为 10，范围也为 10（开盘价 0，收盘价 10）。接着是一个较长的看涨第一主体，位于 5 位置（10..30，最高价
    // 30），以及一个看跌第二主体，位于 6 位置。
    // 开盘价高于最高价，收盘时收盘价超过第一根阳线 50%的幅度；
    // 在默认周期和渗透率下，第一个稳定指数为 6。
    private BarSeries darkCloudSeries(double firstOpen, double firstClose, double secondOpen, double secondClose) {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        addBar(series, firstOpen, firstClose, Math.max(firstOpen, firstClose), Math.min(firstOpen, firstClose));
        addBar(series, secondOpen, secondClose, Math.max(secondOpen, secondClose),
                Math.min(secondOpen, secondClose) - 1);
        return series;
    }

    @Test
    public void shouldDetectPatternWhenAllConditionsAreSatisfied() {
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(darkCloudSeries(10, 30, 32, 18));
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldCountUnstableBars() {
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(darkCloudSeries(10, 30, 32, 18));
        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(6);
    }

    @Test
    public void shouldReturnFalseBeforeStableBoundary() {
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(darkCloudSeries(10, 30, 32, 18));
        for (int i = 0; i < 6; i++) {
            assertThat(indicator.getValue(i)).isFalse();
        }
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldNotDetectPatternWhenFirstCandleIsBearish() {
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(darkCloudSeries(30, 10, 32, 18));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenFirstBodyIsNotLong() {
        // 第一个实体的尺寸与之前的平均尺寸完全一致（10）：严格标准 > 要求标准
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(darkCloudSeries(20, 30, 32, 18));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenSecondCandleIsBullish() {
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(darkCloudSeries(10, 30, 32, 40));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldNotDetectPatternWhenOpenDoesNotGapAboveFirstHigh() {
        // 第二次开放（30）等于第一次高峰（30）：严格度 > 要求度
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(darkCloudSeries(10, 30, 30, 18));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void missingFirstCandleHighDoesNotMatch() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        // 第一个看涨的 K 线图，其最高价缺失：无法评估这一缺口，因此应拒绝该模式，而不是进行卖出操作。
        series.barBuilder().openPrice(10).closePrice(30).lowPrice(10).add();
        series.barBuilder().openPrice(32).closePrice(18).highPrice(32).lowPrice(17).add();

        assertThat(new DarkCloudCoverIndicator(series).getValue(6)).isFalse();
    }

    @Test
    public void shouldNotCountSignedZeroGapAboveFirstHigh() {
        // 第一个高点和第二个开放点分别为 -0.0 和 +0.0：符号位不得被视为第一个高点的严格间隙，无论 num factory 如何。
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(darkCloudSeries(-20, -0.0, +0.0, -10));
        assertThat(indicator.getValue(6)).isFalse();

        // 控制：第一个高点之上的真实缺口仍然成立。
        DarkCloudCoverIndicator control = new DarkCloudCoverIndicator(darkCloudSeries(-20, -0.0, +5, -10));
        assertThat(control.getValue(6)).isTrue();
    }

    @Test
    public void shouldNotDetectPatternWhenCloseDoesNotReachPenetration() {
        // 要求的收盘点是 30 - 0.5 * 20 = 20；21 还不够深。
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(darkCloudSeries(10, 30, 32, 21));
        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldDetectPatternWhenCloseIsExactlyOnPenetration() {
        // 穿透性包含在内：恰好在 20 点的收盘价仍然有效
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(darkCloudSeries(10, 30, 32, 20));
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldDetectPatternWhenClosePenetratesDeeper() {
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(darkCloudSeries(10, 30, 32, 15));
        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void shouldNotDetectPatternWhenCloseEngulfsFirstOpen() {
        // 关闭部分必须严格保持在第一开放部分之上，否则第二个主体会吞没第一个，图案就不会是暗云层了。
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(darkCloudSeries(10, 30, 32, 10));
        assertThat(indicator.getValue(6)).isFalse();
        assertThat(new DarkCloudCoverIndicator(darkCloudSeries(10, 30, 32, 8)).getValue(6)).isFalse();
    }

    @Test
    public void detectsFiniteExtremePenetrationWithoutOverflow() {
        // 第一个体的有限跨度在相减后超过 DoubleNum，但其半途穿透点恰好为零。
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(
                darkCloudSeries(-9e307, 9e307, Double.MAX_VALUE, 0));

        assertThat(indicator.getValue(6)).isTrue();
    }

    @Test
    public void signedZeroCloseCannotSatisfyAntiEngulfing() {
        // DoubleNum 订单的涨跌幅为+0.0，低于-0.0。但由于两种成交价在数值上相等，因此不得违反严格的避免重叠条款规定。
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(darkCloudSeries(-0.0, 20, 25, +0.0));

        assertThat(indicator.getValue(6)).isFalse();
    }

    @Test
    public void shouldRespectConfiguredPenetration() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        addBar(series, 10, 30, 30, 10);
        addBar(series, 32, 24, 32, 23);
        // 要求收盘价为 0.25，即 30 - 0.25 * 20 = 25
        assertThat(new DarkCloudCoverIndicator(series, 5, 0.25).getValue(6)).isTrue();
        // 要求的关闭价格为 0.5，穿透率为 20
        assertThat(new DarkCloudCoverIndicator(series).getValue(6)).isFalse();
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
        addBar(downtrend, 10, 30, 30, 10);
        addBar(downtrend, 32, 18, 32, 17);
        addBar(uptrend, 10, 30, 30, 10);
        addBar(uptrend, 32, 18, 32, 17);
        // 第 0 至 5 根 K 线位于模式窗口之外（11, 12），并且处于阈值位置。
        // 基线窗口[6..10]和[7..11]；调整这些参数并不重要。
        assertThat(new DarkCloudCoverIndicator(downtrend).getValue(12)).isTrue();
        assertThat(new DarkCloudCoverIndicator(uptrend).getValue(12)).isTrue();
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
        addBar(series, 10, 30, 30, 10); // 第一根 K 线在指数 15 处
        addBar(series, 32, 18, 32, 17); // 索引 16 处的第二根 K 线
        for (int i = 0; i < 7; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        series.setMaximumBarCount(14); // beginIndex 上升至 10
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(series);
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
        addBar(series, 10, 30, 30, 10); // 第一根 K 线在指数 15 处
        addBar(series, 32, 18, 32, 17); // 索引 16 处的第二根 K 线
        for (int i = 0; i < 7; i++) {
            addBar(series, 0, 10, 10, 0);
        }
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(series);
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
        addBar(series, 10, 30, 30, 10); // 第一根 K 线图位于 index 3
        addBar(series, 32, 18, 32, 17); // 第二根 K 线的索引为 4
        DarkCloudCoverIndicator indicator = new DarkCloudCoverIndicator(series, 3, 0.25);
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
        assertThrows(NullPointerException.class, () -> new DarkCloudCoverIndicator(null));
        assertThrows(IllegalArgumentException.class, () -> new DarkCloudCoverIndicator(series, 0, 0.5));
        assertThrows(IllegalArgumentException.class, () -> new DarkCloudCoverIndicator(series, -1, 0.5));
        assertThrows(IllegalArgumentException.class, () -> new DarkCloudCoverIndicator(series, 5, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new DarkCloudCoverIndicator(series, 5, -0.5));
        assertThrows(IllegalArgumentException.class, () -> new DarkCloudCoverIndicator(series, 5, 1.5));
        assertThrows(IllegalArgumentException.class, () -> new DarkCloudCoverIndicator(series, 5, Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> new DarkCloudCoverIndicator(series, 5, Double.POSITIVE_INFINITY));
        // 全身穿透力能完全吞噬第一个实体，因此没有任何接近能满足防吞噬条款，而 1.0 则被直接拒绝。
        assertThrows(IllegalArgumentException.class, () -> new DarkCloudCoverIndicator(series, 5, 1.0));
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new DarkCloudCoverIndicator(series), stableIndexes(series)),
                serializationFixture(series, new DarkCloudCoverIndicator(series, 3, 0.25), stableIndexes(series)));
    }
}
