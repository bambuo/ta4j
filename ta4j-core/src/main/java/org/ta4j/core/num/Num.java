/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.num;

import java.io.Serializable;
import java.math.BigDecimal;
import java.math.MathContext;

/**
 * Ta4js 定义了作为计算基础对象必须履行的操作。
 *
 * @see Num
 * @see DoubleNum
 * @see DecimalNum
 */
public interface Num extends Comparable<Num>, Serializable {

    /**
     * @return 本次 {@code Num} 实施中使用的代表
     */
    Number getDelegate();

    /**
     * @return 创建此实例的工厂定义了精度。
     */
    NumFactory getNumFactory();

    /**
     * 返回此 Num 实现的名称/描述。
     *
     * @return 名称/描述
     */
    String getName();

    /**
     * 返回一个 {@code Num}，其值为 {@code (this + augend)}。
     *
     * @param augend 需要添加到此 {@code Num} 的值
     * @return {@code this + augend}，如有必要则进行四舍五入处理
     */
    Num plus(Num augend);

    /**
     * 返回一个 {@code Num}，其值为 {@code (this - augend)}。
     *
     * @param subtrahend 需要从这个 {@code Num} 中减去的数值
     * @return {@code this - subtrahend}，如有必要则进行四舍五入处理
     */
    Num minus(Num subtrahend);

    /**
     * 返回一个 {@code Num}，其值为 {@code this * multiplicand}。
     *
     * @param multiplicand 需要乘以这个 {@code Num} 的值
     * @return {@code this * multiplicand}，如有必要则进行四舍五入处理
     */
    Num multipliedBy(Num multiplicand);

    /**
     * 返回一个 {@code Num}，其值为 {@code (this / divisor)}。
     *
     * @param divisor 将 {@code Num} 除以此值的除数
     * @return {@code this / divisor}，如有必要则进行四舍五入处理
     */
    Num dividedBy(Num divisor);

    /**
     * 返回一个 {@code Num}，其值为 {@code (this % divisor)}。
     *
     * @param divisor 将 {@code Num} 除以此值的除数
     * @return {@code this % divisor}，如有必要则进行四舍五入处理
     */
    Num remainder(Num divisor);

    /**
     * 返回一个 {@code Num}，其值将向下取整到最接近的整数。
     *
     * @return {@code this} 到整数字段，向下取整
     */
    Num floor();

    /**
     * 返回一个 {@code Num}，其值将向上取整到最接近的整数。
     *
     * @return {@code this} 到整个数字，四舍五入后向上取整
     */
    Num ceil();

    /**
     * 返回一个 {@code Num}，其值为<code>(this<sup>n</sup>)</code>。
     *
     * @param n 将此 {@code Num} 提升的功率
     * @return <code>this<sup>n</sup></code>
     */
    Num pow(int n);

    /**
     * 返回一个 {@code Num}，其值为<code>(this<sup>n</sup>)</code>。
     *
     * @param n 将此 {@code Num} 提升的功率
     * @return <code>this<sup>n</sup></code>
     */
    Num pow(Num n);

    /**
     * 返回一个 {@code Num}，其值为 {@code log(this)}。
     *
     * @return {@code log(this)}
     */
    Num log();

    /**
     * 返回一个 {@code Num}，其值为 {@code e^this}。
     *
     * @return {@code e^this}
     */
    Num exp();

    /**
     * 返回一个 {@code Num}，其值为 {@code √(this)}。
     *
     * @return {@code √(this)}
     */
    Num sqrt();

    /**
     * 返回一个 {@code Num}，其值为 {@code √(this)}。
     *
     * @param mathContext 为了计算。
     * @return {@code √(this)}
     */
    Num sqrt(MathContext mathContext);

    /**
     * 返回一个 {@code Num}，其值为这个 {@code Num} 的绝对值。
     *
     * @return {@code abs(this)}
     */
    Num abs();

    /**
     * 返回一个 {@code Num}，其值为(-this)，且其缩放级别为 this.scale()。
     *
     * @return {@code negate(this)}
     */
    Num negate();

    /**
     * 检查 {@code this} 是否为零。
     *
     * @return 如果为 {@code this == 0}，则为真；否则为假
     */
    boolean isZero();

    /**
     * 检查 {@code this} 是否大于零。
     *
     * @return 如果为 {@code this > 0}，则为真；否则为假
     */
    boolean isPositive();

    /**
     * 检查 {@code this} 是否为零或更大。
     *
     * @return 如果为 {@code this ≥ 0}，则为真；否则为假
     */
    boolean isPositiveOrZero();

    /**
     * 检查 {@code this} 是否小于零。
     *
     * @return 如果为 {@code this < 0}，则为真；否则为假
     */
    boolean isNegative();

    /**
     * 检查 {@code this} 是否为零或更小。
     *
     * @return 如果为 {@code this ≤ 0}，则为真；否则为假
     */
    boolean isNegativeOrZero();

    /**
     * 检查 {@code this} 是否等于 {@code other}。
     *
     * @param other 另一个值，不为空
     * @return 如果为 {@code this == other}，则为真；否则为假
     */
    boolean isEqual(Num other);

    /**
     * 检查 {@code this} 是否大于 {@code other}。
     *
     * @param other 另一个值，不为空
     * @return 如果为 {@code this > other}，则为真；否则为假
     */
    boolean isGreaterThan(Num other);

