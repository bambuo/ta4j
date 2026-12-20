/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.montecarlo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import org.junit.jupiter.api.Test;
import org.ta4j.core.TestUtils;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.forecast.state.ReturnMoments;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 验证最近波动率扩大的装饰器：平静的窗口保持不变，而狂野的窗口则会在漂移路径周围扩大，其比例限制在配置的限制内，并且会遵守“seam
 * null/wrong-count”合约。
 */
public class RecentVolatilityWideningMonteCarloMethodTest {

    private static final NumFactory FACTORY = DoubleNumFactory.getInstance();

    @Test
    public void calmWindowIsNotWidened() {
        // 最近的 RMS 为 0.2，而状态波动率为 1.0 -> 因子最大值(1, 0.2) = 1.
        MonteCarloMethod inner = fixedSamples(0.5d, 1.5d);
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(inner, 2, 4d);

        List<Num> samples = method.terminalReturns(context(2, 2, window(0.2d, 0.2d), moments(1d), 1L));

        assertEquals(2, samples.size());
        TestUtils.assertNumEquals(FACTORY.numOf(0.5d), samples.get(0), 1e-12);
        TestUtils.assertNumEquals(FACTORY.numOf(1.5d), samples.get(1), 1e-12);
    }

    @Test
    public void wilderRecentWindowWidensAroundSampleMean() {
        // 最近 2 个K 线中的 RMS 波动值超过 0.2，而状态波动性为 0.05，因此比例为 4，上限为 4。
        // 内部样本[0, 1]的中心为 0.5：0.5 + 4 * (0 - 0.5) = -1.5，
        // 0.5 + 4 * (1 - 0.5) = 2.5。扩展操作不得改变中心位置。
        MonteCarloMethod inner = fixedSamples(0.0d, 1.0d);
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(inner, 2, 4d);

        List<Num> samples = method.terminalReturns(context(2, 2, window(0.2d, 0.2d), moments(0.05d, 0.05d), 1L));

        assertEquals(2, samples.size());
        TestUtils.assertNumEquals(FACTORY.numOf(-1.5d), samples.get(0), 1e-12);
        TestUtils.assertNumEquals(FACTORY.numOf(2.5d), samples.get(1), 1e-12);
    }

    @Test
    public void capIsAppliedWhenRatioExceedsMaxWiden() {
        // 最近的 RMS 为 0.4，而状态波动率为 0.01 -> 比例为 40，上限为 3。
        // 内部样本[0, 1]的中心为 0.5：0.5 + 3 * (0 - 0.5) = -1.0，
        // 0.5 + 3 * (1 - 0.5) = 2.0.
        MonteCarloMethod inner = fixedSamples(0.0d, 1.0d);
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(inner, 2, 3d);

        List<Num> samples = method.terminalReturns(context(2, 2, window(0.4d, 0.4d), moments(0.01d, 0.05d), 1L));

        assertEquals(2, samples.size());
        TestUtils.assertNumEquals(FACTORY.numOf(-1.0d), samples.get(0), 1e-12);
        TestUtils.assertNumEquals(FACTORY.numOf(2.0d), samples.get(1), 1e-12);
    }

    @Test
    public void largeDoubleWindowRmsScalesBeforeSquaring() {
        // 1e200 的平方会溢出 DoubleNum，尽管均方根值是有限的，但其与状态波动率的比率上限为四。
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(fixedSamples(0d, 1d), 2, 4d);

        List<Num> samples = method.terminalReturns(context(2, 2, window(1e200, -1e200), moments(1e-4), 1L));

        assertEquals(2, samples.size());
        TestUtils.assertNumEquals(FACTORY.numOf(-1.5d), samples.get(0), 1e-12);
        TestUtils.assertNumEquals(FACTORY.numOf(2.5d), samples.get(1), 1e-12);
    }

    @Test
    public void calmWindowPreservesLargeFiniteSamplesWithoutCenterOverflow() {
        MonteCarloMethod inner = fixedSamples(1e308, 1e308);
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(inner, 2, 4d);

        List<Num> samples = method.terminalReturns(context(2, 2, window(0.2d, 0.2d), moments(1d), 1L));

        assertEquals(2, samples.size());
        assertEquals(FACTORY.numOf(1e308), samples.get(0));
        assertEquals(FACTORY.numOf(1e308), samples.get(1));
    }

