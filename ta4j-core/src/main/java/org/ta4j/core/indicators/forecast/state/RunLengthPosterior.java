/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.state;

import java.util.Objects;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 一项贝叶斯在线变点长度假设。
 *
 * <p>
 * 概率属于完整的运行长度后验分布；因此，顶级假设的列表不会被重新归一化，使其总和等于一。均值和方差是该成分的后验预期观测矩，并使用相同的数值生成器。
 *
 * @param runLength   自假设的最近一次变化以来的观察结果。
 * @param probability 在完整后验中，这种运行长度的概率
 * @param mean        后验期望观测值均值
 * @param variance    后验预期观测方差
 * @since 0.23.1
 */
public record RunLengthPosterior(int runLength, Num probability, Num mean, Num variance) {

    /**
     * 创建了一个经过验证的、具有一致性后的验后总结。
     *
     * @since 0.23.1
     */
    public RunLengthPosterior {
        if (runLength < 0) {
            throw new IllegalArgumentException("runLength must be >= 0");
        }
        Num sourceMean = Objects.requireNonNull(mean, "mean must not be null");
        if (!Num.isFinite(sourceMean)) {
            throw new IllegalArgumentException("mean must be finite");
        }
        NumFactory numFactory = sourceMean.getNumFactory();
        mean = normalize(sourceMean, numFactory, "mean");
        probability = normalize(probability, numFactory, "probability");
        variance = normalize(variance, numFactory, "variance");
        if (!probability.isPositive() || probability.isGreaterThan(numFactory.one())) {
            throw new IllegalArgumentException("probability must be in (0, 1]");
        }
        if (variance.isNegative()) {
            throw new IllegalArgumentException("variance must be >= 0");
        }
    }

    private static Num normalize(Num value, NumFactory numFactory, String fieldName) {
        Num input = Objects.requireNonNull(value, fieldName + " must not be null");
        if (!Num.isFinite(input)) {
            throw new IllegalArgumentException(fieldName + " must be finite");
        }
        Num normalized = numFactory.numOf(input.bigDecimalValue());
        if (!Num.isFinite(normalized)) {
            throw new IllegalArgumentException(fieldName + " must be finite in the mean factory");
        }
        if (normalized.isZero() && !input.isZero()) {
            throw new IllegalArgumentException(fieldName + " underflows the mean factory");
        }
        return normalized;
    }
}
