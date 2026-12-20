/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.montecarlo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.SplittableRandom;

import org.junit.jupiter.api.Test;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.forecast.MonteCarloReturnProjectionIndicator.ShockModel;
import org.ta4j.core.indicators.forecast.MonteCarloReturnProjectionIndicator.VolatilityUpdateMode;
import org.ta4j.core.indicators.forecast.state.ReturnMoments;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 验证集成装饰器：池化分布将预算平均分配给两种技术，从上下文源中派生子生成器，并遵守“缝合空/错误计数”契约。
 */
public class EnsembleMonteCarloMethodTest {

    private static final NumFactory FACTORY = DoubleNumFactory.getInstance();

    @Test
    public void poolsHalfAndRemainderInOrder() {
        MonteCarloMethod first = fixedSamplesOfSize(2, 1.0d);
        MonteCarloMethod second = fixedSamplesOfSize(3, 2.0d);
        MonteCarloMethod method = new EnsembleMonteCarloMethod(first, second);

        List<Num> samples = method.terminalReturns(context(4, 5, window(0.01d, -0.01d, 0.01d), moments(0d), 7L));

        // IterationCount 5：第一个得到 2，第二个得到 3。
        assertEquals(5, samples.size());
        assertEquals(FACTORY.numOf(1.0d), samples.get(0));
        assertEquals(FACTORY.numOf(1.0d), samples.get(1));
        assertEquals(FACTORY.numOf(2.0d), samples.get(2));
        assertEquals(FACTORY.numOf(2.0d), samples.get(3));
        assertEquals(FACTORY.numOf(2.0d), samples.get(4));
    }

    @Test
    public void subContextsGetHalfAndRemainderCounts() {
        int[] firstCount = { -1 };
        int[] secondCount = { -1 };
        MonteCarloMethod first = context -> {
            firstCount[0] = context.iterationCount();
            return Collections.nCopies(context.iterationCount(), FACTORY.zero());
        };
        MonteCarloMethod second = context -> {
            secondCount[0] = context.iterationCount();
            return null;
        };
        MonteCarloMethod method = new EnsembleMonteCarloMethod(first, second);

        assertNull(method.terminalReturns(context(4, 5, window(0.01d, -0.01d, 0.01d), moments(0d), 7L)));
        assertEquals(2, firstCount[0]);
        assertEquals(3, secondCount[0]);
    }

    @Test
    public void componentPathsMapOntoDisjointParentPathStreams() {
        List<Integer> requestedParentPaths = new ArrayList<>();
        MonteCarloMethod pathEcho = context -> {
            List<Num> samples = new ArrayList<>(context.iterationCount());
            for (int path = 0; path < context.iterationCount(); path++) {
                samples.add(FACTORY.numOf(context.randomForPath(path).nextInt()));
            }
            return samples;
        };
        MonteCarloContext parent = new MonteCarloContext(100, 4, 5, window(0.01d, -0.01d, 0.01d), moments(0d),
                new SplittableRandom(7L), FACTORY, path -> {
                    requestedParentPaths.add(path);
                    return new SplittableRandom(path);
                });

        List<Num> pooled = new EnsembleMonteCarloMethod(pathEcho, pathEcho).terminalReturns(parent);

        assertEquals(List.of(0, 1, 2, 3, 4), requestedParentPaths);
        List<Num> expected = new ArrayList<>();
        for (int path = 0; path < 5; path++) {
            expected.add(FACTORY.numOf(new SplittableRandom(path).nextInt()));
        }
        assertEquals(expected, pooled);
    }

    @Test
    public void sameSeedReproducesIdenticalSamples() {
        MonteCarloMethod method = new EnsembleMonteCarloMethod(
                new ShockPathMonteCarloMethod(ShockModel.HISTORICAL_BOOTSTRAP, VolatilityUpdateMode.EWMA, 0.94d),
                NormalInverseGammaForecastMethod.withEmpiricalPriors());
        List<Num> firstRun = method.terminalReturns(context(4, 200, window(0.01d, -0.01d, 0.01d), moments(0d), 42L));
        List<Num> secondRun = method.terminalReturns(context(4, 200, window(0.01d, -0.01d, 0.01d), moments(0d), 42L));

        assertEquals(firstRun.size(), secondRun.size());
        for (int i = 0; i < firstRun.size(); i++) {
            assertEquals(firstRun.get(i), secondRun.get(i));
        }
    }

