/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.assertIndicatorRoundTrips;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.serializationSeries;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.stableIndexes;

import java.math.BigDecimal;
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
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.FixedIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.indicators.statistics.SinglePrecisionNumFactory;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class CusumIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private BarSeries data;
    private MockIndicator source;
    private CusumIndicator cusum;

    public CusumIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @BeforeEach
    public void setUp() {
        data = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        source = new MockIndicator(data, 0, numOf(0.010), numOf(0.010), numOf(-0.100));
        cusum = new CusumIndicator(source, 0, 0.005, 3.0, 0.5);
    }

    @Test
    public void emptyReadsDoNotPoisonLaterStatisticAndScale() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        CusumIndicator actual = new CusumIndicator(new ClosePriceIndicator(series), 0, 0, 3.0, 0.5);
        assertTrue(actual.getValue(0).isNaN());
        assertTrue(actual.getValue(series.getEndIndex()).isNaN());
        series.barBuilder().closePrice(-1).add();
        assertNumEquals(1, actual.getValue(0));
        series.barBuilder().closePrice(-100).add();
        assertNumEquals(4, actual.getValue(1));
    }

    @Test
    public void winsorizedRecursionMatchesFormula() {
        // mu0 = 0，k = 0.005，clipFactor = 3，scaleDecay = 0.5：
        // S = [0, 0, 0.045]，以-0.100 为增量，但限制为 3 * 0.015。
        assertNumEquals(0, cusum.getValue(0));
        assertNumEquals(0, cusum.getValue(1));
        assertNumEquals(0.045, cusum.getValue(2));
    }

    @Test
    public void nonFiniteInputCarriesPreviousValue() {
        MockIndicator gapped = new MockIndicator(data, 0, numOf(0.010), NaN.NaN, numOf(-0.100));
        CusumIndicator gappedCusum = new CusumIndicator(gapped, 0, 0.005);

        // 该间隙携带了之前的 CUSUM 值和偏差比例。
        assertNumEquals(0, gappedCusum.getValue(0));
        assertNumEquals(0, gappedCusum.getValue(1));
        assertNumEquals(0.045, gappedCusum.getValue(2));
    }

    @Test
    public void firstOutlierAfterOnTargetRunIsFullyDamped() {
        // 到目前为止，所有原始增量都完全为零，因此当第一个异常值出现时，偏差尺度为零：Winsorization 界限为零，而异常值在启动该尺度时会被完全抑制。
        MockIndicator bootstrap = new MockIndicator(data, 0, numOf(0), numOf(-100), numOf(-100));
        CusumIndicator bootstrapCusum = new CusumIndicator(bootstrap, 0, 0, 3.0, 0.5);

        assertNumEquals(0, bootstrapCusum.getValue(0));
        assertNumEquals(0, bootstrapCusum.getValue(1));
        assertNumEquals(100, bootstrapCusum.getValue(2));
    }

    @Test
    public void propagatesSourceUnstableBars() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        MockIndicator unstable = new MockIndicator(series, 2, numOf(0.010), numOf(0.010), numOf(0.010), numOf(0.010));
        CusumIndicator unstableCusum = new CusumIndicator(unstable, 0, 0.005);

        assertEquals(2, unstableCusum.getCountOfUnstableBars());
        assertTrue(unstableCusum.getValue(0).isNaN());
        assertTrue(unstableCusum.getValue(1).isNaN());
        assertFalse(unstableCusum.getValue(2).isNaN());
    }

    @Test
    public void killSwitchFlipsWhenCusumCrossesControlLimit() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5, 6).build();
        MockIndicator drift = new MockIndicator(series, 0, numOf(0.01), numOf(0.01), numOf(0.01), numOf(-0.02),
                numOf(-0.02), numOf(-0.02));
        CusumIndicator driftCusum = new CusumIndicator(drift, 0, 0, 3.0, 0.5);
        FixedIndicator<Num> limit = new FixedIndicator<>(series, numOf(0.05), numOf(0.05), numOf(0.05), numOf(0.05),
                numOf(0.05), numOf(0.05));
        Rule killSwitch = NumericIndicator.of(driftCusum).isLessThan(limit);
        TradingRecord record = new BaseTradingRecord();

        // S = [0, 0, 0, 0.02, 0.04, 0.06]：该开关仅在 S >= 0.05 时开启。
        for (int i = 0; i < 5; i++) {
            assertTrue(killSwitch.isSatisfied(i, record));
        }
        assertFalse(killSwitch.isSatisfied(5, record));
    }

    @Test
    public void rejectsInvalidParameters() {
        assertThrows(IllegalArgumentException.class, () -> new CusumIndicator(source, 0, -0.1));
        assertThrows(IllegalArgumentException.class, () -> new CusumIndicator(source, 0, 0.005, 0, 0.5));
        assertThrows(IllegalArgumentException.class, () -> new CusumIndicator(source, 0, 0.005, 3.0, 1.5));
        assertThrows(IllegalArgumentException.class, () -> new CusumIndicator(source, Double.NaN, 0.005));
        assertThrows(IllegalArgumentException.class, () -> new CusumIndicator(source, Double.POSITIVE_INFINITY, 0.005));
        assertThrows(NullPointerException.class, () -> new CusumIndicator((Indicator<Num>) null, 0, 0.005));
    }

    @Test
    public void scaleDecaySurvivesCoarsePrecisionRounding() {
        // DecimalNumFactory 在精度为 1 的情况下，会将 0.9999 舍为 1.0，因此范围检查必须在转换之前验证原始值，而不是……
        // 拒绝四舍五入的边界；补数 1 - 衰减也必须在原始空间中进行转换，否则 EWMA 比例权重将变为零，而居倚比例将冻结。
        BarSeries coarseSeries = new MockBarSeriesBuilder().withNumFactory(DecimalNumFactory.getInstance(1))
                .withData(1, 2, 3)
                .build();
        MockIndicator coarseSource = new MockIndicator(coarseSeries, 0, coarseSeries.numFactory().numOf(0.010),
                coarseSeries.numFactory().numOf(0.010), coarseSeries.numFactory().numOf(-0.100));

        CusumIndicator coarseCusum = new CusumIndicator(coarseSource, 0, 0.005, 3.0, 0.9999);

        // 理想算术：S(2) = 0.045（与 0.5 衰减的相同剪辑边界）
        // 递归；精度-1 的舍入操作会将界限调整到 0.06，因此可以容忍这种舍入带来的偏差。
        assertTrue(Num.isFinite(coarseCusum.getValue(2)));
        assertNumEquals(coarseSeries.numFactory().numOf(0.045), coarseCusum.getValue(2), 0.02);
    }

    @Test
    public void zeroScaleBootstrapsFromRawIncrementUnderCoarsePrecision() {
        // 当所有之前的原始增量都为零时，偏差刻度会发生变化。
        // 如果值为零，且第一个非零偏差被完全抑制；其原始幅度必须通过单独转换的补数来引导缩放。在精度为 1 的工厂中，当 scaleDecay 为 0.9999
        // 时，衰减值四舍五入为 1，因此重新计算补数时，1 - roundedDecay 的结果为零，缩放就不会进行引导。
        // 无限期地抑制 CUSUM 值。
        BarSeries coarseSeries = new MockBarSeriesBuilder().withNumFactory(DecimalNumFactory.getInstance(1))
                .withData(1, 2, 3)
                .build();
        MockIndicator coarseSource = new MockIndicator(coarseSeries, 0, coarseSeries.numFactory().numOf(-0.005),
                coarseSeries.numFactory().numOf(-0.100), coarseSeries.numFactory().numOf(-0.100));

        CusumIndicator coarseCusum = new CusumIndicator(coarseSource, 0, 0.005, 3.0, 0.9999);

        assertNumEquals(0, coarseCusum.getValue(0));
        assertNumEquals(0, coarseCusum.getValue(1));
        assertTrue(coarseCusum.getValue(2).isPositive());
    }

    @Test
    public void acceptsArbitraryPrecisionDecayOutsideDoubleRange() {
        // 那些在 BigDecimal 衰减中，其 doubleValue()的 collapse 结果为 0.0 或 1.0 的情况仍然属于 (0, 1)
        // 区间：该区间必须在没有原始值缩小的情况下对原始值进行验证，并且补数必须保持有效，以确保 EWMA 比例权重具有意义，同时 CUSUM 值保持有限。
        NumFactory decimalFactory = DecimalNumFactory.getInstance(10);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(decimalFactory).withData(1, 2, 3).build();
        MockIndicator decimalSource = new MockIndicator(series, 0, decimalFactory.numOf(0.010),
                decimalFactory.numOf(0.010), decimalFactory.numOf(-0.100));

        CusumIndicator tinyDecay = new CusumIndicator(decimalSource, 0, 0.005, 3.0, new BigDecimal("1e-400"));
        assertTrue(Num.isFinite(tinyDecay.getValue(2)));

        CusumIndicator nearOneDecay = new CusumIndicator(decimalSource, 0, 0.005, 3.0,
                new BigDecimal("0.999999999999999999999"));
        assertTrue(Num.isFinite(nearOneDecay.getValue(2)));

        assertThrows(IllegalArgumentException.class,
                () -> new CusumIndicator(decimalSource, 0, 0.005, 3.0, new BigDecimal("1.000000000000000000001")));
    }

    @Test
    public void underflowedComplementStillBootstrapsWinsorizationScale() {
        // 一个衰减量在 1e-308 以内，即 1 - 1e-400，其精确补数等于
        // 1e-400。在双精度网格上，这种衰减会导致数值趋近于零。在加权δ之前缩小补数范围，可以将该比例固定。
        // 将零种子设置为零，并无限期抑制 CUSUM；通过原始精确补码引导重新组合，使得被裁剪的增量（约 3e-92）得以保留。
        NumFactory doubleFactory = DoubleNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).withData(0, -1e308, -1).build();
        MockIndicator doubleSource = new MockIndicator(series, 0, doubleFactory.numOf(0), doubleFactory.numOf(-1e308),
                doubleFactory.numOf(-1));

        CusumIndicator cusum = new CusumIndicator(doubleSource, 0, 0, 3.0,
                BigDecimal.ONE.subtract(new BigDecimal("1e-400")));

        Num expected = doubleFactory.numOf(new BigDecimal("1e-92")).multipliedBy(doubleFactory.numOf(3));
        assertNumEquals(expected, cusum.getValue(2));
    }

    @Test
    public void underflowedScaleStillProducesRepresentableClippingBound() {
        NumFactory doubleFactory = DoubleNumFactory.getInstance();
        Num minimum = doubleFactory.numOf(Double.MIN_VALUE);
        Num negativeMinimum = minimum.negate();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).withData(0, 0, 0).build();
        MockIndicator source = new MockIndicator(series, 0, doubleFactory.zero(), negativeMinimum, negativeMinimum);
        BigDecimal updateWeight = new BigDecimal("1e-100");
        CusumIndicator cusum = new CusumIndicator(source, 0, 0, new BigDecimal("1e100"),
                BigDecimal.ONE.subtract(updateWeight));

        // 第一次持续偏差会更新精确缩放为 DoubleMIN_VALUE *
        // 1e-100，之后会缩小到零。下一次裁剪边界会将此中间值归零，同时将保留的精确缩放倍数乘以 1e100，从而允许一个可表示的最小增量。
        assertNumEquals(doubleFactory.zero(), cusum.getValue(1));
        assertNumEquals(minimum, cusum.getValue(2));
    }

    @Test
    public void exactScaleFollowsMutationGapCarryAndEvictionWithItsRoundedValue() {
        NumFactory factory = DoubleNumFactory.getInstance();
        Num minimum = factory.numOf(Double.MIN_VALUE);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(factory).withData(0, -Double.MIN_VALUE).build();
        series.setMaximumBarCount(3);
        CusumIndicator cusum = new CusumIndicator(series, 0, 0, new BigDecimal("1e100"),
                BigDecimal.ONE.subtract(new BigDecimal("1e-100")));
        assertNumEquals(factory.zero(), cusum.getValue(1));
        series.barBuilder().closePrice(minimum.negate()).add();
        assertNumEquals(minimum, cusum.getValue(2));

        // 索引 1 处的四舍五入刻度保持为零，但当该 K 线发生变化时，其确切的残留值必须消失，而不是用旧数据来裁剪索引 2。
        series.getBar(1).addPrice(factory.zero());
        assertNumEquals(factory.zero(), cusum.getValue(2));
        series.barBuilder().closePrice(NaN.NaN).add();
        assertNumEquals(factory.zero(), cusum.getValue(3));
        series.barBuilder().closePrice(minimum.negate()).add();
        assertNumEquals(minimum, cusum.getValue(4));
        assertNumEquals(factory.zero(), cusum.getValue(3));
    }

    @Test
    public void underflowedDecayStillRetainsFirstScaleOperand() {
        NumFactory doubleFactory = DoubleNumFactory.getInstance();
        Num positiveExtreme = doubleFactory.numOf(1e308);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(doubleFactory).withData(0, 0, 0).build();
        MockIndicator source = new MockIndicator(series, 0, positiveExtreme, doubleFactory.zero(),
                doubleFactory.minusOne());
        CusumIndicator cusum = new CusumIndicator(source, 0, 0, 3.0, Double.MIN_VALUE);

        // 绝对偏差为 1e308、0 和 1。尽管 1 - scaleDecay 在 DoubleNum 下四舍五入为 1，但正的原始衰减在第三个样本之前会留下大约
        // 4.9e-16 的尺度。其非零裁剪限制意味着可以抑制偏差，而不是完全消除偏差。
        Num expectedScale = doubleFactory.numOf(new BigDecimal(1e308).multiply(BigDecimal.valueOf(Double.MIN_VALUE)));
        assertNumEquals(doubleFactory.zero(), cusum.getValue(1));
        assertNumEquals(expectedScale.multipliedBy(doubleFactory.three()), cusum.getValue(2));
    }

    @Test
    public void scaleDecayComplementAvoidsDoubleRoundingArtifact() {
        // 补数必须是精确的 BigDecimal 减去 1 的衰减值：经过双重计算的补数会带有二进制四舍五入的误差
        // 将(1d - 0.94 = 0.060000000000000005)纳入舍入范围
        // 在 DecimalNum 算术中，CUSUM 的变化约为 6e-17。精确值
        // 算术结果为 S = [1, 4, 7.72]：增量 5 在 3 处截断
        // 索引值为 1 时，增量为 4.5；在索引值 2 时，增量的范围被限制为确切的边界 3.72。
        NumFactory decimalFactory = DecimalNumFactory.getInstance();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(decimalFactory).withData(1, 2, 3).build();
        MockIndicator decimalSource = new MockIndicator(series, 0, decimalFactory.numOf(-1), decimalFactory.numOf(-5),
                decimalFactory.numOf(-4.5));
        CusumIndicator decimalCusum = new CusumIndicator(decimalSource, 0, 0, 3.0, 0.94);

        assertNumEquals(1, decimalCusum.getValue(0));
        assertNumEquals(4, decimalCusum.getValue(1));
        assertNumEquals("7.72", decimalCusum.getValue(2));
    }

    @Test
    public void saturatesOverflowingDeviationAndAccumulator() {
        // 超出数字表示的偏差和累积（如 DoubleNum 系列在极端值之间跳跃）必须以最大的有限幅度饱和，而不是无限泄露。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(-Double.MAX_VALUE, Double.MAX_VALUE / 2)
                .build();
        CusumIndicator extreme = new CusumIndicator(
                new MockIndicator(series, 0, numOf(-Double.MAX_VALUE), numOf(Double.MAX_VALUE / 2)), Double.MAX_VALUE,
                0, 3.0, 0.5);

        assertTrue(Num.isFinite(extreme.getValue(0)));
        assertTrue(extreme.getValue(0).isGreaterThanOrEqual(numOf(Double.MAX_VALUE)));
        assertTrue(Num.isFinite(extreme.getValue(1)));
        assertTrue(extreme.getValue(1).isGreaterThanOrEqual(numOf(Double.MAX_VALUE)));
    }

    @Test
    public void exactDeviationKeepsRepresentableCancellation() {
        // targetMean - 当前余额 = 1.7e308 - (-1e308) - 1.7e308 =
        // 1e308 是可以表示的，但简单的三项减法运算会导致中间结果无限增大，对于 DoubleNum
        // 来说就是这样。在最终的数据压缩之前，必须准确组合所有操作数，才能呈现真实的增量和裁剪级别。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(-1e308).build();
        CusumIndicator cusum = new CusumIndicator(new MockIndicator(series, 0, numOf(-1e308)), 1.7e308, 1.7e308);

        Num value = cusum.getValue(0);

        assertTrue(Num.isFinite(value));
        assertNumEquals(numOf(1e308), value, 1e308 * 1e-9);
    }

    @Test
    public void rawOutOfRangeParametersCancelBeforeFinalNarrowing() {
        BigDecimal allowance = new BigDecimal("1e400");
        BigDecimal targetMean = allowance.add(new BigDecimal("1e308"));
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(0).build();
        CusumIndicator cusum = new CusumIndicator(new ClosePriceIndicator(series), targetMean, allowance);

        // 将每个原始参数缩放到同一个上限值下，但在 DoubleNum 中会导致结果为零。它们在 DoubleNum 和 DecimalNum
        // 测试工厂中的差异是可以表示的。
        assertNumEquals(numFactory.numOf(new BigDecimal("1e308")), cusum.getValue(0));
        assertEquals(targetMean.toPlainString(), cusum.toDescriptor().getParameters().get("targetMean").toString());
        assertEquals(allowance.toPlainString(), cusum.toDescriptor().getParameters().get("allowance").toString());
        assertIndicatorRoundTrips(series, cusum, stableIndexes(series));
    }

    @Test
    public void finiteTargetMeanBeyondFactoryRangeSaturatesInsteadOfRejecting() {
        // targetMean = 1e400 是有限值，但会超出原语支持的位数
        // 工厂；只有真正非有限源才应被排除。偏差会增大并达到表示上限，因此必须接受有效的极端目标，并发布一个有限的正数 CUSUM。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        MockIndicator drift = new MockIndicator(series, 0, numOf(0.010), numOf(0.010), numOf(0.010));
        CusumIndicator beyondRange = new CusumIndicator(drift, new BigDecimal("1e400"), 0.005);

        Num value = beyondRange.getValue(2);

        assertTrue(Num.isFinite(value));
        assertTrue(value.isPositive());
    }

    @Test
    public void negativeFiniteTargetMeanBeyondFactoryRangeStaysAtZero() {
        // targetMean = -1e400 是一个有限数值，但会超出原语支持的精度范围
        // 工厂；饱和状态必须保持原始符号。负极端目标会饱和到负上限，因此每一个偏差都呈极度负值，而 CUSUM 则固定在零位，而不是转向正上限并报告最大正值。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        MockIndicator drift = new MockIndicator(series, 0, numOf(0.010), numOf(0.010), numOf(0.010));
        CusumIndicator beyondRange = new CusumIndicator(drift, new BigDecimal("-1e400"), 0.005);

        Num value = beyondRange.getValue(2);

        assertTrue(Num.isFinite(value));
        assertNumEquals(0, value);
    }

    @Test
    public void negativeFiniteAllowanceBeyondFactoryRangeIsRejected() {
        // 允许值 = -1e400 饱和度达到负上限，仍然
        // 结果为负数，因此无法通过 >= 0 的验证，而不是进行翻转
        // 达到正上限并被接受。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        MockIndicator drift = new MockIndicator(series, 0, numOf(0.010), numOf(0.010), numOf(0.010));

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> new CusumIndicator(drift, 0, new BigDecimal("-1e400")));

        assertEquals("allowance must be >= 0", thrown.getMessage());
    }

    @Test
    public void negativeFiniteOutlierClipFactorBeyondFactoryRangeIsRejected() {
        // outlierClipFactor = -1e400 在验证过程中始终保持为阴性，
        // 因此，即使当前工厂无法正常工作，它也仍然无法满足> 0 的契约要求。
        // 表示其幅度。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> new CusumIndicator(series, 0, 0, new BigDecimal("-1e400"), 0.94));

        assertEquals("outlierClipFactor must be > 0", thrown.getMessage());
    }

    @Test
    public void positiveUnderflowingOutlierClipFactorKeepsRepresentableCompletedBound() {
        BigDecimal rawFactor = new BigDecimal("1e-400");
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1e308, -1).build();
        CusumIndicator cusum = new CusumIndicator(series, 0, 0, rawFactor, 0.5);

        // 该因素在 DoubleNum 以下降至零，但已完成的
        // 界限 1e-308 * 1e-400 = 1e-92 是可表示的。以十进制形式表示。
        // 乘法必须仅限制已完成的边界。
        assertNumEquals(numFactory.numOf(new BigDecimal("1e-92")), cusum.getValue(1));
        assertEquals(rawFactor.toPlainString(),
                cusum.toDescriptor().getParameters().get("outlierClipFactor").toString());
        assertIndicatorRoundTrips(series, cusum, stableIndexes(series));
    }

    @Test
    public void negativeOverflowingFactorIsRejectedWhenFactoryConversionWouldLoseItsSign() {
        NumFactory nanOnOverflowFactory = nanOnOverflowFactory();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(nanOnOverflowFactory).withData(1, 2).build();

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> new CusumIndicator(series, 0, 0, new BigDecimal("-1e400"), 0.5));

        assertEquals("outlierClipFactor must be > 0", thrown.getMessage());
    }

    @Test
    public void positiveOverflowingFactorUsesRawMagnitudeWithNaNOnOverflowFactory() {
        NumFactory nanOnOverflowFactory = nanOnOverflowFactory();
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(nanOnOverflowFactory)
                .withData(1e-308, -1e100)
                .build();
        CusumIndicator cusum = new CusumIndicator(series, 0, 0, new BigDecimal("1e400"), 0.5);

        // 工厂返回了 NaN 作为原始因子，但完成的边界是
        // 有限：1e-308 * 1e400 = 1e92。如果代入饱和因子，则……
        // 改为生成一个有限的边界。
        BigDecimal expectedBound = ExactDecimalArithmetic.exactValueOf(series.getBar(0).getClosePrice())
                .multiply(new BigDecimal("1e400"));
        assertNumEquals(nanOnOverflowFactory.numOf(expectedBound), cusum.getValue(1));
    }

    @Test
    public void continuedStatisticAndClippingMatchUnboundedHistory() {
        BarSeries bounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        bounded.setMaximumBarCount(3);
        CusumIndicator actual = new CusumIndicator(bounded, 10, 0, 2, 0.5);
        CusumIndicator expected = new CusumIndicator(unbounded, 10, 0, 2, 0.5);
        for (int index = 0; index < 12; index++) {
            int close = index % 4 == 3 ? -20 : 9 - index % 3;
            bounded.barBuilder().closePrice(close).add();
            unbounded.barBuilder().closePrice(close).add();
            assertNumEquals(expected.getValue(index), actual.getValue(index));
            if (index > 0) {
                assertNumEquals(expected.getValue(index - 1), actual.getValue(index - 1));
            }
        }
    }

    @Test
    public void oneBarWindowContinuesStatisticAndScaleAcrossTerminalEdits() {
        BarSeries bounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        BarSeries unbounded = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        bounded.setMaximumBarCount(1);
        CusumIndicator actual = new CusumIndicator(bounded, 10, 0, 2, 0.5);
        CusumIndicator expected = new CusumIndicator(unbounded, 10, 0, 2, 0.5);
        for (int index = 0; index < 8; index++) {
            int close = index % 4 == 3 ? -20 : 9 - index % 3;
            bounded.barBuilder().closePrice(close).add();
            unbounded.barBuilder().closePrice(close).add();
            assertNumEquals(expected.getValue(index), actual.getValue(index));
            bounded.getLastBar().addPrice(numOf(close + 2));
            unbounded.getLastBar().addPrice(numOf(close + 2));
            assertNumEquals(expected.getValue(index), actual.getValue(index));
            assertNumEquals(actual.getValue(index), actual.getValue(-1));
        }
    }

    @Test
    public void liveStatisticSurvivesShrinkWhileFreshStatisticSeedsAtHead() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 1, 1, 1).build();
        CusumIndicator pruned = new CusumIndicator(new MockIndicator(series, 0, numOf(1), numOf(1), numOf(1), numOf(1)),
                2, 0, 3.0, 0.94);

        // S = [1, 2, 3, 4]：该递归过程在整个序列中完全被缓存。
        assertNumEquals(4, pruned.getValue(3));

        series.setMaximumBarCount(1);

        assertNumEquals(4, pruned.getValue(3));
        assertNumEquals(1, new CusumIndicator(series, 2, 0, 3.0, 0.94).getValue(3));
    }

    @Test
    public void removedIndexReadAnchorsAtRetainedHead() {
        // 读取一个已修剪的索引会映射到合成的零评估值；它必须固定在保留的头部，而不是重新进入已移除的 K 线（修复前的 StackOverflowError）。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 1, 1, 1).build();
        CusumIndicator pruned = new CusumIndicator(new MockIndicator(series, 0, numOf(1), numOf(1), numOf(1), numOf(1)),
                2, 0, 3.0, 0.94);
        pruned.getValue(3);
        series.setMaximumBarCount(1);

        assertNumEquals(4, pruned.getValue(0));
        assertNumEquals(1, new CusumIndicator(series, 2, 0, 3.0, 0.94).getValue(0));
    }

    @Test
    public void subnormalScaleKeepsConstantSubnormalIncrement() {
        // 在 scaleDecay 0.5 处进行恒定的双倍 MIN_VALUE 增量操作，以确保 MIN_VALUE
        // 中的舍入比例保持不变：两个凸值运算结果会趋近于零，而折叠后的比例会使截断边界归零，从而使 CUSUM 值在 2 * MIN_VALUE 处停滞，而不是按
        // MIN_VALUE 每条数据线增长。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(0, 0, 0, 0).build();
        CusumIndicator cusum = new CusumIndicator(new MockIndicator(series, 0, numOf(0), numOf(0), numOf(0), numOf(0)),
                Double.MIN_VALUE, 0, 3.0, 0.5);

        assertNumEquals(numOf(Double.MIN_VALUE).multipliedBy(numOf(4)), cusum.getValue(3));
    }

    @Test
    public void floatSubnormalScaleRoundsOnTheFloatGrid() {
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        Num minimum = floatFactory.numOf(Float.MIN_VALUE);
        Num negativeMinimum = minimum.multipliedBy(floatFactory.minusOne());
        Num negativeTwiceMinimum = negativeMinimum.multipliedBy(floatFactory.two());
        Num sixMinimum = minimum.multipliedBy(floatFactory.numOf(6));
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory).withData(0, 0, 0).build();
        CusumIndicator cusum = new CusumIndicator(
                new MockIndicator(series, 0, floatFactory.zero(), negativeMinimum, negativeTwiceMinimum),
                minimum.bigDecimalValue(), BigDecimal.ZERO, BigDecimal.valueOf(2), BigDecimal.valueOf(0.5));

        assertNumEquals(sixMinimum, cusum.getValue(2));
    }

    @Test
    public void weightedSubnormalScaleDeltaRoundsOnTheFloatGrid() {
        // scaleDecay 0.99999 转换为 oneMinusScaleDecay ~1e-5：浮点数的刻度变化在正常范围内，而变化量乘以
        // oneMinusScaleDecay
        // 处于亚正常状态。恢复过程必须依赖于加权差异；快速路径会生成一个低一个 ulp 的等级（0x01dce616），其剪辑限制会使最终的 CUSUM 变为
        // 0x3782d27，而精确恢复则会产生 0x3782d28。
        NumFactory floatFactory = SinglePrecisionNumFactory.getInstance();
        Num first = floatFactory.numOf(-Float.intBitsToFloat(0x01dc5cfa));
        Num second = floatFactory.numOf(-Float.intBitsToFloat(0x05d213a5));
        Num third = floatFactory.numOf(-1.0f);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatFactory).withData(0, 0, 0).build();
        CusumIndicator cusum = new CusumIndicator(new MockIndicator(series, 0, first, second, third), 0, 0, 4.0,
                0.99999);

        assertEquals(0x3782d28, Float.floatToRawIntBits(cusum.getValue(2).floatValue()));
    }

    @Test
    public void continuedAndFreshClippingScaleStayPairedWithTheirStatistic() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 5, 1, -20).build();
        CusumIndicator pruned = new CusumIndicator(
                new MockIndicator(series, 0, numOf(1), numOf(5), numOf(1), numOf(-20)), 10, 0, 3.0, 0.94);

        // 在整个序列中成交缓存。
        Num continued = pruned.getValue(3);

        series.setMaximumBarCount(2);

        assertNumEquals(continued, pruned.getValue(3));
        // Fresh S(2) = 9 且 scale(2) = 9，因此S(3) = 9 + min(30, 27)。
        assertNumEquals(36, new CusumIndicator(series, 10, 0, 3.0, 0.94).getValue(3));
    }

    @Test
    public void deviationScaleOverflowKeepsWinsorizationBound() {
        // 相反的极端情况会导致刻度增量超过 DoubleNum：刻度必须饱和，而不是变为非有限值，否则父级将跳过舍入处理，而随后的偏差会远远超过其预定的范围。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0, 0, -Double.MAX_VALUE, -Double.MAX_VALUE)
                .build();
        CusumIndicator cusum = new CusumIndicator(
                new MockIndicator(series, 0, numOf(0), numOf(0), numOf(-Double.MAX_VALUE), numOf(-Double.MAX_VALUE)),
                Double.MAX_VALUE / 2d, 0, 0.1, 0.5);

        Num value = cusum.getValue(3);

        // 在饱和的有限范围内，索引 3 处的剪辑界限为：
        // 0.1 * 0.75 * 最大值，而 CUSUM 值远低于最大值；在非有限范围内，未校正的最大值偏差会使累加器达到最大值饱和点。
        assertTrue(Num.isFinite(value));
        assertTrue(value.isLessThan(numFactory.numOf(Double.MAX_VALUE)));
    }

    @Test
    public void descriptorRoundTripPreservesRawDecayUnderCoarsePrecision() {
        // 一个精度为 1 的工厂会将有效衰减值 0.9999 四舍五入到其边界 1：描述符必须包含原始衰减值，否则无法进行重建
        // 拒绝序列化的 scaleDecay = 1，认为其属于外部范围（0, 1）。
        NumFactory coarseFactory = DecimalNumFactory.getInstance(1);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(coarseFactory).withData(10, 9, 8, 7).build();
        CusumIndicator coarse = new CusumIndicator(new ClosePriceIndicator(series), 0, 0.005, 3.0, 0.9999);

        assertEquals("0.9999", coarse.toDescriptor().getParameters().get("scaleDecay").toString());

        assertIndicatorRoundTrips(series, coarse, stableIndexes(series));
    }

    @Test
    public void saturationMagnitudeFallsBackForFloatBackedFactory() {
        // 以双数和小数为基础的工厂在双顶位达到饱和状态；
        // 一个其后台原语超过该上限的工厂（一个以浮点数作为后台的委托会将其转换为无穷大），必须退回到浮点数范围，以便每种委托类型的文档中规定的有限饱和值仍然成立。
        NumFactory floatBackedFactory = new NumFactory() {
            private final NumFactory delegate = DoubleNumFactory.getInstance();

            @Override
            public Num minusOne() {
                return delegate.minusOne();
            }

            @Override
            public Num zero() {
                return delegate.zero();
            }

            @Override
            public Num one() {
                return delegate.one();
            }

            @Override
            public Num two() {
                return delegate.two();
            }

            @Override
            public Num three() {
                return delegate.three();
            }

            @Override
            public Num hundred() {
                return delegate.hundred();
            }

            @Override
            public Num thousand() {
                return delegate.thousand();
            }

            @Override
            public Num numOf(Number number) {
                return Math.abs(number.doubleValue()) > Float.MAX_VALUE ? NaN.NaN : delegate.numOf(number);
            }

            @Override
            public Num numOf(String number) {
                return numOf(Double.valueOf(number));
            }
        };

        assertTrue(CusumIndicator.saturationMagnitude(numFactory).isGreaterThan(numOf(Float.MAX_VALUE)));
        assertNumEquals(Float.MAX_VALUE, CusumIndicator.saturationMagnitude(floatBackedFactory));
    }

    @Test
    public void underflowedSubnormalScaleRecoversRepresentableBound() {
        // 一个低于正常水平的刻度增量，随后是一个零增量，会使已发布的 DoubleNum 刻度变为零。其保留的精确半 MIN_VALUE
        // 状态，在乘以裁剪因子后仍然会产生一个可表示的边界，因此下一个最小偏差就像 DecimalNum 的情况一样被允许。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0, Double.MIN_VALUE, 0)
                .build();
        CusumIndicator cusum = new CusumIndicator(
                new MockIndicator(series, 0, numOf(0), numOf(Double.MIN_VALUE), numOf(0)), Double.MIN_VALUE, 0, 3.0,
                0.5);

        assertNumEquals(numOf(Double.MIN_VALUE).multipliedBy(numOf(2)), cusum.getValue(2));
    }

    @Test
    public void stalledSubnormalScaleRoundsOnceBeforeClipping() {
        // 偏差[MIN_VALUE, 2 * MIN_VALUE, 3 * MIN_VALUE]在采用裁剪 2 的情况下，会使第二个值保持在初始界限上。在索引 1
        // 处，规模更新有之前的 MIN_VALUE 和增量 2 * MIN_VALUE：它们的差值的乘积四舍五入为 0.5 *
        // MIN_VALUE，然后为零。之前的备用方案分别对凸积进行了处理，并保留了这些结果。
        // MIN_VALUE 代替 fl(1.5 * MIN_VALUE) = 2 * MIN_VALUE。
        // 修正后的比例允许最后的 3 * MIN_VALUE 偏差，使得累积 CUSUM 为 6 * MIN_VALUE，而不是 5 * MIN_VALUE。
        Num minimum = numOf(new BigDecimal(Double.MIN_VALUE));
        Num twiceMinimum = minimum.multipliedBy(numFactory.two());
        Num negativeMinimum = minimum.multipliedBy(numFactory.minusOne());
        Num negativeTwiceMinimum = twiceMinimum.multipliedBy(numFactory.minusOne());
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0, -Double.MIN_VALUE, -2 * Double.MIN_VALUE)
                .build();
        CusumIndicator cusum = new CusumIndicator(
                new MockIndicator(series, 0, numFactory.zero(), negativeMinimum, negativeTwiceMinimum),
                minimum.bigDecimalValue(), BigDecimal.ZERO, BigDecimal.valueOf(2), BigDecimal.valueOf(0.5));

        Num firstDeviation = minimum.minus(negativeMinimum);
        Num secondDeviation = minimum.minus(negativeTwiceMinimum);
        Num expected = minimum.plus(firstDeviation).plus(secondDeviation);

        assertNumEquals(expected, cusum.getValue(2));
    }

    @Test
    public void nonStallingSubnormalScaleRoundsOnceBeforeClipping() {
        // 偏差[MIN_VALUE, 4 * MIN_VALUE, 9 * MIN_VALUE]在 4 的裁剪下，使得索引-1 的缩放更新不会停滞：差值形式为 3
        // * MIN_VALUE，尽管确切组合为 2.5 * MIN_VALUE，但在 DoubleNum 的情况下四舍五入为 2 *
        // MIN_VALUE。修正后的界限将最终偏差控制在 8 * MIN_VALUE 以内，得到 13 *
        // MIN_VALUE。DecimalNum 保留 2.5 * MIN_VALUE，因此它允许最终的偏差，并且具有自己精确的 16 位数字预期序列。
        Num minimum = numOf(new BigDecimal(Double.MIN_VALUE));
        Num threeMinimum = minimum.multipliedBy(numFactory.three());
        Num eightMinimum = minimum.multipliedBy(numOf(8));
        Num negativeThreeMinimum = threeMinimum.multipliedBy(numFactory.minusOne());
        Num negativeEightMinimum = eightMinimum.multipliedBy(numFactory.minusOne());
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(0, -3 * Double.MIN_VALUE, -8 * Double.MIN_VALUE)
                .build();
        CusumIndicator cusum = new CusumIndicator(
                new MockIndicator(series, 0, numFactory.zero(), negativeThreeMinimum, negativeEightMinimum),
                minimum.bigDecimalValue(), BigDecimal.ZERO, BigDecimal.valueOf(4), BigDecimal.valueOf(0.5));

        Num firstDeviation = minimum.minus(negativeThreeMinimum);
        Num secondDeviation = minimum.minus(negativeEightMinimum);
        Num expected;
        if (numFactory instanceof DoubleNumFactory) {
            expected = minimum.plus(firstDeviation).plus(eightMinimum);
        } else {
            Num initialBound = minimum.multipliedBy(numOf(4));
            expected = minimum.plus(initialBound).plus(secondDeviation);
        }

        assertNumEquals(expected, cusum.getValue(2));
    }

    @Test
    public void decimalSubdoubleScaleDecayPreservesItsExactWeightDuringRecovery() {
        NumFactory precise = DecimalNumFactory.getInstance(500);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(precise).withData(0, 0, 0).build();
        CusumIndicator cusum = new CusumIndicator(
                new MockIndicator(series, 0, precise.numOf(new BigDecimal("-1E-1000")),
                        precise.numOf(new BigDecimal("-2E-1000")), precise.numOf(new BigDecimal("-3E-1000"))),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE, new BigDecimal("1E-400"));

        Num expectedScale = precise.numOf(new BigDecimal("2E-1000").subtract(new BigDecimal("1E-1400")));
        Num expected = precise.numOf(new BigDecimal("2E-1000").add(expectedScale.bigDecimalValue()));

        assertNumEquals(expected, cusum.getValue(2));
    }

    @Test
    public void scaleRecoveryDerivesDecayFromAppliedComplement() {
        // 在精度为 1 的情况下，存储的衰减值为 0.9，而应用的补充值为 0.06。从 9E-400 到 6E-400 的刻度更新必须保持刻度的准确性。
        // 9E-400。若将存储的 0.9 和 0.06 单独相乘，结果会降至 8E-400，导致下次计入值被截断为 7E-399，最终 CUSUM 为
        // 9E-399，正确值应为 1E-398。
        NumFactory precisionOne = DecimalNumFactory.getInstance(1);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(precisionOne).withData(0, 0, 0).build();
        MockIndicator source = new MockIndicator(series, 0, precisionOne.numOf(new BigDecimal("-9E-400")),
                precisionOne.numOf(new BigDecimal("-6E-400")), precisionOne.numOf(new BigDecimal("-1E-398")));
        CusumIndicator cusum = new CusumIndicator(source, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.valueOf(9),
                new BigDecimal("0.94"));

        assertNumEquals(precisionOne.numOf(new BigDecimal("1E-398")), cusum.getValue(2));
    }

    @Test
    public void barSeriesConstructorsMonitorClosePrice() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        CusumIndicator threeArg = new CusumIndicator(series, 0, 0.005);
        CusumIndicator threeArgReference = new CusumIndicator(new ClosePriceIndicator(series), 0, 0.005);
        CusumIndicator fiveArg = new CusumIndicator(series, 0, 0.005, 3.0, 0.94);
        CusumIndicator fiveArgReference = new CusumIndicator(new ClosePriceIndicator(series), 0, 0.005, 3.0, 0.94);

        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertNumEquals(threeArgReference.getValue(i), threeArg.getValue(i));
            assertNumEquals(fiveArgReference.getValue(i), fiveArg.getValue(i));
        }
    }

    @Test
    public void concurrentPruneDoesNotDeadlockRecursiveRead() throws Exception {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        series.setMaximumBarCount(4);
        CountDownLatch calculationStarted = new CountDownLatch(1);
        CountDownLatch allowCalculation = new CountDownLatch(1);
        AtomicBoolean blockCurrentIndex = new AtomicBoolean(true);
        Indicator<Num> blockingSource = new AbstractIndicator<Num>(series) {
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
        CusumIndicator cusum = new CusumIndicator(blockingSource, 10, 0, 3.0, 0.5);
        ExecutorService executor = Executors.newFixedThreadPool(2, task -> {
            Thread thread = new Thread(task, "cusum-prune-regression");
            thread.setDaemon(true);
            return thread;
        });
        CountDownLatch resetReaderStarted = new CountDownLatch(1);
        AtomicReference<Thread> resetReaderThread = new AtomicReference<>();

        try {
            Future<Num> recursiveRead = executor.submit(() -> cusum.getValue(3));
            assertTrue(calculationStarted.await(5, TimeUnit.SECONDS), "recursive calculation never started");
            series.barBuilder().endTime(series.getLastBar().getEndTime().plusSeconds(1)).closePrice(5).add();

            Future<Num> resetRead = executor.submit(() -> {
                resetReaderThread.set(Thread.currentThread());
                resetReaderStarted.countDown();
                return cusum.getValue(4);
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
                    "reset reader did not contend with the recursive read");

            allowCalculation.countDown();
            // 在并发追加之前，前三个输入已经被处理。
            assertNumEquals(30, recursiveRead.get(5, TimeUnit.SECONDS));
            assertNumEquals(35, resetRead.get(5, TimeUnit.SECONDS));
        } finally {
            allowCalculation.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void terminalEditBetweenStatisticAndScaleLegsRetriesPairedRead() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4).build();
        AtomicInteger terminalReads = new AtomicInteger();
        AtomicBoolean armed = new AtomicBoolean();
        Indicator<Num> source = new AbstractIndicator<Num>(series) {
            @Override
            public Num getValue(int index) {
                // 统计部分会读取一次终端数据；然后，规模部分的读取结果在终端编辑后生效，此时删除计数保持不变。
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
        CusumIndicator cusum = new CusumIndicator(source, 10, 0, 3.0, 0.5);
        cusum.getValue(2);
        armed.set(true);

        Num raced = cusum.getValue(3);

        assertTrue(terminalReads.get() >= 2, "the terminal edit must land between the CUSUM legs");
        assertNumEquals(new CusumIndicator(new ClosePriceIndicator(series), 10, 0, 3.0, 0.5).getValue(3), raced);

        series.barBuilder().endTime(series.getLastBar().getEndTime().plusSeconds(1)).closePrice(5).add();
        CusumIndicator freshAfterAppend = new CusumIndicator(new ClosePriceIndicator(series), 10, 0, 3.0, 0.5);
        assertNumEquals(freshAfterAppend.getValue(4), cusum.getValue(4));
    }

    @Test
    public void reentrantPruneDuringCalculateDoesNotDoubleCountHeadDeviation() {
        // 第一个源读取在中间计算过程中会缩小窗口。从新保留的头部重新开始，而不再计算已丢弃的前缀路径。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 1, 1, 1).build();
        PruningIndicator source = new PruningIndicator(series, numFactory.one(), 2);
        CusumIndicator cusum = new CusumIndicator(source, 2, 0, 3.0, 0.94);

        // 在修剪之后，索引 2 是头部，偏差为 2 - 1 - 0 = 1，并且
        // 单次计数 CUSUM 为 1。双重计数的错误发布数量为 2。
        assertNumEquals(1, cusum.getValue(2));
    }

    private static NumFactory nanOnOverflowFactory() {
        NumFactory delegate = DoubleNumFactory.getInstance();
        return new NumFactory() {

            @Override
            public Num minusOne() {
                return delegate.minusOne();
            }

            @Override
            public Num zero() {
                return delegate.zero();
            }

            @Override
            public Num one() {
                return delegate.one();
            }

            @Override
            public Num two() {
                return delegate.two();
            }

            @Override
            public Num three() {
                return delegate.three();
            }

            @Override
            public Num hundred() {
                return delegate.hundred();
            }

            @Override
            public Num thousand() {
                return delegate.thousand();
            }

            @Override
            public Num numOf(Number number) {
                return Double.isFinite(number.doubleValue()) ? delegate.numOf(number) : NaN.NaN;
            }

            @Override
            public Num numOf(String number) {
                return numOf(new BigDecimal(number));
            }
        };
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        ClosePriceIndicator close = new ClosePriceIndicator(series);

        return List.of(serializationFixture(series, new CusumIndicator(close, 0, 0.005), stableIndexes(series)));
    }

    /**
     * 一个源指标，在首次读取时将其序列修剪为 {@code maximumBarCount} 根 K 线，模拟中间计算窗口的缩小。
     */
    private static final class PruningIndicator implements Indicator<Num> {

        private final BarSeries series;
        private final Num value;
        private final int maximumBarCount;
        private boolean pruned;

        PruningIndicator(BarSeries series, Num value, int maximumBarCount) {
            this.series = series;
            this.value = value;
            this.maximumBarCount = maximumBarCount;
        }

        @Override
        public Num getValue(int index) {
            if (!pruned) {
                pruned = true;
                series.setMaximumBarCount(maximumBarCount);
            }
            return value;
        }

        @Override
        public BarSeries getBarSeries() {
            return series;
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    public void extremeDecimalParametersDoNotExpandExactArithmetic() {
        NumFactory decimalFactory = DecimalNumFactory.getInstance(10);
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(decimalFactory).withData(1, 2, 3).build();
        MockIndicator decimalSource = new MockIndicator(series, 0, decimalFactory.numOf(0.010),
                decimalFactory.numOf(0.010), decimalFactory.numOf(-0.100));

        CusumIndicator tinyDecay = new CusumIndicator(decimalSource, 0, 0.005, 3.0, new BigDecimal("1e-999999999"));
        CusumIndicator extremeTarget = new CusumIndicator(decimalSource, new BigDecimal("1e999999999"),
                new BigDecimal("1e-999999999"));

        assertTrue(Num.isFinite(tinyDecay.getValue(2)));
        assertTrue(Num.isFinite(extremeTarget.getValue(2)));
    }
}
