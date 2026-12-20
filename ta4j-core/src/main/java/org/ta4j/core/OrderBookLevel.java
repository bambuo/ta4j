/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.Serializable;

import org.ta4j.core.num.Num;

/**
 * 不可变的聚合显示数量以有限且可能为符号的价格呈现。 零金额代表已标准化的构建器删除操作；已发布的快照需要正金额。数值相等性遵循组件 Num 值。
 *
 * @param price  报价单位中的有限价格
 * @param amount 以书籍中声明的单位表示的有限非负数量
 * @since 0.27.1
 */
public record OrderBookLevel(Num price, Num amount) implements Serializable {
    /**
     * 验证有限价格和非负有限数量
     * 
     * @since 0.27.1
     */
    public OrderBookLevel {
        if (!Num.isFinite(price) || !Num.isFinite(amount) || amount.isNegative()) {
            throw new IllegalArgumentException("price must be finite and amount finite and nonnegative");
        }
    }
}
