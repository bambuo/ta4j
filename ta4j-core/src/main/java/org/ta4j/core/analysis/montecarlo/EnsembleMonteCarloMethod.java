/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.montecarlo;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.function.IntFunction;
import java.util.random.RandomGenerator;

import org.ta4j.core.num.Num;

/**
 * {@link MonteCarloMethod#pooledWith(MonteCarloMethod)} 背后的两种技术以 50/50 的比例混合。
 *
 * <p>
 * 第一种方法抽取 {@code iterationCount / 2} 个样本，第二种方法抽取剩余样本，每种方法都有其独立的
 * {@link SplittableRandom} 种子，这些种子来自连续两次的 {@code nextLong()} 次抽取
 * {@link MonteCarloContext#random()}。 当父上下文包含每条路径的数据时，第一种技术的路径使用父路径
 * {@code [0, iterationCount / 2)}，而第二种技术的路径则使用其他路径。 当预算低于 2
 * 时，或任一组件违反接缝合同规定时，汇总结果不稳定。
 */
final class EnsembleMonteCarloMethod implements MonteCarloMethod {

    private final MonteCarloMethod first;
    private final MonteCarloMethod second;

    EnsembleMonteCarloMethod(MonteCarloMethod first, MonteCarloMethod second) {
        this.first = Objects.requireNonNull(first, "first");
        this.second = Objects.requireNonNull(second, "other");
    }

    @Override
    public List<Num> terminalReturns(MonteCarloContext context) {
        if (context.iterationCount() < 2) {
            return null;
        }
        int half = context.iterationCount() / 2;
        MonteCarloContext firstContext = subContext(context, half, 0);
        MonteCarloContext secondContext = subContext(context, context.iterationCount() - half, half);
        List<Num> firstSamples = MonteCarloArithmetic.normalizeSamples(first.terminalReturns(firstContext),
                firstContext);
        if (firstSamples == null) {
            return null;
        }
        List<Num> secondSamples = MonteCarloArithmetic.normalizeSamples(second.terminalReturns(secondContext),
                secondContext);
        if (secondSamples == null) {
            return null;
        }
        List<Num> pooled = new ArrayList<>(context.iterationCount());
        pooled.addAll(firstSamples);
        pooled.addAll(secondSamples);
        return pooled;
    }

    /**
     * 每个组件都保留自己的序列流；当父组件按路径传输流时，组件的路径会映射到父组件的路径上，从 {@code firstPath}
     * 开始，因此合并的样本保持路径顺序的独立性。
     */
    private static MonteCarloContext subContext(MonteCarloContext context, int count, int firstPath) {
        IntFunction<RandomGenerator> perPathRandoms = context.perPathRandoms() == null ? null
                : path -> context.randomForPath(firstPath + path);
        return new MonteCarloContext(context.index(), context.horizon(), count, context.historicalLogReturns(),
                context.moments(), new SplittableRandom(context.random().nextLong()), context.numFactory(),
                perPathRandoms);
    }

    @Override
    public String toString() {
        return "EnsembleMonteCarloMethod[first=" + first + ", second=" + second + "]";
    }
}
