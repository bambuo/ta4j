/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.Indicator;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.num.Num;

/**
 * 用于计算指标值的语义合约，其数值代表收益。
 * <p>
 * 实现方承诺，其数字输出将是一个在声明的 {@link ReturnRepresentation}
 * 中作为返回流。当日志、十进制、百分比或乘法返回语义不可互换时，消费者可以使用此合约。
 *
 * @since 0.22.9
 */
public interface ReturnIndicator extends Indicator<Num> {

    /**
     * 返回此返回流所使用的表示形式。
     *
     * @return 收益率表示方式
     * @since 0.22.9
     */
    ReturnRepresentation getReturnRepresentation();
}
