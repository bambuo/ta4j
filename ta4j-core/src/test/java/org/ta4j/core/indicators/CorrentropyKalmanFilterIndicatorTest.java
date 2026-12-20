/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.ta4j.core.TestUtils.assertNumEquals;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.TraceTestLogger;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.FixedIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.serialization.ComponentDescriptor;
import org.ta4j.core.serialization.IndicatorSerialization;

import java.util.Arrays;
import java.util.List;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 测试 {@link CorrentropyKalmanFilterIndicator} 及其共享的
 * {@link CorrentropyKalmanWeightIndicator} 视图。 预期值是由 Chen 等人于 2017
 * 年提出的协方差白化有界定点 MCKF 算法生成的参考数值，这些数值在 {@code DoubleNumFactory} 和
 * {@code DecimalNumFactory} 之间具有相同的打印精度。 参考值和固定参数存储在冻结的
 * {@code cf-558-mckf-reference-vectors.json} 参考向量中。
 */
public class CorrentropyKalmanFilterIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    public CorrentropyKalmanFilterIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void startsRecursiveMeasurementAndNoiseBeforeWarmUpEnds() {
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            for (boolean residualOnly : new boolean[] { false, true }) {
                BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
                series.setMaximumBarCount(2);
                ClosePriceIndicator close = new ClosePriceIndicator(series);
                CorrentropyKalmanFilterIndicator filter = new CorrentropyKalmanFilterIndicator(
                        new EMAIndicator(close, 3), new EMAIndicator(close, 3), new EMAIndicator(close, 3), numOf(2));
                Indicator<Num> output = residualOnly ? filter.residual() : filter;
                for (int index = 0; index < 8; index++) {
                    series.barBuilder().closePrice(10).add();
                    Num value = output.getValue(index);
                    if (index < 3) {
                        Assertions.assertTrue(value.isNaN());
                    } else {
                        assertNumEquals(residualOnly ? 0 : 10, value);
                    }
                }
            }
        } finally {
            capture.close();
        }
    }

    private Indicator<Num> closePrice;

    @BeforeEach
    public void setUp() {
        BaseBarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10, 15, 20, 22, 30, 50)
                .build();
        closePrice = new ClosePriceIndicator(series);
    }

    private BarSeries seriesOf(double... data) {
        return new MockBarSeriesBuilder().withNumFactory(numFactory).withData(data).build();
    }

    private FixedIndicator<Num> constant(BarSeries series, double value) {
        Num[] values = new Num[series.getBarCount()];
        Arrays.fill(values, series.numFactory().numOf(value));
        return new FixedIndicator<>(series, values);
    }

    private FixedIndicator<Num> fixed(BarSeries series, double... values) {
        Num[] nums = new Num[values.length];
        for (int i = 0; i < values.length; i++) {
            nums[i] = series.numFactory().numOf(values[i]);
        }
        return new FixedIndicator<>(series, nums);
    }

    private CorrentropyKalmanFilterIndicator filter(Indicator<Num> source, double q, double r, double sigma) {
        BarSeries series = source.getBarSeries();
        return new CorrentropyKalmanFilterIndicator(source, constant(series, q), constant(series, r), numOf(sigma));
    }

    private CorrentropyKalmanFilterIndicator filter(Indicator<Num> source, double q, double r, double sigma,
            int maxIterations) {
        BarSeries series = source.getBarSeries();
        return new CorrentropyKalmanFilterIndicator(source, constant(series, q), constant(series, r), numOf(sigma),
                maxIterations);
    }

    private void assertValues(double[] expected, Indicator<Num> indicator, double tolerance) {
        Assertions.assertEquals(expected.length, indicator.getBarSeries().getBarCount());
        for (int i = 0; i < expected.length; i++) {
            Num value = indicator.getValue(i);
            Assertions.assertEquals(expected[i], value.isNaN() ? Double.NaN : value.doubleValue(), tolerance,
                    "index " + i);
        }
    }

    private void assertNaNAt(Indicator<Num> indicator, int... indexes) {
        for (int index : indexes) {
            Assertions.assertTrue(indicator.getValue(index).isNaN(), "expected NaN at index " + index);
        }
    }

    @Test
    public void firstValidObservationInitializesToMeasurementWithUnitWeight() {
        BarSeries series = seriesOf(10, 10, 10, 10);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-3, 1e-2, 2);

        assertValues(new double[] { 10.0, 10.0, 10.0, 10.0 }, filter, 0.0);
        CorrentropyKalmanWeightIndicator weight = filter.measurementWeight();
        assertValues(new double[] { 1.0, 1.0, 1.0, 1.0 }, weight, 0.0);
        assertValues(new double[] { 0.0, 0.0, 0.0, 0.0 }, filter.residual(), 0.0);
    }

    @Test
    public void stepResponseMatchesReference() {
        BarSeries series = seriesOf(10, 10.2, 10.1, 10.3);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-3, 1e-2, 2);

        assertValues(new double[] { 10.0, 10.104985931110, 10.103074789595, 10.160638902480 }, filter, 1e-9);
        assertValues(new double[] { 1.0, 0.893288290866, 0.999881827845, 0.784452745524 }, filter.measurementWeight(),
                1e-9);
        assertValues(new double[] { 0.0, 0.095014, -0.003075, 0.139361 }, filter.residual(), 1e-5);
    }

    @Test
    public void isolatedOutlierIsRejectedByZeroKernelWeight() {
        BarSeries series = seriesOf(10, 10.2, 50, 10.4);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-3, 0.2, 2);

        assertValues(new double[] { 10.0, 10.091153928197, 10.091153928197, 10.188312327114 }, filter, 1e-9);
        CorrentropyKalmanWeightIndicator weight = filter.measurementWeight();
        assertValues(new double[] { 1.0, 0.992622679915, 0.0, 0.972381273952 }, weight, 1e-9);
    }

    @Test
    public void negativeImpulseIsRejectedSymmetrically() {
        BarSeries series = seriesOf(10, 10.2, -50, 10.4);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-3, 0.2, 2);

        // 高斯核对称性：相同幅度的负脉冲会产生与正脉冲相同的估计结果，并且其权重为零。
        assertValues(new double[] { 10.0, 10.091153928197, 10.091153928197, 10.188312327114 }, filter, 1e-9);
        CorrentropyKalmanWeightIndicator weight = filter.measurementWeight();
        assertValues(new double[] { 1.0, 0.992622679915, 0.0, 0.972381273952 }, weight, 1e-9);
    }

    @Test
    public void tightMeasurementNoiseDownWeightsSmallInnovations() {
        BarSeries series = seriesOf(10, 10.2, 10.1, 10.3);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-3, 1e-4, 2);

        assertValues(new double[] { 10.0, 10.0, 10.000007825322, 10.000007825322 }, filter, 1e-9);
        assertValues(new double[] { 1.0, 0.0, 0.000003733951, 0.0 }, filter.measurementWeight(), 1e-9);
    }

    @Test
    public void longOutlierRunDoesNotDragTheEstimate() {
        BarSeries series = seriesOf(10, 10.05, 10.05, 50);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-4, 0.2, 2);

        assertValues(new double[] { 10.0, 10.022733957334, 10.031262304100, 10.031262304100 }, filter, 1e-9);
        CorrentropyKalmanWeightIndicator weight = filter.measurementWeight();
        assertValues(new double[] { 1.0, 0.999535459756, 0.999780585795, 0.0 }, weight, 1e-9);
        assertValues(new double[] { 0.0, 0.027266, 0.018738, 39.968738 }, filter.residual(), 1e-5);
    }

    @Test
    public void outlierImpulsesStayBoundedAndTheFilterRecovers() {
        double[] data = { 10, 10.05, 10.05, 10.05, 10.5, 10.5, 10.5, 10.05, 12, 10.05, 10.05, 10.05, 15, 15, 15, 10.05,
                12, 10.05, 10.05, 10.05, 10.4 };
        BarSeries series = seriesOf(data);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-4, 0.2, 2);
        CorrentropyKalmanWeightIndicator weight = filter.measurementWeight();

        assertValues(new double[] { 10.0, 10.022733957334, 10.031262304100, 10.035732150932, 10.120255189011,
                10.179152267647, 10.222504041541, 10.201483022211, 10.232670215528, 10.213319852499, 10.197596443423,
                10.184564649533, 10.184564868773, 10.184565089237, 10.184565310925, 10.173416488557, 10.193205079389,
                10.182353416605, 10.172968970288, 10.164770460770, 10.179282259719 }, filter, 1e-9);
        Assertions.assertEquals(0.141967218392, weight.getValue(8).doubleValue(), 1e-9);
        Assertions.assertEquals(5.080125477351625E-7, weight.getValue(12).doubleValue(), 1e-9);
        Assertions.assertEquals(0.970011161794, weight.getValue(20).doubleValue(), 1e-9);
    }

    @Test
    public void increasingImpulsePinsEstimateThenRecovers() {
        BarSeries series = seriesOf(10, 10.1, 12, 20, 50, 10.2);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-3, 0.2, 2);
        CorrentropyKalmanWeightIndicator weight = filter.measurementWeight();

        assertValues(new double[] { 10.0, 10.045599571087, 10.146897779664, 10.146897779664, 10.146897779664,
                10.162917154826 }, filter, 1e-9);
        // 不断增长的冲动会逐渐被拒绝：其权重会降至零，估计值会固定在最后一个可信级别，直到源值恢复到与预测状态一致的水平。
        assertValues(new double[] { 1.0, 0.998152080344, 0.116922682100, 0.0, 0.0, 0.999140908352 }, weight, 1e-9);
        assertValues(new double[] { 0.0, 0.054400, 1.853102, 9.853102, 39.853102, 0.037083 }, filter.residual(), 1e-5);
    }

    @Test
    public void smoothSignalMatchesOracleReference() {
        // 参考语义，而非质量声明：经过过滤的轨迹（在正弦波峰处具有较小的延迟）被固定到冻结的预言向量上。
        double[] data = new double[21];
        for (int i = 0; i < 21; i++) {
            data[i] = 10 + 0.1 * Math.sin(2 * Math.PI * i / 20);
        }
        BarSeries series = seriesOf(data);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-3, 1e-2, 2);

        assertValues(new double[] { 10.0, 10.016118873347, 10.032437195387, 10.048153794017, 10.062098563949,
                10.072858579041, 10.079034271334, 10.079546516708, 10.073897494087, 10.062297738754, 10.045633048826,
                10.025314799169, 10.003093489736, 9.980902535928, 9.960737399431, 9.944514346191, 9.933860930004,
                9.929875016925, 9.932939273320, 9.942668697381, 9.957998153004 }, filter, 1e-9);
        Assertions.assertEquals(0.974306162697, filter.measurementWeight().getValue(10).doubleValue(), 1e-9);
    }

    @Test
    public void largeBandwidthConvergesToKalmanFilter() {
        BarSeries series = seriesOf(10, 10.2, 10.1, 10.3);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-3, 1e-2, 1e6);

        // 巨大的内核带宽使得相关度权重为 1，而 MCKF 更新则等同于普通的卡尔曼更新。这里的参考值与 KalmanFilterIndicator
        // 状态递归结果相差约 1e-10。
        assertValues(new double[] { 10.0, 10.104311201552, 10.102658681866, 10.166958671113 }, filter, 1e-9);
        assertValues(new double[] { 1.0, 1.0, 1.0, 1.0 }, filter.measurementWeight(), 1e-9);

        KalmanFilterIndicator kalman = new KalmanFilterIndicator(new ClosePriceIndicator(series), 1e-3, 1e-2);
        for (int i = 0; i < series.getBarCount(); i++) {
            Assertions.assertEquals(kalman.getValue(i).doubleValue(), filter.getValue(i).doubleValue(), 1e-8,
                    "index " + i);
        }
    }

    @Test
    public void nonConvergenceYieldsNaNThenRecovers() {
        double[] data = { 10, 10.05, 10.05, 10.05, 10.5, 10.5, 10.5, 10.05, 12, 10.05, 10.05, 10.05, 15, 15, 15, 10.05,
                12, 10.05, 10.05, 10.05, 10.4 };
        BarSeries series = seriesOf(data);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-4, 0.2, 2, 2);
        CorrentropyKalmanWeightIndicator weight = filter.measurementWeight();

        Assertions.assertEquals(10.0, filter.getValue(12).doubleValue(), 0.0);
        Assertions.assertEquals(10.0, filter.getValue(13).doubleValue(), 0.0);
        Assertions.assertEquals(10.0, filter.getValue(14).doubleValue(), 0.0);
        Assertions.assertEquals(0.0, weight.getValue(12).doubleValue(), 0.0);
        Assertions.assertTrue(weight.getValue(1).isNaN());
        Assertions.assertTrue(weight.getValue(15).isNaN());
        Assertions.assertEquals(5.0, filter.residual().getValue(12).doubleValue(), 1e-6);
    }

    @Test
    public void underlyingNaNValuesAreSkippedAndStateRecovers() {
        BarSeries series = seriesOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        MockIndicator source = new MockIndicator(series, 0, Arrays.asList(NaN.NaN, NaN.NaN, NaN.NaN, numOf(50),
                numOf(60), numOf(70), numOf(80), numOf(90), numOf(90), numOf(90)));
        CorrentropyKalmanFilterIndicator filter = filter(source, 1e-3, 10, 2);
        CorrentropyKalmanWeightIndicator weight = filter.measurementWeight();

        assertNaNAt(filter, 0, 1, 2);
        assertNaNAt(weight, 0, 1, 2);
        Assertions.assertEquals(50.0, filter.getValue(3).doubleValue(), 0.0);
        Assertions.assertEquals(50.274408546555, filter.getValue(4).doubleValue(), 1e-9);
        Assertions.assertEquals(50.287740597351, filter.getValue(5).doubleValue(), 1e-9);
        Assertions.assertEquals(50.287782274663, filter.getValue(9).doubleValue(), 1e-9);
        Assertions.assertEquals(1.0, weight.getValue(3).doubleValue(), 0.0);
        Assertions.assertEquals(0.306560818580, weight.getValue(4).doubleValue(), 1e-9);
        Assertions.assertEquals(0.000016124051, weight.getValue(6).doubleValue(), 1e-9);
        Assertions.assertEquals(0.0, weight.getValue(7).doubleValue(), 0.0);
    }

    @Test
    public void invalidProcessNoiseIndexYieldsNaNThenRecovers() {
        BarSeries series = seriesOf(10, 10.2, 10.1, 10.3);
        Indicator<Num> source = new ClosePriceIndicator(series);
        CorrentropyKalmanFilterIndicator filter = new CorrentropyKalmanFilterIndicator(source,
                fixed(series, 1e-3, 0, 1e-3, 1e-3), constant(series, 1e-2), numOf(2));

        Assertions.assertEquals(10.0, filter.getValue(0).doubleValue(), 0.0);
        Assertions.assertTrue(filter.getValue(1).isNaN());
        Assertions.assertEquals(10.052223978787, filter.getValue(2).doubleValue(), 1e-9);
        Assertions.assertEquals(10.136103952807, filter.getValue(3).doubleValue(), 1e-9);
    }

    @Test
    public void arithmeticOverflowKeepsDoubleNaNAndDecimalFinite() {
        BarSeries series = seriesOf(10, 10.2, 10.1, 10.3);
        Indicator<Num> source = new ClosePriceIndicator(series);
        CorrentropyKalmanFilterIndicator filter = new CorrentropyKalmanFilterIndicator(source,
                constant(series, Double.MAX_VALUE), constant(series, Double.MAX_VALUE), numOf(2));

        if (numFactory == DoubleNumFactory.getInstance()) {
            Assertions.assertEquals(10.0, filter.getValue(0).doubleValue(), 0.0);
            assertNaNAt(filter, 1, 2, 3);
        } else {
            Assertions.assertEquals(10.0, filter.getValue(0).doubleValue(), 0.0);
            Assertions.assertEquals(10.12, filter.getValue(1).doubleValue(), 1e-9);
            Assertions.assertEquals(10.107692308, filter.getValue(2).doubleValue(), 1e-9);
            Assertions.assertEquals(10.226470588, filter.getValue(3).doubleValue(), 1e-9);
        }
    }

    @Test
    public void kernelWhiteningAvoidsOverflowBeforeSquaring() {
        double measurement = 1.4e154;
        BarSeries series = seriesOf(0, measurement);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-3, Double.MAX_VALUE, 2);

        double normalizedError = measurement / Math.sqrt(Double.MAX_VALUE) / Math.sqrt(8.0);
        double expectedWeight = Math.exp(-normalizedError * normalizedError);
        Assertions.assertEquals(expectedWeight, filter.measurementWeight().getValue(1).doubleValue(), 1e-12);
    }

    @Test
    public void finiteExtremeInnovationIsWhitenedBeforeSubtraction() {
        double extreme = 1e308;
        double bandwidth = 5e153;
        BarSeries series = seriesOf(-extreme, extreme);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-3, Double.MAX_VALUE,
                bandwidth);

        double endpoint = extreme / Math.sqrt(Double.MAX_VALUE) / Math.sqrt(2 * bandwidth * bandwidth);
        double expectedWeight = Math.exp(-4 * endpoint * endpoint);
        Assertions.assertEquals(-extreme, filter.getValue(1).doubleValue(), 0.0);
        Assertions.assertEquals(expectedWeight, filter.measurementWeight().getValue(1).doubleValue(), 1e-12);
    }

    @Test
    public void iterationBudgetIsBoundedForDescriptorReconstruction() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> filter(closePrice, 1e-3, 1e-2, 2, CorrentropyKalmanFilterIndicator.MAX_ITERATIONS + 1));
        Assertions.assertThrows(IllegalArgumentException.class, () -> filter(closePrice, 1e-3, 1e-2, 2, 0));
        Assertions.assertNotNull(filter(closePrice, 1e-3, 1e-2, 2, CorrentropyKalmanFilterIndicator.MAX_ITERATIONS));
    }

    @Test
    public void rejectsNoiseIndicatorsOnDifferentSeries() {
        BarSeries otherSeries = seriesOf(1, 2, 3);
        Assertions.assertThrows(IllegalArgumentException.class, () -> new CorrentropyKalmanFilterIndicator(closePrice,
                constant(otherSeries, 1e-3), constant(closePrice.getBarSeries(), 1e-2), numOf(2)));
        Assertions.assertThrows(IllegalArgumentException.class, () -> new CorrentropyKalmanFilterIndicator(closePrice,
                constant(closePrice.getBarSeries(), 1e-3), constant(otherSeries, 1e-2), numOf(2)));
    }

    @Test
    public void rejectsNullOrNonFiniteBandwidth() {
        BarSeries series = closePrice.getBarSeries();
        Indicator<Num> q = constant(series, 1e-3);
        Indicator<Num> r = constant(series, 1e-2);
        Assertions.assertThrows(NullPointerException.class,
                () -> new CorrentropyKalmanFilterIndicator(closePrice, q, r, null));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new CorrentropyKalmanFilterIndicator(closePrice, q, r, numOf(0.0)));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new CorrentropyKalmanFilterIndicator(closePrice, q, r, numOf(-2.0)));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new CorrentropyKalmanFilterIndicator(closePrice, q, r, NaN.NaN));
    }

    @Test
    public void normalizesBandwidthToSeriesNumFactory() {
        BarSeries series = seriesOf(10, 10.2, 10.1, 10.3);
        NumFactory foreignFactory = numFactory == DoubleNumFactory.getInstance() ? DecimalNumFactory.getInstance()
                : DoubleNumFactory.getInstance();
        CorrentropyKalmanFilterIndicator filter = new CorrentropyKalmanFilterIndicator(new ClosePriceIndicator(series),
                constant(series, 1e-3), constant(series, 1e-2), foreignFactory.numOf(2.0));

        assertValues(new double[] { 10.0, 10.104985931110, 10.103074789595, 10.160638902480 }, filter, 1e-9);
    }

    @Test
    public void normalizesDynamicInputsToSeriesNumFactory() {
        BarSeries series = seriesOf(10, 10.2, 10.1, 10.3);
        NumFactory foreignFactory = numFactory == DoubleNumFactory.getInstance() ? DecimalNumFactory.getInstance()
                : DoubleNumFactory.getInstance();
        Indicator<Num> source = new FixedIndicator<>(series, foreignFactory.numOf(10), foreignFactory.numOf(10.2),
                foreignFactory.numOf(10.1), foreignFactory.numOf(10.3));
        Indicator<Num> processNoise = new FixedIndicator<>(series, foreignFactory.numOf(1e-3),
                foreignFactory.numOf(1e-3), foreignFactory.numOf(1e-3), foreignFactory.numOf(1e-3));
        Indicator<Num> measurementNoise = new FixedIndicator<>(series, foreignFactory.numOf(1e-2),
                foreignFactory.numOf(1e-2), foreignFactory.numOf(1e-2), foreignFactory.numOf(1e-2));
        CorrentropyKalmanFilterIndicator filter = new CorrentropyKalmanFilterIndicator(source, processNoise,
                measurementNoise, numOf(2));

        assertValues(new double[] { 10.0, 10.104985931110, 10.103074789595, 10.160638902480 }, filter, 1e-9);
    }

    @Test
    public void acceptsBandwidthsWhoseSquaredScaleIsNotRepresentableBySeriesFactory() {
        BaseBarSeries series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(10, 10.2, 10.1, 10.3)
                .build();
        Indicator<Num> source = new ClosePriceIndicator(series);
        Indicator<Num> q = constant(series, 1e-3);
        Indicator<Num> r = constant(series, 1e-2);
        NumFactory foreignFactory = DecimalNumFactory.getInstance();

        // 即使某个带宽的平方无法用 NumFactory
        // 系列表示，仍然可以接受该带宽：只需将转换后的带宽本身保持有限且为正即可。微小的核会拒绝每一个后续的新创新（估计值以零权重对待第一个值）。
        CorrentropyKalmanFilterIndicator pinned = new CorrentropyKalmanFilterIndicator(source, q, r,
                foreignFactory.numOf(1e-200));
        assertValues(new double[] { 10.0, 10.0, 10.0, 10.0 }, pinned, 0.0);
        assertValues(new double[] { 1.0, 0.0, 0.0, 0.0 }, pinned.measurementWeight(), 0.0);

        // 一个巨大的有限带宽可以清晰地转换，而 MCKF 更新则简化为普通的卡尔曼递归（与 1e6 崩溃测试中的相同算法）。
        CorrentropyKalmanFilterIndicator collapsed = new CorrentropyKalmanFilterIndicator(source, q, r,
                foreignFactory.numOf(1e200));
        assertValues(new double[] { 10.0, 10.104311201552, 10.102658681866, 10.166958671113 }, collapsed, 1e-9);
        assertValues(new double[] { 1.0, 1.0, 1.0, 1.0 }, collapsed.measurementWeight(), 1e-9);
    }

    @Test
    public void nearDoubleLimitBandwidthKeepsExtremeResidualDownweighted() {
        // σ 接近 Double.MAX_VALUE，过去会导致内核尺度（σ * 根号(2)）溢出，并使得每个权重都归为一。内核必须通过 σ
        // 和根号(2)作为独立因子进行归一化，这样经过处理的残差在 (1/2, 1) 区间内仍能保持其真实的权重：平方指数
        // (2e308 / (2 * (1.7e308)^2)) ≈ 0.69，这个值被 0.5 和 sqrt(15)所限制。
        double extreme = 1e308;
        double sigma = 1.7e308;
        BarSeries series = seriesOf(-extreme, extreme);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-3, 1.0, sigma, 1000);

        Num estimate = filter.getValue(1);
        Assertions.assertFalse(estimate.isNaN(), "estimate must stay finite at the extreme residual");
        double weight = filter.measurementWeight().getValue(1).doubleValue();
        Assertions.assertTrue(weight > 0.5 && weight < 1.0,
                "kernel must genuinely downweight the extreme residual, was " + weight);
    }

    @Test
    public void emptySeriesViewsReturnNaNWithoutReadingTheSourceIndicator() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        Indicator<Num> source = new MockIndicator(series, 0, Arrays.asList());
        CorrentropyKalmanFilterIndicator filter = filter(source, 1e-3, 1e-2, 2);

        assertNaNAt(filter, 0);
        assertNaNAt(filter.residual(), 0);
        assertNaNAt(filter.measurementWeight(), 0);
    }

    @Test
    public void residualIsNaNWhenTheMeasurementDifferenceOverflows() {
        // 从-1e308 到+1e308 的拒绝转移将估计值保持不变
        // 上一个极端值；剩余的 y - x 会超过 DoubleNum，绝不能被表示为无限值：视图报告为 NaN，而 DecimalNum 参数化设置则保持可表示的
        // 2e308。
        double extreme = 1e308;
        BarSeries series = seriesOf(-extreme, extreme);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-3, 1e-200, 1e308);

        // 接近零的测量噪声会排斥过渡（核权重为零），因此之前的极端估计值会被保留，而 y - x 的值为 2e308。
        Num estimate = filter.getValue(1);
        Assertions.assertFalse(estimate.isNaN(), "estimate must stay finite");
        Assertions.assertTrue(estimate.doubleValue() < 0.0, "estimate must stay at the previous extreme");
        Num residual = filter.residual().getValue(1);
        Assertions.assertTrue(residual.isNaN() || Num.isFinite(residual),
                "residual must not leak infinity, was " + residual);
    }

    @Test
    public void recursiveStateStartsAtTheAbsoluteFirstStableIndex() {
        BarSeries series = seriesOf(1000, 1000, 10, 10.2, 50, 10.4);
        MockIndicator source = new MockIndicator(series, 2, numOf(1000), numOf(1000), numOf(10), numOf(10.2), numOf(50),
                numOf(10.4));
        CorrentropyKalmanFilterIndicator filter = filter(source, 1e-3, 0.2, 2);

        assertNaNAt(filter, 0, 1);
        assertNaNAt(filter.measurementWeight(), 0, 1);
        Assertions.assertEquals(10.0, filter.getValue(2).doubleValue(), 0.0);
        Assertions.assertEquals(1.0, filter.measurementWeight().getValue(2).doubleValue(), 0.0);
        Assertions.assertEquals(10.091153928197, filter.getValue(3).doubleValue(), 1e-9);
        Assertions.assertEquals(10.091153928197, filter.getValue(4).doubleValue(), 1e-9);
        Assertions.assertEquals(10.188312327114, filter.getValue(5).doubleValue(), 1e-9);
    }

    @Test
    public void retainedSeriesInitializesWhenBeginIndexIsPastTheStableBoundary() {
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            BaseBarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                    .withData(10, 10.1, 10.2, 10.3, 50, 10.4)
                    .build();
            MockIndicator source = new MockIndicator(series, 3, numOf(10), numOf(10.1), numOf(10.2), numOf(10.3),
                    numOf(50), numOf(10.4));
            Indicator<Num> q = constant(series, 1e-3);
            Indicator<Num> r = constant(series, 0.2);
            series.setMaximumBarCount(2);
            CorrentropyKalmanFilterIndicator filter = new CorrentropyKalmanFilterIndicator(source, q, r, numOf(2));

            Assertions.assertEquals(4, series.getBeginIndex());
            Assertions.assertEquals(50.0, filter.getValue(4).doubleValue(), 0.0);
            Assertions.assertEquals(1.0, filter.measurementWeight().getValue(4).doubleValue(), 0.0);

            // 一个经过修剪的请求会引用第一个可用的 K 线；如果 unstable-bar 计数不为零，则剩余视图必须在预热检查之前重新映射索引，而不是报告
            // NaN，否则将视为稳定状态。
            Assertions.assertEquals(0.0, filter.residual().getValue(0).doubleValue(), 0.0);
            Assertions.assertEquals(0.0, filter.residual().getValue(4).doubleValue(), 0.0);
        } finally {
            capture.close();
        }
    }

    @Test
    public void prunedRequestsAliasTheFirstAvailableBar() {
        BaseBarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10, 10.1, 10.2, 10.3, 50, 10.4)
                .build();
        // 在序列仍然包含所有 K 线的情况下，构建噪声常数：测试辅助工具在构建时捕获数值。
        Indicator<Num> q = constant(series, 1e-3);
        Indicator<Num> r = constant(series, 0.2);
        series.setMaximumBarCount(2);
        Assertions.assertEquals(4, series.getBeginIndex());
        CorrentropyKalmanFilterIndicator filter = new CorrentropyKalmanFilterIndicator(new ClosePriceIndicator(series),
                q, r, numOf(2));

        // CachedIndicator 将已剪除的请求分配到第一个可用的 K 线中；过滤器必须以保留状态回应，而不是使用 NaN。
        Assertions.assertEquals(50.0, filter.getValue(0).doubleValue(), 0.0);
        Assertions.assertEquals(50.0, filter.getValue(4).doubleValue(), 0.0);
        Assertions.assertEquals(1.0, filter.measurementWeight().getValue(0).doubleValue(), 0.0);
        Assertions.assertEquals(0.0, filter.residual().getValue(0).doubleValue(), 0.0);
    }

    @Test
    public void prunedRequestsAfterEvaluationUseTheRetainedState() {
        BaseBarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10, 10.1, 10.2, 10.3, 50, 10.4)
                .build();
        Indicator<Num> q = constant(series, 1e-3);
        Indicator<Num> r = constant(series, 0.2);
        CorrentropyKalmanFilterIndicator filter = new CorrentropyKalmanFilterIndicator(new ClosePriceIndicator(series),
                q, r, numOf(2));

        // 首先使用完整的历史数据进行计算，这样在系列数据被裁剪之前，缓存中仍能保留起始索引状态。
        Num retained = filter.getValue(4);

        series.setMaximumBarCount(2);
        Assertions.assertEquals(4, series.getBeginIndex());

        // 一个经过修剪的请求会引用第一个可用的 K 线；它必须保持原有的状态（历史数据保持不变），而不是从开始索引处重新初始化。
        Assertions.assertEquals(retained.doubleValue(), filter.getValue(0).doubleValue(), 0.0);
        Assertions.assertEquals(retained.doubleValue(), filter.getValue(4).doubleValue(), 0.0);
    }

    @Test
    public void unstableBarsAreTheMaximumOfTheConsumedIndicators() {
        BarSeries series = seriesOf(1, 2, 3);
        MockIndicator unstableSource = new MockIndicator(series, 3, Arrays.asList(numOf(1), numOf(2), numOf(3)));
        CorrentropyKalmanFilterIndicator filter = filter(unstableSource, 1e-3, 1e-2, 2);

        Assertions.assertEquals(3, filter.getCountOfUnstableBars());
        Assertions.assertEquals(3, filter.measurementWeight().getCountOfUnstableBars());
        Assertions.assertEquals(0, filter(new ClosePriceIndicator(series), 1e-3, 1e-2, 2).getCountOfUnstableBars());
    }

    @Test
    public void weightIndicatorIsCachedAndSharesTheFilterSeries() {
        BarSeries series = seriesOf(10, 10.2, 50, 10.4);
        CorrentropyKalmanFilterIndicator filter = filter(new ClosePriceIndicator(series), 1e-3, 0.2, 2);

        CorrentropyKalmanWeightIndicator first = filter.measurementWeight();
        CorrentropyKalmanWeightIndicator second = filter.measurementWeight();
        Assertions.assertSame(first, second);
        Assertions.assertEquals(filter.getBarSeries(), first.getBarSeries());
        Assertions.assertEquals(0.992622679915, first.getValue(1).doubleValue(), 1e-9);
        Assertions.assertEquals(0.0, first.getValue(2).doubleValue(), 0.0);
    }

    @Test
    public void residualSupportsSourcesThatExposeTheBackingSeries() {
        BarSeries series = seriesOf(10, 10.2, 10.1, 10.3);
        Indicator<Num> source = new Indicator<>() {

            @Override
            public Num getValue(int index) {
                return series.getBar(index).getClosePrice();
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            public BarSeries getBarSeries() {
                return series;
            }
        };
        CorrentropyKalmanFilterIndicator filter = filter(source, 1e-3, 1e-2, 2);

        assertValues(new double[] { 0.0, 0.095014, -0.003075, 0.139361 }, filter.residual(), 1e-5);
    }

    @Test
    public void sourceReadsStayBoundedAndCached() {
        BarSeries series = seriesOf(10, 10.2, 10.1, 10.3);
        CountingIndicator source = CountingIndicator.delegate(new ClosePriceIndicator(series));
        CorrentropyKalmanFilterIndicator filter = filter(source, 1e-3, 1e-2, 2);
        int barCount = series.getBarCount();

        for (int i = 0; i < barCount; i++) {
            filter.getValue(i);
            filter.measurementWeight().getValue(i);
        }
        Assertions.assertTrue(source.getCalculationCount() <= barCount + 2,
                "filter + shared weight view should recompute the source at most once per bar: "
                        + source.getCalculationCount());

        for (int i = 0; i < barCount; i++) {
            filter.residual().getValue(i);
        }
        Assertions.assertTrue(source.getCalculationCount() <= 2 * barCount + 4,
                "residual adds at most one source recomputation per bar: " + source.getCalculationCount());

        for (int i = 0; i < barCount; i++) {
            filter.getValue(i);
        }
        Assertions.assertTrue(source.readCount() <= 2 * barCount + 4,
                "residual re-reads each cached source value once: " + source.readCount());
        Assertions.assertTrue(source.getCalculationCount() <= barCount + 2,
                "cached re-reads never recompute the source: " + source.getCalculationCount());
    }

    @Test
    public void descriptorAndJsonRoundTrip() {
        BarSeries series = closePrice.getBarSeries();
        // 非默认的内核带宽：该描述符必须在往返过程中保持不变。
        CorrentropyKalmanFilterIndicator original = new CorrentropyKalmanFilterIndicator(closePrice,
                constant(series, 1e-3), constant(series, 1e-2), numOf(3.5));
        ComponentDescriptor descriptor = original.toDescriptor();

        Assertions.assertEquals(3, descriptor.getComponents().size());
        for (ComponentDescriptor component : descriptor.getComponents()) {
            Assertions.assertNotEquals("CorrentropyKalmanWeightIndicator", component.getType());
        }

        Indicator<?> descriptorCopy = IndicatorSerialization.fromDescriptor(series, descriptor);
        Indicator<?> jsonCopy = Indicator.fromJson(series, original.toJson());

        Assertions.assertEquals(descriptor, descriptorCopy.toDescriptor());
        Assertions.assertEquals(descriptor, jsonCopy.toDescriptor());
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            Assertions.assertEquals(original.getValue(i), descriptorCopy.getValue(i));
            Assertions.assertEquals(original.getValue(i), jsonCopy.getValue(i));
        }
    }

    @Test
    public void residualViewDescriptorAndJsonRoundTrip() {
        BarSeries series = closePrice.getBarSeries();
        CorrentropyKalmanFilterIndicator original = new CorrentropyKalmanFilterIndicator(closePrice,
                constant(series, 1e-3), constant(series, 1e-2), numOf(3.5));
        CorrentropyKalmanResidualIndicator residual = (CorrentropyKalmanResidualIndicator) original.residual();
        ComponentDescriptor descriptor = residual.toDescriptor();

        // 残差视图是一种一流的可序列化指标：描述符和 JSON 往返传输可以重建一个具有新过滤实例支持的等效视图。
        Indicator<?> descriptorCopy = IndicatorSerialization.fromDescriptor(series, descriptor);
        Indicator<?> jsonCopy = Indicator.fromJson(series, residual.toJson());

        Assertions.assertEquals(descriptor, descriptorCopy.toDescriptor());
        Assertions.assertEquals(descriptor, jsonCopy.toDescriptor());
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            Assertions.assertEquals(residual.getValue(i), descriptorCopy.getValue(i));
            Assertions.assertEquals(residual.getValue(i), jsonCopy.getValue(i));
        }
    }

    @Test
    public void oracleDiagnosticsPinConvergenceSemantics() throws Exception {
        JsonObject root;
        try (InputStream in = getClass().getResourceAsStream("/oracles/cf-558-mckf-reference-vectors.json")) {
            Assertions.assertNotNull(in, "oracle vectors resource must be on the test classpath");
            root = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
        JsonArray fixtures = root.getAsJsonArray("fixtures");
        Assertions.assertEquals(12, fixtures.size());
        Map<String, JsonObject> byName = new HashMap<>();
        for (JsonElement element : fixtures) {
            JsonObject fixture = element.getAsJsonObject();
            byName.put(fixture.get("name").getAsString(), fixture);
        }

        // step_response 基线：每个索引都收敛于唯一的最大固定点。
        assertDiagnostics(byName.get("step_response"), booleans(true, true, true, true),
                booleans(false, false, false, false), booleans(true, true, true, true), ints(0, 1, 1, 1));
        // isolated_outlier: 索引 2 表示饱和拒绝（零权重），并且
        // 它的固定点并不是相关性的目标的最大值。
        assertDiagnostics(byName.get("isolated_outlier"), booleans(true, true, true, true),
                booleans(false, false, true, false), booleans(true, true, false, true), ints(0, 1, 2, 1));
        // tight_measurement_noise: R << P^- 使得目标函数呈双峰分布；索引 1-3
        // 在预测侧静止点处结算，此时仅索引 0 为最大值。
        assertDiagnostics(byName.get("tight_measurement_noise"), booleans(true, true, true, true),
                booleans(false, true, false, true), booleans(true, false, false, false), ints(0, 2, 2, 2));
        // long_outlier_run: 最终的累积偏差会饱和内核。
        assertDiagnostics(byName.get("long_outlier_run"), booleans(true, true, true, true),
                booleans(false, false, false, true), booleans(true, true, true, false), ints(0, 1, 1, 2));
        // increasing_impulse: 偏差逐渐增大，直至……
        // 收益恢复到可信水平
        assertDiagnostics(byName.get("increasing_impulse"), booleans(true, true, true, true, true, true),
                booleans(false, false, false, true, true, false), booleans(true, true, false, false, false, true),
                ints(0, 1, 2, 2, 2, 1));
        // nan_warmup: 三个领先的无效观测值没有诊断信息，
        // 以下指标趋于一致，饱和尾部在权重为零处结束。
        assertDiagnostics(byName.get("nan_warmup"),
                booleans(null, null, null, true, true, true, true, true, true, true),
                booleans(null, null, null, false, false, false, false, true, true, true),
                booleans(null, null, null, true, false, false, false, false, false, false),
                ints(null, null, null, 0, 2, 2, 2, 2, 2, 2));
        // large_bandwidth: 目标较为平稳；大多数接受度趋于一致
        // 非最大值和扫描容忍度能够消除 ulp 级别的波动，因此不同平台上的局部最大值计数始终为零。
        assertDiagnostics(byName.get("large_bandwidth"), booleans(true, true, true, true),
                booleans(false, false, false, false), booleans(true, false, false, false), ints(0, 0, 0, 0));
        // invalid_q_at_1: 索引 1 完全被跳过（无诊断信息），因为
        // 处理噪声为零
        assertDiagnostics(byName.get("invalid_q_at_1"), booleans(true, null, true, true),
                booleans(false, null, false, false), booleans(true, null, true, true), ints(0, null, 1, 1));
        // overflow_double：只有第一个索引会收敛；溢出会导致……
        // 剩余的索引无法获取，它们并不包含任何诊断信息。
        assertDiagnostics(byName.get("overflow_double"), booleans(true, null, null, null),
                booleans(false, null, null, null), booleans(true, null, null, null), ints(0, null, null, null));
    }

    private static void assertDiagnostics(JsonObject fixture, Boolean[] converged, Boolean[] saturated,
            Boolean[] maximal, Integer[] localMaxima) {
        Assertions.assertArrayEquals(converged, boolArray(fixture.getAsJsonArray("converged")));
        Assertions.assertArrayEquals(saturated, boolArray(fixture.getAsJsonArray("saturated_any")));
        Assertions.assertArrayEquals(maximal, boolArray(fixture.getAsJsonArray("maximal")));
        Assertions.assertArrayEquals(localMaxima, intArray(fixture.getAsJsonArray("local_maxima")));
    }

    private static Boolean[] booleans(Boolean... values) {
        return values;
    }

    private static Integer[] ints(Integer... values) {
        return values;
    }

    private static Boolean[] boolArray(JsonArray array) {
        Boolean[] out = new Boolean[array.size()];
        for (int i = 0; i < array.size(); i++) {
            out[i] = array.get(i).isJsonNull() ? null : array.get(i).getAsBoolean();
        }
        return out;
    }

    private static Integer[] intArray(JsonArray array) {
        Integer[] out = new Integer[array.size()];
        for (int i = 0; i < array.size(); i++) {
            out[i] = array.get(i).isJsonNull() ? null : array.get(i).getAsInt();
        }
        return out;
    }
}