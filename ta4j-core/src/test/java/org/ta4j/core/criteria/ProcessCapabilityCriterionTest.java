/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

import org.junit.jupiter.api.Test;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.statistics.SinglePrecisionNumFactory;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.mocks.MockBarBuilder;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class ProcessCapabilityCriterionTest extends AbstractCriterionTest {

    public ProcessCapabilityCriterionTest(NumFactory numFactory) {
        super(params -> {
            if (params.length == 1) {
                return new ProcessCapabilityCriterion((Number) params[0]);
            }
            return new ProcessCapabilityCriterion((Number) params[0], (Number) params[1]);
        }, numFactory);
    }

    @Test
    public void calculatesCpkOverClosedPositions() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 110, 104.5, 114.95, 100, 95)
                .build();
        // 总收益率为 1.10、1.10、0.95：mu = 1.05，sigma^2 = 0.005。
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series), Trade.buyAt(4, series), Trade.sellAt(5, series));

        AnalysisCriterion cpk = getCriterion(0.9, 1.15);
        assertNumEquals(0.1 / (3 * Math.sqrt(0.005)), cpk.calculate(series, tradingRecord));

        AnalysisCriterion oneSided = getCriterion(0.9);
        assertNumEquals(0.15 / (3 * Math.sqrt(0.005)), oneSided.calculate(series, tradingRecord));
    }

    @Test
    public void scoresArePinnedToMultiplicativeReturns() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 110, 104.5, 114.95, 100, 95)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series), Trade.buyAt(4, series), Trade.sellAt(5, series));
        ProcessCapabilityCriterion cpk = new ProcessCapabilityCriterion(0.9, 1.15);
        assertEquals(ReturnRepresentation.MULTIPLICATIVE, cpk.getReturnRepresentation().orElseThrow());
        Num expected = cpk.calculate(series, tradingRecord);

        ReturnRepresentation original = ReturnRepresentationPolicy.getDefaultRepresentation();
        try {
            ReturnRepresentationPolicy.setDefaultRepresentation(ReturnRepresentation.DECIMAL);
            assertNumEquals(expected, cpk.calculate(series, tradingRecord));
        } finally {
            ReturnRepresentationPolicy.setDefaultRepresentation(original);
        }
    }

    @Test
    public void returnsZeroWhenGrossReturnsHaveNoVariance() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 100, 100, 100, 100, 100)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series), Trade.buyAt(4, series), Trade.sellAt(5, series));

        AnalysisCriterion cpk = getCriterion(0.9, 1.15);
        assertNumEquals(0, cpk.calculate(series, tradingRecord));
    }

    @Test
    public void extremeGrossReturnsScoreZero() {
        // 两种毛收益均等于 MAX / 1e-300：DoubleNum 溢出
        // 返回时，平均值变为非有限值，分析指标分数为零；
        // DecimalNum 保持有限，且方差为零（即为零）。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1e-300, Double.MAX_VALUE, 1e-300, Double.MAX_VALUE)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion cpk = getCriterion(0.9, 1.15);
        assertNumEquals(0, cpk.calculate(series, tradingRecord));
    }

    @Test
    public void wideFiniteDispersionDoesNotOverflowSquaring() {
        // 毛收益为 1e200 和 2e200，限制为 0 和 3e200：总体标准差 为 5e199，Cpk 为 1，但每个简单的平方偏差
        // 溢出 DoubleNum; 规范化计算不得崩溃。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 1e200, 2, 4e200).build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion cpk = getCriterion(0, 3e200);
        assertNumEquals(1, cpk.calculate(series, tradingRecord));
    }

    @Test
    public void returnsZeroWithoutClosedPositions() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(100, 110, 121, 133.1).build();

        AnalysisCriterion cpk = getCriterion(0.9, 1.15);
        assertNumEquals(0, cpk.calculate(series, new BaseTradingRecord()));
    }

    @Test
    public void higherCpkIsBetter() {
        AnalysisCriterion cpk = getCriterion(0.9, 1.15);

        assertTrue(cpk.betterThan(numOf(1.5), numOf(1.0)));
    }

    @Test
    public void meanOverflowDoesNotCollapseCapability() {
        // 毛收益率 1e308 和 1.4e308，上限分别为 0 和 1.7e308：Cpk 是
        // 5/6，但简单的平均和会导致 DoubleNum 溢出到无穷大；以十进制表示的平均值恢复必须保持分数不变。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 1e308, 1, 1.4e308).build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion cpk = getCriterion(0, 1.7e308);
        assertNumEquals(numOf(5).dividedBy(numOf(6)), cpk.calculate(series, tradingRecord), 1e-9);
    }

    @Test
    public void adjacentMaximumReturnsRecoverOverflowingMeanInDecimal() {
        // 两个有限的长期收益率是相邻的双数，其和溢出。
        // 在将每个返回值按最大值进行标准化后计算平均值时，两个标准化值都变为均值 1，但得到的 Cpk 值却错误（约为
        // 4.25e15）。对于两个观测值，总体σ是它们绝对差的一半，因此(x1 + x2) / (3 * |x1 - x2|)的结果大约为 6.00e15。
        double upperReturn = Double.MAX_VALUE;
        double lowerReturn = Math.nextDown(upperReturn);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, upperReturn, 1, lowerReturn)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        Num capability = getCriterion(0).calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        if (numFactory instanceof DoubleNumFactory) {
            BigDecimal upper = BigDecimal.valueOf(upperReturn);
            BigDecimal lower = BigDecimal.valueOf(lowerReturn);
            BigDecimal expected = upper.add(lower)
                    .divide(upper.subtract(lower).abs().multiply(BigDecimal.valueOf(3)), MathContext.DECIMAL128);
            double tolerance = expected.doubleValue() * 1e-12;
            assertEquals(expected.doubleValue(), capability.doubleValue(), tolerance);
            assertTrue(capability.isGreaterThan(numOf(5.9e15)));
            assertTrue(capability.isLessThan(numOf(6.1e15)));
        } else {
            // 默认 DecimalNum 的精确度在分析指标之前会将两个输入的双精度数转换为相同的值，因此其最终结果仍然遵循零分散规则，而不是进入均值恢复。
            assertTrue(capability.isZero());
        }
    }

    @Test
    public void threeSigmaOverflowKeepsFiniteCapability() {
        // 总收益率为 1e307 到 1.7e308，上限为 0 到 1.79e308：平均值
        // 9e307 和 sigma 8e307 都是有限的，但是 3 * sigma 会导致溢出，结果为 DoubleNum；
        // 超出安全范围的每比率缩放必须保持 Cpk 为 89/240，而不是使两个比率都降为零。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 1e307, 1, 1.7e308).build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion cpk = getCriterion(0, 1.79e308);
        assertNumEquals(numOf(89).dividedBy(numOf(240)), cpk.calculate(series, tradingRecord), 1e-6);
    }

    @Test
    public void subUnitSigmaKeepsFiniteCapability() {
        // 毛收益为 0.5 和 1.5，并有一个单边下限
        // -Double.MAX_VALUE: 均值为 1，标准差为 0.5 时，分子会达到最大值，
        // 所以先除以 sigma，即使最终 Cpk 会溢出
        // (MAX / 1.5)是可以表示的数值；先将其除以三可以使其保持有限。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 0.5, 1, 1.5).build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion cpk = getCriterion(-Double.MAX_VALUE);
        Num capability = cpk.calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        Num expected = numFactory.numOf(Double.MAX_VALUE)
                .dividedBy(numFactory.numOf(3))
                .dividedBy(numFactory.numOf(0.5));
        assertNumEquals(expected, capability, expected.doubleValue() * 1e-9);
    }

    @Test
    public void limitDistanceOverflowKeepsFiniteCapability() {
        // 毛收益为 5e307，同时达到 1.5e308，且有一个单侧下限为
        // -1e308：平均值 1e308，标准差 5e307，使得平均值-lsl 溢出
        // +尽管真实的 Cpk 为 4/3，但规模感知的每比率形式必须保持能力为有限值。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 5e307, 1, 1.5e308).build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion cpk = getCriterion(-1e308);
        Num capability = cpk.calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        assertNumEquals(numFactory.numOf(4).dividedBy(numFactory.numOf(3)), capability, 1e-9);
    }

    @Test
    public void limitOverflowKeepsFiniteCapability() {
        // 毛收益为 1e307 和 1.7e308，单边的下限为
        // -1e400: DoubleNum 在采取任何行动之前，将限制值直接设置为-Infinity
        // 将有限的 Cpk（约 4.17e91）缩放到
        // +无限；在缩小之前，必须根据偏差比例对原始限制进行缩放。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 1e307, 1, 1.7e308).build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion cpk = getCriterion(new BigDecimal("-1e400"));
        Num capability = cpk.calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        assertTrue(capability.isGreaterThan(numOf(4e91)));
        assertTrue(capability.isLessThan(numOf(4.2e91)));
    }

    @Test
    public void twoSidedLimitOverflowKeepsFiniteCapability() {
        // 当两个限制都超出双范围时，上限是限制值，两者都必须根据偏差比例进行归一化。
        // 在缩小之前：Cpk = (1e400 - 9e307) / (1.7e308 * 3 * sigma)
        // 数值约为 4.17e91，而非无穷大。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 1e307, 1, 1.7e308).build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion cpk = getCriterion(new BigDecimal("-1e400"), new BigDecimal("1e400"));
        Num capability = cpk.calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        assertTrue(capability.isGreaterThan(numOf(4e91)));
        assertTrue(capability.isLessThan(numOf(4.2e91)));
    }

    @Test
    public void unrepresentableLimitScalesThroughFullDenominator() {
        // 毛收益为 1 和-1，下限为-2e308：这个下限会超出 DoubleNum，即使仅通过偏差比例来缩放，仍然会超出范围，尽管真实的 Cpk 为(2e308
        // / 3，大约
        // 6.67e307)是可以表示的；在缩小之前，必须先将原始限制值除以完整的 3*西格玛分母。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 1, 2).build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.sellAt(2, series), Trade.buyAt(3, series));

        AnalysisCriterion cpk = getCriterion(new BigDecimal("-2e308"));
        Num capability = cpk.calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        assertTrue(capability.isGreaterThan(numOf(6.6e307)));
        assertTrue(capability.isLessThan(numOf(6.7e307)));
    }

    @Test
    public void subUnitScaleDistanceOverflowFallsBackToProductDenominator() {
        // 毛收益为 0.4 和-0.4，下限为 1.7e308：即使仅考虑子单位偏差，有限距离也能达到-4.25e308（溢出）。而完整的 Cpk
        // 值为-1.7e308 / 1.2。
        // 可以表示；回退值必须除以比例 * 3 * scaledSigma 的乘积。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 1.4, 0.5, 0.7).build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.sellAt(2, series), Trade.buyAt(3, series));

        AnalysisCriterion cpk = getCriterion(1.7e308);
        Num capability = cpk.calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        assertTrue(capability.isLessThan(numOf(-1.4e308)));
        assertTrue(capability.isGreaterThan(numOf(-1.5e308)));
    }

    @Test
    public void hugeOpposingReturnsKeepFiniteCapability() {
        // 三个盈利的多头持仓，每个盈利额为 MAX，以及一个亏损的空头持仓，其亏损额为(2 - MAX)。这样的组合产生的平均盈利接近 MAX/2，其标准差为
        // sqrt(3)/2 * MAX。将平均盈利从亏损收益中减去，即可得到最终的收益。
        // 溢出 DoubleNum(|2 - MAX - MAX / 2| = 1.5 * MAX)，所以
        // 偏差值必须经过缩放后，再减去；在 0 和 MAX 的限制下，真实的 Cpk 为 1 / (3 * sqrt(3))。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, Double.MAX_VALUE, 1, Double.MAX_VALUE, 1, Double.MAX_VALUE, 1, Double.MAX_VALUE)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series), Trade.buyAt(4, series), Trade.sellAt(5, series),
                Trade.sellAt(6, series), Trade.buyAt(7, series));

        AnalysisCriterion cpk = getCriterion(0, Double.MAX_VALUE);
        Num capability = cpk.calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        assertNumEquals(numFactory.numOf(1).dividedBy(numFactory.numOf(3).multipliedBy(numFactory.numOf(Math.sqrt(3)))),
                capability, 1e-9);
    }

    @Test
    public void closeSpecificationDistanceKeepsPositiveCapability() {
        // 三个总收入分别为 3.0452032506296296e261 和另一个为 3.04520325062963e261：这两个数值仅相差一个双
        // ulp（4.37e245），因此在进行减法运算之前，将每个操作数除以三，结果会四舍五入为相同的值。这样一来，即使差值为正且可表示，也能将最高有效位降至零。
        // 同符号的操作数在缩放之前必须先相减。DoubleNum
        // 保持一定的最小距离，并且必须获得积极的评分能力；
        // DecimalNum 的默认 16 位精度会将两个价格四舍五入到相同的值，因此其诚实得分是零分散度零。
        double mean = 3.0452032506296296e261;
        double usl = 3.04520325062963e261;
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, mean, 1, mean, 1, mean, 1, usl)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series), Trade.buyAt(4, series), Trade.sellAt(5, series),
                Trade.buyAt(6, series), Trade.sellAt(7, series));

        AnalysisCriterion cpk = getCriterion(0, usl);
        Num capability = cpk.calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        if (numFactory instanceof DoubleNumFactory) {
            assertTrue(capability.isPositive());
        } else {
            assertTrue(capability.isZero());
        }
    }

    @Test
    public void subnormalDispersionKeepsFinitePositiveCapability() {
        // 四个 MIN_VALUE 毛收益和一个 2 * MIN_VALUE 收益：平均值（1.2 * MIN_VALUE）和偏差规模均低于正常水平，因此在
        // DoubleNum 条件下，原始总体的西格玛下限趋近于零，而通过它的任何比率都变为 NaN。标准化后……
        // 领域必须保持有限且为正的值；具体数值由工厂决定（DoubleNum 将平均值向下取整至 MIN_VALUE，DecimalNum 保留 1.2 *
        // MIN_VALUE），因此仅要求有限性和一个合理的正值范围。
        double min = Double.MIN_VALUE;
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, min, 1, min, 1, min, 1, min, 1, 2 * min)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series), Trade.buyAt(4, series), Trade.sellAt(5, series),
                Trade.buyAt(6, series), Trade.sellAt(7, series), Trade.buyAt(8, series), Trade.sellAt(9, series));

        AnalysisCriterion cpk = getCriterion(0);
        Num capability = cpk.calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        assertTrue(capability.isPositive());
        assertTrue(capability.isLessThanOrEqual(numFactory.numOf(10)));
    }

    @Test
    public void grossReturnRatioOverflowKeepsRepresentableCapability() {
        // 进入 1e-300 和平仓 1e300 / 2e300 分别产生总收益 1e600 和 2e600：两个比率都超过 DoubleNum
        // 的无限大，但平均值（1.5e600）、离散度（0.5e600）以及针对 LSL 0（1）的单向 Cpk
        // 都是可以表示的。从原始价格开始以小数位进行恢复时，必须保留得分而不是将其归零。DecimalNum
        // 保持比例有限，因此其真实得分相同，为 1。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1e-300, 1e300, 1e-300, 2e300)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion cpk = getCriterion(0);
        assertNumEquals(1, cpk.calculate(series, tradingRecord));
    }

    @Test
    public void mixedDirectionOverflowingRatiosPreserveCancellationResidual() {
        // 精确的乘法返回值分别为 1e309 和 2 - 1e309。它们的平均值为 1，标准差约为 1e309，因此仅下限的 Cpk 约为 1 /
        // 3e309。十进制恢复必须在缩小到 DoubleNum 之前，通过取消操作来保留固定的短返回基数。
        NumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory)
                .withData(0.1, 1e308, 0.1, 1e308)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.sellAt(2, series), Trade.buyAt(3, series));

        Num capability = new ProcessCapabilityCriterion(0).calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        assertTrue(capability.isPositive());
        assertNumEquals("3.333333333333333333333333333333333E-310", capability);
    }

    @Test
    public void grossReturnRatioUnderflowKeepsRepresentableCapability() {
        // Entry 1e300 和 exits 1e-308 / 2e-308 分别产生长期的总收益 1e-608 和 2e-608。DoubleNum
        // 将这两个比率都舍入到零，但它们对 LSL 0 的单向 Cpk 仍然为 1。DecimalNum 保持这些比率有限，并得出相同的得分。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1e300, 1e-308, 1e300, 2e-308)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion cpk = getCriterion(0);
        assertNumEquals(1, cpk.calculate(series, tradingRecord));
    }

    @Test
    public void shortGrossReturnRatioUnderflowKeepsRepresentableCapability() {
        // 短仓开仓 1e300，平仓价格为 1e-308 / 2e-308，产生的收益率分别为 2 - 1e-608 和 2 - 2e-608。DoubleNum
        // 的四舍五入结果均为 2，但它们对 USL 2 的单边 Cpk 仍为 1。DecimalNum 保留了微小的比例，并得到了相同的评分。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1e300, 1e-308, 1e300, 2e-308)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.sellAt(0, series), Trade.buyAt(1, series),
                Trade.sellAt(2, series), Trade.buyAt(3, series));

        AnalysisCriterion cpk = getCriterion(0, 2);
        assertNumEquals(1, cpk.calculate(series, tradingRecord));
    }

    @Test
    public void shortGrossReturnRatioOverflowKeepsRepresentableCapability() {
        // 在 1e-300 的开仓情况下，当开仓幅度达到 1e300/2e300 时，产生的收益为 2 - 1e600 和 2 - 2e600。这两种情况都会导致
        // DoubleNum 溢出，而针对 LSL -3e600 的单边 Cpk 值仍然为 1。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1e-300, 1e300, 1e-300, 2e300)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.sellAt(0, series), Trade.buyAt(1, series),
                Trade.sellAt(2, series), Trade.buyAt(3, series));

        AnalysisCriterion cpk = getCriterion(new BigDecimal("-3e600"));
        assertNumEquals(1, cpk.calculate(series, tradingRecord));
    }

    @Test
    public void floatGrossReturnRatioOverflowKeepsRepresentableCapability() {
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory)
                .withData(1e-30, 1e30, 1e-30, 2e30)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        Num capability = new ProcessCapabilityCriterion(0).calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        assertNumEquals(1, capability);
    }

    @Test
    public void rejectsInvalidSpecificationLimits() {
        assertThrows(NullPointerException.class, () -> new ProcessCapabilityCriterion(null));
        assertThrows(IllegalArgumentException.class, () -> new ProcessCapabilityCriterion(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new ProcessCapabilityCriterion(1.0, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new ProcessCapabilityCriterion(1.0, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new ProcessCapabilityCriterion(1.0, 0.9));
    }

    @Test
    public void limitJustBeyondDoubleRangeKeepsPositiveCapability() {
        // 双倍的 Gross returns 等于 Double.MAX_VALUE，以及其下方的所有双精度数，这些双精度数的范围限制在 0 到
        // 1.79769313486231581e308 之间。这种情况下，USL 的溢出会导致 DoubleNum 的返回值超出预期范围大约一个
        // ulp。通过将这两个限制值以及平均值除以相同的误差范围，可以将这两个商值四舍五入到最接近的整数。
        // 相同的双精度数值，将正值的能力降为零；原始的小数距离必须缩小，一次面对完整的 3 西格玛分母。DecimalNum 将两次返回值四舍五入到相同的 16
        // 位数字，因此其真实得分是零离散度。
        double max = Double.MAX_VALUE;
        BigDecimal usl = new BigDecimal("1.79769313486231581E308");
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, max, 1, Math.nextDown(max))
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion cpk = getCriterion(0, usl);
        Num capability = cpk.calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        if (numFactory instanceof DoubleNumFactory) {
            assertTrue(capability.isPositive());
            // 真正的 Cpk 约为 0.26（一个单位-ulp 距离）
            // 单位一 ulp 离散度）；将其松散地绑定，以捕捉极其错误的十进制空间缩小现象，而不复制内部结构。
            assertTrue(capability.isGreaterThan(numOf(0.05)));
            assertTrue(capability.isLessThan(numOf(2)));
        } else {
            assertNumEquals(0, capability);
        }
    }

    @Test
    public void meanSummationIsOrderStableAcrossRecords() {
        // 毛收益为 1e16，1 和-1e16：简单的从左到右求和方式能够体现
        // 单位收益率（1e16 + 1 = 1e16）并抵消为零，导致数据缺失
        // 针对单边 LSL 从 0 到零的情况；补偿求和必须恢复单位收益率，并且无论交易顺序如何，得分必须保持正值且保持不变。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 1e16, 1, 1, 1, -1e16)
                .build();
        TradingRecord ascending = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series), Trade.buyAt(4, series), Trade.sellAt(5, series));
        TradingRecord descending = new BaseTradingRecord(Trade.buyAt(4, series), Trade.sellAt(5, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series), Trade.buyAt(0, series), Trade.sellAt(1, series));

        AnalysisCriterion cpk = getCriterion(0);
        Num ascendingCapability = cpk.calculate(series, ascending);
        Num descendingCapability = cpk.calculate(series, descending);

        assertTrue(ascendingCapability.isPositive());
        assertNumEquals(ascendingCapability, descendingCapability);
    }

    @Test
    public void scaledVarianceSummationIsOrderStableAcrossRecords() {
        // Precision-2 DecimalNum 仅在朴素积累条件下，当十个 0.01
        // 的平方偏差位于两个单位偏差之前时，才会保留这些偏差。由于两个记录代表相同的收益率，因此 Cpk 必须相同，无论它们的顺序如何。
        NumFactory precisionTwo = DecimalNumFactory.getInstance(2);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(precisionTwo)
                .withData(1, 10, 1, -10, 1, 1, 1, -1, 1, 1, 1, -1, 1, 1, 1, -1, 1, 1, 1, -1, 1, 1, 1, -1)
                .build();
        TradingRecord largeFirst = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series), Trade.buyAt(4, series), Trade.sellAt(5, series),
                Trade.buyAt(6, series), Trade.sellAt(7, series), Trade.buyAt(8, series), Trade.sellAt(9, series),
                Trade.buyAt(10, series), Trade.sellAt(11, series), Trade.buyAt(12, series), Trade.sellAt(13, series),
                Trade.buyAt(14, series), Trade.sellAt(15, series), Trade.buyAt(16, series), Trade.sellAt(17, series),
                Trade.buyAt(18, series), Trade.sellAt(19, series), Trade.buyAt(20, series), Trade.sellAt(21, series),
                Trade.buyAt(22, series), Trade.sellAt(23, series));
        TradingRecord smallFirst = new BaseTradingRecord(Trade.buyAt(4, series), Trade.sellAt(5, series),
                Trade.buyAt(6, series), Trade.sellAt(7, series), Trade.buyAt(8, series), Trade.sellAt(9, series),
                Trade.buyAt(10, series), Trade.sellAt(11, series), Trade.buyAt(12, series), Trade.sellAt(13, series),
                Trade.buyAt(14, series), Trade.sellAt(15, series), Trade.buyAt(16, series), Trade.sellAt(17, series),
                Trade.buyAt(18, series), Trade.sellAt(19, series), Trade.buyAt(20, series), Trade.sellAt(21, series),
                Trade.buyAt(22, series), Trade.sellAt(23, series), Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion cpk = new ProcessCapabilityCriterion(-1);

        Num largeFirstCapability = cpk.calculate(series, largeFirst);
        Num smallFirstCapability = cpk.calculate(series, smallFirst);

        assertNumEquals(largeFirstCapability, smallFirstCapability);
    }

    @Test
    public void coarseFactoryRoundingKeepsPositiveSpecificationGap() {
        // 一家精度为 2 的 DecimalNum 工厂将保留的 LSL 0.999 四舍五入到平均值 1.0，将正能力（约
        // 0.0033）归零：原始限制必须能够容纳工厂在缩小范围之前的距离。双侧情况涉及美国限制值的镜像处理。
        NumFactory precisionTwo = DecimalNumFactory.getInstance(2);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(precisionTwo).withData(1, 0.9, 1, 1.1).build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion lowerOnly = getCriterion(new BigDecimal("0.999"));
        Num lowerCapability = lowerOnly.calculate(series, tradingRecord);
        assertTrue(Num.isFinite(lowerCapability));
        assertTrue(lowerCapability.isPositive());
        assertTrue(lowerCapability.isLessThan(precisionTwo.numOf(0.1)));
        assertTrue(lowerCapability.isGreaterThan(precisionTwo.numOf(0.001)));

        AnalysisCriterion twoSided = getCriterion(0.9, new BigDecimal("1.001"));
        Num twoSidedCapability = twoSided.calculate(series, tradingRecord);
        assertTrue(Num.isFinite(twoSidedCapability));
        assertTrue(twoSidedCapability.isPositive());
        assertTrue(twoSidedCapability.isLessThan(precisionTwo.numOf(0.1)));
    }

    @Test
    public void nonzeroRoundedLimitDistanceKeepsRawCapability() {
        // 一个精度为 2 的 DecimalNum 工厂将保留的 LSL 0.944 舍入为 0.94，但并未达到平均值 1.0：舍入后的距离 0.06 的 Cpk
        // 约为 0.20，而原始距离 0.056 的 Cpk 约为 0.19。有限的非零分支必须恢复原始距离，而不仅仅是零间隙分支。USL 1.056
        // 的情况也是如此。
        NumFactory precisionTwo = DecimalNumFactory.getInstance(2);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(precisionTwo).withData(1, 0.9, 1, 1.1).build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion lowerOnly = getCriterion(new BigDecimal("0.944"));
        Num lowerCapability = lowerOnly.calculate(series, tradingRecord);
        assertNumEquals(0.19, lowerCapability);

        AnalysisCriterion twoSided = getCriterion(0.9, new BigDecimal("1.056"));
        Num twoSidedCapability = twoSided.calculate(series, tradingRecord);
        assertNumEquals(0.19, twoSidedCapability);
    }

    @Test
    public void rawLimitRecoveryRetainsDecimalFactoryPrecision() {
        MathContext context = new MathContext(50, RoundingMode.HALF_UP);
        NumFactory precisionFifty = DecimalNumFactory.getInstance(context);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(precisionFifty).withData(1, 0.9, 1, 1.1).build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        Num lowerCapability = new ProcessCapabilityCriterion(
                new BigDecimal("0.944444444444444444444444444444444444444444444444444444"))
                .calculate(series, tradingRecord);
        assertTrue(Num.isFinite(lowerCapability));
        assertEquals(context.getPrecision(), lowerCapability.bigDecimalValue().precision());

        Num upperCapability = new ProcessCapabilityCriterion(new BigDecimal("0.9"),
                new BigDecimal("1.055555555555555555555555555555555555555555555555555555"))
                .calculate(series, tradingRecord);
        assertTrue(Num.isFinite(upperCapability));
        assertEquals(context.getPrecision(), upperCapability.bigDecimalValue().precision());
    }

    @Test
    public void oversizedDecimalMeanWithRoundedLimitKeepsPositiveCapability() {
        // A DecimalNum 工厂的保存能力超过双范围：
        // gross returns 1e400 和 1.2e400 的平均值为 1.1e400，而保留的 LSL
        // 在数值上略低于该平均值，因此在工厂中会被四舍五入至该数值。
        // 精度。零间隙恢复必须保持在小数空间内；之前的 doubleValue()转换产生了 Infinity，而
        // BigDecimal.valueOf(Infinity)则抛出了 Cpk 而不是返回结果。
        NumFactory large = DecimalNumFactory.getInstance();
        BarSeries series = new BaseBarSeriesBuilder().withNumFactory(large).build();
        series.addBar(new MockBarBuilder(large).closePrice(large.one()).build());
        series.addBar(new MockBarBuilder(large).closePrice(large.numOf(new BigDecimal("1e400"))).build());
        series.addBar(new MockBarBuilder(large).closePrice(large.one()).build());
        series.addBar(new MockBarBuilder(large).closePrice(large.numOf(new BigDecimal("1.2e400"))).build());
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        AnalysisCriterion cpk = getCriterion(new BigDecimal("1.09999999999999999e400"));
        Num capability = cpk.calculate(series, tradingRecord);

        assertTrue(Num.isFinite(capability));
        assertTrue(capability.isPositive());
        assertTrue(capability.isLessThan(large.numOf(1e-10)));
        assertTrue(capability.isGreaterThan(large.numOf(1e-30)));
    }

    @Test
    public void boundedRecordUsesSelectedPopulation() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 100, 110, 100, 120, 100, 105, 100, 110, 130)
                .build();
        TradingRecord record = boundedRecord(series, 2, 8);

        // 毛收益[1.2, 1.05]：平均值 1.125，标准差 0.075，两个限制差距为 0.225。
        assertNumEquals(numFactory.one(), getCriterion(0.9, 1.35).calculate(series, record), 1e-12);
    }

    @Test
    public void emptySelectedPopulationPreservesEmptyRecordResult() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(100, 100, 110, 100, 120, 100, 105, 100, 110, 130)
                .build();
        TradingRecord record = boundedRecord(series, 8, 8);

        // 源代码中保留了四个已平仓头寸，但没有任何一个属于[8, 8]。
        assertFalse(record.getPositions().isEmpty());
        assertNumEquals(0, getCriterion(0.9, 1.35).calculate(series, record));
    }

    private TradingRecord boundedRecord(BarSeries series, int startIndex, int endIndex) {
        TradingRecord record = new BaseTradingRecord(Trade.TradeType.BUY, startIndex, endIndex, new ZeroCostModel(),
                new ZeroCostModel());
        record.operate(Trade.buyAt(0, series, numFactory.one()));
        record.operate(Trade.sellAt(2, series, numFactory.one()));
        record.operate(Trade.buyAt(3, series, numFactory.one()));
        record.operate(Trade.sellAt(4, series, numFactory.one()));
        record.operate(Trade.buyAt(5, series, numFactory.one()));
        record.operate(Trade.sellAt(6, series, numFactory.one()));
        record.operate(Trade.buyAt(7, series, numFactory.one()));
        record.operate(Trade.sellAt(9, series, numFactory.one()));
        return record;
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    public void mixedDirectionExtremeLimitDoesNotExpandExactArithmetic() {
        // 超出范围的比率会迫使采用十进制恢复路径，而之前在混合方向返回中心处对限制的居中处理是精确的。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(0.1, 1e308, 0.1, 1e308)
                .build();
        TradingRecord tradingRecord = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.sellAt(2, series), Trade.buyAt(3, series));

        Num capability = new ProcessCapabilityCriterion(new BigDecimal("1e-999999999")).calculate(series,
                tradingRecord);

        assertTrue(Num.isFinite(capability));
    }

    private static final NumFactory UNLIMITED = DecimalNumFactory.getInstance(MathContext.UNLIMITED);

    @Test
    public void unlimitedDecimalComputesExactCpkInEitherPositionOrder() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(UNLIMITED).withData(1, 1, 1, 3).build();
        TradingRecord record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));
        BarSeries reversedSeries = new MockBarSeriesBuilder().withNumFactory(UNLIMITED).withData(1, 3, 1, 1).build();
        TradingRecord reversedRecord = new BaseTradingRecord(Trade.buyAt(0, reversedSeries),
                Trade.sellAt(1, reversedSeries), Trade.buyAt(2, reversedSeries), Trade.sellAt(3, reversedSeries));

        // 毛收益在[1, 3]范围内：平均值 2，标准差 1。
        assertExactCpk("1", new ProcessCapabilityCriterion(-1).calculate(series, record));
        assertExactCpk("1", new ProcessCapabilityCriterion(-1).calculate(reversedSeries, reversedRecord));
        assertExactCpk("0.5", new ProcessCapabilityCriterion(-1, 3.5).calculate(series, record));
    }

    @Test
    public void unlimitedDecimalZeroVarianceScoresZero() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(UNLIMITED).withData(3, 3, 3, 3).build();
        TradingRecord record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));

        assertExactCpk("0", new ProcessCapabilityCriterion(-1).calculate(series, record));
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    public void unlimitedDecimalNonTerminatingCpkIsNaN() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(UNLIMITED).withData(1, 1, 1, 3).build();
        TradingRecord record = new BaseTradingRecord(Trade.buyAt(0, series), Trade.sellAt(1, series),
                Trade.buyAt(2, series), Trade.sellAt(3, series));
        BarSeries threeReturns = new MockBarSeriesBuilder().withNumFactory(UNLIMITED)
                .withData(1, 1, 1, 2, 1, 3)
                .build();
        TradingRecord threeReturnRecord = new BaseTradingRecord(Trade.buyAt(0, threeReturns),
                Trade.sellAt(1, threeReturns), Trade.buyAt(2, threeReturns), Trade.sellAt(3, threeReturns),
                Trade.buyAt(4, threeReturns), Trade.sellAt(5, threeReturns));
        BarSeries shortSeries = new MockBarSeriesBuilder().withNumFactory(UNLIMITED).withData(1, 1, 3, 1).build();
        TradingRecord shortRecord = new BaseTradingRecord(Trade.buyAt(0, shortSeries), Trade.sellAt(1, shortSeries),
                Trade.sellAt(2, shortSeries), Trade.buyAt(3, shortSeries));

        // 2/3，一个无理数根号 2/3 的西格玛，一个 1/3 的短价格比率，以及一个超出数字预算的精确操作跨度。
        assertEquals(NaN.NaN, new ProcessCapabilityCriterion(0).calculate(series, record));
        assertEquals(NaN.NaN, new ProcessCapabilityCriterion(0).calculate(threeReturns, threeReturnRecord));
        assertEquals(NaN.NaN, new ProcessCapabilityCriterion(0).calculate(shortSeries, shortRecord));
        assertEquals(NaN.NaN, new ProcessCapabilityCriterion(new BigDecimal("1e-999999999")).calculate(series, record));
    }

    private static void assertExactCpk(String expected, Num cpk) {
        assertEquals(0, new BigDecimal(expected).compareTo(cpk.bigDecimalValue()), cpk::toString);
    }
}
