/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.acceleration;

/**
 * 请求了具有版本控制的蒙特卡洛冲击路径内核的分割式原生请求。该核心具有资格性和快照功能，因此这里提供的每一行数据都是稳定的。
 * {@code historicalReturns} 是 {@code decisionCount + lookbackBarCount - 1}
 * 返回的连续共享缓冲区：决策行 {@code r} 采样
 * {@code historicalReturns[r .. r + lookbackBarCount - 1]}。 {@code shockModel}
 * 使用以下原生代码：0（历史引导法）、1（标准化经验法）和 2（常规法）。
 *
 * @since 0.29.1
 */
record NativeForecastRequest(int fromInclusive, int decisionCount, int horizon, int iterationCount,
        int lookbackBarCount, long seed, int shockModel, int volatilityMode, double volatilityDecayFactor,
        double[] means, double[] drifts, double[] variances, double[] historicalReturns) {
}
