/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.confidence;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.indicators.elliott.ElliottChannel;
import org.ta4j.core.indicators.elliott.ElliottFibonacciValidator;
import org.ta4j.core.indicators.elliott.ElliottPhase;
import org.ta4j.core.indicators.elliott.ElliottSwing;
import org.ta4j.core.num.NumFactory;

/**
 * 需要上下文来评分置信度因素。
 *
 * <p>
 * 这个不可更改的上下文包含了波动、相位、通道和斐波那契验证等工具，以便每个因素都能计算出一个标准化的评分。它由
 * {@link ConfidenceModel} 实现构成。
 *
 * @param swings     波段序列
 * @param phase      当前艾略特阶段
 * @param channel    艾略特通道（可选）
 * @param validator  斐波那契验证器
 * @param numFactory 分数生成的数值工厂
 * @since 0.22.2
 */
public record ElliottConfidenceContext(List<ElliottSwing> swings, ElliottPhase phase, ElliottChannel channel,
        ElliottFibonacciValidator validator, NumFactory numFactory) {

    public ElliottConfidenceContext {
        Objects.requireNonNull(swings, "swings");
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(validator, "validator");
        Objects.requireNonNull(numFactory, "numFactory");
        swings = List.copyOf(swings);
    }

    public List<ElliottSwing> swings() {
        return List.copyOf(swings);
    }
}
