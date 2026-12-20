/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.statistics.LeadLagCorrelationIndicator.LagSelectionPolicy;
import org.ta4j.core.indicators.statistics.LeadLagCorrelationIndicator.Point;
import org.ta4j.core.indicators.statistics.LeadLagCorrelationIndicator.Profile;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.serialization.IndicatorSerialization;

public class LeadLagCorrelationIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private static final int SINE_PERIOD = 16;

    public LeadLagCorrelationIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void warmUpIsOffsetFromRetainedSeriesHead() {
        // 在下降的头部情况下，不稳定区间的数量与保留的起始索引相对：绝对索引 10 到 12
        // 必须保持未定义状态，尽管基础数值本身是有限的，而第一个稳定区间的结束位置在索引 13。
        BarSeries series = series(20);
        series.setMaximumBarCount(10);
        List<Num> values = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            values.add(numFactory.numOf(i));
        }
        Indicator<Num> unstable = new MockIndicator(series, 2, values);
        LeadLagCorrelationIndicator leadLag = new LeadLagCorrelationIndicator(unstable, unstable, 2, 0, 0,
                LagSelectionPolicy.MAXIMUM_CORRELATION);

        assertTrue(leadLag.getValue(10).isNaN());
        assertTrue(leadLag.getValue(11).isNaN());
        assertTrue(leadLag.getValue(12).isNaN());
        assertNumEquals(numFactory.one(), leadLag.getValue(13), 1.0e-12);
    }

    @Test
    public void firstSignalLeadingSecondByExactlyKIsSelected() {
        BarSeries series = series(40);
        Indicator<Num> first = sine(series, 0);
        Indicator<Num> second = sine(series, -3);

        Profile profile = profile(first, second, 31, 8, -5, 5);

        assertEquals(OptionalInt.of(3), profile.selectedLag());
        assertEquals(List.of(3), profile.bestLags());
        assertNumEquals(numFactory.numOf(1), profile.selectedCorrelation(), 1.0e-12);
        assertTrue(profile.points().stream().allMatch(Point::isDefined));
    }

    @Test
    public void firstSignalTrailingSecondByExactlyKIsSelected() {
        BarSeries series = series(40);
        Indicator<Num> first = sine(series, -3);
        Indicator<Num> second = sine(series, 0);

        Profile profile = profile(first, second, 31, 8, -5, 5);

        assertEquals(OptionalInt.of(-3), profile.selectedLag());
        assertEquals(List.of(-3), profile.bestLags());
        assertNumEquals(numFactory.numOf(1), profile.selectedCorrelation(), 1.0e-12);
    }

    @Test
    public void zeroLagRelationshipIsSelectedForIdenticalSignals() {
        BarSeries series = series(40);
        Indicator<Num> first = sine(series, 0);

        Profile profile = profile(first, first, 31, 8, -4, 4);

        assertEquals(OptionalInt.of(0), profile.selectedLag());
        assertEquals(List.of(0), profile.bestLags());
        assertNumEquals(numFactory.numOf(1), profile.selectedCorrelation(), 1.0e-12);
    }

    @Test
    public void floatBackedPerfectCorrelationClampsRoundedExcessToTheBound() {
        // 回归检验：完全相关的浮点数对可以显示出皮尔逊系数超过 1 的 ULP 值，即 1.0000001192092896
        // {3.3, 1.0} vs {2.97, 0.9}); 之前对 Point 的校验
        // 将其与双倍的 1e-12 容差进行比较，并拒绝该轮廓。评估器会限制自己的舍入误差在数学范围内，因此所选的相关性精确为 1，而 Point
        // 记录仅保留度量精度级别的偏差（SinglePrecisionNumFactory 符号的 epsilon 为 1e-5）。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory)
                .withData(new double[] { 3.3, 1.0, 3.3, 1.0 })
                .build();
        List<Num> firstValues = new ArrayList<>(4);
        List<Num> secondValues = new ArrayList<>(4);
        firstValues.add(floatFactory.numOf(3.3));
        firstValues.add(floatFactory.numOf(1.0));
        firstValues.add(floatFactory.numOf(3.3));
        firstValues.add(floatFactory.numOf(1.0));
        secondValues.add(floatFactory.numOf(2.97));
        secondValues.add(floatFactory.numOf(0.9));
        secondValues.add(floatFactory.numOf(2.97));
        secondValues.add(floatFactory.numOf(0.9));
        Indicator<Num> first = new MockIndicator(series, firstValues);
        Indicator<Num> second = new MockIndicator(series, secondValues);

        Profile profile = profile(first, second, 3, 2, -1, 1);

        Num selected = profile.selectedCorrelation();
        assertFalse(selected.isNaN());
        // 浮动相关性略高于数学界限的一个 ULP；
        // 评估器会限制波动幅度，而不是无限扩大这个界限。
        assertNumEquals(floatFactory.one(), selected, 0);
    }

    @Test
    public void longPerfectAffineFloatSeriesClampsAccumulationNoiseToTheBound() {
        // 回顾回归：长浮点数的不精确仿射变换
        // 系列（10,000 个样本，y = 0.1x - 0.7，采用浮点算术表示）
        // 理论相关系数约为 1 - 2e-13，但方差和协方差求和时每对样本都会引入一次舍入误差，使皮尔逊相关系数超出 1 约
        // 1.13e-5，远大于工厂的容差（1.19e-7）。求值器将结果限制在数学边界内，因此报告值恰为 1，而
        // 点记录的验证仍然停留在基本的艾普西隆级别，而不是随着累积大小的增加而扩大。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        int sampleCount = 10_000;
        double[] seriesData = new double[sampleCount];
        List<Num> firstValues = new ArrayList<>(sampleCount);
        List<Num> secondValues = new ArrayList<>(sampleCount);
        for (int i = 0; i < sampleCount; i++) {
            double x = 1.0e6 + (i % 7 - 3);
            seriesData[i] = i;
            firstValues.add(floatFactory.numOf(x));
            secondValues.add(floatFactory.numOf(0.1 * x - 0.7));
        }
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory).withData(seriesData).build();
        Indicator<Num> first = new MockIndicator(series, firstValues);
        Indicator<Num> second = new MockIndicator(series, secondValues);
        LeadLagCorrelationIndicator indicator = new LeadLagCorrelationIndicator(first, second, sampleCount, 0, 0,
                LagSelectionPolicy.MAXIMUM_CORRELATION);

        Num correlation = indicator.getValue(series.getEndIndex());

        assertFalse(correlation.isNaN());
        // 累积噪声（约 1.13e-5 以上）被限制在数学范围内，就像评估器本身也有其舍入误差一样，而公共记录仅保留到度量级精度的舍入误差。
        assertNumEquals(floatFactory.one(), correlation, 0);
    }

    @Test
    public void signedAndAbsolutePoliciesSelectDifferentLags() {
        BarSeries series = series(40);
        // 周期为 4 的方波：半周期内的否定是精确的，因此任何 8 个周期（两个周期）内的相关性都恰好为+1、-1 或 0。
        // window。second[t] = square(t - 2) => corr(lag) = +1，在 lag 的取值为 {-2, 2} 时，
        // 在扫描范围内，滞后值为-4, 0, 4 的位置上标记为-1，而在其他位置则标记为 0。
        Indicator<Num> first = square(series);
        Indicator<Num> second = square(series, 2);

        Profile signed = profile(first, second, 31, 8, -5, 5, LagSelectionPolicy.MAXIMUM_CORRELATION);
        assertEquals(List.of(-2, 2), signed.bestLags());
        assertEquals(OptionalInt.of(-2), signed.selectedLag());
        assertNumEquals(numFactory.numOf(1), signed.selectedCorrelation(), 1.0e-12);

        Profile absolute = profile(first, second, 31, 8, -5, 5, LagSelectionPolicy.MAXIMUM_ABSOLUTE_CORRELATION);
        assertEquals(List.of(-4, -2, 0, 2, 4), absolute.bestLags());
        assertEquals(OptionalInt.of(0), absolute.selectedLag());
        // 在绝对选择下，原始的有符号相关性得以保留。
        assertNumEquals(numFactory.numOf(-1), absolute.selectedCorrelation(), 1.0e-12);
    }

    @Test
    public void tieBreakPrefersSmallestAbsoluteThenSmallestSignedLag() {
        BarSeries series = series(40);
        // second[t] = (t - 2)的平方：在滞后-2 时相关性为+1，在滞后 2 时相关性为-1
        // 延迟 0。对称的{2, -2}平局将转化为较小的有符号延迟。
        Indicator<Num> first = square(series);
        Indicator<Num> second = square(series, 2);

        Profile profile = profile(first, second, 31, 8, -3, 3);

        assertEquals(List.of(-2, 2), profile.bestLags());
        assertEquals(OptionalInt.of(-2), profile.selectedLag());
        assertNumEquals(numFactory.numOf(1), profile.selectedCorrelation(), 1.0e-12);
    }

    @Test
    public void periodicTiesReturnAllBestLagsInAscendingOrder() {
        BarSeries series = series(40);
        Indicator<Num> first = square(series);

        Profile profile = profile(first, first, 31, 8, -8, 8);

        assertEquals(List.of(-8, -4, 0, 4, 8), profile.bestLags());
        assertEquals(OptionalInt.of(0), profile.selectedLag());
    }

    @Test
    public void zeroVarianceLagsAreUndefinedAndNeverSelected() {
        BarSeries series = series(40);
        Indicator<Num> constant = indicator(series, constantValues(40));
        Indicator<Num> changing = sine(series, 0);

        Profile profile = profile(constant, changing, 31, 8, -3, 3);

        assertEquals(7, profile.points().size());
        for (Point point : profile.points()) {
            assertFalse(point.isDefined());
            assertTrue(point.correlation().isNaN());
            assertEquals(8, point.sampleCount());
        }
        assertTrue(profile.bestLags().isEmpty());
        assertEquals(OptionalInt.empty(), profile.selectedLag());
        assertTrue(profile.selectedCorrelation().isNaN());
    }

    @Test
    public void insufficientHistoryLagsRemainUndefined() {
        BarSeries series = series(6);
        Indicator<Num> first = indicator(series, 1, 2, 3, 4, 5, 6);
        Indicator<Num> second = indicator(series, 1, 2, 3, 4, 5, 6);

        Profile profile = profile(first, second, 5, 5, -4, 4);

        for (Point point : profile.points()) {
            if (point.lag() < -1 || point.lag() > 1) {
                assertFalse(point.isDefined(), "lag " + point.lag() + " should be undefined");
                assertEquals(0, point.sampleCount());
            } else {
                assertTrue(point.isDefined(), "lag " + point.lag() + " should be defined");
                assertEquals(5, point.sampleCount());
            }
        }
    }

    @Test
    public void constrainedSeriesKeepsUnavailableLagsUndefined() {
        BarSeries series = series(40);
        Indicator<Num> first = square(series);
        series.setMaximumBarCount(30);

        Profile profile = profile(first, first, 39, 8, -30, 30);

        // 那些窗口起始时间低于限制开始索引（10）的滞后交易
        // 未定义，样本数为零：滞后时间小于等于-23 时的第二个窗口，以及第一个窗口
        // 滞后窗口大于等于 23
        assertFalse(profile.points().get(0).isDefined());
        assertEquals(0, profile.points().get(0).sampleCount());
        assertFalse(profile.points().get(profile.points().size() - 1).isDefined());
        for (Point point : profile.points()) {
            if (point.lag() <= -23 || point.lag() >= 23) {
                assertFalse(point.isDefined(), "lag " + point.lag() + " should be undefined");
                assertEquals(0, point.sampleCount());
            } else {
                assertTrue(point.isDefined(), "lag " + point.lag() + " should be defined");
                assertEquals(8, point.sampleCount());
            }
        }
        assertEquals(List.of(-20, -16, -12, -8, -4, 0, 4, 8, 12, 16, 20), profile.bestLags());
        assertEquals(OptionalInt.of(0), profile.selectedLag());
    }

    @Test
    public void getValueReturnsTheSelectedCorrelation() {
        BarSeries series = series(40);
        Indicator<Num> first = sine(series, 0);
        Indicator<Num> second = sine(series, -3);

        LeadLagCorrelationIndicator indicator = indicator(first, second, 8, -5, 5);

        Profile profile = indicator.getProfile(31);
        assertNumEquals(profile.selectedCorrelation(), indicator.getValue(31), 1.0e-12);
        assertTrue(indicator.getValue(31).isGreaterThan(numFactory.numOf(0.99)));
    }

    @Test
    public void getValueIsNaNUntilEveryLagWindowIsAvailable() {
        BarSeries series = series(40);
        Indicator<Num> first = sine(series, 0);
        Indicator<Num> second = sine(series, -3);

        LeadLagCorrelationIndicator indicator = indicator(first, second, 8, -5, 5);

        // 最糟糕的滞后限制指标：最大值(5, 0)不稳定的 K 线加上
        // barCount - 1, i.e. laggedUnstableBars(8, 5) = laggedUnstableBars(8, -5)
        // = 12. 边界以下的轮廓仅适用于内部滞后，
        // 因此，该指标将保持 NaN 状态，直到完整范围可用为止。
        assertEquals(12, indicator.getCountOfUnstableBars());
        assertTrue(indicator.getValue(11).isNaN());
        assertTrue(indicator.getValue(12).isNaN() == false);
    }

    @Test
    public void warmUpBoundaryHonorsTheWorstLag() {
        BarSeries series = series(40);
        // 预热过程中的有限值：只有不稳定 K 线的边界显示出与 LaggedCorrelationIndicator 语义的偏差。
        Indicator<Num> warmingUp = mockIndicator(series, 5, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17,
                18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40);
        Indicator<Num> plain = indicator(series, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20,
                21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40);

        // endIndex 10，带延迟为 2，首先需要[1..8]：第一个指标仍然不稳定（有 5 条不稳定的 K 线），因此
        // LaggedCorrelationIndicator 等同于 NaN，且该指标的延迟部分必须被标记为未定义。
        Profile overlapping = profile(warmingUp, plain, 10, 8, 2, 2);
        Point point = overlapping.points().get(0);
        assertFalse(point.isDefined());
        assertEquals(0, point.sampleCount());

        // 当窗口从不稳定状态开始时，相同的滞后现象被定义出来。
        // 边界：laggedUnstableBars = 最大值(5, 0) + 2 + 8 - 1 = 14。
        Profile boundary = profile(warmingUp, plain, 14, 8, 2, 2);
        assertTrue(boundary.points().get(0).isDefined());
    }

    @Test
    public void rejectsLagRangeWhereMinimumExceedsMaximum() {
        BarSeries series = series(40);
        Indicator<Num> first = sine(series, 0);

        assertThrows(IllegalArgumentException.class, () -> indicator(first, first, 8, 2, 1));
    }

    @Test
    public void rejectsWindowLengthAboveSharedCeiling() {
        BarSeries series = series(40);
        Indicator<Num> first = sine(series, 0);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> indicator(first, first, 100_000_000, -1, 1));
        assertEquals("barCount exceeds the maximum window length", e.getMessage());
    }

    @Test
    public void rejectsLagThatCannotBeIndexedSafely() {
        BarSeries series = series(40);
        Indicator<Num> first = sine(series, 0);

        assertThrows(IllegalArgumentException.class, () -> indicator(first, first, 8, Integer.MIN_VALUE, 0));
        assertThrows(IllegalArgumentException.class,
                () -> indicator(first, first, 8, Integer.MAX_VALUE, Integer.MAX_VALUE));
    }

    @Test
    public void rejectsEndIndexOutsideTheSeries() {
        BarSeries series = series(40);
        Indicator<Num> first = sine(series, 0);

        LeadLagCorrelationIndicator indicator = indicator(first, first, 8, -1, 1);
        assertThrows(IllegalArgumentException.class, () -> indicator.getProfile(-1));
        assertThrows(IllegalArgumentException.class, () -> indicator.getProfile(40));
    }

    @Test
    public void rejectsProfileOnEmptySeries() {
        BarSeries empty = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        Indicator<Num> signal = indicator(empty);
        LeadLagCorrelationIndicator leadLag = indicator(signal, signal, 2, 0, 0);

        assertThrows(IllegalArgumentException.class, () -> leadLag.getProfile(-1));
    }

    @Test
    public void rejectsLagRangeThatExceedsTheProfileCapacityGuard() {
        BarSeries series = series(40);
        Indicator<Num> first = square(series);

        assertThrows(IllegalArgumentException.class, () -> indicator(first, first, 8, -600_000, 600_000));
        assertThrows(IllegalArgumentException.class, () -> indicator(first, first, 8, -2_000_000_000, 2_000_000_000));
    }

    @Test
    public void rejectsIndicatorsOnDifferentSeries() {
        BarSeries firstSeries = series(40);
        BarSeries secondSeries = series(40);
        Indicator<Num> first = sine(firstSeries, 0);
        Indicator<Num> second = sine(secondSeries, 0);

        assertThrows(IllegalArgumentException.class, () -> indicator(first, second, 8, -1, 1));
    }

    @Test
    public void symmetricConvenienceConstructorCoversTheFullSignedRange() {
        BarSeries series = series(40);
        Indicator<Num> first = sine(series, 0);
        Indicator<Num> second = sine(series, -3);

        LeadLagCorrelationIndicator symmetric = new LeadLagCorrelationIndicator(first, second, 8, 5,
                LagSelectionPolicy.MAXIMUM_CORRELATION);
        Profile fromSymmetric = symmetric.getProfile(31);
        Profile fromFull = profile(first, second, 31, 8, -5, 5);

        assertEquals(fromFull, fromSymmetric);
        assertEquals(OptionalInt.of(3), fromSymmetric.selectedLag());
    }

    @Test
    public void unstableBoundarySaturatesAtMaxInt() {
        BarSeries series = series(40);
        Indicator<Num> saturated = mockIndicator(series, Integer.MAX_VALUE, constantValues(40));
        Indicator<Num> plain = indicator(series, constantValues(40));

        LeadLagCorrelationIndicator indicator = new LeadLagCorrelationIndicator(saturated, plain, 2, 0, 0,
                LagSelectionPolicy.MAXIMUM_CORRELATION);

        assertEquals(Integer.MAX_VALUE, indicator.getCountOfUnstableBars());
        assertTrue(indicator.getValue(39).isNaN());
    }

    @Test
    public void unstableBoundaryAboveIntRangeStaysUnavailable() {
        // 来源不稳定，通过 Integer.MAX_VALUE 进行饱和处理
        // 边界；当 barCount = 2 时，最糟糕的滞后边界是
        // MAX_VALUE + 1，这个数值无法被任何整数索引所表示。可用性必须使用精确的长边界，以避免饱和计数导致 MAX_VALUE 处的窗口看起来不完整。
        BarSeries series = series(2);
        BarSeries atMaxSeries = new BaseBarSeries(series.getName(), series.getBarData()) {
            @Override
            public int getBeginIndex() {
                return 0;
            }

            @Override
            public int getEndIndex() {
                return Integer.MAX_VALUE;
            }
        };
        Indicator<Num> unstable = new AbstractIndicator<Num>(atMaxSeries) {
            @Override
            public Num getValue(int index) {
                return numFactory.numOf((index & 1) == 0 ? 1 : 2);
            }

            @Override
            public int getCountOfUnstableBars() {
                return Integer.MAX_VALUE;
            }
        };
        LeadLagCorrelationIndicator indicator = indicator(unstable, unstable, 2, 0, 2,
                LagSelectionPolicy.MAXIMUM_CORRELATION);

        assertEquals(Integer.MAX_VALUE, indicator.getCountOfUnstableBars());
        Profile profile = indicator.getProfile(Integer.MAX_VALUE);
        assertTrue(profile.points().stream().noneMatch(Point::isDefined));
        assertTrue(indicator.getValue(Integer.MAX_VALUE).isNaN());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void serializesAndRestoresFromJson() {
        BarSeries series = series(40);
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        SMAIndicator average = new SMAIndicator(close, 2);
        LeadLagCorrelationIndicator indicator = indicator(close, average, 8, -5, 5,
                LagSelectionPolicy.MAXIMUM_CORRELATION);

        Indicator<Num> restored = (Indicator<Num>) Indicator.fromJson(series, indicator.toJson());

        assertTrue(restored instanceof LeadLagCorrelationIndicator);
        assertNumEquals(indicator.getValue(31), restored.getValue(31), 1.0e-12);
        assertEquals(indicator.getProfile(31), ((LeadLagCorrelationIndicator) restored).getProfile(31));
        assertEquals(indicator.getCountOfUnstableBars(), restored.getCountOfUnstableBars());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void restoresFromDescriptorWithCanonicalEquality() {
        BarSeries series = series(40);
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        SMAIndicator average = new SMAIndicator(close, 2);
        LeadLagCorrelationIndicator indicator = indicator(close, average, 8, -5, 5,
                LagSelectionPolicy.MAXIMUM_CORRELATION);

        Indicator<Num> restored = (Indicator<Num>) IndicatorSerialization.fromDescriptor(series,
                indicator.toDescriptor());

        // 扁平化重建构造方法和滞后范围仍必须产生原始指标的规范描述符。
        assertTrue(restored instanceof LeadLagCorrelationIndicator);
        assertEquals(indicator.toDescriptor(), restored.toDescriptor());
        assertNumEquals(indicator.getValue(31), restored.getValue(31), 1.0e-12);
        assertEquals(indicator.getProfile(31), ((LeadLagCorrelationIndicator) restored).getProfile(31));
        assertEquals(indicator.getCountOfUnstableBars(), restored.getCountOfUnstableBars());
    }

    @Test
    public void returnsUnmodifiableLists() {
        BarSeries series = series(40);
        Indicator<Num> first = sine(series, 0);

        Profile profile = profile(first, first, 31, 8, -1, 1);

        assertThrows(UnsupportedOperationException.class, () -> profile.points().add(null));
        assertThrows(UnsupportedOperationException.class, () -> profile.bestLags().add(0));
    }

    @Test
    public void acceptsLargeTieHeavyProfiles() {
        // 验证过程必须保持线性：在二次验证条件下，如果验证过程包含大量的滞后环节，那么验证速度将变得极其缓慢，无法使用。
        List<Point> points = new java.util.ArrayList<>();
        for (int lag = 0; lag < 50_000; lag++) {
            points.add(new Point(lag, numFactory.one(), 8));
        }
        List<Integer> bestLags = new java.util.ArrayList<>();
        for (int lag = 0; lag < 50_000; lag++) {
            bestLags.add(lag);
        }
        Profile profile = new Profile(100_000, 8, 0, 49_999, LagSelectionPolicy.MAXIMUM_CORRELATION, points, bestLags,
                OptionalInt.of(0), numFactory.one());

        assertEquals(50_000, profile.points().size());
        assertEquals(50_000, profile.bestLags().size());
        assertEquals(OptionalInt.of(0), profile.selectedLag());
    }

    @Test
    public void profileRejectsSelectedLagOutsideBestLags() {
        // 第 4 个方波在 8 个周期窗口中的自相关性：完全一致
        // 在滞后时间-2 和 2 处为-1，在滞后时间-1 和 1 处为 0，在滞后时间 0 处为 1。
        List<Point> points = List.of(new Point(-2, numFactory.numOf(-1), 8), new Point(-1, numFactory.zero(), 8),
                new Point(0, numFactory.one(), 8), new Point(1, numFactory.zero(), 8),
                new Point(2, numFactory.numOf(-1), 8));
        List<Integer> bestLags = List.of(0);

        assertThrows(IllegalArgumentException.class, () -> new Profile(31, 8, -2, 2,
                LagSelectionPolicy.MAXIMUM_CORRELATION, points, bestLags, OptionalInt.of(1), numFactory.one()));
    }

    @Test
    public void profileRejectsSelectionThatDoesNotMatchThePoints() {
        // 一个在滞后-1 和 1 处具有双向约束的固定点（相关性为 1.0）。
        List<Point> points = List.of(new Point(-2, numFactory.numOf(0.5), 8), new Point(-1, numFactory.one(), 8),
                new Point(0, numFactory.numOf(0.25), 8), new Point(1, numFactory.one(), 8),
                new Point(2, numFactory.numOf(0.5), 8));
        List<Integer> bestLags = List.of(-1, 1);

        // 一个自洽的最佳滞后列表，但忽略了最大的滞后。
        assertThrows(IllegalArgumentException.class, () -> new Profile(100, 8, -2, 2,
                LagSelectionPolicy.MAXIMUM_CORRELATION, points, List.of(-1), OptionalInt.of(-1), numFactory.one()));
        // 确定性平局判定的标准是最小的绝对滞后时间（-1），而不是 1。
        assertThrows(IllegalArgumentException.class, () -> new Profile(100, 8, -2, 2,
                LagSelectionPolicy.MAXIMUM_CORRELATION, points, bestLags, OptionalInt.of(1), numFactory.one()));
        // 规范选择已被接受。
        new Profile(100, 8, -2, 2, LagSelectionPolicy.MAXIMUM_CORRELATION, points, bestLags, OptionalInt.of(-1),
                numFactory.one());
    }

    @Test
    public void profileRejectsLagRangesAboveTheCapacityGuard() {
        // 审核回归：记录必须强制执行与指标构造方法相同的 MAX_PROFILE_LAGS 上限，因此直接构造或反序列化后的配置文件无法显示任何指标无法生成的
        // 1,000,001 分扫描结果。
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class, () -> new Profile(0, 2, 0,
                1_000_000, LagSelectionPolicy.MAXIMUM_CORRELATION, List.of(), List.of(), OptionalInt.empty(), NaN.NaN));
        assertTrue(rejected.getMessage().contains("lag range is too large"));
    }

    @Test
    public void directlyConstructedProfileRejectsUnindexableLagBounds() {
        // 指标构建器会逐一验证每个滞后时间边界与窗口的关系。
        // 长度；该记录必须应用相同的每边界保护，因此直接构建的配置文件无法描述那些窗口索引无法安全表示的扫描结果。
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class,
                () -> new Profile(0, 2, Integer.MIN_VALUE, Integer.MIN_VALUE, LagSelectionPolicy.MAXIMUM_CORRELATION,
                        List.of(new Point(Integer.MIN_VALUE, NaN.NaN, 0)), List.of(), OptionalInt.empty(), NaN.NaN));
        assertTrue(rejected.getMessage().contains("absolute lag is too large for barCount"));
    }

    @Test
    public void pointRejectsNonFiniteCorrelation() {
        assertThrows(IllegalArgumentException.class,
                () -> new Point(0, DoubleNum.valueOf(Double.POSITIVE_INFINITY), 8));
        assertThrows(IllegalArgumentException.class,
                () -> new Point(0, DoubleNum.valueOf(Double.NEGATIVE_INFINITY), 8));
    }

    @Test
    public void pointRejectsCorrelationsOutsideTheUnitInterval() {
        // 皮尔逊相关系数在数学上限制在[-1, 1]的范围内；计算出的数值可能仅因四舍五入而略微超出这个范围，因此任何超出这个小范围的数值都是无效的，必须予以排除。
        assertThrows(IllegalArgumentException.class, () -> new Point(0, numFactory.numOf(2.0), 8));
        assertThrows(IllegalArgumentException.class, () -> new Point(0, numFactory.numOf(-2.0), 8));
        assertThrows(IllegalArgumentException.class, () -> new Point(0, numFactory.numOf(1.00000000001), 8));
        assertThrows(IllegalArgumentException.class, () -> new Point(0, numFactory.numOf(-1.00000000001), 8));
        // 超出范围的波动仍然被接受。
        new Point(0, numFactory.numOf(1.0 + 1.0e-13), 8);
        new Point(0, numFactory.numOf(-1.0 - 1.0e-13), 8);
    }

    @Test
    public void pointBoundDoesNotScaleWithTheSampleCount() {
        // 回顾回归分析：通过调整容忍度与样本数量的关系，使得低精度的工厂能够在较大的窗口范围内接受不可能的相关性（在 100,000 个样本的情况下，当
        // epsilon 为 1e-5 时，缩放后的容忍度约为 1.0）。
        // 评估者会限制自己的数值舍入方式，因此直接计算出的分数在任何数值下都会获得与度量精度相当的松弛度。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        assertThrows(IllegalArgumentException.class, () -> new Point(0, floatFactory.numOf(1.9), 100_000));
        assertThrows(IllegalArgumentException.class, () -> new Point(0, floatFactory.numOf(-1.9), 100_000));
        // 在相同的样本数量下，Metric-precision roundoff 的接受度保持不变。
        new Point(0, floatFactory.numOf(1.0 + 1.0e-6), 100_000);
        new Point(0, floatFactory.numOf(-1.0 - 1.0e-6), 100_000);
    }

    @Test
    public void pointRejectsFiniteCorrelationWithFewerThanTwoSamples() {
        // 有限的皮尔逊相关性至少需要两个对齐的样本。
        assertThrows(IllegalArgumentException.class, () -> new Point(0, numFactory.one(), 0));
        assertThrows(IllegalArgumentException.class, () -> new Point(0, numFactory.one(), 1));
        // 无论不可用窗口的数量如何，NaN 相关性始终有效。
        new Point(0, NaN.NaN, 0);
        new Point(0, NaN.NaN, 1);
        // 并且需要接受一个有效的双样本点。
        assertEquals(2, new Point(0, numFactory.one(), 2).sampleCount());
    }

    @Test
    public void isDefinedReflectsTheCorrelation() {
        Point undefined = new Point(0, NaN.NaN, 0);
        Point defined = new Point(0, numFactory.one(), 2);

        assertFalse(undefined.isDefined());
        assertTrue(defined.isDefined());
    }

    private Profile profile(Indicator<Num> first, Indicator<Num> second, int endIndex, int barCount, int minimumLag,
            int maximumLag) {
        return profile(first, second, endIndex, barCount, minimumLag, maximumLag,
                LagSelectionPolicy.MAXIMUM_CORRELATION);
    }

    @Test
    public void pearsonSurvivesExtremeFiniteValues() {
        // 重新使用的 Pearson 实现对原始窗口进行了平均处理：将 1e308 和 1.1e308 的溢出值相加，导致完全相关的窗口变成了未定义的窗口。
        BarSeries series = series(2);
        Indicator<Num> first = indicator(series, 1e308, 1.1e308);
        Indicator<Num> second = indicator(series, 1e308, 1.1e308);

        Profile profile = profile(first, second, 1, 2, 0, 0);

        assertEquals(OptionalInt.of(0), profile.selectedLag());
        assertNumEquals(numFactory.numOf(1), profile.selectedCorrelation(), 1.0e-12);
    }

    @Test
    public void pearsonSurvivesMixedMagnitudeSeries() {
        // 将两个序列都放大一个共同的最大值后，较小的序列 1 和 2 在 1e308 和 1.1e308 的放大下分别变为约 9e-309。
        // ~1.8e-308，其偏差的平方为零，使得完全相关的对变得不可定义。每个序列必须根据其自身的最大值进行重新缩放。
        BarSeries series = series(2);
        Indicator<Num> first = indicator(series, 1, 2);
        Indicator<Num> second = indicator(series, 1e308, 1.1e308);

        Profile profile = profile(first, second, 1, 2, 0, 0);

        assertEquals(OptionalInt.of(0), profile.selectedLag());
        assertNumEquals(numFactory.numOf(1), profile.selectedCorrelation(), 1.0e-12);
    }

    @Test
    public void profileRejectsPartialSampleCounts() {
        // 一个其 sampleCount 既不是 0（不可用窗口）也不是 barCount（完全对齐窗口）的点，会使得窗口长度不相等。
        // 跨时间滞后；该指标从未出现过这样的特征。
        List<Point> points = List.of(new Point(-1, NaN.NaN, 0), new Point(0, numFactory.one(), 5),
                new Point(1, NaN.NaN, 0));
        List<Integer> bestLags = List.of(0);

        assertThrows(IllegalArgumentException.class, () -> new Profile(31, 8, -1, 1,
                LagSelectionPolicy.MAXIMUM_CORRELATION, points, bestLags, OptionalInt.of(0), numFactory.one()));
        // 0 和 barCount 都仍然有效：一个不可用的窗口和一个完全对齐的窗口，包括与 NaN 相关的完全计数。
        List<Point> valid = List.of(new Point(-1, NaN.NaN, 0), new Point(0, numFactory.one(), 8),
                new Point(1, NaN.NaN, 8));
        new Profile(31, 8, -1, 1, LagSelectionPolicy.MAXIMUM_CORRELATION, valid, List.of(0), OptionalInt.of(0),
                numFactory.one());
    }

    @Test
    public void nearEndpointScaleSurvivesPearsonCentering() {
        // 两个样本总是完全共线的，因此相关性恰好为 1。重新缩放后的值分别为 1 和 Math.nextDown(1)，其精确平均值等于 1 -
        // 2^-54，无法表示，因此四舍五入后结果为 1，并将窗口中心调整到[0, -2^-53]，结果显示约为 0.7071，而非精确的 1。DecimalNum
        // 的 16 位数字
        // 上下文看到的输入与[1, 0.9999999999999999]相同，其平均值在那种精度下四舍五入为 1，因此这种失败与工厂无关。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(new double[] { 0.0, 0.0, 1.0, Math.nextDown(1.0) })
                .build();
        Indicator<Num> first = indicator(series, 0.0, 0.0, 1.0, Math.nextDown(1.0));
        Indicator<Num> second = indicator(series, 0.0, 0.0, 1.0, 0.0);
        LeadLagCorrelationIndicator leadLag = new LeadLagCorrelationIndicator(first, second, 2, 0, 0,
                LagSelectionPolicy.MAXIMUM_CORRELATION);

        assertNumEquals(numFactory.one(), leadLag.getValue(3), 1.0e-12);
    }

    private Profile profile(Indicator<Num> first, Indicator<Num> second, int endIndex, int barCount, int minimumLag,
            int maximumLag, LagSelectionPolicy policy) {
        return indicator(first, second, barCount, minimumLag, maximumLag, policy).getProfile(endIndex);
    }

    private LeadLagCorrelationIndicator indicator(Indicator<Num> first, Indicator<Num> second, int barCount,
            int minimumLag, int maximumLag) {
        return indicator(first, second, barCount, minimumLag, maximumLag, LagSelectionPolicy.MAXIMUM_CORRELATION);
    }

    private LeadLagCorrelationIndicator indicator(Indicator<Num> first, Indicator<Num> second, int barCount,
            int minimumLag, int maximumLag, LagSelectionPolicy policy) {
        return new LeadLagCorrelationIndicator(first, second, barCount, minimumLag, maximumLag, policy);
    }

    private BarSeries series(int barCount) {
        double[] raw = new double[barCount];
        for (int i = 0; i < barCount; i++) {
            raw[i] = i + 1;
        }
        return new MockBarSeriesBuilder().withNumFactory(numFactory).withData(raw).build();
    }

    private Indicator<Num> square(BarSeries series) {
        return square(series, 0);
    }

    private Indicator<Num> square(BarSeries series, int shift) {
        Number[] raw = new Number[series.getBarCount()];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = ((i + shift) % 4 < 2) ? 1 : -1;
        }
        return indicator(series, raw);
    }

    private Indicator<Num> sine(BarSeries series, int phaseOffset) {
        Number[] raw = new Number[series.getBarCount()];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = Math.sin(2.0 * Math.PI * (i + phaseOffset) / SINE_PERIOD);
        }
        return indicator(series, raw);
    }

    private Indicator<Num> indicator(BarSeries series, Number... values) {
        List<Num> nums = java.util.Arrays.stream(values).map(numFactory::numOf).toList();
        return new MockIndicator(series, nums);
    }

    private Indicator<Num> mockIndicator(BarSeries series, int unstableBars, Number... values) {
        List<Num> nums = java.util.Arrays.stream(values).map(numFactory::numOf).toList();
        return new MockIndicator(series, unstableBars, nums);
    }

    private static Number[] constantValues(int barCount) {
        Number[] raw = new Number[barCount];
        java.util.Arrays.fill(raw, 5);
        return raw;
    }
}
