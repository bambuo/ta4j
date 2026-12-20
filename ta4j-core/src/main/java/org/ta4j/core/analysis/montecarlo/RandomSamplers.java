/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.montecarlo;

import java.util.random.RandomGenerator;

/**
 * 为内置的蒙特卡洛技术提供共享的精确随机采样器。
 *
 * <p>
 * 所有采样器都仅从提供的 {@link RandomGenerator}
 * 中选取数据，因此相同的生成器状态会生成相同的变量。基于拒绝机制的采样器的采样次数因调用而异，但在给定的生成器状态下是确定性的。
 */
final class RandomSamplers {

    private RandomSamplers() {
    }

    /**
     * 通过 Marsaglia-Tsang 拒绝法，以给定的形状计算精确的伽马变体。对于
     * {@code shape < 1}，引入了一个提升步骤，因此该算法能够在预期恒定时间内处理所有正形状。提升步骤使用
     * {@code 1 - nextDouble()} 从 {@code (0, 1]} 中采样，因此合法的零均匀值永远不会产生零乘数。
     *
     * <p>
     * 消费：每次拒绝尝试都会重新绘制 {@code nextGaussian()}，直到 {@code 1 + c * x > 0}，然后绘制一个
     * {@code nextDouble()}；{@code shape < 1} 分支会增加一个 {@code nextDouble()}。
     * 高斯重绘和接受概率都依赖于 {@code shape} 到
     * {@code c = 1 / sqrt(9 * (shape - 1/3))}，因此重绘次数会随着形状以及数据流的变化而变化，而预期的重绘次数则对于每个形状来说都是固定的。
     *
     * @param random 确定性种子随机生成器
     * @param shape  伽马形状参数，必须为&gt; 0
     * @return 伽马分布的变量
     */
    static double nextGamma(RandomGenerator random, double shape) {
        if (shape < 1d) {
            return nextGamma(random, shape + 1d) * Math.pow(1d - random.nextDouble(), 1d / shape);
        }
        double delta = shape - 1d / 3d;
        double c = 1d / Math.sqrt(9d * delta);
        while (true) {
            double x;
            double v;
            do {
                x = random.nextGaussian();
                v = 1d + c * x;
            } while (v <= 0d);
            v = v * v * v;
            double u = random.nextDouble();
            if (u < 1d - 0.0331d * x * x * x * x) {
                return delta * v;
            }
            if (Math.log(u) < 0.5d * x * x + delta * (1d - v + Math.log(v))) {
                return delta * v;
            }
        }
    }

    /**
     * 通过伽马表示，精确卡方变量为
     * {@code degreesOfFreedom}，{@code chiSq(k) = 2 * Gamma(k/2)}。绘制次数遵循
     * {@link #nextGamma(RandomGenerator, double)}：它随 {@code degreesOfFreedom}
     * 变化，但其期望值保持有限，因此任意大的自由度仍然预期为恒定时间。
     *
     * @param random           确定性种子随机生成器
     * @param degreesOfFreedom 自由度必须为&gt;=2
     * @return 一个卡方分布的变量
     */
    static double nextChiSquared(RandomGenerator random, int degreesOfFreedom) {
        return 2d * nextGamma(random, degreesOfFreedom / 2d);
    }
}
