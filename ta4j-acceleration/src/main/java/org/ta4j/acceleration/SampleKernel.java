/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.acceleration;

/**
 * 示例输出：原生内核接口。实现将 {@link NativeForecastRequest} 块转换为每样本累积对数收益率，而不涉及指标、预测或交叉策略。
 *
 * @since 0.29.1
 */
interface SampleKernel {

    /**
     * 计算一个区间内的数据，并输出每个样本的累计对数收益率。
     *
     * @param request 分块式原生请求
     * @return 累计对数收益率和原生代码测得的总耗时（微秒）
     */
    SampleResult evaluateSamples(NativeForecastRequest request);

    /**
     * 原生样本输出及其测量成本。样本以 {@code double} 形式传输，因此 FP64 通道能够准确输出其内核计算的结果。
     * 低精度通道在其自身边界处变宽。
     *
     * @param logReturns  每个样本的累计对数收益率，以决策索引为主序排列
     * @param totalMicros 该块以 native 测量单位表示的总微秒数
     */
    record SampleResult(double[] logReturns, double totalMicros) {
        public SampleResult {
            logReturns = logReturns.clone();
        }

        @Override
        public double[] logReturns() {
            return logReturns.clone();
        }
    }
}
