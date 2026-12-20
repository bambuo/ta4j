/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Arrays;
import org.ta4j.core.serialization.IndicatorSerialization;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.*;
import static org.ta4j.core.TestUtils.*;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.CsvTestUtils;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.StochasticIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.FixedNumIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class SGMAIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    public SGMAIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void sgmaIndicatorTest() {

        MockIndicator mock = CsvTestUtils.getCsvFile(SGMAIndicatorTest.class, "SGMA.csv", numFactory);

        BarSeries barSeries = mock.getBarSeries();

        SGMAIndicator ma = new SGMAIndicator(new ClosePriceIndicator(barSeries), 9, 2);

        int unstableBars = ma.getCountOfUnstableBars();
        for (int i = 0; i < unstableBars; i++) {
            assertThat(Num.isNaNOrNull(ma.getValue(i))).isTrue();
        }

        for (int i = unstableBars; i < barSeries.getBarCount(); i++) {
            Num expected = mock.getValue(i);
            Num value = ma.getValue(i);
            assertNumEquals(expected.doubleValue(), value);
        }
    }

    @Test
    public void evenBarCountThrowsException() {
        assertThrows(IllegalArgumentException.class, () -> {
            MockIndicator mock = CsvTestUtils.getCsvFile(SGMAIndicatorTest.class, "SGMA.csv", numFactory);

            BarSeries barSeries = mock.getBarSeries();

            new SGMAIndicator(new ClosePriceIndicator(barSeries), 10, 2);

            fail("Should have thrown an exception");
        });
    }

    @Test
    public void oversizedWindowsAndOrdersAreRejectedBeforeAllocation() {
        BarSeries barSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        ClosePriceIndicator close = new ClosePriceIndicator(barSeries);

        assertThrows(IllegalArgumentException.class, () -> new SGMAIndicator(close, 999_999, 999_997));
        assertThrows(IllegalArgumentException.class, () -> new SGMAIndicator(close, 101, 99));
        new SGMAIndicator(close, SGMAIndicator.MAX_BAR_COUNT, SGMAIndicator.MAX_POLYNOMIAL_ORDER);
    }

    @Test
    public void barCountShouldBeGreaterThanPolynomialOrderThrowsException() {
        assertThrows(IllegalArgumentException.class, () -> {
            MockIndicator mock = CsvTestUtils.getCsvFile(SGMAIndicatorTest.class, "SGMA.csv", numFactory);

            BarSeries barSeries = mock.getBarSeries();

            new SGMAIndicator(new ClosePriceIndicator(barSeries), 3, 5);

            fail("Should have thrown an exception");
        });
    }

    @Test
    public void headAdvancePropagatesSourceRebasePolicy() {
        // SGMA
        // 必须注册其来源指标，而不仅仅是系列编号：随机源在窗口起点前移时会丢弃其全部缓存（其零范围分支依赖于历史数据，超出默认的淘汰区间），这一政策必须得到执行，因此
        // SGMA 内部默认区间内的条目也需要重新计算。保留的平坦窗口将保持不变。
        // 每个保留的随机值从 100 降至 0，因此一个保留的 SGMA 条目在源策略传播之前仅具有 100 的时效。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (double close : new double[] { 10, 20, 30, 40, 40, 40, 40, 40 }) {
            series.barBuilder().openPrice(close).closePrice(close).highPrice(close).lowPrice(close).add();
        }
        StochasticIndicator stochastic = new StochasticIndicator(new ClosePriceIndicator(series), 3);
        SGMAIndicator sgma = new SGMAIndicator(stochastic, 3, 0);
        sgma.getValue(7); // (100 + 100 + 100) / 3 = 100，在上涨之前

        series.setMaximumBarCount(5);
        assertEquals(3, series.getBeginIndex());

        // 重新锚定的随机指标种子保持在零位置（被移除的 K 线部分留下了零随机范围），并且在平坦的保留窗口期间始终保持在零水平：
        // (0 + 0 + 0) / 3 = 0。前缀 SGMA 保留了其缓存的 100
        // 索引 7 位于默认的不稳定区间内，而源代码的重新合并策略从未触及过这个区间。
        assertNumEquals(0, sgma.getValue(7));
    }

    @Test
    public void ignoresLaterBars() {
        SGMAIndicator prefix = sgma(series(1, 2, 3), 3, 0);
        SGMAIndicator extended = sgma(series(1, 2, 3, 30), 3, 0);

        assertNumEquals(2.0, prefix.getValue(2));
        assertNumEquals(2.0, extended.getValue(2));
    }

    @Test
    public void appendAfterCachedReadMatchesFreshInstance() {
        BarSeries series = series(1, 4, 9, 16, 25);
        SGMAIndicator cached = sgma(series, 5, 2);
        cached.getValue(4);

        for (double close : new double[] { 36, 49, 64 }) {
            series.barBuilder().openPrice(close).closePrice(close).highPrice(close).lowPrice(close).add();
        }
        SGMAIndicator fresh = sgma(series, 5, 2);

        for (int i = 4; i <= series.getEndIndex(); i++) {
            assertNumEquals(fresh.getValue(i), cached.getValue(i));
            assertNumEquals((i + 1.0) * (i + 1), cached.getValue(i));
        }
    }

    @Test
    public void indexBeyondEndReturnsNaNWithoutCachingIt() {
        BarSeries series = series(1, 2, 3);
        SGMAIndicator sgma = sgma(series, 3, 0);

        assertTrue(sgma.getValue(3).isNaN());

        series.barBuilder().openPrice(4).closePrice(4).highPrice(4).lowPrice(4).add();
        assertNumEquals(3.0, sgma.getValue(3));
    }

    @Test
    public void usesRetainedEndIndexAndRejectsEvictedWindows() {
        BarSeries series = series(1, 2, 3, 4, 5, 6, 7, 8);
        series.setMaximumBarCount(5);
        assertEquals(3, series.getBeginIndex());
        assertEquals(7, series.getEndIndex());
        SGMAIndicator sgma = sgma(series, 3, 0);

        assertNumEquals(7.0, sgma.getValue(7));
        assertNumEquals(5.0, sgma.getValue(5));
        assertThat(sgma.getValue(4).isNaN()).isTrue();
    }

    @Test
    public void prunedIndexReanchorsToFirstRetainedBar() {
        BarSeries series = series(1, 2, 3);
        series.setMaximumBarCount(2);
        SGMAIndicator single = sgma(series, 1, 0);

        assertNumEquals(2.0, single.getValue(0));
        assertNumEquals(2.0, single.getValue(1));
        assertThat(sgma(series, 3, 0).getValue(0).isNaN()).isTrue();
    }

    @Test
    public void descriptorRoundTripPreservesValues() {
        BarSeries series = series(3, 1, 4, 1, 5, 9, 2, 6, 5, 3, 5);
        SGMAIndicator original = sgma(series, 5, 2);

        Indicator<?> reconstructed = IndicatorSerialization.fromDescriptor(series, original.toDescriptor());

        assertThat(reconstructed).isInstanceOf(SGMAIndicator.class);
        assertThat(reconstructed.toDescriptor()).isEqualTo(original.toDescriptor());
        for (int i = original.getCountOfUnstableBars(); i <= series.getEndIndex(); i++) {
            assertThat(reconstructed.getValue(i)).isEqualTo(original.getValue(i));
        }
    }

    @Test
    public void unroundableExactDecimalArithmeticReturnsNaN() {
        NumFactory exact = DecimalNumFactory.getInstance(new MathContext(17, RoundingMode.UNNECESSARY));
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(exact).withData(1, 1, 1, 2, 1, 1, 1).build();
        SGMAIndicator sgma = new SGMAIndicator(new ClosePriceIndicator(series), 3, 0);

        assertThat(sgma.getValue(2).doubleValue()).isCloseTo(1.0, within(1e-12));
        for (int i = 3; i <= 5; i++) {
            assertSame(NaN.NaN, sgma.getValue(i));
        }
        assertThat(sgma.getValue(6).doubleValue()).isCloseTo(1.0, within(1e-12));
    }

    @Test
    public void reproducesQuadraticAtEndpoint() {
        assertNumEquals(4.0, sgma(series(0, 1, 4), 3, 2).getValue(2));
    }

    @Test
    public void orderZeroIsTrailingSimpleAverage() {
        assertNumEquals(5.0 / 3.0, sgma(series(0, 1, 4), 3, 0).getValue(2));
    }

    @Test
    public void reproducesConstantAndLinearInputs() {
        double[] constant = new double[12];
        double[] linear = new double[12];
        for (int i = 0; i < 12; i++) {
            constant[i] = 7;
            linear[i] = 3 + 2 * i;
        }
        for (int order : new int[] { 0, 1, 2, 4 }) {
            SGMAIndicator flat = sgma(series(constant), 9, order);
            for (int i = 8; i < 12; i++) {
                assertNumEquals(7.0, flat.getValue(i));
            }
        }
        for (int order : new int[] { 1, 2, 4 }) {
            SGMAIndicator line = sgma(series(linear), 9, order);
            for (int i = 8; i < 12; i++) {
                assertNumEquals(3.0 + 2 * i, line.getValue(i));
            }
        }
    }

    @Test
    public void reproducesCubicWithLargeWindowAndHighOrder() {
        double[] cubic = new double[101];
        for (int i = 0; i < cubic.length; i++) {
            double x = i / 100.0;
            cubic[i] = 1 + x - 2 * x * x + 3 * x * x * x;
        }
        SGMAIndicator sgma = sgma(series(cubic), 101, SGMAIndicator.MAX_POLYNOMIAL_ORDER);

        assertNumEquals(3.0, sgma.getValue(100));
    }

    @Test
    public void warmUpAndNonFiniteInputsReturnNaN() {
        BarSeries series = series(1, 2, 3, 4, 5, 6);
        Indicator<Num> source = new FixedNumIndicator(series, 1, 2, Double.NaN, 4, 5, 6);
        SGMAIndicator sgma = new SGMAIndicator(source, 3, 1);

        assertEquals(2, sgma.getCountOfUnstableBars());
        assertThat(sgma.getValue(1).isNaN()).isTrue();
        assertThat(sgma.getValue(2).isNaN()).isTrue();
        assertThat(sgma.getValue(3).isNaN()).isTrue();
        assertThat(sgma.getValue(4).isNaN()).isTrue();
        assertNumEquals(6.0, sgma.getValue(5));
    }

    @Test
    public void fullInterpolationReturnsLastObservationExactly() {
        assertThat(sgma(series(1, 1e16, 1), 3, 2).getValue(2).isEqual(numFactory.one())).isTrue();

        double[] closes = new double[33];
        Arrays.fill(closes, 1);
        closes[16] = 1e12;
        assertThat(sgma(series(closes), 33, 32).getValue(32).isEqual(numFactory.one())).isTrue();

        BarSeries series = series(1, 2, 3);
        Indicator<Num> source = new FixedNumIndicator(series, Double.NaN, 2, 3);
        assertThat(new SGMAIndicator(source, 3, 2).getValue(2).isNaN()).isTrue();
    }

    @Test
    public void serializationRoundTripPreservesValues() {
        BarSeries series = series(3, 1, 4, 1, 5, 9, 2, 6, 5, 3, 5);
        SGMAIndicator original = sgma(series, 5, 2);

        @SuppressWarnings("unchecked")
        Indicator<Num> reconstructed = (Indicator<Num>) Indicator.fromJson(series, original.toJson());

        assertThat(reconstructed).isInstanceOf(SGMAIndicator.class);
        assertThat(reconstructed.toDescriptor()).isEqualTo(original.toDescriptor());
        for (int i = original.getCountOfUnstableBars(); i <= series.getEndIndex(); i++) {
            assertThat(reconstructed.getValue(i)).isEqualTo(original.getValue(i));
        }
    }

    private BarSeries series(double... closes) {
        return new MockBarSeriesBuilder().withNumFactory(numFactory).withData(closes).build();
    }

    private static SGMAIndicator sgma(BarSeries series, int barCount, int polynomialOrder) {
        return new SGMAIndicator(new ClosePriceIndicator(series), barCount, polynomialOrder);
    }
}