    @Test
    public void activeWideningPreservesIdenticalLargeFiniteSamples() {
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(fixedSamples(1e308, 1e308), 2, 4d);

        List<Num> samples = method.terminalReturns(context(2, 2, window(0.2d, 0.2d), moments(0.05d), 1L));

        assertEquals(List.of(FACTORY.numOf(1e308), FACTORY.numOf(1e308)), samples);
    }

    @Test
    public void calmWindowRejectsSampleThatOverflowsContextFactory() {
        MonteCarloMethod inner = context -> List.of(DECIMAL.numOf(new java.math.BigDecimal("1E400")));
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(inner, 2, 4d);

        assertNull(method.terminalReturns(context(2, 1, window(0.2d, 0.2d), moments(1d), 1L)));
    }

    @Test
    public void calmWindowRejectsSampleThatUnderflowsContextFactory() {
        MonteCarloMethod inner = context -> List.of(DECIMAL.numOf(new java.math.BigDecimal("1E-400")));
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(inner, 2, 4d);

        assertNull(method.terminalReturns(context(2, 1, window(0.2d, 0.2d), moments(1d), 1L)));
    }

    @Test
    public void sameSeedReproducesIdenticalSamples() {
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(
                NormalInverseGammaForecastMethod.withEmpiricalPriors());
        List<Num> firstRun = method.terminalReturns(context(3, 200, window(0.2d, 0.2d), moments(0.05d), 42L));
        List<Num> secondRun = method.terminalReturns(context(3, 200, window(0.2d, 0.2d), moments(0.05d), 42L));

        assertEquals(firstRun.size(), secondRun.size());
        for (int i = 0; i < firstRun.size(); i++) {
            assertEquals(firstRun.get(i), secondRun.get(i));
        }
    }

    @Test
    public void nullInnerPropagatesAsUnstable() {
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(context -> null);

        assertNull(method.terminalReturns(context(2, 5, window(0.2d, 0.2d), moments(0.05d), 1L)));
    }

    @Test
    public void wrongCountInnerPropagatesAsUnstable() {
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(fixedSamples(0.5d));

        assertNull(method.terminalReturns(context(2, 3, window(0.2d, 0.2d), moments(0.05d), 1L)));
    }

    @Test
    public void unstableMomentsPropagateAsUnstable() {
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(fixedSamples(0.5d));
        ReturnMoments unstable = ReturnMoments.unstable(100, 2, ReturnRepresentation.LOG);

        assertNull(method.terminalReturns(context(2, 1, window(0.2d, 0.2d), unstable, 1L)));
    }

    @Test
    public void zeroStateVolatilityPropagatesAsUnstable() {
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(fixedSamples(0.5d));

        assertNull(method.terminalReturns(context(2, 1, window(0.2d, 0.2d), moments(0d), 1L)));
    }

    @Test
    public void rejectsInvalidConstructorArguments() {
        assertThrows(NullPointerException.class, () -> new RecentVolatilityWideningMonteCarloMethod(null));
        assertThrows(IllegalArgumentException.class,
                () -> new RecentVolatilityWideningMonteCarloMethod(fixedSamples(0.5d), 1, 4d));
        assertThrows(IllegalArgumentException.class,
                () -> new RecentVolatilityWideningMonteCarloMethod(fixedSamples(0.5d), 2, 0.5d));
        assertThrows(IllegalArgumentException.class,
                () -> new RecentVolatilityWideningMonteCarloMethod(fixedSamples(0.5d), 2, Double.NaN));
    }

    @Test
    public void hugeDecimalWindowWidensInsteadOfOverflowing() {
        // 在 BigDecimal 上下文中返回~1e160：原始域的平方运算会导致溢出，结果为无穷大，而装饰器会返回 null。但是 Num 域的 RMS
        // 值保持有限，因此因子（上限为 4）会扩大。
        MonteCarloMethod inner = fixedSamples(0.0d, 1.0d);
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(inner, 2, 4d);

        List<Num> samples = method
                .terminalReturns(decimalContext(2, 2, decimalWindow(1e160, 1e160), decimalMoments(1e-4, 0d), 1L));

        assertEquals(2, samples.size());
        assertEquals(0, samples.stream().filter(s -> !Num.isFinite(s)).count());
        TestUtils.assertNumEquals(DECIMAL.numOf(-1.5d), samples.get(0), 1e-6);
        TestUtils.assertNumEquals(DECIMAL.numOf(2.5d), samples.get(1), 1e-6);
    }

