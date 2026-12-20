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
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.serialization.IndicatorSerialization;

public class DynamicTimeWarpingDistanceIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    public DynamicTimeWarpingDistanceIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    private static final DynamicTimeWarpingDistanceIndicator.Config DEFAULT_CONFIG = new DynamicTimeWarpingDistanceIndicator.Config(
            DynamicTimeWarpingDistanceIndicator.SequenceNormalization.Z_SCORE,
            DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
            DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(5),
            DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

    @Test
    public void identicalSequencesReturnZero() {
        BarSeries series = series(12);
        Indicator<Num> first = indicator(series, 1, 2, 3, 4, 5, 6, 5, 4, 3, 2, 1, 0);

        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(first, first, 6,
                DEFAULT_CONFIG);

        assertNumEquals(numFactory.zero(), dtw.getValue(11), 1.0e-12);
    }

    @Test
    public void radiusZeroMatchesPointwiseLocalDistance() {
        BarSeries series = series(12);
        Indicator<Num> first = indicator(series, 1, 3, 5, 7, 9, 11, 13, 15, 17, 19, 21, 23);
        Indicator<Num> second = indicator(series, 2, 4, 6, 8, 10, 12, 14, 16, 18, 20, 22, 24);
        DynamicTimeWarpingDistanceIndicator.Config diagonal = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE);
        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(first, second, 6, diagonal);

        // 零半径带限制了路径的走向：原始成本是指逐点绝对差异的总和，而归一化成本则是逐点平均值。
        assertNumEquals(numFactory.numOf(6), dtw.getValue(11), 1.0e-12);

        DynamicTimeWarpingDistanceIndicator.Config normalized = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);
        DynamicTimeWarpingDistanceIndicator normalizedDtw = new DynamicTimeWarpingDistanceIndicator(first, second, 6,
                normalized);
        assertNumEquals(numFactory.one(), normalizedDtw.getValue(11), 1.0e-12);
    }

    @Test
    public void timeStretchedCopyScoresBetterWithWarpingThanWithout() {
        BarSeries series = series(12);
        Indicator<Num> first = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
        Indicator<Num> stretched = indicator(series, 0, 1, 2, 2, 3, 4, 5, 6, 7, 8, 9, 10);
        DynamicTimeWarpingDistanceIndicator.Config plain = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE);
        DynamicTimeWarpingDistanceIndicator.Config warped = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(3),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE);

        Num withoutWarping = new DynamicTimeWarpingDistanceIndicator(first, stretched, 8, plain).getValue(11);
        Num withWarping = new DynamicTimeWarpingDistanceIndicator(first, stretched, 8, warped).getValue(11);

        assertTrue(withWarping.isLessThan(withoutWarping),
                "warping should reduce the distance: " + withoutWarping + " vs " + withWarping);
    }

    @Test
    public void dissimilarSequencesScoreWorseThanSimilarOnes() {
        BarSeries series = series(12);
        Indicator<Num> first = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
        Indicator<Num> similar = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
        Indicator<Num> reversed = indicator(series, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1, 0);
        DynamicTimeWarpingDistanceIndicator.Config plain = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(5),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE);

        Num similarDistance = new DynamicTimeWarpingDistanceIndicator(first, similar, 6, plain).getValue(11);
        Num reversedDistance = new DynamicTimeWarpingDistanceIndicator(first, reversed, 6, plain).getValue(11);

        assertTrue(similarDistance.isLessThan(reversedDistance));
    }

    @Test
    public void isSymmetricForSymmetricLocalDistance() {
        BarSeries series = series(12);
        Indicator<Num> first = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
        Indicator<Num> second = indicator(series, 1, 0, 3, 2, 5, 4, 7, 6, 9, 8, 11, 10);

        Num forward = new DynamicTimeWarpingDistanceIndicator(first, second, 6, DEFAULT_CONFIG).getValue(11);
        Num backward = new DynamicTimeWarpingDistanceIndicator(second, first, 6, DEFAULT_CONFIG).getValue(11);

        assertNumEquals(forward, backward, 1.0e-12);
    }

    @Test
    public void normalizedTieBreakIsSymmetricUnderReversal() {
        // 审查回归结果：在(0,1,2,0)与(1,0,0,2)的情况下，无限制的绝对距离 DTW 分析显示，原本应该进行 4/5 次前向计算，但实际上是进行
        // 4/6 次后向计算，因为等成本的前驱节点是通过与方向相关的对角/垂直/水平顺序来确定的。较短路径的决胜规则必须使得两个方向都能在 4/5
        // 次前向/后向计算中达成一致。
        BarSeries series = series(8);
        Indicator<Num> first = indicator(series, 0, 1, 2, 0, 0, 0, 0, 0);
        Indicator<Num> second = indicator(series, 1, 0, 0, 2, 0, 0, 0, 0);
        DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.unconstrained(),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        Num forward = new DynamicTimeWarpingDistanceIndicator(first, second, 4, config).getValue(3);
        Num backward = new DynamicTimeWarpingDistanceIndicator(second, first, 4, config).getValue(3);

        assertNumEquals(numFactory.numOf(0.8), forward, 1.0e-12);
        assertNumEquals(forward, backward, 1.0e-12);
    }

    @Test
    public void byPathLengthMeanSurvivesFiniteCostsWhoseSumOverflows() {
        // 两个有限的平方成本，每个为 1e308 的 1e154
        // 次方，其总和以双精度形式表示，因此将原始总和除以路径长度后，有限的平均值将变为一个无法定义的距离。路径长度归一化的累积值必须保持有限。
        BarSeries series = series(2);
        Indicator<Num> first = indicator(series, 1e154, 1e154);
        Indicator<Num> second = indicator(series, 0, 0);
        DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.unconstrained(),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        Num distance = new DynamicTimeWarpingDistanceIndicator(first, second, 2, config).getValue(1);

        double expected = 1e154 * 1e154;
        assertTrue(Double.isFinite(distance.doubleValue()));
        assertEquals(1.0, distance.doubleValue() / expected, 1.0e-12);
    }

    @Test
    public void decimalPathLengthMeanAboveTheDoubleRangeSkipsTheOverflowCeiling() {
        // 回顾回归过程：缩放累加器上的溢出上限是一个双精度数。在每一个 Num 实现中，都应用了 MAX_VALUE 的界限，因此，超过双精度数范围的
        // DecimalNum 总数（例如，重复的 2e1000/3
        // 绝对成本）会在每个路径单元中被减半，从而避免了不必要的四舍五入，使计算结果更接近平均十进制算术所能表示的范围。
        // 直接地。上限必须仅限制基于原生的总数。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(new double[3]).build();
        List<Num> firstValues = new ArrayList<>();
        Num cost = numFactory.numOf("2e1000").dividedBy(numFactory.numOf(3));
        for (int i = 0; i < 3; i++) {
            firstValues.add(cost);
        }
        Indicator<Num> first = new MockIndicator(series, firstValues);
        List<Num> secondValues = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            secondValues.add(numFactory.zero());
        }
        Indicator<Num> second = new MockIndicator(series, secondValues);
        DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        Num distance = new DynamicTimeWarpingDistanceIndicator(first, second, 3, config).getValue(2);

        if (numFactory instanceof DoubleNumFactory) {
            // 该装置的成本在双精度中无限延伸，因此
            // 对于基于原生的工厂方法，该距离是不确定的；下面所描述的可表示平均值的约定，是专门针对精确实现而言的。
            assertTrue(distance.isNaN());
            return;
        }

        // 半径为零的带状区域确定了对角线路径，因此距离正好等于三个局部成本的直接平均值。
        Num expected = cost.plus(cost).plus(cost).dividedBy(numFactory.numOf(3));
        assertNumEquals(expected, distance);
    }

    @Test
    public void byPathLengthMeanSurvivesAnOverflowingSquareWithRepresentableMean() {
        // 审查回归：局部成本的平方为 1.4e154^2 = 1.96e308
        // 溢出是双精度类型的，因此缩放后的表示形式为 m^2 * 2^1024。通过再次实现 2^1024 的溢出来重构平均值，尽管两个单元格路径的平均值为
        // 9.8e307
        // 可表示性；必须在不使溢出能力具体化的情况下应用该比例。
        BarSeries series = series(2);
        Indicator<Num> first = indicator(series, 1.4e154, 0);
        Indicator<Num> second = indicator(series, 0, 0);
        DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        Num distance = new DynamicTimeWarpingDistanceIndicator(first, second, 2, config).getValue(1);

        assertTrue(Double.isFinite(distance.doubleValue()));
        assertEquals(1.0, distance.doubleValue() / 9.8e307, 1.0e-12);
    }

    @Test
    public void byPathLengthSaturatedTotalsResolveByTheDocumentedTieBreak() {
        // 回顾回归：将原始累计总数与 predecessor
        // 排名进行比较，当有限成本超过双范围时，该比较会无限期地饱和。缩放后的累计结果会精确显示两个候选者的总数（2.2382e308），因此比较永远不会饱和，并且有规定的平局处理规则（总成本严格更短的情况）
        // 路径会确定性地选择每个 Num 工厂的四种单元格对角对齐方式（5.5955e307），而不是让运行均值舍入法只选择 DoubleNum
        // 的五种单元格路径（4.4764e307）。
        BarSeries series = series(4);
        Indicator<Num> first = indicator(series, 1.01e154, 1.1e154, 1.1e154, 1.1e154);
        Indicator<Num> second = indicator(series, 0, 1.1e154, 1.01e154, 0);
        DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.unconstrained(),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        Num distance = new DynamicTimeWarpingDistanceIndicator(first, second, 4, config).getValue(3);

        assertTrue(Double.isFinite(distance.doubleValue()));
        assertEquals(1.0, distance.doubleValue() / 5.5955e307, 1.0e-12);
    }

    @Test
    public void byPathLengthSubnormalTotalsKeepTheDocumentedTieBreak() {
        // 回顾回归：使用 NONE / ABSOLUTE / BY_PATH_LENGTH 时，两个单元格路径 (0,0) -> (1,1) 以及三个单元格路径
        // (0,0) -> (0,1) -> (1,1) 总和为 3 * MIN_VALUE，
        // 但是，运行平均值的累积结果降至 MIN_VALUE，而对角线的数值保持在 3 *
        // MIN_VALUE。因此，较长的路径看起来更划算。比较精确的缩放后总数值显示出平局情况，而记录在案的最短路径的平局判罚则决定了对角线获胜。对角线的平均值
        // 1.5 * MIN_VALUE 最终四舍五入为 2 * MIN_VALUE。
        double min = Double.MIN_VALUE;
        BarSeries series = series(2);
        Indicator<Num> first = indicator(series, 0, 0);
        Indicator<Num> second = indicator(series, 3.0 * min, 0);
        DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.unconstrained(),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        Num distance = new DynamicTimeWarpingDistanceIndicator(first, second, 2, config).getValue(1);

        assertEquals(2.0 * min, distance.doubleValue(), 0.0);
    }

    @Test
    public void absolutePathLengthNormalizationSurvivesLocalCostOverflow() {
        // 回顾回归过程：从-1e308 到 1e308 的绝对差值等于 2e308。尽管 1e308
        // 这样的两个单元格路径平均值是可以表示的，但在双精度类型中，这个差值会导致溢出。因此，归一化的累积值不应出现溢出情况。
        BarSeries series = series(2);
        Indicator<Num> first = indicator(series, -1e308, 0);
        Indicator<Num> second = indicator(series, 1e308, 0);
        DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        Num distance = new DynamicTimeWarpingDistanceIndicator(first, second, 2, config).getValue(1);

        assertTrue(Double.isFinite(distance.doubleValue()));
        assertEquals(1.0, distance.doubleValue() / 1e308, 1.0e-12);
    }

    @Test
    public void isNeverNegative() {
        BarSeries series = series(12);
        Indicator<Num> first = indicator(series, 3, -1, 2, 0, -2, 1, 4, -3, 2, 0, 1, -1);
        Indicator<Num> second = indicator(series, 1, 2, -2, 3, 0, -1, 2, 1, -3, 4, 0, 2);

        for (DynamicTimeWarpingDistanceIndicator.SequenceNormalization normalization : DynamicTimeWarpingDistanceIndicator.SequenceNormalization
                .values()) {
            for (DynamicTimeWarpingDistanceIndicator.LocalDistance localDistance : DynamicTimeWarpingDistanceIndicator.LocalDistance
                    .values()) {
                DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                        normalization, localDistance, DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(3),
                        DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE);
                Num distance = new DynamicTimeWarpingDistanceIndicator(first, second, 6, config).getValue(11);
                assertTrue(distance.isPositive() || distance.isZero());
            }
        }
    }

    @Test
    public void zScoreNormalizationRemovesLevelDifferences() {
        BarSeries series = series(12);
        Indicator<Num> first = indicator(series, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
        Indicator<Num> shifted = indicator(series, 1001, 1002, 1003, 1004, 1005, 1006, 1007, 1008, 1009, 1010, 1011,
                1012);
        DynamicTimeWarpingDistanceIndicator.Config shape = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.Z_SCORE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(5),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);
        DynamicTimeWarpingDistanceIndicator.Config raw = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(5),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE);

        Num shapeDistance = new DynamicTimeWarpingDistanceIndicator(first, shifted, 6, shape).getValue(11);
        Num rawDistance = new DynamicTimeWarpingDistanceIndicator(first, shifted, 6, raw).getValue(11);

        assertNumEquals(numFactory.zero(), shapeDistance, 1.0e-12);
        assertTrue(rawDistance.isPositive());
    }

    @Test
    public void constantSequencesHaveZeroShapeDistanceRegardlessOfLevel() {
        BarSeries series = series(12);
        Indicator<Num> first = indicator(series, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5);
        Indicator<Num> second = indicator(series, 500, 500, 500, 500, 500, 500, 500, 500, 500, 500, 500, 500);
        DynamicTimeWarpingDistanceIndicator.Config shape = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.Z_SCORE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(5),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        Num distance = new DynamicTimeWarpingDistanceIndicator(first, second, 6, shape).getValue(11);

        assertNumEquals(numFactory.zero(), distance, 1.0e-12);
    }

    @Test
    public void constantVersusVaryingSequenceMeasuresShapeToZero() {
        BarSeries series = series(12);
        Indicator<Num> constant = indicator(series, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5);
        Indicator<Num> varying = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
        DynamicTimeWarpingDistanceIndicator.Config shape = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.Z_SCORE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(5),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        Num distance = new DynamicTimeWarpingDistanceIndicator(constant, varying, 6, shape).getValue(11);

        assertTrue(distance.isPositive());
    }

    @Test
    public void tinyMagnitudeWindowsZScoreLikeTheirScaledCounterparts() {
        // 在 1e-200 以下的值的平方偏差会趋近于零
        // 双精度；无需重新缩放，以下两个窗口将被误分类为常量，并得到一个零形状距离。
        BarSeries series = series(12);
        Indicator<Num> tinyLinear = indicator(series, 1e-200, 2e-200, 3e-200, 4e-200, 5e-200, 6e-200, 7e-200, 8e-200,
                9e-200, 1e-199, 1.1e-199, 1.2e-199);
        Indicator<Num> tinyFlat = indicator(series, 1e-200, 1e-200, 1e-200, 1e-200, 1e-200, 1e-200, 1e-200, 1e-200,
                1e-200, 1e-200, 1e-200, 1.2e-199);
        Indicator<Num> plainLinear = indicator(series, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
        Indicator<Num> plainFlat = indicator(series, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 12);
        DynamicTimeWarpingDistanceIndicator.Config shape = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.Z_SCORE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(5),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        Num tinyDistance = new DynamicTimeWarpingDistanceIndicator(tinyLinear, tinyFlat, 6, shape).getValue(11);
        Num plainDistance = new DynamicTimeWarpingDistanceIndicator(plainLinear, plainFlat, 6, shape).getValue(11);

        // Z 分数具有尺度不变性：两者具有相同的形状。
        assertNumEquals(plainDistance, tinyDistance, 1.0e-9);
        assertTrue(tinyDistance.isPositive());
    }

    @Test
    public void squaredRawLocalCostUnderflowReportsNaNInsteadOfZero() {
        // 非零的 delta 值约为 1e-200，平方后趋于零，精度为双精度；
        // 将其判定为完全相同会违反“零均值相同”的约定，因此成本为 NaN，距离则无法定义。十进制算术会保留平方值，并报告实际的正距离。
        BarSeries series = series(2);
        Indicator<Num> first = indicator(series, 0, 0);
        Indicator<Num> second = indicator(series, 1e-200, 1e-200);
        DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE);

        Num distance = new DynamicTimeWarpingDistanceIndicator(first, second, 2, config).getValue(1);

        if (numFactory instanceof DoubleNumFactory) {
            assertTrue(distance.isNaN());
        } else {
            assertTrue(distance.isPositive());
        }
    }

    @Test
    public void undefinedCellsAreUnreachablePredecessors() {
        // 中心单元格的平方次正规 delta 向下舍入到双精度中的 NaN。NaN 单元格不得阻塞其周围的有限锚定路径 (0,0) -> (0,1) ->
        // (1,2) -> (2,2)：DoubleNum 报告中提到
        // 绕路成本 1.0。DecimalNum 使中心单元格保持有限（MIN_VALUE 的平方），并选择更便宜的对角线路径，报告 MIN_VALUE 的平方。
        BarSeries series = series(3);
        Indicator<Num> first = indicator(series, 0, Double.MIN_VALUE, 1);
        Indicator<Num> second = indicator(series, 0, 0, 1);
        DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(1),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE);

        Num distance = new DynamicTimeWarpingDistanceIndicator(first, second, 3, config).getValue(2);

        if (numFactory instanceof DoubleNumFactory) {
            assertNumEquals(numFactory.numOf(1), distance, 1.0e-12);
        } else {
            Num expected = numFactory.numOf(Double.MIN_VALUE).multipliedBy(numFactory.numOf(Double.MIN_VALUE));
            assertNumEquals(expected, distance, 1.0e-12);
        }
    }

    @Test
    public void undefinedOriginYieldsUndefinedDistance() {
        // 回归检验：原点处的平方次正规 Delta 在双精度模式下小于 NaN。对齐方式无法开始
        // 在原点处，因此距离是不确定的；扫描不得在后续单元格处重新开始路径，并报告一个逐渐减小的距离，从而让序列的起始点保持未定义状态。三个样本的形状覆盖了那些对角线前驱为不可达原点的后续单元格：这些单元格的路径也必须是未定义的。DecimalNum
        // 保持不变。
        // 平方后的差异表示范围，并报告真实的正数距离。
        BarSeries series = series(2);
        Indicator<Num> first = indicator(series, Double.MIN_VALUE, 1);
        Indicator<Num> second = indicator(series, 0, 1);
        BarSeries longerSeries = series(3);
        Indicator<Num> longerFirst = indicator(longerSeries, Double.MIN_VALUE, 0, 1);
        Indicator<Num> longerSecond = indicator(longerSeries, 0, 0, 1);
        DynamicTimeWarpingDistanceIndicator.Config raw = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(1),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE);
        DynamicTimeWarpingDistanceIndicator.Config normalized = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(1),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        Num rawDistance = new DynamicTimeWarpingDistanceIndicator(first, second, 2, raw).getValue(1);
        Num normalizedDistance = new DynamicTimeWarpingDistanceIndicator(first, second, 2, normalized).getValue(1);
        Num rawLongerDistance = new DynamicTimeWarpingDistanceIndicator(longerFirst, longerSecond, 3, raw).getValue(2);
        Num normalizedLongerDistance = new DynamicTimeWarpingDistanceIndicator(longerFirst, longerSecond, 3, normalized)
                .getValue(2);

        if (numFactory instanceof DoubleNumFactory) {
            assertTrue(rawDistance.isNaN());
            assertTrue(normalizedDistance.isNaN());
            assertTrue(rawLongerDistance.isNaN());
            assertTrue(normalizedLongerDistance.isNaN());
        } else {
            Num expected = numFactory.numOf(Double.MIN_VALUE).multipliedBy(numFactory.numOf(Double.MIN_VALUE));
            assertNumEquals(expected, rawDistance, 1.0e-12);
            assertTrue(normalizedDistance.isPositive());
            assertNumEquals(expected, rawLongerDistance, 1.0e-12);
            assertTrue(normalizedLongerDistance.isPositive());
        }
    }

    @Test
    public void absolutePathLengthNormalizationUnderflowReportsNaNInsteadOfZero() {
        // 将最小的正数双数除以一个三格路径的溢出情况
        // 必须确保不同的序列不会被报告为相同。
        // DecimalNum 表示最小的正数，因此相同的固定值会得到一个正数距离，而不是一个未定义的值。
        BarSeries series = series(3);
        Indicator<Num> first = indicator(series, 0, 0, 0);
        Indicator<Num> second = indicator(series, 0, 0, Double.MIN_VALUE);
        DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        Num distance = new DynamicTimeWarpingDistanceIndicator(first, second, 3, config).getValue(2);

        if (numFactory instanceof DoubleNumFactory) {
            assertTrue(distance.isNaN());
        } else {
            assertTrue(distance.isPositive());
        }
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
        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(unstable, unstable, 2,
                new DynamicTimeWarpingDistanceIndicator.Config(
                        DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                        DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                        DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                        DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE));

        assertTrue(dtw.getValue(10).isNaN());
        assertTrue(dtw.getValue(11).isNaN());
        assertTrue(dtw.getValue(12).isNaN());
        assertNumEquals(numFactory.zero(), dtw.getValue(13), 1.0e-12);
    }

    @Test
    public void widerBandNeverScoresWorseThanNarrowerBand() {
        BarSeries series = series(12);
        Indicator<Num> first = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
        Indicator<Num> second = indicator(series, 0, 2, 1, 3, 5, 4, 6, 8, 7, 9, 11, 10);
        DynamicTimeWarpingDistanceIndicator.Config narrow = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE);
        DynamicTimeWarpingDistanceIndicator.Config wide = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(5),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE);

        Num narrowDistance = new DynamicTimeWarpingDistanceIndicator(first, second, 6, narrow).getValue(11);
        Num wideDistance = new DynamicTimeWarpingDistanceIndicator(first, second, 6, wide).getValue(11);

        assertTrue(wideDistance.isLessThanOrEqual(narrowDistance), "wider band should not score worse");
    }

    @Test
    public void returnsNaNForUnavailableOrNonFiniteWindows() {
        BarSeries series = series(12);
        Indicator<Num> first = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
        Indicator<Num> second = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(first, second, 6,
                DEFAULT_CONFIG);

        // 不稳定 K 线边界以下的索引（barCount - 1 = 5）
        assertTrue(dtw.getValue(4).isNaN());
        assertTrue(dtw.getValue(0).isNaN());
        // 在边界处，采用稳定的路径：第一个窗口
        // [0..5] 保持相同的值，因此z 分数距离为零。
        assertNumEquals(numFactory.zero(), dtw.getValue(5), 1.0e-12);

        // 非有限窗口值会污染结果。
        List<Num> nonFinite = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            nonFinite.add(numFactory.numOf(i));
        }
        // 索引 8 位于评估窗口[6..11]内。
        nonFinite.set(8, org.ta4j.core.num.NaN.NaN);
        Indicator<Num> poisoned = new MockIndicator(series, nonFinite);
        DynamicTimeWarpingDistanceIndicator poisonedDtw = new DynamicTimeWarpingDistanceIndicator(first, poisoned, 6,
                DEFAULT_CONFIG);
        assertTrue(poisonedDtw.getValue(11).isNaN());
    }

    @Test
    public void unstableBarCountCoversBothIndicatorsAndWindow() {
        BarSeries series = series(12);
        Indicator<Num> first = mockIndicator(series, 3, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
        Indicator<Num> second = mockIndicator(series, 2, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(first, second, 6,
                DEFAULT_CONFIG);

        assertEquals(3 + 6 - 1, dtw.getCountOfUnstableBars());

        // 在边界前的第一个指标的窗口[2..7]仍然处于不稳定区域，因此距离无法定义……
        assertTrue(dtw.getValue(7).isNaN());
        // 在边界处，组合窗口[3..8]对两个指标来说都是完全稳定的：相同的数值得分为零。
        assertNumEquals(numFactory.zero(), dtw.getValue(8), 1.0e-12);
    }

    @Test
    public void rejectsInvalidConfiguration() {
        BarSeries series = series(12);
        Indicator<Num> first = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);

        assertThrows(NullPointerException.class, () -> new DynamicTimeWarpingDistanceIndicator(first, first, 6, null));
        assertThrows(NullPointerException.class,
                () -> new DynamicTimeWarpingDistanceIndicator.Config(null,
                        DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                        DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(1),
                        DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE));
        assertThrows(NullPointerException.class,
                () -> new DynamicTimeWarpingDistanceIndicator.Config(
                        DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE, null,
                        DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(1),
                        DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE));
        assertThrows(NullPointerException.class,
                () -> new DynamicTimeWarpingDistanceIndicator.Config(
                        DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                        DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE, null,
                        DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE));
        assertThrows(NullPointerException.class,
                () -> new DynamicTimeWarpingDistanceIndicator.Config(
                        DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                        DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                        DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(1), null));
        assertThrows(IllegalArgumentException.class,
                () -> DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(-1));
        assertThrows(IllegalArgumentException.class,
                () -> new DynamicTimeWarpingDistanceIndicator.WarpingWindow(1, true));
        assertThrows(IllegalArgumentException.class,
                () -> new DynamicTimeWarpingDistanceIndicator(first, first, 1, DEFAULT_CONFIG));
        // 如果在 JVM 的数组上限处尝试创建窗口，将会因 OutOfMemoryError 错误（"请求的数组大小超过虚拟机限制"）而失败。
        // 配对样本已得到支持；构造方法必须在前期就拒绝它。
        assertThrows(IllegalArgumentException.class,
                () -> new DynamicTimeWarpingDistanceIndicator(first, first, Integer.MAX_VALUE, DEFAULT_CONFIG));
    }

    @Test
    public void constructorRejectsImpracticalBarCount() {
        // 一个在结构上有效但不可行的窗口将会呈现出来。
        // 每次评估约 150 MB 的工作集（窗口数组、动态规划成本/长度）
        // 行数，以及每个单元格的成本对象）；构造方法必须在首次评估时拒绝它，而不是在第一次评估时耗尽典型的堆。
        BarSeries series = series(12);
        Indicator<Num> first = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> new DynamicTimeWarpingDistanceIndicator(first, first, 1_000_001, DEFAULT_CONFIG));
        assertTrue(exception.getMessage().contains("practical DTW window bound"));
    }

    @Test
    public void rejectsIndicatorsOnDifferentSeries() {
        BarSeries firstSeries = series(12);
        BarSeries secondSeries = series(12);
        Indicator<Num> first = indicator(firstSeries, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
        Indicator<Num> second = indicator(secondSeries, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);

        assertThrows(IllegalArgumentException.class,
                () -> new DynamicTimeWarpingDistanceIndicator(first, second, 6, DEFAULT_CONFIG));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void serializesAndRestoresFromJson() {
        BarSeries series = series(12);
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        SMAIndicator average = new SMAIndicator(close, 2);
        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(close, average, 4,
                new DynamicTimeWarpingDistanceIndicator.Config(
                        DynamicTimeWarpingDistanceIndicator.SequenceNormalization.Z_SCORE,
                        DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                        DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(2),
                        DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH));

        Indicator<Num> restored = (Indicator<Num>) Indicator.fromJson(series, dtw.toJson());

        assertTrue(restored instanceof DynamicTimeWarpingDistanceIndicator);
        assertNumEquals(dtw.getValue(6), restored.getValue(6), 1.0e-12);
        assertEquals(dtw.getCountOfUnstableBars(), restored.getCountOfUnstableBars());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void restoresFromDescriptorWithCanonicalEquality() {
        BarSeries series = series(12);
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        SMAIndicator average = new SMAIndicator(close, 2);
        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(close, average, 4,
                new DynamicTimeWarpingDistanceIndicator.Config(
                        DynamicTimeWarpingDistanceIndicator.SequenceNormalization.Z_SCORE,
                        DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                        DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(2),
                        DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH));

        Indicator<Num> restored = (Indicator<Num>) IndicatorSerialization.fromDescriptor(series, dtw.toDescriptor());

        // 扁平化的重建构造方法和临时配置仍必须产生原始指标的规范描述符。
        assertTrue(restored instanceof DynamicTimeWarpingDistanceIndicator);
        assertEquals(dtw.toDescriptor(), restored.toDescriptor());
        assertNumEquals(dtw.getValue(6), restored.getValue(6), 1.0e-12);
        assertEquals(dtw.getCountOfUnstableBars(), restored.getCountOfUnstableBars());
    }

    @Test
    public void extremeFiniteValuesZScoreWithoutOverflow() {
        BarSeries series = series(12);
        // 在 +/-1e308 的值的平方偏差会导致双精度数的溢出
        // 范围；在矩之前进行重新缩放可以在两个 Num 工厂下保持z 分数有限，因此距离是一个数字，而不是 NaN。
        Indicator<Num> extreme = indicator(series, 1e308, -1e308, 1e308, -1e308, 1e308, -1e308, 1e308, -1e308, 1e308,
                -1e308, 1e308, -1e308);
        Indicator<Num> plain = indicator(series, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11);

        DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.Z_SCORE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(5),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(extreme, plain, 6, config);
        assertFalse(dtw.getValue(11).isNaN());
        assertTrue(dtw.getValue(11).isGreaterThanOrEqual(numFactory.zero()));
        // 相同的极端窗口具有零形状距离
        DynamicTimeWarpingDistanceIndicator same = new DynamicTimeWarpingDistanceIndicator(extreme, extreme, 6, config);
        assertNumEquals(numFactory.zero(), same.getValue(11), 1.0e-12);
    }

    @Test
    public void diagonalTieBreakPrefersTheDiagonalPredecessor() {
        BarSeries series = series(4);
        // 窗口[2..3]包含有区分性的配对数据；前导 K 线属于填充部分。
        Indicator<Num> first = indicator(series, 5, 5, 0, 1);
        Indicator<Num> second = indicator(series, 5, 5, 0, 0);
        DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(2),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        // 本地成本：c(0,0)=0，c(0,1)=0，c(1,0)=1，c(1,1)=1，因此
        // 在长度 1 时，accumulated D(0,0)=0；在长度 2 时，D(0,1)=0；
        // D(1,0)=1，长度为 2。在单元格(1,1)处，对角线和垂直方向
        // 在均值的连续平均值为 0 的情况下，较短的对角线路径获胜，其长度为 2，均值为 1/2；而垂直路径的均值为 1/3，水平路径的均值为
        // 2/3。因此，路径长度归一化后的距离应为 1/2，而不是水平路径的 1。
        Num distance = new DynamicTimeWarpingDistanceIndicator(first, second, 2, config).getValue(3);
        assertNumEquals(numFactory.numOf(0.5), distance, 1.0e-12);
    }

    @Test
    public void matchesBruteForceMinimumOverAllMonotonicPaths() {
        Random random = new Random(20260809L);
        for (int trial = 0; trial < 20; trial++) {
            int windowSize = 3 + random.nextInt(3);
            double[] firstValues = new double[windowSize];
            double[] secondValues = new double[windowSize];
            for (int i = 0; i < windowSize; i++) {
                firstValues[i] = random.nextInt(9) - 4;
                secondValues[i] = random.nextInt(9) - 4;
            }
            BarSeries series = series(windowSize);
            Indicator<Num> first = indicator(series, firstValues);
            Indicator<Num> second = indicator(series, secondValues);
            int radius = trial % 3;
            // 详尽的判断标准，是最小总误差的基准真值
            // 路径成本；路径长度标准化成本会与全矩阵参考值进行比较，因为最小化总成本和最小化成本与长度的比率是两个不同的目标。
            DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                    trial % 2 == 0 ? DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE
                            : DynamicTimeWarpingDistanceIndicator.SequenceNormalization.Z_SCORE,
                    trial % 2 == 0 ? DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE
                            : DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                    DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(radius),
                    DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE);

            Num production = new DynamicTimeWarpingDistanceIndicator(first, second, windowSize, config)
                    .getValue(windowSize - 1);
            BruteForceResult oracle = bruteForceMinimum(firstValues, secondValues, radius, config);
            assertNumEquals(oracle.cost, production, 1.0e-9);
        }
    }

    @Test
    public void matchesFullMatrixDynamicProgrammingAcrossConfigs() {
        Random random = new Random(454L);
        for (int trial = 0; trial < 10; trial++) {
            int windowSize = 5 + random.nextInt(3);
            double[] firstValues = new double[windowSize];
            double[] secondValues = new double[windowSize];
            for (int i = 0; i < windowSize; i++) {
                firstValues[i] = random.nextInt(9) - 4;
                secondValues[i] = random.nextInt(9) - 4;
            }
            BarSeries series = series(windowSize);
            Indicator<Num> first = indicator(series, firstValues);
            Indicator<Num> second = indicator(series, secondValues);
            boolean unconstrained = trial % 3 == 2;
            DynamicTimeWarpingDistanceIndicator.WarpingWindow window = unconstrained
                    ? DynamicTimeWarpingDistanceIndicator.WarpingWindow.unconstrained()
                    : DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(trial % 3);
            DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                    trial % 2 == 0 ? DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE
                            : DynamicTimeWarpingDistanceIndicator.SequenceNormalization.Z_SCORE,
                    trial % 2 == 0 ? DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE
                            : DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                    window, trial % 2 == 0 ? DynamicTimeWarpingDistanceIndicator.PathCostNormalization.NONE
                            : DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

            Num production = new DynamicTimeWarpingDistanceIndicator(first, second, windowSize, config)
                    .getValue(windowSize - 1);
            BruteForceResult oracle = fullMatrixDp(firstValues, secondValues, window, config);

            assertNumEquals(oracle.cost, production, 1.0e-9);
        }
    }

    @Test
    public void unstableBoundaryAboveIntRangeStaysUnavailable() {
        // 来源不稳定，通过 Integer.MAX_VALUE 进行饱和处理
        // 边界；当 barCount = 2 时，确切的边界为 MAX_VALUE + 1，
        // 无法被任何整数索引所触及的。可用性必须使用精确的长边界，以避免饱和计数导致 MAX_VALUE 位置的窗口看起来不完整。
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
        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(unstable, unstable, 2,
                DEFAULT_CONFIG);

        assertEquals(Integer.MAX_VALUE, dtw.getCountOfUnstableBars());
        assertTrue(dtw.getValue(Integer.MAX_VALUE).isNaN());
    }

    private static final class BruteForceResult {

        final Num cost;

        BruteForceResult(Num cost) {
            this.cost = cost;
        }
    }

    /**
     * 遍历带状区域内的每一个单调路径，并返回其最小成本。不依赖于任何平局打破顺序的规则。
     */
    private BruteForceResult bruteForceMinimum(double[] first, double[] second, int radius,
            DynamicTimeWarpingDistanceIndicator.Config config) {
        double[] firstSequence = normalizeForOracle(first, config.normalization());
        double[] secondSequence = normalizeForOracle(second, config.normalization());
        List<int[]> path = new ArrayList<>();
        Num best = enumerate(firstSequence, secondSequence, radius, config, 0, 0, path, null);
        return new BruteForceResult(best);
    }

    private Num enumerate(double[] first, double[] second, int radius,
            DynamicTimeWarpingDistanceIndicator.Config config, int i, int j, List<int[]> path, Num best) {
        path.add(new int[] { i, j });
        if (i == first.length - 1 && j == second.length - 1) {
            Num cost = pathCost(first, second, config, path);
            if (best == null || cost.isLessThan(best)) {
                best = cost;
            }
        } else {
            int[][] moves = { { 1, 1 }, { 1, 0 }, { 0, 1 } };
            for (int[] move : moves) {
                int nextI = i + move[0];
                int nextJ = j + move[1];
                if (nextI < first.length && nextJ < second.length && Math.abs(nextI - nextJ) <= radius) {
                    best = enumerate(first, second, radius, config, nextI, nextJ, path, best);
                }
            }
        }
        path.remove(path.size() - 1);
        return best;
    }

    private Num pathCost(double[] first, double[] second, DynamicTimeWarpingDistanceIndicator.Config config,
            List<int[]> path) {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num cost = factory.zero();
        int pathLength = path.size();
        for (int[] cell : path) {
            Num firstValue = factory.numOf(first[cell[0]]);
            Num secondValue = factory.numOf(second[cell[1]]);
            Num delta = firstValue.minus(secondValue);
            Num local = config.localDistance() == DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE
                    ? delta.abs()
                    : delta.multipliedBy(delta);
            cost = cost.plus(local);
        }
        if (config
                .pathCostNormalization() == DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH) {
            cost = cost.dividedBy(factory.numOf(pathLength));
        }
        return cost;
    }

    /**
     * 采用全矩阵动态规划方法，并采用已记录的确定性判罚规则：
     * 严格遵循低成本优先的原则，其次是成本相等但路径更短的情况，如果两者都符合条件，则通过对角线、垂直、水平的方式解决优先级问题。这与两行实现的方案无关。
     */
    private BruteForceResult fullMatrixDp(double[] first, double[] second,
            DynamicTimeWarpingDistanceIndicator.WarpingWindow warpingWindow,
            DynamicTimeWarpingDistanceIndicator.Config config) {
        double[] firstSequence = normalizeForOracle(first, config.normalization());
        double[] secondSequence = normalizeForOracle(second, config.normalization());
        int sampleCount = first.length;
        NumFactory factory = DoubleNumFactory.getInstance();
        Num[][] costs = new Num[sampleCount][sampleCount];
        int[][] lengths = new int[sampleCount][sampleCount];
        for (int i = 0; i < sampleCount; i++) {
            for (int j = 0; j < sampleCount; j++) {
                if (!warpingWindow.inBand(i, j)) {
                    continue;
                }
                Num local = localCost(factory, firstSequence[i], secondSequence[j], config.localDistance());
                Num bestCost = null;
                int bestLength = 0;
                if (i > 0 && j > 0 && costs[i - 1][j - 1] != null) {
                    bestCost = costs[i - 1][j - 1];
                    bestLength = lengths[i - 1][j - 1];
                }
                if (i > 0 && costs[i - 1][j] != null
                        && better(costs[i - 1][j], lengths[i - 1][j], bestCost, bestLength)) {
                    bestCost = costs[i - 1][j];
                    bestLength = lengths[i - 1][j];
                }
                if (j > 0 && costs[i][j - 1] != null
                        && better(costs[i][j - 1], lengths[i][j - 1], bestCost, bestLength)) {
                    bestCost = costs[i][j - 1];
                    bestLength = lengths[i][j - 1];
                }
                if (bestCost == null) {
                    bestCost = factory.zero();
                    bestLength = 0;
                }
                costs[i][j] = local.plus(bestCost);
                lengths[i][j] = bestLength + 1;
            }
        }
        Num total = costs[sampleCount - 1][sampleCount - 1];
        if (config
                .pathCostNormalization() == DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH) {
            total = total.dividedBy(factory.numOf(lengths[sampleCount - 1][sampleCount - 1]));
        }
        return new BruteForceResult(total);
    }

    private static boolean better(Num candidateCost, int candidateLength, Num bestCost, int bestLength) {
        if (bestCost == null) {
            return true;
        }
        int comparison = candidateCost.compareTo(bestCost);
        return comparison < 0 || (comparison == 0 && candidateLength < bestLength);
    }

    private static Num localCost(NumFactory factory, double first, double second,
            DynamicTimeWarpingDistanceIndicator.LocalDistance localDistance) {
        Num delta = factory.numOf(first).minus(factory.numOf(second));
        return localDistance == DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE ? delta.abs()
                : delta.multipliedBy(delta);
    }

    private static double[] normalizeForOracle(double[] values,
            DynamicTimeWarpingDistanceIndicator.SequenceNormalization normalization) {
        if (normalization == DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE) {
            return values;
        }
        double mean = 0.0;
        for (double value : values) {
            mean += value;
        }
        mean /= values.length;
        double sumOfSquares = 0.0;
        for (double value : values) {
            double delta = value - mean;
            sumOfSquares += delta * delta;
        }
        double standardDeviation = Math.sqrt(sumOfSquares / values.length);
        double[] normalized = new double[values.length];
        if (standardDeviation == 0.0) {
            return normalized;
        }
        for (int i = 0; i < values.length; i++) {
            normalized[i] = (values[i] - mean) / standardDeviation;
        }
        return normalized;
    }

    @Test
    public void nearEndpointScaleKeepsZScoreShapeInvariance() {
        // [1, Math.nextDown(1)] 和 [1, 0] 仅在水平和尺度上有所不同，因此 z 评分必须将两个窗口都映射到 [1,
        // -1]，并且扭曲距离必须为 0。1 和 Math.nextDown(1)的确切平均值为 1 - 2^-54，
        // 这无法用常规方式表示，只能四舍五入到端点 1；
        // 将其具体化后，窗口将位于[0, -2^-53]之间，产生的z 分数将为[0, -根号(2)]，而距离将接近 0.5858，而不是 0。
        // DecimalNum 的 16 位上下文与[1, 0.9999999999999999]的输入相同，其平均值在那种精度下四舍五入为
        // 1，因此这种失败与工厂无关。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(new double[] { 0.0, 0.0, 1.0, Math.nextDown(1.0) })
                .build();
        Indicator<Num> first = indicator(series, 0.0, 0.0, 1.0, Math.nextDown(1.0));
        Indicator<Num> second = indicator(series, 0.0, 0.0, 1.0, 0.0);
        DynamicTimeWarpingDistanceIndicator.Config diagonal = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.Z_SCORE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);
        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(first, second, 2, diagonal);

        assertNumEquals(numFactory.zero(), dtw.getValue(3), 1.0e-12);
    }

    @Test
    public void floatBackedTotalsUseFloatCeiling() {
        // 回顾回归过程：溢出上限必须与委托域相匹配。一个以浮点数为后缀的累加器会将
        // numOf（Double.MAX_VALUE）转换为无穷大，这会默默地禁用减半保护机制，因此缩放后的总数值会无限增大，最终的平均值也就不再有限。如果使用
        // Float.MAX_VALUE 作为上限，那么缩放后的累积值就会无限增大。
        // 将操作数减半，并报告有限均值而非 NaN。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory)
                .withData(new double[] { 0.0, 0.0 })
                .build();
        List<Num> firstValues = new ArrayList<>(2);
        List<Num> secondValues = new ArrayList<>(2);
        firstValues.add(floatFactory.numOf(Float.MAX_VALUE));
        firstValues.add(floatFactory.numOf(Float.MAX_VALUE));
        secondValues.add(floatFactory.numOf(0));
        secondValues.add(floatFactory.numOf(0));
        Indicator<Num> first = new MockIndicator(series, firstValues);
        Indicator<Num> second = new MockIndicator(series, secondValues);
        DynamicTimeWarpingDistanceIndicator.Config diagonal = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);
        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(first, second, 2, diagonal);

        Num distance = dtw.getValue(1);
        assertFalse(distance.isNaN());
        assertTrue(distance.isPositive());
        assertNumEquals(floatFactory.numOf(Float.MAX_VALUE), distance, 1.0e-6);
    }

    @Test
    public void floatBackedSquaredReconstructionSplitsAtFloatExponentBound() {
        // 回顾回归结果：在规模 128 时，一个平方为 3e19 的浮点数值存在（真实均值 3e38
        // 仍然可表示），但结果重建在双精度数的上限（1023）处进行了分割，导致 pow2(128)等于浮点数的无穷大，并报告结果为
        // NaN。这种分割必须遵循委托方自己的精度上限（浮点数为 127 时）。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory)
                .withData(new double[] { 0.0, 0.0, 0.0 })
                .build();
        List<Num> firstValues = new ArrayList<>(3);
        List<Num> secondValues = new ArrayList<>(3);
        firstValues.add(floatFactory.numOf(3e19));
        firstValues.add(floatFactory.numOf(0));
        firstValues.add(floatFactory.numOf(0));
        secondValues.add(floatFactory.numOf(0));
        secondValues.add(floatFactory.numOf(0));
        secondValues.add(floatFactory.numOf(0));
        Indicator<Num> first = new MockIndicator(series, firstValues);
        Indicator<Num> second = new MockIndicator(series, secondValues);
        DynamicTimeWarpingDistanceIndicator.Config diagonal = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);
        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(first, second, 3, diagonal);

        Num distance = dtw.getValue(2);
        assertFalse(distance.isNaN());
        assertTrue(distance.isPositive());
        // 精确的平均值约为 3e38；浮点 ULP 大约为 4e31，因此相对偏移范围可以覆盖可表示的邻域。
        assertNumEquals(floatFactory.numOf(3e38), distance, 1.0e32);
    }

    @Test
    public void zeroCostCellsAfterAnOverflowingFirstCostKeepTheScaleBounded() {
        // 回顾回归过程：在首次填充后，数值为 MAX_VALUE *
        // 2^1，每个零成本的对角单元格都用于满足溢出保护机制（存储值和缩放上限都减半，同时缩放倍数增加），因此缩放倍数每填充一个单元格就增加一次，直到最终重建时出现溢出情况。
        // 剩余功率（2^(2050 - 1023)）并报告为
        // NaN，尽管真实平均值是有限的。保护装置必须将表示性总和与代理容量进行比较，而不是与除以已使用的指数的容量进行比较。
        NumFactory doubleFactory = DoubleNumFactory.getInstance();
        int sampleCount = 2050;
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory)
                .withData(new double[sampleCount])
                .build();
        double[] firstValues = new double[sampleCount];
        firstValues[0] = -Double.MAX_VALUE;
        double[] secondValues = new double[sampleCount];
        secondValues[0] = Double.MAX_VALUE;
        List<Num> first = new ArrayList<>(sampleCount);
        List<Num> second = new ArrayList<>(sampleCount);
        for (int i = 0; i < sampleCount; i++) {
            first.add(doubleFactory.numOf(firstValues[i]));
            second.add(doubleFactory.numOf(secondValues[i]));
        }
        Indicator<Num> firstIndicator = new MockIndicator(series, first);
        Indicator<Num> secondIndicator = new MockIndicator(series, second);
        DynamicTimeWarpingDistanceIndicator.Config diagonal = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.ABSOLUTE,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);
        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(firstIndicator,
                secondIndicator, sampleCount, diagonal);

        Num distance = dtw.getValue(sampleCount - 1);
        assertFalse(distance.isNaN());
        assertTrue(distance.isPositive());
        // 确切的平均值为 2 * MAX / 2050 = MAX / 1025，这一数值始终有限。
        assertNumEquals(doubleFactory.numOf(Double.MAX_VALUE / 1025.0), distance, 1.0e300);
    }

    @Test
    public void scaledAlignmentNeverMaterializesTheOverflowingPower() {
        // 审核回归：一个平方后的成本规模为 1024，即 1.4e154 倍的差异，而原本应该是有限的 1e308 的成本。通过将较小的数值除以
        // pow2(1024)来进行对齐，但这会导致溢出，并忽略该部分贡献，最终显示出的数值约为 9.8e307，而不是可表示的平均值
        // 1.48e308。这种对齐方式必须限制幂次的大小。
        // 将缩放域中的天花板值与当前值进行比较，以确保减半保护功能仍然生效。
        BarSeries series = series(2);
        Indicator<Num> first = indicator(series, 1.4e154, 1e154);
        Indicator<Num> second = indicator(series, 0, 0);
        DynamicTimeWarpingDistanceIndicator.Config config = new DynamicTimeWarpingDistanceIndicator.Config(
                DynamicTimeWarpingDistanceIndicator.SequenceNormalization.NONE,
                DynamicTimeWarpingDistanceIndicator.LocalDistance.SQUARED,
                DynamicTimeWarpingDistanceIndicator.WarpingWindow.sakoeChiba(0),
                DynamicTimeWarpingDistanceIndicator.PathCostNormalization.BY_PATH_LENGTH);

        Num distance = new DynamicTimeWarpingDistanceIndicator(first, second, 2, config).getValue(1);

        Num expected = numFactory.numOf("1.48e308");
        assertNumEquals(expected, distance, 1.0e-12);
    }

    private BarSeries series(int barCount) {
        double[] raw = new double[barCount];
        for (int i = 0; i < barCount; i++) {
            raw[i] = i;
        }
        return new MockBarSeriesBuilder().withNumFactory(numFactory).withData(raw).build();
    }

    private Indicator<Num> indicator(BarSeries series, double... values) {
        List<Num> nums = new ArrayList<>(values.length);
        for (double value : values) {
            nums.add(numFactory.numOf(value));
        }
        return new MockIndicator(series, nums);
    }

    private Indicator<Num> mockIndicator(BarSeries series, int unstableBars, double... values) {
        List<Num> nums = new ArrayList<>(values.length);
        for (double value : values) {
            nums.add(numFactory.numOf(value));
        }
        return new MockIndicator(series, unstableBars, nums);
    }
}
