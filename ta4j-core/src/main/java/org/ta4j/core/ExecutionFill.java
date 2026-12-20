/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.Serializable;
import java.time.Instant;
import org.ta4j.core.num.Num;

/**
 * 已弃用的实时成交兼容性协议。
 *
 * <p>
 * 使用 {@link TradeFill} 进行新代码开发。此接口在 0.22.x
 * 版本中仍然可用，因此现有的实时适配器可以在不引起硬编译中断的情况下进行迁移。
 * </p>
 *
 * @since 0.22.2
 */
@Deprecated(since = "0.22.4")
public interface ExecutionFill extends Serializable {

    /**
     * @return 执行时间戳（UTC）
     * @since 0.22.2
     */
    Instant time();

    /**
     * @return 每个资产的执行价格
     * @since 0.22.2
     */
    Num price();

    /**
     * @return 执行金额
     * @since 0.22.2
     */
    Num amount();

    /**
     * @return 执行费用（可能为空，未知时为零）
     * @since 0.22.2
     */
    Num fee();

    /**
     * @return 执行侧
     * @since 0.22.2
     */
    ExecutionSide side();

    /**
     * @return 如果可用，则使用交易所订单编号
     * @since 0.22.2
     */
    String orderId();

    /**
     * @return 相关 ID（如果可用）
     * @since 0.22.2
     */
    String correlationId();

    /**
     * @return 关联的意图 ID，默认为 {@link #correlationId()}
     * @since 0.22.2
     */
    default String intentId() {
        return correlationId();
    }

    /**
     * @return 当未指定时，用于成交的 K 线索引，即 {@code -1}
     * @since 0.22.2
     */
    default int index() {
        return -1;
    }

    /**
     * @return 当成交费用非零时，结果为 true
     * @since 0.22.2
     */
    default boolean hasFee() {
        Num fee = fee();
        return fee != null && !fee.isZero();
    }
}