    @Test
    public void tinyDecimalWindowDoesNotUnderflow() {
        // 在状态波动率为~1e-210 的情况下，返回~1e-200。在双精度类型中，对窗口内的返回值进行平方后，下溢结果会变为零，而比值则缩至 1（无）
        // 在 BigDecimal 中，正方形仍然可以表示，因此比例超过了上限，样本围绕其平均值有所扩大。
        ReturnMoments tinyVol = ReturnMoments.stable(100, 2, ReturnRepresentation.LOG, DECIMAL.zero(),
                DECIMAL.numOf(0d), DECIMAL.numOf(new java.math.BigDecimal("1E-420")));
        MonteCarloMethod inner = fixedSamples(0.0d, 1.0d);
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(inner, 2, 4d);

        List<Num> samples = method.terminalReturns(decimalContext(1, 2, decimalWindow(1e-200, 1e-200), tinyVol, 1L));

        assertEquals(2, samples.size());
        TestUtils.assertNumEquals(DECIMAL.numOf(-1.5d), samples.get(0), 1e-6);
        TestUtils.assertNumEquals(DECIMAL.numOf(2.5d), samples.get(1), 1e-6);
    }

    @Test
    public void extremeDecimalRatioUsesCapWithoutPrimitiveUnderflow() {
        // 最近的 RMS 值 1E-400 与状态波动率 1E-410 的比值为 1E10。
        // 在双精度算术中，这两个值都趋于零，但 DecimalNum 的比例仍然是有限的，并且必须限制在四以内。
        ReturnMoments tinyVol = ReturnMoments.stable(100, 2, ReturnRepresentation.LOG, DECIMAL.zero(), DECIMAL.zero(),
                DECIMAL.numOf(new java.math.BigDecimal("1E-820")));
        MonteCarloMethod method = new RecentVolatilityWideningMonteCarloMethod(fixedSamples(0.0d, 1.0d), 2, 4d);

        List<Num> samples = method
                .terminalReturns(decimalContext(1, 2, decimalWindowExact("1E-400", "1E-400"), tinyVol, 1L));
        assertEquals(2, samples.size());
        TestUtils.assertNumEquals(DECIMAL.numOf(-1.5d), samples.get(0), 1e-6);
        TestUtils.assertNumEquals(DECIMAL.numOf(2.5d), samples.get(1), 1e-6);
    }

    private static MonteCarloMethod fixedSamples(double... values) {
        return context -> {
            List<Num> samples = new ArrayList<>(values.length);
            for (double value : values) {
                samples.add(FACTORY.numOf(value));
            }
            return samples;
        };
    }

    private static List<Num> window(double... values) {
        List<Num> result = new ArrayList<>(values.length);
        for (double value : values) {
            result.add(FACTORY.numOf(value));
        }
        return result;
    }

    private static ReturnMoments moments(double variance) {
        return moments(variance, 0d);
    }

    private static ReturnMoments moments(double variance, double drift) {
        return ReturnMoments.stable(100, 2, ReturnRepresentation.LOG, FACTORY.zero(), FACTORY.numOf(drift),
                FACTORY.numOf(variance * variance));
    }

    private static MonteCarloContext context(int horizon, int iterationCount, List<Num> historicalLogReturns,
            ReturnMoments moments, long seed) {
        return new MonteCarloContext(100, horizon, iterationCount, historicalLogReturns, moments,
                new SplittableRandom(seed), FACTORY);
    }

    private static final NumFactory DECIMAL = DecimalNumFactory.getInstance();

    private static List<Num> decimalWindow(double... values) {
        List<Num> result = new ArrayList<>(values.length);
        for (double value : values) {
            result.add(DECIMAL.numOf(value));
        }
        return result;
    }

    private static List<Num> decimalWindowExact(String... values) {
        List<Num> result = new ArrayList<>(values.length);
        for (String value : values) {
            result.add(DECIMAL.numOf(new java.math.BigDecimal(value)));
        }
        return result;
    }

    private static ReturnMoments decimalMoments(double volatility, double drift) {
        return ReturnMoments.stable(100, 2, ReturnRepresentation.LOG, DECIMAL.zero(), DECIMAL.numOf(drift),
                DECIMAL.numOf(volatility * volatility));
    }

    private static MonteCarloContext decimalContext(int horizon, int iterationCount, List<Num> historicalLogReturns,
            ReturnMoments moments, long seed) {
        return new MonteCarloContext(100, horizon, iterationCount, historicalLogReturns, moments,
                new SplittableRandom(seed), DECIMAL);
    }
}