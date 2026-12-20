/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.num;

import java.io.InvalidObjectException;
import java.io.Serial;
import java.math.BigDecimal;
import java.math.MathContext;

/**
 * 表示无法表示或无法描述的值：NaN（非数字）
 *
 * <p>
 * 在以下方法中表现出特殊行为：
 *
 * <ul>
 * <li>{@link NaN#plus(Num)} => NaN</li>
 * <li>{@link NaN#isEqual(Num)} => true</li>
 * <li>{@link NaN#isPositive()} => 错误</li>
 * <li>{@link NaN#isNegativeOrZero()} => 错误</li>
 * <li>{@link NaN#min(Num)} => NaN</li>
 * <li>{@link NaN#max(Num)} => NaN</li>
 * <li>{@link NaN#doubleValue()} => {@link Double#NaN}</li>
 * <li>{@link NaN#intValue()} => 抛出 {@link UnsupportedOperationException}</li>
 * </ul>
 */
public class NaN implements Num {

    private static final long serialVersionUID = 1L;

    /** 一个静态的“非数字”实例。 */
    public static final Num NaN = new NaN();

    private NaN() {
    }

    /**
     * 返回给定 {@code Number} 的 {@code Num} 版本
     *
     * <p>
     * <b>警告：</b> 此方法无论 {@code val} 如何，都会返回 {@link NaN}。
     *
     * @param val 数值
     * @return {@link #NaN}
     */
    public static Num valueOf(Number val) {
        return NaN;
    }

    @Override
    public int compareTo(Num o) {
        return o.isNaN() ? 0 : 1;
    }

    @Override
    public int intValue() {
        throw new UnsupportedOperationException("No NaN representation for int");
    }

    @Override
    public long longValue() {
        throw new UnsupportedOperationException("No NaN representation for long");
    }

    @Override
    public float floatValue() {
        return Float.NaN;
    }

    @Override
    public double doubleValue() {
        return Double.NaN;
    }

    @Override
    public BigDecimal bigDecimalValue() {
        return null;
    }

    @Override
    public Number getDelegate() {
        return null;
    }

    @Override
    public NumFactory getNumFactory() {
        return new NumFactory() {
            @Override
            public Num minusOne() {
                return NaN;
            }

            @Override
            public Num zero() {
                return NaN;
            }

            @Override
            public Num one() {
                return NaN;
            }

            @Override
            public Num two() {
                return NaN;
            }

            @Override
            public Num three() {
                return NaN;
            }

            @Override
            public Num hundred() {
                return NaN;
            }

            @Override
            public Num thousand() {
                return NaN;
            }

            @Override
            public Num numOf(final Number number) {
                return NaN;
            }

            @Override
            public Num numOf(final String number) {
                return NaN;
            }
        };
    }

    @Override
    public String getName() {
        return toString();
    }

    @Override
    public String toString() {
        return "NaN";
    }

    @Override
    public Num plus(Num augend) {
        return this;
    }

    @Override
    public Num minus(Num subtrahend) {
        return this;
    }

    @Override
    public Num multipliedBy(Num multiplicand) {
        return this;
    }

    @Override
    public Num dividedBy(Num divisor) {
        return this;
    }

    @Override
    public Num remainder(Num divisor) {
        return this;
    }

    @Override
    public Num floor() {
        return this;
    }

    @Override
    public Num ceil() {
        return this;
    }

    @Override
    public Num pow(int n) {
        return this;
    }

    @Override
    public Num pow(Num n) {
        return this;
    }

    @Override
    public Num log() {
        return this;
    }

    @Override
    public Num exp() {
        return this;
    }

    @Override
    public Num sqrt() {
        return this;
    }

    @Override
    public Num sqrt(final MathContext mathContext) {
        return this;
    }

    @Override
    public Num abs() {
        return this;
    }

    @Override
    public Num negate() {
        return this;
    }

    @Override
    public boolean isZero() {
        return false;
    }

    @Override
    public boolean isPositive() {
        return false;
    }

    @Override
    public boolean isPositiveOrZero() {
        return false;
    }

    @Override
    public boolean isNegative() {
        return false;
    }

    @Override
    public boolean isNegativeOrZero() {
        return false;
    }

    /**
     * <b>警告：</b> 如果 {@code this} 和 {@code obj} 都为 {@link #NaN}，则此方法返回 {@code true}。
     *
     * @param other 另一个值，不为空
     * @return 如果两个值都不是 {@link #NaN}，则结果为 false；否则为 true。
     */
    @Override
    public boolean isEqual(Num other) {
        return other != null && other.equals(NaN);
    }

    @Override
    public boolean isGreaterThan(Num other) {
        return false;
    }

    @Override
    public boolean isGreaterThanOrEqual(Num other) {
        return false;
    }

    @Override
    public boolean isLessThan(Num other) {
        return false;
    }

    @Override
    public boolean isLessThanOrEqual(Num other) {
        return false;
    }

    @Override
    public Num min(Num other) {
        return this;
    }

    @Override
    public Num max(Num other) {
        return this;
    }

    @Override
    public boolean isNaN() {
        return true;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof Num num && num.isNaN();
    }

    @Override
    public int hashCode() {
        return NaN.class.hashCode();
    }

    @Serial
    private Object readResolve() {
        return NaN;
    }

    @Serial
    private void readObjectNoData() throws InvalidObjectException {
        throw new InvalidObjectException("NaN class data is required");
    }
}