    /**
     * 检查 {@code this} 是否大于或等于 {@code other}。
     *
     * @param other 另一个值，不为空
     * @return 如果为 {@code this ≥ other}，则为真；否则为假
     */
    boolean isGreaterThanOrEqual(Num other);

    /**
     * 检查 {@code this} 是否小于 {@code other}。
     *
     * @param other 另一个值，不为空
     * @return 如果为 {@code this < other}，则为真；否则为假
     */
    boolean isLessThan(Num other);

    /**
     * 检查 {@code this} 是否小于 {@code other}。
     *
     * @param other 另一个值，不为空
     * @return 如果为 {@code this ≤ other}，则为真；否则为假
     */
    boolean isLessThanOrEqual(Num other);

    /**
     * 返回 {@code Num} 的值，该值为 {@code this} 和 {@code other} 中较小的一个。
     *
     * @param other 用于计算最小值的数值
     * @return 取 {@code this} 和 {@code other} 中的较小值。如果它们相等，则返回 {@code this}。
     */
    Num min(Num other);

    /**
     * 返回 {@code Num}，其值为 {@code this} 和 {@code other} 中较大的一个。
     *
     * @param other 用于计算最大值的数值
     * @return {@code this} 和 {@code other} 中较大的一个。如果它们相等，则返回 {@code this}。
     */
    Num max(Num other);

    /**
     * 只有当 {@code this} 是 {@link NaN} 的实例时，才返回 true。
     *
     * @return 如果此实现不是 {@link NaN}，则设置为 false
     */
    default boolean isNaN() {
        return false;
    }

    /**
     * 将此 {@code Num} 转换为 {@code integer}。
     *
     * @return 这个 {@code Num} 被转换为 {@code integer}
     */
    default int intValue() {
        return getDelegate().intValue();
    }

    /**
     * 将此 {@code Num} 转换为 {@code long}。
     *
     * @return 这个 {@code Num} 转换为 {@code long}
     */
    default long longValue() {
        return getDelegate().longValue();
    }

    /**
     * 将此 {@code Num} 转换为 {@code float}。
     *
     * @return 这个 {@code Num} 转换为 {@code float}
     */
    default float floatValue() {
        return getDelegate().floatValue();
    }

    /**
     * 将此 {@code Num} 转换为 {@code double}。
     *
     * @return 这个 {@code Num} 转换为 {@code double}
     */
    default double doubleValue() {
        return getDelegate().doubleValue();
    }

    /**
     * 检查 Num 值为 null 或 NaN 的情况。
     *
     * <p>
     * 该方法通过检查以下内容来执行全面的 NaN 检测：
     * <ul>
     * <li>如果值为空</li>
     * <li>如果 {@link Num#isNaN()} 返回真值</li>
     * <li>如果标的资产的两倍数值为 {@link Double#NaN}（处理 DoubleNum 边缘情况）</li>
     * </ul>
     *
     * <p>
     * 这是必要的，因为 {@link DoubleNumFactory} 可能会产生不满足 {@link Num#isNaN()} 的
     * {@link Double#NaN} 值。
     *
     * @param value 要检查的值，可能为 null
     * @return 如果值为 null 或 NaN，则返回 true；否则返回 false。
     */
    static boolean isNaNOrNull(Num value) {
        return value == null || value.isNaN() || Double.isNaN(value.doubleValue());
    }

    /**
     * 检查一个 Num 值是否有效（不为 null 且不为 NaN）。
     *
     * <p>
     * 这是 {@link #isNaNOrNull(Num)} 的逻辑补数。如果一个值不为空，并且表示实数（不是 NaN），则视为有效。
     *
     * @param value 要检查的值，可能为 null
     * @return 如果值不为空且不等于 NaN，则返回 true；否则返回 false。
     * @since 0.22.0
     */
    static boolean isValid(Num value) {
        return !isNaNOrNull(value);
    }

    /**
     * 检查数值是否为有效且有限。
     *
     * <p>
     * 该方法通过拒绝以原始类型为基础的 {@link Double} 和 {@link Float} 无穷大值来扩展
     * {@link #isValid(Num)}。它故意不拒绝如 {@link java.math.BigDecimal} 所支持的
     * {@link DecimalNum} 等有限精度值，只是因为它们的原始类型 {@link #doubleValue()} 表示形式会导致溢出。
     *
     * @param value 要检查的值，可能为 null
     * @return 如果值不为空、不是 NaN，且不是由基本类型表示的无穷大，则返回 true；否则返回 false。
     * @since 0.22.9
     */
    static boolean isFinite(Num value) {
        if (!isValid(value)) {
            return false;
        }
        Number delegate = value.getDelegate();
        return !(delegate instanceof Double doubleValue && Double.isInfinite(doubleValue)
                || delegate instanceof Float floatValue && Float.isInfinite(floatValue));
    }

    /**
     * 将此 {@code Num} 转换为 {@code BigDecimal}。
     *
     * @return 这个 {@code Num} 转换为 {@code BigDecimal}
     */
    BigDecimal bigDecimalValue();

    @Override
    int hashCode();

    @Override
    String toString();

    /**
     * {@inheritDoc}
     */
    @Override
    boolean equals(Object obj);

}
