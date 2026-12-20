/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.serializationSeries;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.stableIndexes;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.helpers.BooleanTransformIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.NonFiniteBar;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class DojiIndicatorTest extends AbstractIndicatorTest<Indicator<Boolean>, Num> {

    public DojiIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void detectsDojiAtInclusiveBoundaryWithDefaults() {
        // 五个范围为 10 的 K 线基线，之前的平均范围为 10，因此
        // Doji 的阈值是 0.1 * 10 = 1.0。恰好等于 1.0 的情况即为 Doji。
        BarSeries series = dojiSeries(5, 1.0);
        DojiIndicator indicator = new DojiIndicator(series);

        assertFalse(indicator.getValue(4));
        assertTrue(indicator.getValue(5));
    }

    @Test
    public void rejectsBodyAboveThreshold() {
        BarSeries series = dojiSeries(5, 1.01);

        assertFalse(new DojiIndicator(series).getValue(5));
    }

    @Test
    public void boundaryIsInclusive() {
        assertTrue(new DojiIndicator(dojiSeries(5, 1.0)).getValue(5));
        assertFalse(new DojiIndicator(dojiSeries(5, 1.01)).getValue(5));
    }

    @Test
    public void customAveragePeriodShiftsWarmUpBoundary() {
        BarSeries series = dojiSeries(3, 1.0);
        DojiIndicator indicator = new DojiIndicator(series, 3, 0.1);
        assertEquals(3, indicator.getCountOfUnstableBars());

        assertFalse(indicator.getValue(2));
        assertTrue(indicator.getValue(3));
    }

    @Test
    public void customRangeFactorScalesThreshold() {
        assertTrue(new DojiIndicator(dojiSeries(5, 2.0), 5, 0.2).getValue(5));
        assertFalse(new DojiIndicator(dojiSeries(5, 2.01), 5, 0.2).getValue(5));
    }

    @Test
    public void customFactorKeepsCanonicalOrderingAcrossFactories() {
        // Prior 平均范围 7.677504280563276e258，乘以因子 0.1 后，阈值变为
        // 7.677504280563276e257。DoubleNum 将商数/0.1 四舍五入到最接近的 double 值，适用于两个候选值。
        // 通过商比较无法区分它们；规范的十进制重新检查将主体保持在比阈值高一个规范步的级别，而边界主体则保持一个包容性的十字星形态。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries boundarySeries = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addBar(boundarySeries, 0, 7.677504280563276e258, 0);
            addBar(boundarySeries, 7.677504280563276e257, 0, 0);

            BarSeries aboveSeries = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addBar(aboveSeries, 0, 7.677504280563276e258, 0);
            addBar(aboveSeries, 7.677504280563277e257, 0, 0);

            assertTrue(new DojiIndicator(boundarySeries, 1, 0.1).getValue(1));
            assertFalse(new DojiIndicator(aboveSeries, 1, 0.1).getValue(1));
        }
    }

    @Test
    public void zeroBodyAgainstZeroBaselineIsDoji() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 6; i++) {
            addBar(series, 0, 0, 0);
        }

        assertTrue(new DojiIndicator(series).getValue(5));
    }

    @Test
    public void negativePriorRangeDoesNotQualifyADojiAcrossFactories() {
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            Num zero = factory.zero();
            series.addBar(new NonFiniteBar(Instant.EPOCH, zero, zero, factory.numOf(2), zero));
            addBar(series, 0, 0, 0);

            assertFalse(new DojiIndicator(series, 1, 0.1).getValue(1));
        }
    }

    @Test
    public void signedZeroRangeFactorBehavesLikeZero() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 6; i++) {
            addBar(series, 0, 0, 0);
        }

        assertTrue(new DojiIndicator(series, 5, -0.0d).getValue(5));
    }

    @Test
    public void oversizedRangeFactorTreatsEveryFiniteBodyAsDoji() {
        // rangeFactor * averageRange 的溢出值超过了 DoubleNum 的阈值乘积
        // 正无穷；此时阈值变得无限制，因此任何有限的对象都符合条件。
        assertTrue(new DojiIndicator(dojiSeries(5, 2.0), 5, Double.MAX_VALUE).getValue(5));
    }

    @Test
    public void overflowedBodyQualifiesAgainstOverflowedThreshold() {
        // 五根范围-3 的基线 K 线给出了 3 的先验平均范围。最后一根 K 线的范围从 MAX_VALUE 到 MAX_VALUE 的两倍，因此其实体部分（2
        // * MAX）超过 DoubleNum，而阈值乘积（3 *
        // MAX）则向上溢出：从数学上讲，该实体部分位于阈值以下，因此必须将其视为有效形态，而不是被拒绝为非有效形态。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 3, 0, 0);
        }
        series.barBuilder()
                .openPrice(-Double.MAX_VALUE)
                .closePrice(Double.MAX_VALUE)
                .highPrice(Double.MAX_VALUE)
                .lowPrice(-Double.MAX_VALUE)
                .add();

        assertTrue(new DojiIndicator(series, 5, Double.MAX_VALUE).getValue(5));
    }

    @Test
    public void overflowedBodyExceedingOverflowedThresholdIsNotADoji() {
        // 一个范围-1.1 的基线 K 线，其之前的平均范围为 1.1。最后的 K 线范围从 MAX_VALUE 双倍到 MAX_VALUE
        // 双倍，因此其实体部分（2 * MAX）超过了溢出的阈值乘积（1.1 * MAX）：
        // 直接比较原始的数据可能会导致错误分类，因为缩放后的比较能够保留数据的顺序，拒绝低于 DoubleNum 的数据，并匹配 DecimalNum
        // 的精确计算结果。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(series, 1.1, 0, 0);
        series.barBuilder()
                .openPrice(-Double.MAX_VALUE)
                .closePrice(Double.MAX_VALUE)
                .highPrice(Double.MAX_VALUE)
                .lowPrice(-Double.MAX_VALUE)
                .add();

        assertFalse(new DojiIndicator(series, 1, Double.MAX_VALUE).getValue(1));
    }

    @Test
    public void unavailableBodyIsNotADojiEvenAgainstOverflowedThreshold() {
        // 如果某个实体因有限的操作数而溢出，那么这种情况可以被视为“溢出”。但是，如果某个实体因为输入确实无法获得而缺失，那么这种情况就不应被视为“doji”。
        DoubleNumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 3, 0, 0);
        }
        series.addBar(new NonFiniteBar(series.getBar(series.getEndIndex()).getEndTime().minus(Duration.ofHours(12)),
                doubleFactory.numOf(Double.NaN), doubleFactory.numOf(10), doubleFactory.numOf(0),
                doubleFactory.numOf(Double.NaN)));

        assertFalse(new DojiIndicator(series, 5, Double.MAX_VALUE).getValue(5));
    }

    @Test
    public void overflowingPriorAverageIsNotADoji() {
        // 五根基线 K 线，其区间 Double.MAX_VALUE 溢出
        // DoubleNum 除法前的 SMA 累积值；采用“先除后加”的方法，仍然可以得到一个有限的 MAX_VALUE
        // 平均值，因此正确的阈值（MAX_VALUE * 0.1）是一个有限值，而主体部分（MAX_VALUE / 2）则超过了这个阈值。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, Double.MAX_VALUE, 0, 0);
        }
        addBar(series, Double.MAX_VALUE / 2, 0, 0);

        assertFalse(new DojiIndicator(series, 5, 0.1).getValue(5));
    }

    @Test
    public void zeroBodyAgainstOverflowingRangeBaselineIsDoji() {
        // 五根基线 K 线，其区间 Double.MAX_VALUE 溢出
        // DoubleNumSMA 累积值趋于正无穷；先除后除的基准线仍会产生有限的 MAX_VALUE 平均值，因此零体最多为
        // MAX_VALUE*0.1，符合“doji”的定义。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 0, Double.MAX_VALUE, 0);
        }
        addBar(series, 0, 0, 0);

        assertTrue(new DojiIndicator(series, 5, 0.1).getValue(5));
    }

    @Test
    public void zeroBodyAgainstSumOverflowingRangeBaselineIsDoji() {
        // 三根基线 K 线的波动范围超过 Double.MAX_VALUE 的溢出值
        // 也是半比例求和（3 * 最大值 / 2 > 最大值）；增量 Welford
        // 重建后的平均值恰好为 MAX/2，因此双倍的平均值即为有限的 MAX_VALUE，而零体则符合“十字星”的形态。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 3; i++) {
            addBar(series, 0, Double.MAX_VALUE, 0);
        }
        addBar(series, 0, 0, 0);

        assertTrue(new DojiIndicator(series, 3, 0.1).getValue(3));
    }

    @Test
    public void overflowedRestoredThresholdQualifiesZeroBodyAsDoji() {
        // 一个从-MAX 到 MAX 的基线 K 线使得之前的均值范围本身溢出 DoubleNum，其恢复的满幅阈值也向上溢出。每个有限的K
        // 体都位于一个溢出的正阈值之下，因此零K 体必须符合条件，这与 DecimalNum 的精确算术结果一致。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            series.barBuilder()
                    .openPrice(-Double.MAX_VALUE)
                    .closePrice(Double.MAX_VALUE)
                    .highPrice(Double.MAX_VALUE)
                    .lowPrice(-Double.MAX_VALUE)
                    .add();
            addBar(series, 0, 0, 0);

            assertTrue(new DojiIndicator(series, 1, 1d).getValue(1));
        }
    }

    @Test
    public void overflowedBodyAndThresholdKeepTheirExactOrderingAcrossFactories() {
        // 基线范围是 2 * MAX，因子为 0.75，因此精确阈值变为 1.5 * MAX。候选体的大小是 1.8 * MAX。在恢复全刻度后，两种量级都会超出
        // DoubleNum，因此半刻度比较必须保持它们严格的顺序。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            series.barBuilder()
                    .openPrice(0)
                    .closePrice(0)
                    .highPrice(Double.MAX_VALUE)
                    .lowPrice(-Double.MAX_VALUE)
                    .add();
            double endpoint = Double.MAX_VALUE * 0.9d;
            series.barBuilder().openPrice(-endpoint).closePrice(endpoint).highPrice(endpoint).lowPrice(-endpoint).add();

            assertFalse(new DojiIndicator(series, 1, 0.75d).getValue(1));
        }
    }

    @Test
    public void zeroBodyAfterOverflowedRangeDilutedByWindowIsDoji() {
        // 一个三条横线的基线，其范围分别为[0, 0, 2 * MAX]。尽管极端范围超过了原始范围，但其有限均值仍为 2/3 * MAX。
        // 指标；半比例源确保所有操作数都能被表示，因此后续的零体 K 线会被保留而不是被拒绝。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(series, 0, 0, 0); // index 0: 零区间
        addBar(series, 0, 0, 0); // index 1: 零区间
        series.barBuilder()
                .openPrice(-Double.MAX_VALUE)
                .closePrice(Double.MAX_VALUE)
                .highPrice(Double.MAX_VALUE)
                .lowPrice(-Double.MAX_VALUE)
                .add(); // 索引 2：范围 2 * 最大值
        addBar(series, 0, 0, 0); // 索引 3：平顶十字星候选

        assertTrue(new DojiIndicator(series, 3, 0.1).getValue(3));
    }

    @Test
    public void zeroBodyAgainstTinyRangeBaselineIsDoji() {
        // 一个仅包含一根 K 线的基线，其范围几乎无法表示。在每一点对分后，两个有限端点分别位于正无穷位置，它们的差值在 DoubleNum 中变为
        // NaN。共享的有限刻度在零点处保持一个零体，因此符合任何因子的要求。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(series, 1e-308, 0, 0); // 索引 0：波动范围 1e-308
        series.barBuilder()
                .openPrice(Double.MAX_VALUE)
                .closePrice(Double.MAX_VALUE)
                .highPrice(Double.MAX_VALUE)
                .lowPrice(Double.MAX_VALUE)
                .add(); // index 1: 无有限缩放端点的零体形态

        assertTrue(new DojiIndicator(series, 1, 0.1).getValue(1));
    }

    @Test
    public void zeroRangeFactorOnlyQualifiesZeroBody() {
        // 零范围因子仅适用于完全没有大小的物体。在 DoubleNum
        // 条件下，以下的比例会使一个非零的次级物体与零相比显得微不足道，从而将其误分类为“十字星”状态。因此，原始物体的大小决定：一个 MIN_VALUE
        // 级别的物体被排除，一个零级别的物体则符合条件，而 DecimalNum 级别的比例则两者一致。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().openPrice(0).closePrice(0).highPrice(Double.MAX_VALUE / 2).lowPrice(0).add(); // 索引 0：
                                                                                                          // 基线范围最大值/2
        series.barBuilder().openPrice(0).closePrice(Double.MIN_VALUE).highPrice(Double.MAX_VALUE / 2).lowPrice(0).add(); // 索引
                                                                                                                         // 1:
                                                                                                                         // 低等体型
        series.barBuilder().openPrice(0).closePrice(0).highPrice(Double.MAX_VALUE / 2).lowPrice(0).add(); // 索引 2:
                                                                                                          // 零位

        DojiIndicator doji = new DojiIndicator(series, 1, 0d);

        assertFalse(doji.getValue(1));
        assertTrue(doji.getValue(2));
    }

    @Test
    public void zeroBodyAgainstOverflowedPriorRangeQualifiesAcrossFactories() {
        // 一个周期 1 的基线，其范围从-MAX 到 MAX，并且其幅度达到 2 * MAX
        // 并且超过了恢复的满幅平均值，在 DoubleNum
        // 中；旧的满幅检查直接拒绝了十字星现象。在恢复之前将因子应用于半幅平均值，可以使阈值保持有限，因此零体在这两个工厂中都具有资格。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            series.barBuilder()
                    .openPrice(-Double.MAX_VALUE)
                    .closePrice(Double.MAX_VALUE)
                    .highPrice(Double.MAX_VALUE)
                    .lowPrice(-Double.MAX_VALUE)
                    .add(); // 索引 0：范围 2 * MAX
            addBar(series, 0, 0, 0); // 索引 1：零体

            assertTrue(new DojiIndicator(series, 1, 0.1).getValue(1));
        }
    }

    @Test
    public void subnormalFactorKeepsBodyRatioStrictlyOrderedAcrossFactories() {
        // 第 1 个历史区间的阈值为 0.75，而因子是最小的正双精度数，因此真实的阈值为 0.75 * MIN_VALUE，而一个 MIN_VALUE
        // 的实体并不属于“十字星”状态。将实体值除以基线值即可得出结果。
        // 将低于正常比率的数值向下舍入到 DoubleNum 中的因子；
        // 首先将被除数缩放到正常范围内，这样可以保持严格的排序，从而使两个工厂能够达成一致。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addBar(series, 0, 0.75, 0); // index 0: 区间 0.75
            addBar(series, Double.MIN_VALUE, 0, 0); // 索引 1: 主体 MIN_VALUE

            assertFalse(new DojiIndicator(series, 1, Double.MIN_VALUE).getValue(1));
        }
    }

    @Test
    public void rejectsFiniteBodyAboveRangeRatioBoundaryAcrossFactories() {
        // 该数值是基线的 10%以上，且可以表示为一个双精度浮点数。其数值与范围的比值在 DoubleNum 条件下四舍五入为 0.1，而 DecimalNum
        // 则正确保持了严格的排序规则。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance(32))) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            series.barBuilder().openPrice(0).closePrice(0).highPrice(1.3734820289392433E48).lowPrice(0).add();
            series.barBuilder()
                    .openPrice(1.3734820289392434E47)
                    .closePrice(0)
                    .highPrice(1.3734820289392434E47)
                    .lowPrice(0)
                    .add();

            assertFalse(new DojiIndicator(series, 1, 0.1).getValue(1));
        }
    }

    @Test
    public void rejectsFiniteBodyAboveOneTenthBoundaryAcrossFactories() {
        // 精确的十进制实体仅略高于前一范围的一十分之一。
        // DoubleNum 的 quotient 向下取整到边界，而 DecimalNum 则保持严格的排序。
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance(34))) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            Num priorRange = factory.numOf("7.677504280563276e258");
            Num currentBody = factory.numOf("7.677504280563277e257");
            series.barBuilder()
                    .openPrice(factory.zero())
                    .closePrice(factory.zero())
                    .highPrice(priorRange)
                    .lowPrice(factory.zero())
                    .add();
            series.barBuilder()
                    .openPrice(currentBody)
                    .closePrice(factory.zero())
                    .highPrice(currentBody)
                    .lowPrice(factory.zero())
                    .add();

            assertFalse(new DojiIndicator(series, 1, 0.1).getValue(1));
        }
    }

    @Test
    public void rawSubnormalRangeBaselinePreservesInclusiveOrderingAcrossFactories() {
        for (NumFactory factory : List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance())) {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).build();
            addBar(series, 0, 3 * Double.MIN_VALUE, 0); // 索引 0：范围 3 * MIN_VALUE
            addBar(series, 4 * Double.MIN_VALUE, 0, 0); // index 1: 体块 4 * MIN_VALUE

            assertFalse(new DojiIndicator(series, 1, 1).getValue(1));
        }
    }

    @Test
    public void rejectsInvalidParameters() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();

        assertThrows(IllegalArgumentException.class, () -> new DojiIndicator(series, 0, 0.1));
        // 边界重新检查会遍历整个窗口，因此它是有界的。
        assertThrows(IllegalArgumentException.class,
                () -> new DojiIndicator(series, CandleThresholdSupport.MAX_AVERAGE_PERIOD + 1, 0.1));
        new DojiIndicator(series, CandleThresholdSupport.MAX_AVERAGE_PERIOD, 0.1);
        assertThrows(IllegalArgumentException.class, () -> new DojiIndicator(series, 5, -0.1));
        assertThrows(IllegalArgumentException.class, () -> new DojiIndicator(series, 5, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new DojiIndicator(series, 5, Double.POSITIVE_INFINITY));
    }

    @Test
    public void nonFiniteBodyIsNotADoji() {
        DoubleNumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 10, 0, 0);
        }
        series.addBar(new NonFiniteBar(series.getBar(series.getEndIndex()).getEndTime().minus(Duration.ofHours(12)),
                doubleFactory.numOf(Double.NaN), doubleFactory.numOf(10), doubleFactory.numOf(0),
                doubleFactory.numOf(Double.NaN)));

        assertFalse(new DojiIndicator(series).getValue(5));
    }

    @Test
    public void contextBeforeBaselineWindowDoesNotChangeResult() {
        // 在索引 6 出现的 3 周期 K 线形态中，基期窗口为[3, 5]，因此索引 3 之前的 K 线不应影响结果。
        BarSeries control = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 3; i++) {
            addBar(control, 10, 0, 0);
        }
        for (int i = 0; i < 3; i++) {
            addBar(control, 10, 0, 0);
        }
        addBar(control, 1.0, 0, 0);

        BarSeries varied = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        addBar(varied, 50, 10, 10);
        addBar(varied, 2, 4, 22);
        addBar(varied, 99, 2, 9);
        for (int i = 0; i < 3; i++) {
            addBar(varied, 10, 0, 0);
        }
        addBar(varied, 1.0, 0, 0);

        DojiIndicator controlIndicator = new DojiIndicator(control, 3, 0.1);
        DojiIndicator variedIndicator = new DojiIndicator(varied, 3, 0.1);

        assertTrue(controlIndicator.getValue(6));
        assertTrue(variedIndicator.getValue(6));
    }

    @Test
    public void rollingSeriesWithNonzeroBeginIndex() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 10; i++) {
            addBar(series, 10, 0, 0);
        }
        for (int i = 0; i < 5; i++) {
            addBar(series, 10, 0, 0);
        }
        addBar(series, 1.0, 0, 0);
        for (int i = 0; i < 4; i++) {
            addBar(series, 10, 0, 0);
        }
        series.setMaximumBarCount(10);

        DojiIndicator indicator = new DojiIndicator(series);

        assertEquals(10, series.getBeginIndex());
        assertFalse(indicator.getValue(14));
        assertTrue(indicator.getValue(15));
    }

    @Test
    public void dependentCacheInvalidatesWhenHeadAdvanceLeavesBaseline() {
        // 当窗口起点前移其基线窗口后，缓存的依赖指标必须显示出错误的模式，即使其自身的缓存记录在淘汰后仍然保留。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 5; i++) {
            addBar(series, 10, 0, 0);
        }
        addBar(series, 1.0, 0, 0); // 索引 5：十字星出现在包含边界处
        DojiIndicator indicator = new DojiIndicator(series);
        BooleanTransformIndicator<Boolean> dependent = new BooleanTransformIndicator<>(indicator, value -> value);

        assertTrue(indicator.getValue(5));
        assertTrue(dependent.getValue(5));

        // 将头部滑过索引 5 的[0, 4]基线窗口。
        series.setMaximumBarCount(5);
        assertEquals(1, series.getBeginIndex());

        assertFalse(indicator.getValue(5));
        assertFalse(dependent.getValue(5));
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        return List.of(serializationFixture(series, new DojiIndicator(series), stableIndexes(series)),
                serializationFixture(series, new DojiIndicator(series, 5, 0.1), stableIndexes(series)));
    }

    /**
     * 构建 {@code averagePeriod} 范围-10 的基线 K 线，随后是一个具有给定实体的 K 线。
     */
    private BarSeries dojiSeries(int averagePeriod, double body) {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < averagePeriod; i++) {
            addBar(series, 10, 0, 0);
        }
        addBar(series, body, 0, 0);
        return series;
    }

    private void addBar(BarSeries series, double body, double upperShadow, double lowerShadow) {
        final double open = 0;
        final double close = body;
        final double high = close + upperShadow;
        final double low = open - lowerShadow;
        series.barBuilder().openPrice(open).closePrice(close).highPrice(high).lowPrice(low).add();
    }
}
