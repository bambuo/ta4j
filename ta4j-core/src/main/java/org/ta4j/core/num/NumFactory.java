/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.num;

import java.io.Serializable;

public interface NumFactory extends Serializable {

    /**
     * @return -1 的数量
     */
    Num minusOne();

    /**
     * @return 数字 0 的数量
     */
    Num zero();

    /**
     * @return 第 1 个数量
     */
    Num one();

    /**
     * @return 第 2 个数量
     */
    Num two();

    /**
     * @return 第 3 个数量
     */
    Num three();

    /**
     * @return 100 个事件数量
     */
    Num hundred();

    /**
     * @return 100 个事件数量
     */
    Num thousand();

    /**
     * 返回一个小的正数值，适用于数值保护边界和开仓间隔的锁定。
     *
     * <p>
     * 在当前的工厂精度中，默认实现会指向 {@code 1e-12}。
     *
     * @return 此工厂中的 epsilon 值
     * @since 0.22.4
     */
    default Num epsilon() {
        return one().dividedBy(thousand().pow(4));
    }

    /**
     * 将 {@link Number} 转换为当前 K 线序列所使用的 {@link Num implementation}
     *
     * @param number 一个 {@link Number} 实现对象。
     * @return 作为 Num 实现对象的相应值
     */
    Num numOf(Number number);

    /**
     * 将 {@link Number} 转换为当前 K 线序列所使用的 {@link Num implementation}
     *
     * @param number 字符串
     * @return 作为 Num 实现对象的相应值
     */
    Num numOf(String number);

    /**
     * 确定 num 实例是否由该工厂生成
     *
     * @param num 进行测试
     * @return 如果由这个工厂制作，则为 true
     */
    default boolean produces(final Num num) {
        return num == null || one().getClass() == num.getClass() || num.equals(NaN.NaN);
    }
}
