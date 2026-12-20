/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.serializationSeries;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.stableIndexes;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.Bar;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.bars.TimeBarBuilder;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.LogReturnIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class EwmaVarianceIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private BarSeries data;
    private EwmaVarianceIndicator ewmaVariance;

    public EwmaVarianceIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @BeforeEach
    public void setUp() {
        data = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        ewmaVariance = new EwmaVarianceIndicator(new MockIndicator(data, 0, numOf(1), numOf(2), numOf(3), numOf(4)), 3,
                0.5);
    }

    @Test
    public void emptyMomentReadsDoNotPoisonLaterInitialization() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        EwmaVarianceIndicator actual = new EwmaVarianceIndicator(series, 2, 0.5);
        for (int index : new int[] { 0, series.getEndIndex() }) {
            assertTrue(actual.getValue(index).isNaN());
            assertTrue(actual.getMeanIndicator().getValue(index).isNaN());
        }
        series.barBuilder().closePrice(2).add();
        assertTrue(actual.getValue(0).isNaN());
        series.barBuilder().closePrice(4).add();
        assertNumEquals(3, actual.getMeanIndicator().getValue(1));
        assertNumEquals(1, actual.getValue(1));
        series.barBuilder().closePrice(6).add();
        assertNumEquals(4.5, actual.getMeanIndicator().getValue(2));
        assertNumEquals(5, actual.getValue(2));
    }

    @Test
    public void continuedMomentsMatchUnboundedHistoryInEitherAccessOrder() {
        BarSeries bounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        bounded.setMaximumBarCount(3);
        EwmaVarianceIndicator actual = new EwmaVarianceIndicator(bounded, 2, 0.5);
        EwmaVarianceIndicator expected = new EwmaVarianceIndicator(unbounded, 2, 0.5);
        Indicator<Num> sharedMean = actual.getMeanIndicator();
        for (int index = 0; index < 12; index++) {
            int close = 10 + index * 7 % 5;
            bounded.barBuilder().closePrice(close).add();
            unbounded.barBuilder().closePrice(close).add();
            if (index % 2 == 0) {
                assertNumEquals(expected.getMeanIndicator().getValue(index), sharedMean.getValue(index));
            }
            assertNumEquals(expected.getValue(index), actual.getValue(index));
            assertNumEquals(expected.getMeanIndicator().getValue(index), sharedMean.getValue(index));
            assertTrue(sharedMean == actual.getMeanIndicator(), "head eviction must not replace the shared estimator");
            if (index > 0) {
                assertNumEquals(expected.getValue(index - 1), actual.getValue(index - 1));
            }
        }
    }

    @Test
    public void oneBarWindowContinuesPairedMomentsAcrossTerminalEdits() {
        BarSeries bounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        bounded.setMaximumBarCount(1);
        EwmaVarianceIndicator actual = new EwmaVarianceIndicator(bounded, 1, 0.5);
        EwmaVarianceIndicator expected = new EwmaVarianceIndicator(unbounded, 1, 0.5);
        for (int index = 0; index < 8; index++) {
            int close = 100 + index * 7 % 19;
            bounded.barBuilder().closePrice(close).add();
            unbounded.barBuilder().closePrice(close).add();
            assertNumEquals(expected.getValue(index), actual.getValue(index));
            assertNumEquals(expected.getMeanIndicator().getValue(index), actual.getMeanIndicator().getValue(index));
            bounded.getLastBar().addPrice(numOf(close + 2));
            unbounded.getLastBar().addPrice(numOf(close + 2));
            assertNumEquals(expected.getValue(index), actual.getValue(index));
            assertNumEquals(expected.getMeanIndicator().getValue(index), actual.getMeanIndicator().getValue(index));
            assertNumEquals(actual.getValue(index), actual.getValue(-1));
        }
    }

    @Test
    public void meanOnlyReadsAdvanceBothMomentsBeforeHistoryIsEvicted() {
        BarSeries bounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        bounded.setMaximumBarCount(1);
        EwmaVarianceIndicator actual = new EwmaVarianceIndicator(bounded, 1, 0.5);
        EwmaVarianceIndicator expected = new EwmaVarianceIndicator(unbounded, 1, 0.5);
        Indicator<Num> mean = actual.getMeanIndicator();
        for (int index = 0; index < 4; index++) {
            int close = 100 + index * 7;
            bounded.barBuilder().closePrice(close).add();
            unbounded.barBuilder().closePrice(close).add();
            expected.getValue(index);
            assertNumEquals(expected.getMeanIndicator().getValue(index), mean.getValue(index));
        }
        assertNumEquals(expected.getValue(3), actual.getValue(3));
        bounded.getLastBar().addPrice(numOf(127));
        unbounded.getLastBar().addPrice(numOf(127));
        assertNumEquals(expected.getMeanIndicator().getValue(3), mean.getValue(3));
        assertNumEquals(expected.getValue(3), actual.getValue(3));
    }

    @Test
    public void capacityOnlyPruningRetainsMomentsForAnEditedRetainedBar() {
        BarSeries bounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        EwmaVarianceIndicator actual = new EwmaVarianceIndicator(bounded, 1, 0.5);
        EwmaVarianceIndicator expected = new EwmaVarianceIndicator(unbounded, 1, 0.5);
        for (int close : new int[] { 100, 107, 102, 116 }) {
            bounded.barBuilder().closePrice(close).add();
            unbounded.barBuilder().closePrice(close).add();
            assertNumEquals(expected.getValue(bounded.getEndIndex()), actual.getValue(bounded.getEndIndex()));
        }
        bounded.setMaximumBarCount(1);
        assertNumEquals(expected.getValue(3), actual.getValue(3));
        bounded.getLastBar().addPrice(numOf(119));
        unbounded.getLastBar().addPrice(numOf(119));
        assertNumEquals(expected.getValue(3), actual.getValue(3));
        assertNumEquals(expected.getMeanIndicator().getValue(3), actual.getMeanIndicator().getValue(3));
    }

    @Test
    public void incompleteSeedStaysUnstableUntilTheWholeWindowIsRetained() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.setMaximumBarCount(1);
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(series, 2, 0.5);
        for (int close : new int[] { 1, 3, 5 }) {
            series.barBuilder().closePrice(close).add();
            int index = series.getEndIndex();
            assertTrue(variance.getValue(index).isNaN());
            assertTrue(variance.getMeanIndicator().getValue(index).isNaN());
        }
        series.setMaximumBarCount(2);
        series.barBuilder().closePrice(7).add();
        assertNumEquals(6, variance.getMeanIndicator().getValue(3));
        assertNumEquals(1, variance.getValue(3));
    }

    @Test
    public void seedWindowAlsoRetainsTheSourceLookback() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100).build();
        series.setMaximumBarCount(2);
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(new LogReturnIndicator(series), 2, 0.5);
        assertTrue(variance.getValue(0).isNaN());
        series.barBuilder().closePrice(110).add();
        assertTrue(variance.getValue(1).isNaN());
        series.barBuilder().closePrice(121).add();
        assertTrue(variance.getValue(2).isNaN());
        assertTrue(variance.getMeanIndicator().getValue(2).isNaN());
        series.setMaximumBarCount(3);
        series.barBuilder().closePrice(133.1).add();
        assertNumEquals(numOf(Math.log(1.1)), variance.getMeanIndicator().getValue(3), 1e-12);
        assertNumEquals(numOf(0), variance.getValue(3), 1e-12);
    }

    @Test
    public void seedsWithRollingPopulationVarianceAfterWarmUp() {
        assertTrue(ewmaVariance.getValue(0).isNaN());
        assertTrue(ewmaVariance.getValue(1).isNaN());
        // [1, 2, 3] 的群体方差 = 2/3
        assertNumEquals(2.0 / 3.0, ewmaVariance.getValue(2));
    }

    @Test
    public void appliesDecayAfterSeed() {
        // sigma^2_3 = 0.5 * (2/3) + 0.5 * (4 - 2)^2 = 7/3。
        assertNumEquals(7.0 / 3.0, ewmaVariance.getValue(3));
    }

    @Test
    public void rejectsBarCountThatOverflowsUnstableCount() {
        // getCountOfUnstableBars() 添加 barCount - 1 到源文件的不稳定栏中
        // 以整数算术进行计数；拒绝那些会导致溢出的组合。
        Indicator<Num> unstable = new MockIndicator(data, 2, numOf(1), numOf(2), numOf(3));

        assertThrows(IllegalArgumentException.class,
                () -> new EwmaVarianceIndicator(unstable, Integer.MAX_VALUE, 0.94));
    }

    @Test
    public void rejectsDecayFactorOutsideOpenUnitInterval() {
        ClosePriceIndicator close = new ClosePriceIndicator(data);

        assertThrows(IllegalArgumentException.class, () -> new EwmaVarianceIndicator(close, 3, 0));
        assertThrows(IllegalArgumentException.class, () -> new EwmaVarianceIndicator(close, 3, 1));
        assertThrows(IllegalArgumentException.class, () -> new EwmaVarianceIndicator(close, 3, Double.NaN));
    }

    @Test
    public void nonFiniteBarReseedsOnceGapLeavesSeedWindow() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5, 6, 7).build();
        EwmaVarianceIndicator gapped = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(1), numOf(2), numOf(3), NaN.NaN, numOf(4), numOf(5), numOf(6)), 3,
                0.5);

        assertTrue(gapped.getValue(3).isNaN());
        assertTrue(gapped.getValue(4).isNaN());
        // 差距已经离开种子窗口：[4, 5, 6]的群体方差为 2/3。
        assertNumEquals(2.0 / 3.0, gapped.getValue(6));
    }

    @Test
    public void propagatesSourceUnstableBars() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5).build();
        EwmaVarianceIndicator unstable = new EwmaVarianceIndicator(
                new MockIndicator(series, 2, numOf(1), numOf(2), numOf(3), numOf(4), numOf(5)), 3, 0.5);

        assertEquals(4, unstable.getCountOfUnstableBars());
        assertTrue(unstable.getValue(3).isNaN());
    }

    @Test
    public void supportsControlLimitComposition() {
        Num controlLimit = NumericIndicator.of(ewmaVariance).sqrt().multipliedBy(2).getValue(3);

        assertNumEquals(Math.sqrt(7.0 / 3.0) * 2, controlLimit);
    }

    @Test
    public void rejectsInvalidParameters() {
        MockIndicator source = new MockIndicator(data, 0, numOf(1), numOf(2), numOf(3), numOf(4));

        assertThrows(IllegalArgumentException.class, () -> new EwmaVarianceIndicator(source, 0, 0.5));
        assertThrows(IllegalArgumentException.class, () -> new EwmaVarianceIndicator(source, 3, 0));
        assertThrows(IllegalArgumentException.class, () -> new EwmaVarianceIndicator(source, 3, 1.5));
        assertThrows(IllegalArgumentException.class, () -> new EwmaVarianceIndicator(source, 3, Double.NaN));
    }

    @Test
    public void extremeRegimeChangeYieldsNaNInsteadOfInfinity() {
        // 跳跃到 2e154 个方格会导致约 2e154 的偏差：DoubleNum 的溢出使得平方偏差无限增大，因此必须得到 NaN（重新播种）
        // 下一个有限的 K 线); DecimalNum 的值完全准确。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(-100, -100, -100, 2e154)
                .build();
        EwmaVarianceIndicator extreme = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(-100), numOf(-100), numOf(-100), numOf(2e154)), 3, 0.5);

        Num variance = extreme.getValue(3);
        if (numFactory instanceof DoubleNumFactory) {
            assertTrue(variance.isNaN());
        } else {
            assertTrue(Num.isFinite(variance));
            assertTrue(variance.isPositive());
        }
    }

    @Test
    public void nonFiniteFirstBarDoesNotSeedZeroVariance() {
        // 当 barCount = 1 时，种子窗口仅包含第一根 K 线：a
        // 非有限锚点不得发布稳定的零方差。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1).build();
        EwmaVarianceIndicator singleBar = new EwmaVarianceIndicator(new MockIndicator(series, 0, NaN.NaN), 1, 0.5);

        assertTrue(singleBar.getValue(0).isNaN());
    }

    @Test
    public void seedsVarianceConsistentlyWithRoundedWeights() {
        // 补码是通过精确的 BigDecimal 与 1 的差值来推导的，而衰减则源自此，这与 CusumIndicator 的尺度衰减转换方式一致：在
        // DecimalNum 的精度下，0.9999 及其补码分别四舍五入到 1 和 0.0001，通过将补码表示为 1()-衰减，就可以将其简化为
        // 零。
        NumFactory rounded = DecimalNumFactory.getInstance(1);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(rounded).withData(1, 2).build();
        EwmaVarianceIndicator roundedWeights = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, rounded.numOf(1), rounded.numOf(2)), 1, 0.9999);

        // sigma^2_1 = 0.9999 * 0 + 0.0001 * (2 - 1)^2 = 0.0001。
        assertNumEquals(rounded.numOf(0.0001), roundedWeights.getValue(1));
    }

    @Test
    public void reseedsOnlyFromFiniteSeedVariance() {
        // 一个非有限 K 线使递归的两条分支都崩溃：EWMA 均值变为 NaN，方差也是如此。指标随后回落到滚动窗口方差的起始值，而一个非有限起始值（窗口仍然包含
        // NaN 根 K 线）必须显示 NaN，而不是泄露一个非有限或过时的数值。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 1, 1, 1, 1).build();
        EwmaVarianceIndicator collapsed = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(1), numOf(1), NaN.NaN, numOf(1), numOf(1)), 3, 0.5);

        Num reseeded = collapsed.getValue(4);
        assertTrue(reseeded.isNaN());
    }

    @Test
    public void seedsInitialWindowWithoutSquaringOverflow() {
        // 种子窗口[0, 2e154, 0]的群体方差为 8e308/9，这是可以表示的。但是，简单的平方和运算会将 2e154 到 4e308
        // 之间的数值平方后相加，导致 DoubleNum
        // 位置出现溢出，使得该位置的值不再是有限值。使用经过缩放的平方偏差进行补偿后，得到的平均值应该能够表示出有限的群体方差。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(0, 2e154, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(0), numOf(2e154), numOf(0)), 3, 0.5);

        Num value = variance.getValue(2);

        assertTrue(Num.isFinite(value));
        assertTrue(value.isPositive());
        assertNumEquals(numOf(8.888888888888889e307), value, 8.888888888888889e307 * 1e-9);
    }

    @Test
    public void meanAndVarianceShareTheExactDecimalComplement() {
        // EWMA 指标在原始双精度类型中计算其补数，因此当衰减率为 Math.nextDown(1d)时，其平均权重（约 1.110223e-16）会有所不同
        // 从精确的十进制补数 1e-16 开始，适用方差规则；
        // 共享的均值递归必须应用相同的权重，以确保估计器的两条路径在接近 1 的衰减下保持一致。
        NumFactory decimal = DecimalNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(decimal).withData(1, 2).build();
        EwmaVarianceIndicator shared = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, decimal.numOf(1), decimal.numOf(2)), 1, Math.nextDown(1d));

        // mean_1 = 1 + 1e-16 * (2 - 1); sigma^2_1 = 1e-16 * (2 - 1)^2。
        assertNumEquals("1.0000000000000001", shared.getMeanIndicator().getValue(1));
        assertNumEquals("1E-16", shared.getValue(1));
    }

    @Test
    public void minimumPositiveDecayRetainsPreviousSharedMeanWeight() {
        // 对于 Double.MIN_VALUE，1 - decay 舍入后精确等于 1。从这种四舍五入的补码中得出第一个权重会消除正的衰减，并将这个平均值更新为
        // 0，而不是接近 4.94e-16 的可表示残差。
        NumFactory doubleFactory = DoubleNumFactory.getInstance();
        Num maximum = doubleFactory.numOf(1e308);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).withData(1e308, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, maximum, doubleFactory.zero()), 1, Double.MIN_VALUE);
        Indicator<Num> sharedMean = variance.getMeanIndicator();

        assertNumEquals(maximum, sharedMean.getValue(0), 0);
        Num updatedMean = sharedMean.getValue(1);
        assertTrue(Num.isFinite(updatedMean));
        assertTrue(updatedMean.isPositive());
        assertNumEquals(doubleFactory.numOf(1e308 * Double.MIN_VALUE), updatedMean, 0);
    }

    @Test
    public void seedWindowOfMaximumBarsPublishesFiniteZeroVariance() {
        // 三个双倍 MAX_VALUE 条：每个缩放后的商都是有限的，但简单的窗口求和会将均值舍入到 MAX
        // 之外，而由此产生的偏差的平方则是一个非有限的值，尽管真实的总体方差为零。经过补偿后的均值及其精确的溢出恢复能够再现原始均值，因此原始均值能够反映真实值。
        // 有限零方差和共享均值能够精确再现 K 线值（以 Num 等式形式声明，因为 Double.MAX_VALUE 的 DecimalNum
        // 表示超出了双精度数的范围，而其 doubleValue()函数会导致溢出）。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE)
                .build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(new MockIndicator(series, 0, numOf(Double.MAX_VALUE),
                numOf(Double.MAX_VALUE), numOf(Double.MAX_VALUE), numOf(Double.MAX_VALUE)), 3, 0.5);

        Num seed = variance.getValue(2);
        assertTrue(Num.isFinite(seed));
        assertNumEquals(numOf(0), seed, 0);
        assertTrue(Num.isFinite(variance.getValue(3)));
        assertNumEquals(numOf(0), variance.getValue(3), 0);
        assertNumEquals(numOf(Double.MAX_VALUE), variance.getMeanIndicator().getValue(2));
    }

    @Test
    public void seedMeanPreservesSmallResidualAfterOppositeSignOverflow() {
        // 经过补偿的 DoubleNum 和溢出在四个极端值相互抵消之前发生。将每一项乘以 MAX_VALUE 可以避免这种溢出，但会将剩余的 1e-100
        // 舍入为零。精确的回退求和必须至少一次缩小整个种子均值，因此共享的 EWMA 状态从 2e-101 开始。
        NumFactory doubleFactory = DoubleNumFactory.getInstance();
        Num maximum = doubleFactory.numOf(Double.MAX_VALUE);
        Num residual = doubleFactory.numOf(1e-100);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory)
                .withData(Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, 1e-100)
                .build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, maximum, maximum, maximum.negate(), maximum.negate(), residual), 5, 0.5);
        Indicator<Num> sharedMean = variance.getMeanIndicator();

        assertTrue(sharedMean.getValue(3).isNaN());
        assertNumEquals(doubleFactory.numOf(2e-101), sharedMean.getValue(4), 0);
    }

    @Test
    public void seedWindowOfSubnormalBarsPublishesPopulationVarianceInsteadOfZero() {
        // 种子窗口[0, 2^-536]的总体方差为 2^-1074（Double.MIN_VALUE），但每次对偏差进行除以 2 的操作后，偏差变为
        // 2^-538，乘积四舍五入后为零，从而消除了种子窗口的影响。共享比例的积累方式使得每个贡献值都能得到表示，并且总体方差被降低到亚正常水平。
        double subnormalBar = Math.scalb(1.0, -536);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(0, subnormalBar).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(0), numOf(subnormalBar)), 2, 0.5);

        Num value = variance.getValue(1);

        assertTrue(Num.isFinite(value));
        assertTrue(value.isPositive());
        assertNumEquals(numOf(Double.MIN_VALUE), value, 0);
    }

    @Test
    public void seedWindowOfLargeCenteredBarsPublishesFiniteVarianceInsteadOfOverflowing() {
        // 种子窗口[0, 2.8e154, 0]的总体方差为 2d^2/3
        // d = 2.8e154/3（约 1.74e308），但将最大的数值取平方后居中处理
        // 偏差（2d/3，约 1.87e154）在窗口平均值能够将其缩小之前就超过了
        // DoubleNum。将两个比例因子之间的归一化求和，可以使每个中间值都保持有限，并显示出可表示的方差。
        double largeBar = 2.8e154;
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(0, largeBar, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(0), numOf(largeBar), numOf(0)), 3, 0.5);

        Num value = variance.getValue(2);

        assertTrue(Num.isFinite(value));
        assertTrue(value.isPositive());
        double expected = 1.7422222222222222e308;
        assertTrue(Math.abs(value.doubleValue() - expected) / expected < 1e-9);
    }

    @Test
    public void oppositeSignExtremesKeepPublishedMeanFinite() {
        // 连续有限的 K 线，具有相反的极端符号，在合并之前会溢出
        // 在 DoubleNum 下的原始差异（1e308 - (-1e308）= 无穷大），但是
        // EWMA 更新是两个有限值的凸组合：
        // 每个操作数的权重在合并之前保持，从而保留第二个平均值
        // 0.9 * (-1e308) + 0.1 * 1e308 = -8e307，而不是无穷大。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(-1e308, 1e308).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(-1e308), numOf(1e308)), 1, 0.9);

        Num mean = variance.getMeanIndicator().getValue(1);

        assertTrue(Num.isFinite(mean));
        assertTrue(Math.abs(mean.doubleValue() - -8e307) / 8e307 < 1e-9);
    }

    @Test
    public void sharedMeanKeepsConstantSubnormalSource() {
        // 一个常量 Double。MIN_VALUE 的源代码中必须保持共享的平均值在 MIN_VALUE 处：在衰减率为 0.5
        // 时，两个凸运算结果（previousMean * 衰减率和当前值 * (1 - 衰减率)）都接近于零，尽管它们的总和可以表示为可表示的
        // MIN_VALUE。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(Double.MIN_VALUE, Double.MIN_VALUE, Double.MIN_VALUE)
                .build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(Double.MIN_VALUE), numOf(Double.MIN_VALUE), numOf(Double.MIN_VALUE)),
                1, 0.5);

        assertNumEquals(numOf(Double.MIN_VALUE), variance.getMeanIndicator().getValue(2));
    }

    @Test
    public void subnormalVarianceSumCombinesBeforeRounding() {
        // barCount 1，衰减 0.5，来源为[0, a, a/2 + b]，带有
        // a = 根号 2 * MIN_VALUE，b = 根号 MIN_VALUE：索引 1 发布
        // 方差 MIN_VALUE 和索引 2 的偏差基本为b，因此精确的更新值为 0.5 * MIN_VALUE + 0.5 * b^2，即
        // MIN_VALUE；而每个乘积（previousVariance * 0.5 和b * (b *
        // 0.5)）在双精度计算中四舍五入后为零。精确的二进制组合必须进行一次四舍五入。
        double a = Math.sqrt(2 * Double.MIN_VALUE);
        double b = Math.sqrt(Double.MIN_VALUE);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(0, a, a / 2 + b).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(0), numOf(a), numOf(a / 2 + b)), 1, 0.5);

        Num value = variance.getValue(2);

        if (numFactory instanceof DoubleNumFactory) {
            assertNumEquals(numOf(Double.MIN_VALUE), value);
        } else {
            // DecimalNum 能够保持两种贡献的完全精确性，并且从不出现错误。
            // 崩溃；只有积极性和幅度限制才有意义。
            assertTrue(Num.isFinite(value));
            assertTrue(value.isPositive());
            assertTrue(value.isLessThanOrEqual(numOf(2 * Double.MIN_VALUE)));
        }
    }

    @Test
    public void increasingSubnormalSourceKeepsMeanGrowing() {
        // previousMean MIN_VALUE 结合当前值 2 * MIN_VALUE，在衰减率为 0.5 的情况下，平均值精确为 1.5 *
        // MIN_VALUE，四舍五入后为 2 * MIN_VALUE。差异形式在 MIN_VALUE 处停滞（加权半最小量下溢），而双重凸回归则返回
        // MIN_VALUE（两个乘积都向下取整），因此公布的平均值永远不会增长。确切的……
        // 二进制组合必须四舍五入到 2 * MIN_VALUE。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(Double.MIN_VALUE, 2 * Double.MIN_VALUE)
                .build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(Double.MIN_VALUE), numOf(2 * Double.MIN_VALUE)), 1, 0.5);

        Num mean = variance.getMeanIndicator().getValue(1);

        if (numFactory instanceof DoubleNumFactory) {
            assertNumEquals(numOf(2 * Double.MIN_VALUE), mean);
        } else {
            // DecimalNum 保持精确的凸均值 1.5 * MIN_VALUE 不变
            // 从未停滞；只有增长和积极态度才具有意义。
            assertTrue(Num.isFinite(mean));
            assertTrue(mean.isPositive());
            assertTrue(mean.isGreaterThan(numOf(Double.MIN_VALUE)));
        }
    }

    @Test
    public void floatSubnormalMeanRoundsOnTheFloatGrid() {
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        Num minimum = floatFactory.numOf(Float.MIN_VALUE);
        Num twiceMinimum = minimum.multipliedBy(floatFactory.two());
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory).withData(0, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(new MockIndicator(series, 0, minimum, twiceMinimum),
                1, 0.5);

        assertNumEquals(twiceMinimum, variance.getMeanIndicator().getValue(1));
    }

    @Test
    public void minimumNormalBoundaryRoundsOnceOnTheFloatGrid() {
        // 快速方差递归运算结果会舍入到浮点数 MIN_NORMAL，但精确加权求和运算则会舍入到最大的次正规浮点数。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        float first = Float.intBitsToFloat(541355142);
        float second = Float.intBitsToFloat(542526778);
        Num firstValue = floatFactory.numOf(first);
        Num secondValue = floatFactory.numOf(second);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory).withData(0, 0, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, floatFactory.zero(), firstValue, secondValue), 1, 0.5);
        Num expected = floatFactory.numOf(Math.nextDown(Float.MIN_NORMAL));

        assertNumEquals(expected, variance.getValue(2));
        assertTrue(ExactDecimalArithmetic.isSubnormalMagnitude(floatFactory.numOf(Float.MIN_NORMAL)));
        assertTrue(
                ExactDecimalArithmetic.isSubnormalMagnitude(DoubleNumFactory.getInstance().numOf(Double.MIN_NORMAL)));
    }

    @Test
    public void oneUlpAboveMinimumNormalRecombinesFloatMean() {
        // 差值经过四舍五入后，0.5 * 0x1ff 变为 0x100，并输出 0x00800001。精确凸值等于
        // 0x00800000.5，该值将相等数值四舍五入到偶数，并输出到 float 网格中的 MIN_NORMAL 位置。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        Num previousMean = floatFactory.numOf(Float.intBitsToFloat(0x007fff01));
        Num current = floatFactory.numOf(Float.intBitsToFloat(0x00800100));
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory).withData(0, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(new MockIndicator(series, 0, previousMean, current),
                1, 0.5);

        assertNumEquals(floatFactory.numOf(Float.MIN_NORMAL), variance.getMeanIndicator().getValue(1));
        assertTrue(ExactDecimalArithmetic.isSubnormalMagnitude(floatFactory.numOf(Math.nextUp(Float.MIN_NORMAL))));
        assertTrue(ExactDecimalArithmetic
                .isSubnormalMagnitude(DoubleNumFactory.getInstance().numOf(Math.nextUp(Double.MIN_NORMAL))));
    }

    @Test
    public void subnormalFloatDeltaRecombinesNormalMean() {
        // 更新后的平均值是正常的，但原始的差值低于正常水平。
        // float 差异形式为 0x00800d0d；单次精确四舍五入后应显示为 0x00800d0e。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        Num previousMean = floatFactory.numOf(Float.intBitsToFloat(0x00801037));
        Num current = floatFactory.numOf(Float.intBitsToFloat(0x008009e4));
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory).withData(0, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(new MockIndicator(series, 0, previousMean, current),
                1, 0.5);

        assertEquals(0x00800d0e, Float.floatToRawIntBits(variance.getMeanIndicator().getValue(1).floatValue()));
    }

    @Test
    public void weightedSubnormalDeltaRecombinesNormalMean() {
        // 衰减 0.99999，导致 oneMinusDecay 到 1e-5 的区间：浮点数的原始差值在正常范围内，而差值乘以 oneMinusDecay
        // 则低于正常水平。恢复情况
        // 必须减去加权后的差值；差值形式为 0x01dce616，而单次精确四舍五入后的结果应为 0x01dce617。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        Num previousMean = floatFactory.numOf(Float.intBitsToFloat(0x01dc5cfa));
        Num current = floatFactory.numOf(Float.intBitsToFloat(0x05d213a5));
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory).withData(0, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(new MockIndicator(series, 0, previousMean, current),
                1, 0.99999);

        assertEquals(0x01dce617, Float.floatToRawIntBits(variance.getMeanIndicator().getValue(1).floatValue()));
    }

    @Test
    public void recoveryDerivesDecayFromAppliedComplement() {
        // 一个精度为 1 的工厂将 0.94 存储为 0.9，但保留了应用的补数 0.06。精确恢复必须首先计算出第一个权重。
        // 1 - 0.06；分别将 0.9 和 0.06 相乘后得到的数值应为-8E-400，而不是正确四舍五入后的-9E-400。
        NumFactory precisionOne = DecimalNumFactory.getInstance(1);
        Num previousMean = precisionOne.numOf(new BigDecimal("-9E-400"));
        Num current = precisionOne.numOf(new BigDecimal("-6E-400"));
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(precisionOne).withData(0, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(new MockIndicator(series, 0, previousMean, current),
                1, 0.94);

        assertNumEquals(previousMean, variance.getMeanIndicator().getValue(1));
    }

    @Test
    public void normalVarianceUpdateDerivesDecayFromAppliedComplement() {
        // 一家精度为 1 的工厂将衰减值 0.94 存储为 0.9，但保留了……
        // 应用补丁为 0.06。常规更新为 0.9 * 6 = 5.4，结果会四舍五入。
        // 至 5；补码表示的 0.94 * 6 = 5.64 必须重新组合，结果必须精确
        // 到 6. 零加权平方偏差（当均值落在当前值时）的键恢复，该权重是从应用补数而非存储的、经过独立四舍五入的权重中得出的。
        NumFactory precisionOne = DecimalNumFactory.getInstance(1);
        Num zero = precisionOne.numOf(0);
        Num ten = precisionOne.numOf(10);
        Num pointSix = precisionOne.numOf(0.6);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(precisionOne).withData(0, 0, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(new MockIndicator(series, 0, zero, ten, pointSix), 1,
                0.94);

        assertNumEquals(precisionOne.numOf(6), variance.getValue(2));
    }

    @Test
    public void nonStallingSubnormalMeanRoundsOnce() {
        // 之前的平均值为 MIN_VALUE，当前的 4 * MIN_VALUE 在衰减率为 0.5 的情况下，
        // 差异形式为加上 fl(1.5 * MIN_VALUE) = 2 * MIN_VALUE
        // 前验均值和发布量为 3 * MIN_VALUE。精确凸均值则为 2.5 * MIN_VALUE，对于 DoubleNum，该值四舍五入后为 2 *
        // MIN_VALUE。
        // 使用与 DecimalNum 相关的精确二进制展开形式，以确保特定于工厂的预期值具有相同的数学输入。
        Num minimum = numOf(new BigDecimal(Double.MIN_VALUE));
        Num fourMinimum = minimum.multipliedBy(numOf(4));
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(0, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(new MockIndicator(series, 0, minimum, fourMinimum),
                1, 0.5);

        Num expected = minimum.multipliedBy(numOf(2.5));

        assertNumEquals(expected, variance.getMeanIndicator().getValue(1));
    }

    @Test
    public void subnormalVarianceRoundsOnceWithNonzeroTerms() {
        // 在 barCount 1 且衰减率为 0.5 的情况下，源数据范围[-s/2, s/2, s]
        // s = sqrt(2 * MIN_VALUE) 的方差在索引 1 处为 MIN_VALUE，并且
        // 指数 2 的偏差值。指数 2 的准确更新是
        // 0.5 * MIN_VALUE + 0.5 * s^2 = 1.5 * MIN_VALUE，结果四舍五入后为 1
        // 2 * MIN_VALUE。单独四舍五入后的双精度结果将显示为 MIN_VALUE。
        double scale = Math.sqrt(2 * Double.MIN_VALUE);
        Num exactScale = numOf(new BigDecimal(scale));
        Num halfScale = exactScale.multipliedBy(numOf(0.5));
        Num negativeHalfScale = halfScale.multipliedBy(numFactory.minusOne());
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(-0.5 * scale, 0.5 * scale, scale)
                .build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, negativeHalfScale, halfScale, exactScale), 1, 0.5);

        Num value = variance.getValue(2);

        if (numFactory instanceof DoubleNumFactory) {
            assertNumEquals(numOf(2 * Double.MIN_VALUE), value);
        } else {
            // DecimalNum 保留了一个与工厂特定的 16 位序列。
            // 直接从精确的代表值进行计算：索引 1 会缩小 0.5 * (s/2 - (-s/2))^2 一次，然后索引 2 会缩小该存储的状态和s^2
            // 的精确加权和一次。
            BigDecimal half = new BigDecimal(0.5);
            Num firstDeviation = halfScale.minus(negativeHalfScale);
            Num firstVariance = numFactory.numOf(firstDeviation.bigDecimalValue().pow(2).multiply(half));
            Num expected = numFactory.numOf(firstVariance.bigDecimalValue()
                    .multiply(half)
                    .add(exactScale.bigDecimalValue().pow(2).multiply(half)));

            assertNumEquals(expected, value);
        }
    }

    @Test
    public void weightedSubnormalSquaredDeviationRecombinesNormalVariance() {
        // barCount 2，衰减率为 0.5，基于 float 的源数据[-a, a, d]种子方差a^2（亚正常）位于索引 1
        // 处，并观察到偏差d（正常）位于索引 2 处。加权平方偏差d^2 * 0.5 为亚正常，而更新后的方差a^2 * 0.5 + d^2 * 0.5
        // 为正常，因此基于一元结果的恢复保护未能成功。
        // 在次正规项中进行四舍五入：分开四舍五入的浮点数会输出 0x0085990b，但单次精确四舍五入则必须输出 0x0085990c。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        float a = Float.intBitsToFloat(0x1f519a47);
        float d = Float.intBitsToFloat(0x20315b2f);
        Num negativeA = floatFactory.numOf(-a);
        Num positiveA = floatFactory.numOf(a);
        Num deviation = floatFactory.numOf(d);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory).withData(0, 0, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, negativeA, positiveA, deviation), 2, 0.5);

        // 种子是区间[-a, a]内的总体方差，其计算公式为：种子 = a^2。
        assertEquals(0x001573a9, Float.floatToRawIntBits(variance.getValue(1).floatValue()));
        assertEquals(0x0085990c, Float.floatToRawIntBits(variance.getValue(2).floatValue()));
    }

    @Test
    public void decayedSubnormalPreviousVarianceRecombinesNormalVariance() {
        // 索引为 2 时，衰减系数为 0.5，源数据范围为[-a, a, d]，方差为a^2。其衰减后的乘积在索引 1
        // 处为次正态，而加权平方偏差乘积及其之和为正态。
        // 分别对衰减状态进行四舍五入后，结果为 0x00800005；两个产品的精确重组后，结果应为 0x00800006。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        float a = Float.intBitsToFloat(0x1a35048f);
        float d = Float.intBitsToFloat(0x203504f7);
        Num negativeA = floatFactory.numOf(-a);
        Num positiveA = floatFactory.numOf(a);
        Num deviation = floatFactory.numOf(d);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory).withData(0, 0, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, negativeA, positiveA, deviation), 2, 0.5);

        assertEquals(0x00800006, Float.floatToRawIntBits(variance.getValue(2).floatValue()));
    }

    @Test
    public void decimalOperandsBeyondDoubleRangeCombineExactly() {
        // 一个精度为 1 的 DecimalNum，其值为 1E1000，当前值为 2E1000，衰减率为 0.9。该值会触发差异函数（即 0.1 加权的
        // Delta，其结果为 1E999），该结果会重新归为 1E1000。最终值会回到精确的凸和 1.1E1000，该值四舍五入后仍为
        // 1E1000。由于操作数的 doubleValue()是无限的，因此回退机制必须使用精确的十进制展开方式。
        // 而不是二进制方式（BigDecimal 会拒绝非有限位数的转换）。
        NumFactory precisionOne = DecimalNumFactory.getInstance(1);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(precisionOne).build();
        series.barBuilder().closePrice(precisionOne.numOf(new BigDecimal("1E1000"))).add();
        series.barBuilder().closePrice(precisionOne.numOf(new BigDecimal("2E1000"))).add();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(new MockIndicator(series, 0,
                precisionOne.numOf(new BigDecimal("1E1000")), precisionOne.numOf(new BigDecimal("2E1000"))), 1, 0.9);

        Num mean = variance.getMeanIndicator().getValue(1);

        assertNumEquals(precisionOne.numOf(new BigDecimal("1E1000")), mean);
    }

    @Test
    public void continuedAndFreshEstimatorsHaveDifferentCausalHistoriesAfterShrink() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5).build();
        EwmaVarianceIndicator pruned = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(1), numOf(2), numOf(3), numOf(4), numOf(5)), 2, 0.5);

        Num retainedHead = pruned.getValue(2);
        Num retainedNext = pruned.getValue(3);
        Num retainedEnd = pruned.getValue(4);

        series.setMaximumBarCount(3);

        assertNumEquals(retainedHead, pruned.getValue(2));
        assertNumEquals(retainedNext, pruned.getValue(3));
        assertNumEquals(retainedEnd, pruned.getValue(4));
        EwmaVarianceIndicator fresh = new EwmaVarianceIndicator(series, 2, 0.5);
        assertTrue(fresh.getValue(2).isNaN());
        assertNumEquals(0.25, fresh.getValue(3));
        assertNumEquals(1.25, fresh.getValue(4));
    }

    @Test
    public void concurrentPruneDoesNotDeadlockRecursiveRead() throws Exception {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        series.setMaximumBarCount(4);
        CountDownLatch calculationStarted = new CountDownLatch(1);
        CountDownLatch allowCalculation = new CountDownLatch(1);
        AtomicBoolean blockCurrentIndex = new AtomicBoolean(true);
        Indicator<Num> source = new AbstractIndicator<Num>(series) {
            @Override
            public Num getValue(int index) {
                if (index == 3 && blockCurrentIndex.compareAndSet(true, false)) {
                    calculationStarted.countDown();
                    try {
                        assertTrue(allowCalculation.await(5, TimeUnit.SECONDS),
                                "recursive calculation was not released");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(e);
                    }
                }
                return getBarSeries().getBar(index).getClosePrice();
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(source, 1, 0.5);
        ExecutorService executor = Executors.newFixedThreadPool(2, task -> {
            Thread thread = new Thread(task, "ewma-variance-prune-regression");
            thread.setDaemon(true);
            return thread;
        });
        CountDownLatch resetReaderStarted = new CountDownLatch(1);
        AtomicReference<Thread> resetReaderThread = new AtomicReference<>();

        try {
            Future<Num> recursiveRead = executor.submit(() -> variance.getValue(3));
            assertTrue(calculationStarted.await(5, TimeUnit.SECONDS), "recursive calculation never started");
            series.barBuilder().endTime(series.getLastBar().getEndTime().plusSeconds(1)).closePrice(5).add();

            Future<Num> resetRead = executor.submit(() -> {
                resetReaderThread.set(Thread.currentThread());
                resetReaderStarted.countDown();
                return variance.getValue(4);
            });
            assertTrue(resetReaderStarted.await(5, TimeUnit.SECONDS), "reset reader never started");

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            Thread.State resetReaderState;
            do {
                resetReaderState = resetReaderThread.get().getState();
                if (resetReaderState == Thread.State.BLOCKED || resetReaderState == Thread.State.WAITING
                        || resetReaderState == Thread.State.TIMED_WAITING) {
                    break;
                }
                Thread.onSpinWait();
            } while (System.nanoTime() < deadline);
            assertTrue(
                    resetReaderState == Thread.State.BLOCKED || resetReaderState == Thread.State.WAITING
                            || resetReaderState == Thread.State.TIMED_WAITING,
                    "reset reader did not reach the retained-head synchronization boundary");

            allowCalculation.countDown();
            assertTrue(Num.isFinite(recursiveRead.get(5, TimeUnit.SECONDS)));
            assertTrue(Num.isFinite(resetRead.get(5, TimeUnit.SECONDS)));
        } finally {
            allowCalculation.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void terminalEditBetweenMomentLegsRetriesPairedRead() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        AtomicInteger terminalReads = new AtomicInteger();
        AtomicBoolean armed = new AtomicBoolean();
        Indicator<Num> source = new AbstractIndicator<Num>(series) {
            @Override
            public Num getValue(int index) {
                // 方差腿会读取一次终端值；均值腿的读取则会在终端编辑后完成，此时删除计数保持不变。
                if (index == 3 && armed.get() && terminalReads.incrementAndGet() == 2) {
                    getBarSeries().getLastBar().addPrice(numOf(10));
                }
                return getBarSeries().getBar(index).getClosePrice();
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(source, 1, 0.5);
        variance.getValue(2);
        armed.set(true);

        Num raced = variance.getValue(3);

        assertTrue(terminalReads.get() >= 2, "the terminal edit must land between the moment legs");
        EwmaVarianceIndicator fresh = new EwmaVarianceIndicator(series, 1, 0.5);
        assertNumEquals(fresh.getValue(3), raced);
        assertNumEquals(fresh.getMeanIndicator().getValue(3), variance.getMeanIndicator().getValue(3));

        series.barBuilder().endTime(series.getLastBar().getEndTime().plusSeconds(1)).closePrice(5).add();
        EwmaVarianceIndicator freshAfterAppend = new EwmaVarianceIndicator(series, 1, 0.5);
        assertNumEquals(freshAfterAppend.getValue(4), variance.getValue(4));
        assertNumEquals(freshAfterAppend.getMeanIndicator().getValue(4), variance.getMeanIndicator().getValue(4));
    }

    @Test
    public void sharedMeanReadAtRemovedIndexAnchorsAtRetainedHead() {
        // 已移除的读数使用保留的递归方法；新的所有者在此头部开始投资。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5).build();
        EwmaVarianceIndicator pruned = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(1), numOf(2), numOf(3), numOf(4), numOf(5)), 1, 0.5);

        pruned.getValue(4);
        Num retainedMean = pruned.getMeanIndicator().getValue(2);

        series.setMaximumBarCount(3);

        assertNumEquals(retainedMean, pruned.getMeanIndicator().getValue(0));
        assertNumEquals(numOf(3), new EwmaVarianceIndicator(series, 1, 0.5).getMeanIndicator().getValue(0));
    }

    @Test
    public void freshMeanUsesConfiguredSeedWindowAfterPrune() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8)
                .build();
        EwmaVarianceIndicator pruned = new EwmaVarianceIndicator(new MockIndicator(series, 0, numOf(1), numOf(2),
                numOf(3), numOf(4), numOf(5), numOf(6), numOf(7), numOf(8)), 3, 0.5);

        series.setMaximumBarCount(4);

        // 新鲜链：beginIndex = 4，有两个预热 K 线。
        assertTrue(pruned.getValue(4).isNaN());
        assertTrue(pruned.getValue(5).isNaN());
        // 索引 6 从[4, 6]的滚动方差中重新播种 = [5, 6, 7] =
        // 2/3.
        assertNumEquals(2.0 / 3.0, pruned.getValue(6));
        // 在 SMA(5, 6, 7) = 6 处的共享平均种子，并非单根 K 线的 EWMA 种子。
        assertNumEquals(7.0 / 3.0, pruned.getValue(7));
    }

    @Test
    public void freshSeedWaitsForSourceWarmUpAfterPrune() {
        // 新的所有者不得将来源不稳定的数值引入其种子窗口中。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
                .build();
        EwmaVarianceIndicator pruned = new EwmaVarianceIndicator(new MockIndicator(series, 2, numOf(1), numOf(2),
                numOf(3), numOf(4), numOf(5), numOf(6), numOf(7), numOf(8), numOf(9), numOf(10)), 3, 0.5);

        series.setMaximumBarCount(5);

        // 新鲜链：beginIndex = 5；综合预热时间为四根 K 线。
        assertTrue(pruned.getValue(5).isNaN());
        assertTrue(pruned.getValue(6).isNaN());
        assertTrue(pruned.getValue(7).isNaN());
        assertTrue(pruned.getValue(8).isNaN());
        // 索引 9 是第一个源稳定索引：完整窗口[7, 9]中的稳定值[8, 9, 10]会生成 2/3 的结果。
        assertNumEquals(2.0 / 3.0, pruned.getValue(9));
    }

    @Test
    public void weightedDeviationKeepsFiniteVarianceNearOverflow() {
        // 偏差为 1e160 时，其平方为 1e320，即使使用衰减加权贡献（1 - decay）* 偏差^2 的计算方式，且衰减值略低于
        // 1（大约），该结果仍会导致 DoubleNum 溢出。
        // 1e304) 是可以表示的；在完成乘积之前，通过补码权重将一个偏差因子缩放一个因子，必须确保方差是有限的。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(0, 1e160).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(new MockIndicator(series, 0, numOf(0), numOf(1e160)),
                1, Math.nextDown(1d));

        Num value = variance.getValue(1);

        assertTrue(Num.isFinite(value));
        if (numFactory instanceof DoubleNumFactory) {
            // 按照与 bit-identical 比较相同的乘法顺序进行复制：偏差 * (偏差 * 一减去衰减)，其中一减去衰减将精确的大整数补码
            // BigDecimal.COMPLEMENT_ONE - BigDecimal.valueOf(衰减因子)进行转换（当衰减量小于 1 个 ulp 时，取值为
            // 1E-16）。
            assertNumEquals(1e160 * (1e160 * 1e-16), value);
        }
    }

    @Test
    public void recoveryReanchorsAroundRetainedMean() {
        // 三个-100 K 线开始升温；第二个 2e154 K 线随后产生一个偏差，其平方（4e308）超过 DoubleNum，并导致方差部分塌陷到 NaN，而
        // EWMA 平均值仍然保持有限。下一根 K 线将方差重新锚定在围绕保留的 EWMA 平均值（索引 4 处的 1e154）所测量的种子窗口上，并发布大约
        // 1e308 在索引 4 处，而不是使用滚动窗口方差（因为窗口的范围为-100 到 2e154，所以不是非有限值）。索引 5
        // 处则继续从恢复的方差中进行常规递归计算：
        // 0.5 * 1e308 + 0.5 * (2e154 - 1.5e154)^2 = 6.25e307.
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(-100, -100, -100, 2e154, 2e154, 2e154)
                .build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(new MockIndicator(series, 0, numOf(-100),
                numOf(-100), numOf(-100), numOf(2e154), numOf(2e154), numOf(2e154)), 3, 0.5);

        Num recovered = variance.getValue(4);

        assertTrue(Num.isFinite(recovered));
        assertTrue(recovered.isPositive());
        if (numFactory instanceof DoubleNumFactory) {
            assertNumEquals(numOf(1e308), recovered, 1e308 * 1e-9);
        }

        Num continued = variance.getValue(5);

        assertTrue(Num.isFinite(continued));
        assertTrue(continued.isPositive());
        if (numFactory instanceof DoubleNumFactory) {
            assertNumEquals(numOf(6.25e307), continued, 6.25e307 * 1e-9);
        }
    }

    @Test
    public void recoveryScalesTermsBeforeSquaring() {
        // 零温升阶段；2e154 根 K 线压缩了方差腿（其偏差的平方为 4e308，溢出 DoubleNum），而 EWMA
        // 平均值保持有限（1e154）。接下来的零 K 线在保留的均值周围，即种子窗口[0, 2e154, 0]上重新定位：每个偏差的平方为
        // 1e308，它们的总和会溢出，但……
        // 按周期进行缩放的积累可以使平均总体方差保持在 1e308 这个有限范围内。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(0, 0, 0, 2e154, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(0), numOf(0), numOf(0), numOf(2e154), numOf(0)), 3, 0.5);

        Num value = variance.getValue(4);

        assertTrue(Num.isFinite(value));
        assertTrue(value.isPositive());
        if (numFactory instanceof DoubleNumFactory) {
            assertNumEquals(numOf(1e308), value, 1e308 * 1e-9);
        }
    }

    @Test
    public void subnormalMeanDecaysThroughZero() {
        // 一个以 Double.MIN_VALUE 为起始值、随后为 0 的K 线，必须向零衰减：当加权 Delta 下溢时，差异形式更新会在 MIN_VALUE
        // 处停滞，而停滞检查会重新进行凸组合计算，这种处理方式对两种工厂来说都能正确进行。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(Double.MIN_VALUE, 0).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(Double.MIN_VALUE), numOf(0)), 1, 0.5);

        Num mean = variance.getMeanIndicator().getValue(1);

        assertNumEquals(numOf(Double.MIN_VALUE).multipliedBy(numOf(0.5)), mean);
    }

    @Test
    public void removedIndexReadAnchorsAtRetainedHead() {
        // 被删除的读取操作会返回被保留的头部已消耗历史值。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(
                new MockIndicator(series, 0, numOf(1), numOf(2), numOf(3), numOf(4)), 1, 0.94);
        Num retained = variance.getValue(3);
        series.setMaximumBarCount(1);

        assertNumEquals(retained, variance.getValue(0));
        assertNumEquals(numOf(0), new EwmaVarianceIndicator(series, 1, 0.94).getValue(0));
    }

    @Test
    public void restoredSingleBarAtIntegerMaximumSeedsWithoutWrapping() throws Exception {
        BarSeries series = restoredSeries(Integer.MAX_VALUE, 7);
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(series, 1, 0.5);

        assertNumEquals(numOf(0), getValueWithin(variance, Integer.MAX_VALUE));
        assertNumEquals(numOf(7), getValueWithin(variance.getMeanIndicator(), Integer.MAX_VALUE));
    }

    @Test
    public void restoredSeriesRecoveryAtIntegerMaximumDoesNotWrapRetainedMeanWindow() throws Exception {
        BarSeries series = restoredSeries(Integer.MAX_VALUE - 3, 0, 0, 2e154, 0);
        EwmaVarianceIndicator variance = new EwmaVarianceIndicator(series, 2, 0.5);

        Num beforeTerminal = variance.getValue(Integer.MAX_VALUE - 1);
        if (numFactory instanceof DoubleNumFactory) {
            // DoubleNum 无法表示加权的 2e308 更新，因此终端栏会采用非有限恢复路径。
            assertTrue(beforeTerminal.isNaN());
        } else {
            // DecimalNum 会保留该更新信息，使其超出双范围，并通过常规递归方法达到终端索引。
            assertTrue(Num.isFinite(beforeTerminal));
        }
        Num recovered = getValueWithin(variance, Integer.MAX_VALUE);
        assertTrue(Num.isFinite(recovered));
        if (numFactory instanceof DoubleNumFactory) {
            assertNumEquals(1e308, recovered);
        }
    }

    @Test
    public void barSeriesConstructorMonitorsClosePrice() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        EwmaVarianceIndicator fromSeries = new EwmaVarianceIndicator(series, 2, 0.5);
        EwmaVarianceIndicator fromIndicator = new EwmaVarianceIndicator(new ClosePriceIndicator(series), 2, 0.5);

        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            Num expected = fromIndicator.getValue(i);
            Num actual = fromSeries.getValue(i);
            if (expected.isNaN()) {
                assertTrue(actual.isNaN());
            } else {
                assertNumEquals(expected, actual);
            }
        }
    }

    private BarSeries restoredSeries(int beginIndex, double... values) {
        Duration period = Duration.ofMinutes(1);
        Instant firstEnd = Instant.parse("2026-01-01T00:01:00Z");
        List<Bar> bars = new ArrayList<>(values.length);
        for (int i = 0; i < values.length; i++) {
            bars.add(new TimeBarBuilder(numFactory).timePeriod(period)
                    .endTime(firstEnd.plus(period.multipliedBy(i)))
                    .closePrice(values[i])
                    .build());
        }
        return new BaseBarSeriesBuilder().withBars(bars).withBeginIndex(beginIndex).build();
    }

    private Num getValueWithin(Indicator<Num> indicator, int index) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "ewma-variance-terminal-index-regression");
            thread.setDaemon(true);
            return thread;
        });
        try {
            return executor.submit(() -> indicator.getValue(index)).get(5, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        ClosePriceIndicator close = new ClosePriceIndicator(series);

        return List.of(serializationFixture(series, new EwmaVarianceIndicator(close, 8, 0.94), stableIndexes(series)));
    }
}
