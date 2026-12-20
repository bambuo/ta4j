/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * 不可变执行成交，用于表示部分交易执行。
 *
 * <p>
 * 这是新整合中首选的成交原语，需要通过 {@link TradingRecord#operate(TradeFill)} 实现经经纪商确认的执行记录。
 * </p>
 *
 * <p>
 * 元数据字段（{@code time}、{@code side}、IDs）是可选的，也可以设置为 {@code null}。当省略 {@code fee}
 * 时，其值为零。如果 {@code price} 等于 {@code NaN}，则默认使用 {@code amount}
 * 的编号机制，因此费用只有在该机制能够生成数字时才为实际零。如果明确提供了 {@code NaN} 的费用，则保留该费用。
 * </p>
 *
 * @param index         发生平仓的 K 线；{@code -1} 用于等待记录器的分配索引的平仓记录
 * @param time          可选的执行时间戳（UTC）
 * @param price         每资产执行价格
 * @param amount        执行金额
 * @param fee           可选执行费用（当参数为空时默认为零；当价格为 {@code NaN} 时，使用该金额的数值工厂函数）
 * @param side          可选执行方
 * @param orderId       可选的订单编号
 * @param correlationId 可选相关性编号
 *
 * @since 0.22.4
 */
public record TradeFill(int index, Instant time, Num price, Num amount, Num fee, ExecutionSide side, String orderId,
        String correlationId) implements Serializable {

    @Serial
    private static final long serialVersionUID = -258216480640174496L;

    /**
     * 仅使用标量字段创建交易填充
     *
     * @param index  成交发生的 K 线索引
     * @param price  每资产执行价格
     * @param amount 执行金额
     * @since 0.22.4
     */
    public TradeFill(int index, Num price, Num amount) {
        this(index, null, price, amount, null, null, null, null);
    }

    /**
     * 创建具有执行侧/时间元数据的交易记录
     *
     * @param index  成交发生的 K 线索引
     * @param time   执行时间戳（UTC），可为空
     * @param price  每资产执行价格
     * @param amount 执行金额
     * @param side   执行侧，可为空
     * @since 0.22.4
     */
    public TradeFill(int index, Instant time, Num price, Num amount, ExecutionSide side) {
        this(index, time, price, amount, null, side, null, null);
    }

    /**
     * 创建一笔交易记录。
     *
     * @throws NullPointerException 如果价格或数量为空
     * @since 0.22.4
     */
    public TradeFill {
        if (index < -1) {
            throw new IllegalArgumentException("index must be >= -1");
        }
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(amount, "amount");
        if (fee == null) {
            fee = (Num.isNaNOrNull(price) ? amount : price).getNumFactory().zero();
        }
    }
}