    @Test
    public void nullComponentPropagatesAsUnstable() {
        MonteCarloMethod method = new EnsembleMonteCarloMethod(context -> null, fixedSamplesOfSize(2, 1.0d));

        assertNull(method.terminalReturns(context(4, 5, window(0.01d, -0.01d, 0.01d), moments(0d), 7L)));
    }

    @Test
    public void wrongCountComponentPropagatesAsUnstable() {
        MonteCarloMethod method = new EnsembleMonteCarloMethod(fixedSamplesOfSize(1, 1.0d),
                fixedSamplesOfSize(1, 2.0d));

        // IterationCount 4 -> 一半为 2，剩余为 2；第一次返回 1（计数错误）。
        assertNull(method.terminalReturns(context(4, 4, window(0.01d, -0.01d, 0.01d), moments(0d), 7L)));
    }

    @Test
    public void iterationCountBelowTwoReturnsUnstable() {
        MonteCarloMethod method = new EnsembleMonteCarloMethod(fixedSamplesOfSize(2, 1.0d),
                fixedSamplesOfSize(2, 2.0d));

        // 单笔收益不能平分 50/50；装饰器拒绝这样做。
        // 构建计数子上下文（MonteCarloContext 要求 >= 1）。
        assertNull(method.terminalReturns(context(4, 1, window(0.01d, -0.01d, 0.01d), moments(0d), 7L)));
    }

    @Test
    public void nonFiniteComponentPropagatesAsUnstable() {
        // 第一个组件返回 2 个样本，最后一个样本为 NaN（计数正确但非无穷大），因此整体结果必须降为 null。
        MonteCarloMethod method = new EnsembleMonteCarloMethod(nonFiniteSamplesOfSize(2, Double.NaN),
                fixedSamplesOfSize(3, 1.0d));

        assertNull(method.terminalReturns(context(4, 5, window(0.01d, -0.01d, 0.01d), moments(0d), 7L)));
    }

    @Test
    public void infiniteComponentPropagatesAsUnstable() {
        MonteCarloMethod method = new EnsembleMonteCarloMethod(fixedSamplesOfSize(2, 1.0d),
                infiniteSamplesOfSize(3, Double.POSITIVE_INFINITY));

        assertNull(method.terminalReturns(context(4, 5, window(0.01d, -0.01d, 0.01d), moments(0d), 7L)));
    }

    @Test
    public void nullSampleComponentPropagatesAsUnstable() {
        MonteCarloMethod method = new EnsembleMonteCarloMethod(context -> {
            List<Num> samples = new ArrayList<>(2);
            samples.add(FACTORY.numOf(1.0d));
            samples.add(null);
            return samples;
        }, fixedSamplesOfSize(3, 1.0d));

        assertNull(method.terminalReturns(context(4, 5, window(0.01d, -0.01d, 0.01d), moments(0d), 7L)));
    }

    private static MonteCarloMethod fixedSamplesOfSize(int size, double value) {
        return context -> {
            List<Num> samples = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                samples.add(FACTORY.numOf(value));
            }
            return samples;
        };
    }

    private static MonteCarloMethod nonFiniteSamplesOfSize(int size, double bad) {
        return context -> {
            List<Num> samples = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                samples.add(FACTORY.numOf(i == size - 1 ? bad : 1.0d));
            }
            return samples;
        };
    }

    private static MonteCarloMethod infiniteSamplesOfSize(int size, double bad) {
        return context -> {
            List<Num> samples = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                samples.add(FACTORY.numOf(i == size - 1 ? bad : 1.0d));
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

    private static ReturnMoments moments(double drift) {
        return ReturnMoments.stable(100, 3, ReturnRepresentation.LOG, FACTORY.zero(), FACTORY.numOf(drift),
                FACTORY.one());
    }

    private static MonteCarloContext context(int horizon, int iterationCount, List<Num> historicalLogReturns,
            ReturnMoments moments, long seed) {
        return new MonteCarloContext(100, horizon, iterationCount, historicalLogReturns, moments,
                new SplittableRandom(seed), FACTORY);
    }
}