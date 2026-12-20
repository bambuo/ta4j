/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.state;

/**
 * 隐藏预测状态的极小生命周期合约。
 *
 * <p>
 * 特定模型的功能应位于专门的状态接口上，而不是强迫不相关的估计器来生成收益率统计矩。
 *
 * @since 0.23.1
 */
public interface ForecastState {

    /**
     * @return 此状态所代表的来源索引
     * @since 0.23.1
     */
    int index();

    /**
     * @return 该状态是否适用于预测使用
     * @since 0.23.1
     */
    boolean isStable();
}
