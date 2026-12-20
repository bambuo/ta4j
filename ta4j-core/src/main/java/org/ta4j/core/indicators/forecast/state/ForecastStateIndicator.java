/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.state;

import org.ta4j.core.Indicator;

/**
 * 返回预测投影指标所使用的隐藏状态的指标。
 *
 * @param <S> 预测状态类型
 * @since 0.22.9
 */
public interface ForecastStateIndicator<S extends ForecastState> extends Indicator<S> {

    /**
     * 报告在价格突破后，该状态是否会重新启动其估算过程，因此保留的窗口值可能会发生变化，必须丢弃下游缓存的预测结果。
     *
     * <p>
     * 如果状态在淘汰 K 线后根据保留窗口重建后验分布（如在线变点模型），此处返回
     * {@code true}，使依赖该状态的预测指标清空全部缓存，避免继续使用窗口前移前的预测。
     *
     * @return 当状态在窗口起点前移后重新开始时，{@code true}
     * @since 0.24.2
     */
    default boolean restartsAfterHeadAdvance() {
        return false;
    }
}
