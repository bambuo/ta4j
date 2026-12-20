/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import org.ta4j.core.indicators.PriceChannel;
import org.ta4j.core.num.Num;

/**
 * 封装当前 K 线对应的艾略特价格通道的预测结果。
 *
 * <p>
 * Elliott
 * 通道是平行的趋势线，通过预测预期的支撑和阻力位来辅助验证波浪结构。该通道是根据最近的两个最高点和最低点计算得出的，其中中位数代表边界之间的算术中线。
 *
 * <p>
 * 该记录实现了 {@link org.ta4j.core.indicators.PriceChannel}
 * 功能，并提供了所有标准的通道操作，包括有效性检查、宽度计算以及价格包含测试。
 *
 * <p>
 * 在需要传递通道边界到图表绘制、置信度评分或规则逻辑时，而无需重新计算投影数学运算的情况下，可以使用此值对象。
 *
 * @param upper  预期的阻力位
 * @param lower  预期支撑边界
 * @param median 上下限之间的算术中线
 * @see org.ta4j.core.indicators.elliott.ElliottChannelIndicator
 * @see org.ta4j.core.indicators.PriceChannel
 * @since 0.22.0
 */
public record ElliottChannel(Num upper, Num lower, Num median) implements PriceChannel {
}
