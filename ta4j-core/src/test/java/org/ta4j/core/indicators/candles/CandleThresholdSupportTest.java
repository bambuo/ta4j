/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.time.Duration;
import java.time.Instant;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.Bar;
import java.util.Collections;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.Indicator;
import org.ta4j.core.bars.TimeBarBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.NonFiniteBar;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class CandleThresholdSupportTest {

    @Test
    public void isValidRequiresFullPriorWindow() {
        BarSeries series = series(8, 10, 0, 0);
        CandleThresholdSupport support = new CandleThresholdSupport(series);

        for (int index = 0; index < 5; index++) {
            assertFalse(support.isValid(index), "expected warm-up below the boundary at " + index);
            assertFalse(support.isLongBody(index));
            assertFalse(support.isShortBody(index));
            assertFalse(support.isDoji(index));
        }
        for (int index = 5; index < 8; index++) {
            assertTrue(support.isValid(index), "expected a valid threshold at " + index);
        }
    }

    @Test
    public void thresholdsExcludeCurrentCandle() {
        // 只有当窗口为[0,4]时，指数 5 的 Doji 边界才成立：
        // 包括第 5 根 K 线图的小范围，这将缩小阈值。
        BarSeries series = new MockBarSeriesBuilder().build();
        addBars(series, 5, 10, 0, 0); // 实体 10，范围 10
        addBar(series, 1, 0, 0); // 实体 1，范围 1
        CandleThresholdSupport support = new CandleThresholdSupport(series);

        assertTrue(support.isDoji(5));
        assertTrue(support.isShortBody(5));
        assertFalse(support.isLongBody(5));
    }

    @Test
    public void longBodyIsStrictAgainstPriorAverage() {
        CandleThresholdSupport atBoundary = support(10, 0, 0, 10, 0, 0);
        CandleThresholdSupport aboveBoundary = support(10, 0, 0, 10.1, 0, 0);

        assertFalse(atBoundary.isLongBody(5));
        assertTrue(aboveBoundary.isLongBody(5));
    }

    @Test
    public void shortBodyIsStrictAgainstPriorAverage() {
        CandleThresholdSupport atBoundary = support(10, 0, 0, 5, 0, 0);
        CandleThresholdSupport belowBoundary = support(10, 0, 0, 4.9, 0, 0);

        assertFalse(atBoundary.isShortBody(5));
        assertTrue(belowBoundary.isShortBody(5));
    }

    @Test
    public void shortBodyBoundaryUsesCanonicalDecimalValuesAcrossFactories() {
        // 0.1 和 0.2 的平均值在小数表示法中正好是 0.15，因此 0.075 这个数值正好位于这个严格的半平均值边界上。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addBar(series, 0.1, 0, 0);
            addBar(series, 0.2, 0, 0);
            addBar(series, 0.075, 0, 0);

            assertFalse(new CandleThresholdSupport(series, 2).isShortBody(2));
        }
    }

    @Test
    public void shortBodyCanonicalBoundarySurvivesAccumulatedWindowErrorAcrossFactories() {
        // 评估后的实体值比之前五个实体的数值总和（2 * 实体值 *
        // 周期）还要高十倍，因此严格意义上的半平均判断结果显然是不合理的。窗口内数值的双重平均值在缩放后的实体值下，误差不超过一个 ULP，因此使用单个 ULP
        // 门限就可以跳过规范性的重新检查，并接受该模式。
        // DoubleNum 而 DecimalNum 拒绝它。
        double[] priorBodies = { 1.91332250524033E-15, 5.7978792187533E-15, 8.0309023524238E-15, 8.1009441615777E-15,
                2.239325718963E-15 };
        double evaluatedBody = 2.608237395695813E-15;
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            for (double priorBody : priorBodies) {
                addBar(series, priorBody, 0, 0);
            }
            addBar(series, evaluatedBody, 0, 0);

            assertFalse(new CandleThresholdSupport(series, 5).isShortBody(5));
        }
    }

    @Test
    public void dojiBoundaryIsInclusive() {
        CandleThresholdSupport atBoundary = support(10, 0, 0, 1, 9, 0);
        CandleThresholdSupport aboveBoundary = support(10, 0, 0, 1.01, 8.99, 0);

        assertTrue(atBoundary.isDoji(5));
        assertFalse(aboveBoundary.isDoji(5));
    }

    @Test
    public void oneTenthThresholdsAcceptOrdinaryInclusiveBoundaryAcrossFactories() {
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addExtremeCandle(series, 0, 0, 1, 0);
            addExtremeCandle(series, 0, 0.1, 0.2, 0);
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

            assertTrue(support.isDoji(1));
            assertTrue(support.isShortShadow(1, support.upperShadow()));
            assertTrue(support.isNear(1, factory.numOf(0.1), factory.zero()));
        }
    }

    @Test
    public void longShadowIsStrictAgainstPriorAverageBody() {
        BarSeries atBoundarySeries = new MockBarSeriesBuilder().build();
        addBars(atBoundarySeries, 5, 10, 0, 0);
        addBar(atBoundarySeries, 10, 20, 0);
        BarSeries aboveBoundarySeries = new MockBarSeriesBuilder().build();
        addBars(aboveBoundarySeries, 5, 10, 0, 0);
        addBar(aboveBoundarySeries, 10, 20.01, 0);

        assertFalse(new CandleThresholdSupport(atBoundarySeries).isLongShadow(5,
                new UpperShadowIndicator(atBoundarySeries)));
        assertTrue(new CandleThresholdSupport(aboveBoundarySeries).isLongShadow(5,
                new UpperShadowIndicator(aboveBoundarySeries)));
    }

    @Test
    public void shortShadowBoundaryIsInclusive() {
        BarSeries atBoundarySeries = new MockBarSeriesBuilder().build();
        addBars(atBoundarySeries, 5, 10, 0, 0);
        addBar(atBoundarySeries, 9, 1, 0);
        BarSeries aboveBoundarySeries = new MockBarSeriesBuilder().build();
        addBars(aboveBoundarySeries, 5, 10, 0, 0);
        addBar(aboveBoundarySeries, 8.99, 1.01, 0);

        assertTrue(new CandleThresholdSupport(atBoundarySeries).isShortShadow(5,
                new UpperShadowIndicator(atBoundarySeries)));
        assertFalse(new CandleThresholdSupport(aboveBoundarySeries).isShortShadow(5,
                new UpperShadowIndicator(aboveBoundarySeries)));
    }

    @Test
    public void tenfoldRoundingDoesNotQualifyRangePredicatesAcrossFactories() {
        final double measurement = Math.nextDown(1d);
        final double priorRange = measurement * 10d;
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            final BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addBar(series, priorRange, 0, 0);
            addBar(series, measurement, 0, 0);
            final CandleThresholdSupport support = new CandleThresholdSupport(series, 1);
            final Indicator<Num> measured = new ConstantIndicator<>(series, factory.numOf(measurement));
            final Indicator<Num> zero = new ConstantIndicator<>(series, factory.zero());

            assertFalse(support.isDoji(1));
            assertFalse(support.isShortShadow(1, measured));
            assertFalse(support.isNear(1, measured, zero));
        }
    }

    @Test
    public void nearIsInclusiveAndSymmetric() {
        BarSeries series = new MockBarSeriesBuilder().build();
        addBars(series, 5, 10, 0, 0);
        addBar(series, 1, 0, 0);
        CandleThresholdSupport support = new CandleThresholdSupport(series);
        Indicator<Num> body = new CandleBodyIndicator(series);
        Indicator<Num> atBoundary = new ConstantIndicator<>(series, series.numFactory().numOf(2));
        Indicator<Num> aboveBoundary = new ConstantIndicator<>(series, series.numFactory().numOf(2.01));

        assertTrue(support.isNear(5, body, atBoundary));
        assertTrue(support.isNear(5, atBoundary, body));
        assertFalse(support.isNear(5, body, aboveBoundary));
    }

    @Test
    public void customPeriodShiftsWarmUpBoundary() {
        BarSeries series = series(4, 10, 0, 0);

        CandleThresholdSupport support = new CandleThresholdSupport(series, 3);
        assertFalse(support.isValid(2));
        assertTrue(support.isValid(3));

        CandleThresholdSupport singlePeriodSupport = new CandleThresholdSupport(series, 1);
        assertFalse(singlePeriodSupport.isValid(0));
        assertTrue(singlePeriodSupport.isValid(1));
    }

    @Test
    public void baselineAccessorsExposeShiftedWindowAverage() {
        BarSeries series = new MockBarSeriesBuilder().build();
        addBars(series, 4, 10, 3, 4); // 每个窗口的 K 线：实体长度为 10，范围长度为 17
        addBar(series, 1, 0, 0); // 评估栏：主体 1，范围 1
        CandleThresholdSupport support = new CandleThresholdSupport(series, 3);

        assertEquals(10d, support.priorAverageBody().getValue(4).doubleValue(), 1e-12);
        assertEquals(17d, support.priorAverageRange().getValue(4).doubleValue(), 1e-12);
    }

    @Test
    public void rejectsAveragePeriodBelowOne() {
        BarSeries series = new MockBarSeriesBuilder().build();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new CandleThresholdSupport(series, 0));
        assertTrue(e.getMessage().contains("averagePeriod"));
    }

    @Test
    public void rejectsAveragePeriodAtIntegerMaxValue() {
        BarSeries series = new MockBarSeriesBuilder().build();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new CandleThresholdSupport(series, Integer.MAX_VALUE));
        assertTrue(e.getMessage().contains("averagePeriod"));
        assertThrows(IllegalArgumentException.class,
                () -> CandleThresholdSupport.forSeries(new MockBarSeriesBuilder().build(), Integer.MAX_VALUE));
    }

    @Test
    public void nanMeasurementsAreNeverClassified() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).build();
        addBars(series, 5, 10, 0, 0);
        addBar(series, 1, 0, 0);
        CandleThresholdSupport support = new CandleThresholdSupport(series);
        Indicator<Num> body = new CandleBodyIndicator(series);
        Indicator<Num> nan = new ConstantIndicator<>(series, series.numFactory().numOf(Double.NaN));

        // 包含性分类器不得将 NaN 测量值视为“不大于”。
        assertFalse(support.isShortShadow(5, nan));
        assertFalse(support.isNear(5, nan, body));
        assertFalse(support.isNear(5, body, nan));
        // 严格的分类器不得对 NaN 测量值进行分类。
        assertFalse(support.isLongShadow(5, nan));
    }

    @Test
    public void overflowedMagnitudesRemainDecidable() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).build();
        addBars(series, 5, 10, 0, 0);
        addBar(series, 1, 0, 0);
        CandleThresholdSupport support = new CandleThresholdSupport(series);
        Indicator<Num> infinity = new ConstantIndicator<>(series, series.numFactory().numOf(Double.POSITIVE_INFINITY));

        // 来自有限操作数的非有限量级仍然具有可判定性：它比任何有限基线都要长，但绝不会最多只有一个。
        assertTrue(support.isLongShadow(5, infinity));
        assertFalse(support.isShortShadow(5, infinity));
    }

    @Test
    public void overflowedBodyFromFiniteEndpointsQualifiesAsLongBodyWithDoubleNum() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).build();
        addBars(series, 5, 10, 0, 0);
        addExtremeCandle(series, -Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE);
        CandleThresholdSupport support = new CandleThresholdSupport(series);

        // |关闭 - 打开| = 2 * 双精度数。MAX_VALUE 溢出至无穷大；
        // 与有限基线的严格比较仍然具有可判定性。
        assertTrue(support.isLongBody(5));
        assertFalse(support.isShortBody(5));
        assertFalse(support.isDoji(5));
    }

    @Test
    public void overflowedUpperShadowFromFiniteEndpointsQualifiesAsLongShadowWithDoubleNum() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).build();
        addBars(series, 5, 10, 0, 0);
        addExtremeCandle(series, -Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE);
        CandleThresholdSupport support = new CandleThresholdSupport(series);

        // 最高价 - 最高价 = 最高价 - 最低价，从有限的起点向无限远的方向延伸；
        // 它比有限的基线要长，并且永远不会形成短影。
        assertTrue(support.isLongShadow(5, support.upperShadow()));
        assertFalse(support.isShortShadow(5, support.upperShadow()));
    }

    @Test
    public void negativeInfinityShadowNeverQualifiesAsShortShadowWithDoubleNum() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).build();
        addBars(series, 5, 10, 0, 0);
        addBar(series, 1, 0, 0);
        CandleThresholdSupport support = new CandleThresholdSupport(series);
        Indicator<Num> negativeInfinity = new ConstantIndicator<>(series,
                series.numFactory().numOf(Double.NEGATIVE_INFINITY));

        // 一个负无穷大的影线（倒伏的 K 线或异常测量值）绝不会是最低的有限基线。
        assertFalse(support.isShortShadow(5, negativeInfinity));
        assertFalse(support.isLongShadow(5, negativeInfinity));
    }

    @Test
    public void negativeFiniteShadowNeverQualifiesAsShortShadowAcrossFactories() {
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addBar(series, 1, 0, 0);
            addBar(series, 1, 0, 0);
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);
            Indicator<Num> negativeShadow = new ConstantIndicator<>(series, series.numFactory().numOf(-1));

            assertFalse(support.isShortShadow(1, negativeShadow));
        }
    }

    @Test
    public void malformedPriorRangePreservesNegativePolarityAcrossFactories() {
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            Num zero = factory.zero();
            series.addBar(new NonFiniteBar(Instant.EPOCH, zero, factory.numOf(-Double.MAX_VALUE),
                    factory.numOf(Double.MAX_VALUE), zero));
            addBar(series, 0, 0, 0);
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

            assertTrue(support.priorAverageRange().getValue(1).isNegative());
        }
    }

    @Test
    public void overflowedMalformedPriorRangeNeverMakesValuesNearWithDoubleNum() {
        NumFactory factory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
        Num zero = factory.zero();
        series.addBar(new NonFiniteBar(Instant.EPOCH, zero, factory.numOf(-Double.MAX_VALUE),
                factory.numOf(Double.MAX_VALUE), zero));
        addBar(series, 0, 0, 0);
        CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

        assertFalse(support.isNear(1, zero, factory.numOf(0.05 * Double.MAX_VALUE)));
    }

    @Test
    public void rangeFallbackAvoidsOppositeSignOverflowWithDoubleNum() {
        NumFactory factory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
        Num zero = factory.zero();
        Num maximum = factory.numOf(Double.MAX_VALUE);
        Num minimum = factory.numOf(-Double.MAX_VALUE);
        series.addBar(new NonFiniteBar(Instant.EPOCH, zero, maximum, minimum, zero));
        series.addBar(new NonFiniteBar(Instant.EPOCH.plusSeconds(1), zero, maximum, minimum, zero));
        series.addBar(new NonFiniteBar(Instant.EPOCH.plusSeconds(2), zero, minimum, maximum, zero));
        addBar(series, 0, 0, 0);
        CandleThresholdSupport support = new CandleThresholdSupport(series, 3);

        Num averageRange = support.priorAverageRange().getValue(3);
        Num expectedRange = maximum.dividedBy(factory.numOf(3)).multipliedBy(factory.numOf(2));

        assertTrue(Num.isFinite(averageRange));
        assertTrue(averageRange.isEqual(expectedRange));
        assertTrue(support.isDoji(3));
    }

    @Test
    public void extremeCandleClassifiesIdenticallyWithDecimalNum() {
        BarSeries bodySeries = new MockBarSeriesBuilder().withNumFactory(DecimalNumFactory.getInstance()).build();
        addBars(bodySeries, 5, 10, 0, 0);
        addExtremeCandle(bodySeries, -Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE);
        CandleThresholdSupport bodySupport = new CandleThresholdSupport(bodySeries);

        // DecimalNum 能够精确计算数值；两个工厂必须达成一致。
        assertTrue(bodySupport.isLongBody(5));
        assertFalse(bodySupport.isShortBody(5));
        assertFalse(bodySupport.isDoji(5));

        BarSeries shadowSeries = new MockBarSeriesBuilder().withNumFactory(DecimalNumFactory.getInstance()).build();
        addBars(shadowSeries, 5, 10, 0, 0);
        addExtremeCandle(shadowSeries, -Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE);
        CandleThresholdSupport shadowSupport = new CandleThresholdSupport(shadowSeries);

        assertTrue(shadowSupport.isLongShadow(5, shadowSupport.upperShadow()));
        assertFalse(shadowSupport.isShortShadow(5, shadowSupport.upperShadow()));
    }

    @Test
    public void nonFiniteSourcePriceDisqualifiesLongShadow() {
        // 一个最高价不是无限高的 K 线缺少数据：由此派生的影线无法获得，并且其长度永远不应达到无限长，尽管测量本身是无限的。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).build();
        addBars(series, 5, 10, 0, 0);
        series.barBuilder()
                .openPrice(1)
                .closePrice(2)
                .highPrice(series.numFactory().numOf(Double.POSITIVE_INFINITY))
                .lowPrice(0)
                .add();
        CandleThresholdSupport support = new CandleThresholdSupport(series);

        assertFalse(support.isLongShadow(5, support.upperShadow()));
    }

    @Test
    public void overflowedShadowBeatsDoubledBaselineAcrossFactories() {
        // 在旧的产品比较中，0.75 * MAX 的A period-1 基线值会无限增大，导致 1.8 * MAX 的上影部分与 DoubleNum
        // 中的相同数值相等。通过将上影值除以该因子，可以保持严格的排序关系，因此两个工厂的结果是一致的。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addBar(series, 0.75 * Double.MAX_VALUE, 0, 0); // 索引 0：基线主体
            addExtremeCandle(series, -0.8 * Double.MAX_VALUE, -0.8 * Double.MAX_VALUE, Double.MAX_VALUE,
                    -0.8 * Double.MAX_VALUE); // 索引 1：上影 1.8 * 最大值
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

            assertTrue(support.isLongShadow(1, support.upperShadow()));
        }
    }

    @Test
    public void overflowedShadowDoesNotBeatDoubledBaselineAcrossFactories() {
        // A period-1 基线为 0.95 * MAX，在 DoubleNum 处无限延伸，将溢出的 1.8 * MAX 上影部分也合并到同一位置。
        // 在原始比较中，数值仍然需要被接受，因为影线部分仍然需要被排除，因为其长度不足。在半比例尺度下重新构建溢出的影线，能够保持严格的排序，因此两个工厂的结果是一致的。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addBar(series, 0.95 * Double.MAX_VALUE, 0, 0); // 索引 0：基线主体
            addExtremeCandle(series, -0.8 * Double.MAX_VALUE, -0.8 * Double.MAX_VALUE, Double.MAX_VALUE,
                    -0.8 * Double.MAX_VALUE); // 索引 1：上影 1.8 * 最大值
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

            assertFalse(support.isLongShadow(1, support.upperShadow()));
            // 一个单独构建的等效影线必须与内置的影线具有完全相同的分类方式：溢出的幅度以半比例进行重建，但使用的是类型而不是引用身份。
            assertFalse(support.isLongShadow(1, new UpperShadowIndicator(series)));
        }
    }

    @Test
    public void subnormalLongShadowUsesRawPriorBodyAcrossFactories() {
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addExtremeCandle(series, 0, 3 * Double.MIN_VALUE, 3 * Double.MIN_VALUE, 0);
            addExtremeCandle(series, 0, 0, 7 * Double.MIN_VALUE, 0);
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

            assertTrue(support.isLongShadow(1, support.upperShadow()));
        }
    }

    @Test
    public void subnormalShadowIsNotErasedByHalfScalingAcrossFactories() {
        // 第 1 个时间段的区间是 19 * MIN_VALUE，因此真实的短影线阈值是 1.9 * MIN_VALUE，而 2 * MIN_VALUE
        // 的上影线则是
        // 并不简单。将 DoubleNum 中的影线减半；相反，将影线向上缩放以保持严格的排序，这样两个工厂就会达成一致。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addExtremeCandle(series, 0, 0, 19 * Double.MIN_VALUE, 0); // 索引 0：范围 19 * 最小值
            addExtremeCandle(series, 0, 0, 2 * Double.MIN_VALUE, 0); // 索引 1：上影 2 * 最小值
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

            assertFalse(support.isShortShadow(1, support.upperShadow()));
        }
    }

    @Test
    public void overflowedPriorAndCurrentBodiesStayStrictlyDecidableAcrossFactories() {
        // 先前的基线体部和评估后的体部都超出了原始范围。
        // 大小（1.5 * MAX 和 1.8 * MAX 在 DoubleNum 处趋于无穷大）；
        // 半比例比较仍然保持严格的排序性，因此两家工厂都同意，较大的物体是长的。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addExtremeCandle(series, 0.75 * Double.MAX_VALUE, -0.75 * Double.MAX_VALUE, 0.75 * Double.MAX_VALUE,
                    -0.75 * Double.MAX_VALUE); // 索引 0：之前的最高点 1.5 * 最大值
            addExtremeCandle(series, 0.9 * Double.MAX_VALUE, -0.9 * Double.MAX_VALUE, 0.9 * Double.MAX_VALUE,
                    -0.9 * Double.MAX_VALUE); // 索引 1：实体长度为 1.8 * Double.MAX_VALUE
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

            assertTrue(support.isLongBody(1));
        }
    }

    @Test
    public void overflowedPriorRangeKeepsShortShadowThresholdDecidableAcrossFactories() {
        // 第 1 期的历史范围翻倍至 2 * MAX，并出现溢出情况
        // DoubleNum；在恢复全尺度基线之前应用短影因子，可以使阈值保持有限（0.2 * MAX），因此 0.5 * MAX
        // 的影线会被拒绝，因为不构成短影，而无需与无限阈值进行比较。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addExtremeCandle(series, 0, 0, Double.MAX_VALUE, -Double.MAX_VALUE); // 索引 0：范围 2 * MAX
            addExtremeCandle(series, 0, 0, 0.5 * Double.MAX_VALUE, 0); // 指数 1：上影 0.5 * 最大值
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

            assertFalse(support.isShortShadow(1, support.upperShadow()));
        }
    }

    @Test
    public void subnormalBodyIsNotErasedByHalfScalingAcrossFactories() {
        // 先前的基线体部和评估后的体部都是最小的。
        // 正数值；将每个端点的数值减半后，结果会降至
        // DoubleNum，这将消除基线，并允许次正态体具有较长的长度。因此，原始的次正态数值被保留下来，所以在两种工厂中，严格的比较都不会失败。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addExtremeCandle(series, 0, Double.MIN_VALUE, Double.MIN_VALUE, 0); // index 0: 主体 MIN_VALUE
            addExtremeCandle(series, 0, Double.MIN_VALUE, Double.MIN_VALUE, 0); // 索引 1: 主体 MIN_VALUE
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

            assertFalse(support.isLongBody(1));
        }
    }

    @Test
    public void adjacentSubnormalBodiesStayStrictlyOrderedAcrossFactories() {
        // 评估后的体积极为之前基线体積的两倍，均低于正常水平。
        // 将之前的基线值减半后变为零，在 DoubleNum
        // 处，其半比例比较会将重复的部分合并到相同的最小正半幅度上，并错误地将其排除。原始比例比较则在两个工厂中保持严格的排序。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addExtremeCandle(series, 0, Double.MIN_VALUE, Double.MIN_VALUE, 0); // index 0: 主体 MIN_VALUE
            addExtremeCandle(series, 0, 2 * Double.MIN_VALUE, 2 * Double.MIN_VALUE, 0); // 索引 1：主体 2 * MIN_VALUE
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

            assertTrue(support.isLongBody(1));

            BarSeries reversed = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addExtremeCandle(reversed, 0, 2 * Double.MIN_VALUE, 2 * Double.MIN_VALUE, 0);
            addExtremeCandle(reversed, 0, Double.MIN_VALUE, Double.MIN_VALUE, 0);
            CandleThresholdSupport reversedSupport = new CandleThresholdSupport(reversed, 1);

            assertFalse(reversedSupport.isLongBody(1));
        }
    }

    @Test
    public void subnormalNearDifferenceStaysStrictlyOrderedAcrossFactories() {
        // 之前的窗口范围是 19 * MIN_VALUE，因此真实的接近阈值实际上是 1.9 * MIN_VALUE，而 2 * MIN_VALUE
        // 的差异并不算接近。将基线值减半后变为 10 * MIN_VALUE，而十分之一的因子乘积则回到 MIN_VALUE，在 DoubleNum
        // 中，差异被缩小到半规模，从而错误地将其视为接近。
        // 交叉相乘的原始比较保持了严格的排序。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addExtremeCandle(series, 0, 0, 19 * Double.MIN_VALUE, 0); // index 0: 范围 19 * MIN_VALUE
            addExtremeCandle(series, 0, 0, 0, 0); // 索引 1：平烛
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

            Num first = series.numFactory().numOf(2 * Double.MIN_VALUE);
            Num second = series.numFactory().zero();

            assertFalse(support.isNear(1, first, second));
        }
    }

    @Test
    public void subnormalDojiBodyStaysStrictlyOrderedAcrossFactories() {
        // 之前的窗口范围是 19 * MIN_VALUE，因此“十字星”的阈值应该是 1.9 * MIN_VALUE，而 2 * MIN_VALUE
        // 的实体并不属于“十字星”。半比例路径会将半截实体和因子乘积都合并到 DoubleNum 中的 MIN_VALUE
        // 中，从而错误地将该实体视为“十字星”。交叉相乘的原始比较保持了严格的排序。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addExtremeCandle(series, 0, 0, 19 * Double.MIN_VALUE, 0); // index 0: 范围 19 * MIN_VALUE
            addExtremeCandle(series, 0, 2 * Double.MIN_VALUE, 2 * Double.MIN_VALUE, 0); // 索引 1：主体 2 * MIN_VALUE
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

            assertFalse(support.isDoji(1));
        }
    }

    @Test
    public void subnormalShortBodyStaysStrictlyOrderedAcrossFactories() {
        // 之前的平均体为 5 * MIN_VALUE，因此短体阈值应为 2.5 * MIN_VALUE，而 2 * MIN_VALUE 的体则符合短体的标准。将 5
        // * MIN_VALUE 的基线减半后变为 2 * MIN_VALUE，在 DoubleNum
        // 中，其半比例阈值会落在减半后的体上，从而错误地将其判定为短体。原始比例比较则保持严格的排序。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addExtremeCandle(series, 0, 5 * Double.MIN_VALUE, 5 * Double.MIN_VALUE, 0); // 索引 0：实体长度 5 * MIN_VALUE
            addExtremeCandle(series, 0, 2 * Double.MIN_VALUE, 2 * Double.MIN_VALUE, 0); // 索引 1：主体 2 * MIN_VALUE
            CandleThresholdSupport support = new CandleThresholdSupport(series, 1);

            assertTrue(support.isShortBody(1));
        }
    }

    @Test
    public void nonFiniteSourcePriceDisqualifiesShortShadow() {
        // 一个最低价不是有限值的 K 线缺少数据：由此产生的下影线是负无穷，因此绝不可能被认定为短期走势，即使它“不大于”基线。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).build();
        addBars(series, 5, 10, 0, 0);
        series.addBar(new NonFiniteBar(series.getBar(series.getEndIndex()).getEndTime().minus(Duration.ofHours(12)),
                series.numFactory().numOf(1), series.numFactory().numOf(2),
                series.numFactory().numOf(Double.POSITIVE_INFINITY), series.numFactory().numOf(2)));
        CandleThresholdSupport support = new CandleThresholdSupport(series);

        assertFalse(support.isShortShadow(5, support.lowerShadow()));
    }

    @Test
    public void overflowedPriorRangeKeepsDojiDecidable() {
        // 前一个窗口包含一个溢出的范围（2 * MAX）；半比例源会保留每个操作数的可表示性，因此基线保持有限，而扁平的 K 线仍然符合“十字星”的定义。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).build();

        addBars(series, 4, 10, 0, 0); // 索引 0-3：实体 10，范围 10
        addExtremeCandle(series, -Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE);
        addBar(series, 0, 0, 0); // index 5: 平 K 线，实体长度 0，波动范围 0
        CandleThresholdSupport support = new CandleThresholdSupport(series);

        assertTrue(support.isDoji(5));
        assertTrue(support.isShortBody(5));
        assertFalse(support.isLongBody(5));
    }

    @Test
    public void overflowedPriorRangeKeepsDojiDecidableWithDecimalNum() {
        // DecimalNum 能够精确计算振幅；doji 分类必须与溢出的 DoubleNum 变体保持一致。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DecimalNumFactory.getInstance()).build();
        addBars(series, 4, 10, 0, 0); // 索引 0-3：实体 10，范围 10
        addExtremeCandle(series, -Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE);
        addBar(series, 0, 0, 0); // index 5: 平 K 线，实体长度 0，波动范围 0
        CandleThresholdSupport support = new CandleThresholdSupport(series);

        assertTrue(support.isDoji(5));
        assertTrue(support.isShortBody(5));
        assertFalse(support.isLongBody(5));
    }

    /**
     * 在给定确切价格的情况下添加一根 K 线，跳过基于影线的
     * {@link #addBar(BarSeries, double, double, double)} 辅助工具。
     */
    private static void addExtremeCandle(BarSeries series, double open, double close, double high, double low) {
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
    }

    @Test
    public void boundaryArithmeticDoesNotOverflowAtHighBeginIndex() {
        Bar bar = new TimeBarBuilder(DecimalNumFactory.getInstance()).timePeriod(Duration.ofDays(1))
                .endTime(Instant.EPOCH)
                .openPrice(1)
                .highPrice(2)
                .lowPrice(0.5)
                .closePrice(1)
                .volume(1)
                .build();
        BarSeries series = new BaseBarSeriesBuilder().withBars(List.of(bar))
                .withBeginIndex(Integer.MAX_VALUE - 2)
                .build();
        CandleThresholdSupport support = new CandleThresholdSupport(series);

        // beginIndex + averagePeriod 超出了整数运算的界限；该边界仍然位于该序列能够寻址的所有索引之外。
        assertFalse(support.isValid(Integer.MAX_VALUE - 1));
        assertFalse(support.isValid(Integer.MAX_VALUE));
    }

    @Test
    public void boundarySemanticsHoldWithDecimalNum() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DecimalNumFactory.getInstance()).build();
        addBars(series, 5, 10, 0, 0);
        addBar(series, 10, 0, 0); // body == 1.0 * 之前的平均 body：不持久
        addBar(series, 1, 0, 0); // body == 0.1 * 之前的平均范围：十字星
        CandleThresholdSupport support = new CandleThresholdSupport(series);

        assertFalse(support.isLongBody(5));
        assertTrue(support.isDoji(6));
    }

    @Test
    public void forSeriesInternsBySeriesAndPeriod() {
        BarSeries series = new MockBarSeriesBuilder().build();
        addBars(series, 6, 10, 0, 0);
        BarSeries otherSeries = new MockBarSeriesBuilder().build();
        addBars(otherSeries, 6, 10, 0, 0);

        assertSame(CandleThresholdSupport.forSeries(series, 5), CandleThresholdSupport.forSeries(series, 5));
        assertNotSame(CandleThresholdSupport.forSeries(series, 5), CandleThresholdSupport.forSeries(series, 7));
        assertNotSame(CandleThresholdSupport.forSeries(series, 5), CandleThresholdSupport.forSeries(otherSeries, 5));
    }

    @Test
    public void forSeriesStaysInternedAcrossManyPeriods() {
        BarSeries series = new MockBarSeriesBuilder().build();
        addBars(series, 6, 10, 0, 0);

        CandleThresholdSupport periodFive = CandleThresholdSupport.forSeries(series, 5);
        for (int period = 1; period <= 32; period++) {
            CandleThresholdSupport support = CandleThresholdSupport.forSeries(series, period);
            if (period == 5) {
                assertSame(periodFive, support);
            } else {
                assertNotSame(periodFive, support);
            }
        }
    }

    @Test
    public void collectedReferenceOfAnotherSeriesIsCleanedFromItsOwnerMap() {
        BarSeries first = new MockBarSeriesBuilder().build();
        BarSeries second = new MockBarSeriesBuilder().build();
        addBars(first, 6, 10, 0, 0);

        CandleThresholdSupport expected = CandleThresholdSupport.forSeries(first, 3);
        Map<Integer, WeakReference<CandleThresholdSupport>> firstPeriods = CandleThresholdSupport
                .internedPeriods(first);
        WeakReference<CandleThresholdSupport> stored = firstPeriods.get(3);
        assertSame(expected, stored.get());

        // 模拟对内部存储的支持收集过程，然后尝试在另一个系列中进行查找：排水操作必须清理所属映射中的条目，而不是在保留旧条目的情况下丢弃队列中的引用。
        stored.enqueue();
        CandleThresholdSupport.forSeries(second, 4);

        assertFalse(firstPeriods.containsKey(3));
    }

    @Test
    public void internedSupportSharesPrimitiveInstances() {
        BarSeries series = new MockBarSeriesBuilder().build();
        addBars(series, 5, 10, 3, 4);
        addBar(series, 8, 2, 1);
        CandleThresholdSupport support = CandleThresholdSupport.forSeries(series, 5);

        assertSame(support.bodyIndicator(), CandleThresholdSupport.forSeries(series, 5).bodyIndicator());
        assertSame(support.rangeIndicator(), CandleThresholdSupport.forSeries(series, 5).rangeIndicator());
        assertSame(support.upperShadow(), CandleThresholdSupport.forSeries(series, 5).upperShadow());
        assertSame(support.lowerShadow(), CandleThresholdSupport.forSeries(series, 5).lowerShadow());

        assertEquals(8d, support.bodyIndicator().getValue(5).doubleValue(), 1e-12);
        assertEquals(11d, support.rangeIndicator().getValue(5).doubleValue(), 1e-12);
        assertEquals(2d, support.upperShadow().getValue(5).doubleValue(), 1e-12);
        assertEquals(1d, support.lowerShadow().getValue(5).doubleValue(), 1e-12);
    }

    @Test
    public void forSeriesRejectsInvalidInput() {
        assertThrows(NullPointerException.class, () -> CandleThresholdSupport.forSeries(null, 5));
        assertThrows(IllegalArgumentException.class,
                () -> CandleThresholdSupport.forSeries(new MockBarSeriesBuilder().build(), 0));
    }

    @Test
    public void rejectsPeriodsWhoseWarmUpAdditionsOverflow() {
        BarSeries series = new MockBarSeriesBuilder().build();
        assertThrows(IllegalArgumentException.class, () -> CandleThresholdSupport.forSeries(series, Integer.MAX_VALUE));
        assertThrows(IllegalArgumentException.class,
                () -> CandleThresholdSupport.forSeries(series, Integer.MAX_VALUE - 1));
        assertThrows(IllegalArgumentException.class, () -> new CandleThresholdSupport(series, Integer.MAX_VALUE - 1));
    }

    @Test
    public void isNearReturnsFalseForNullOperand() {
        BarSeries series = series(8, 10, 0, 0);
        CandleThresholdSupport support = new CandleThresholdSupport(series);
        Indicator<Num> missing = new MockIndicator(series, 0, Collections.nCopies(8, null));

        assertFalse(support.isNear(5, missing, support.bodyIndicator()));
        assertFalse(support.isNear(5, support.bodyIndicator(), missing));
    }

    /**
     * 构建一个由五根 K 线组成的窗口，中间夹杂着一根评估 K 线，并将结果用默认的周期进行支撑处理。
     */
    private static CandleThresholdSupport support(double body, double upperShadow, double lowerShadow, double evalBody,
            double evalUpperShadow, double evalLowerShadow) {
        BarSeries series = new MockBarSeriesBuilder().build();
        addBars(series, 5, body, upperShadow, lowerShadow);
        addBar(series, evalBody, evalUpperShadow, evalLowerShadow);
        return new CandleThresholdSupport(series);
    }

    private static BarSeries series(int count, double body, double upperShadow, double lowerShadow) {
        BarSeries series = new MockBarSeriesBuilder().build();
        addBars(series, count, body, upperShadow, lowerShadow);
        return series;
    }

    private static void addBars(BarSeries series, int count, double body, double upperShadow, double lowerShadow) {
        for (int index = 0; index < count; index++) {
            addBar(series, body, upperShadow, lowerShadow);
        }
    }

    /**
     * 添加一个具有给定实体、上影线和下影线的 K 线：开盘价为 0，收盘价等于实体值，最高价/最低价由影线决定。
     */
    private static void addBar(BarSeries series, double body, double upperShadow, double lowerShadow) {
        final double close = body;
        final double open = 0;
        final double high = close + upperShadow;
        final double low = open - lowerShadow;
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
    }
}
