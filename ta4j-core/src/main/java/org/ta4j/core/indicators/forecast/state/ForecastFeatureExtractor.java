/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.state;

/**
 * 从收益率统计矩状态中提取固定模式原始向量。
 *
 * <p>
 * {@link #extractInto(ReturnMomentState, double[], int)}
 * 避免在模型循环中进行分配；{@link #features(ReturnMomentState)}
 * 是便捷的操作路径。实现中会拒绝不稳定的状态、表示不匹配的情况，以及无法被正确地表示为有限精度浮点数的数值。
 *
 * @param <S> 收益率统计矩的状态类型
 * @since 0.23.1
 */
public interface ForecastFeatureExtractor<S extends ReturnMomentState> {

    /**
     * @return 不可变特征模式
     * @since 0.23.1
     */
    ForecastFeatureSchema schema();

    /**
     * 提取到现有的数组中。
     *
     * @param state  稳定状态匹配 {@link #schema()}
     * @param target 目标数组
     * @param offset 第一个目标索引
     * @since 0.23.1
     */
    void extractInto(S state, double[] target, int offset);

    /**
     * 提取一个新分配的特征向量。
     *
     * @param state 稳定匹配状态
     * @return 新的固定形状向量
     * @since 0.23.1
     */
    default double[] features(S state) {
        double[] result = new double[schema().dimension()];
        extractInto(state, result, 0);
        return result;
    }
}
