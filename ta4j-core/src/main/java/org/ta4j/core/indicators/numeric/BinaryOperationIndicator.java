/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.numeric;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.num.Num;

import java.util.List;
import java.util.function.BinaryOperator;

/**
 * 此类对象会延迟算术运算的评估。
 *
 * <p>
 * 这是一种轻量级、非缓存的实现方式，用于两个指标之间的二元运算。
 */
public class BinaryOperationIndicator implements Indicator<Num> {

    /**
     * 支持的二元运算的枚举。
     */
    public enum Operation {
        PLUS, MINUS, MULTIPLY, DIVIDE, MIN, MAX
    }

    /**
     * 返回一个 {@code Indicator}，其值为 {@code (left + right)}。
     *
     * @param left  左操作数指标
     * @param right 右侧操作数指标
     * @return {@code left + right}，如有必要则进行四舍五入处理
     * @see Num#plus
     */
    public static BinaryOperationIndicator sum(final Indicator<Num> left, final Indicator<Num> right) {
        return new BinaryOperationIndicator(Operation.PLUS, left, right);
    }

    /**
     * 返回一个 {@code Indicator}，其值为 {@code (left - right)}。
     *
     * @param left  左操作数指标
     * @param right 右侧操作数指标
     * @return {@code left - right}，如有必要则进行四舍五入处理
     * @see Num#minus
     */
    public static BinaryOperationIndicator difference(final Indicator<Num> left, final Indicator<Num> right) {
        return new BinaryOperationIndicator(Operation.MINUS, left, right);
    }

    /**
     * 返回一个 {@code Indicator}，其值为 {@code (left * right)}。
     *
     * @param left  左操作数指标
     * @param right 右侧操作数指标
     * @return {@code left * right}，如有必要则进行四舍五入处理
     * @see Num#multipliedBy
     */
    public static BinaryOperationIndicator product(final Indicator<Num> left, final Indicator<Num> right) {
        return new BinaryOperationIndicator(Operation.MULTIPLY, left, right);
    }

    /**
     * 返回一个 {@code Indicator}，其值为 {@code (left / right)}。
     *
     * @param left  左操作数指标
     * @param right 右侧操作数指标
     * @return {@code left / right}，如有必要则进行四舍五入处理
     * @see Num#dividedBy
     */
    public static BinaryOperationIndicator quotient(final Indicator<Num> left, final Indicator<Num> right) {
        return new BinaryOperationIndicator(Operation.DIVIDE, left, right);
    }

    /**
     * 返回 {@code left} 和 {@code right} 中的最小值，结果以 {@code Indicator} 的形式呈现。
     *
     * @param left  左操作数指标
     * @param right 右侧操作数指标
     * @return {@code Indicator} 的值等于 {@code left} 和 {@code right} 中较小的一个。如果它们相等，则返回
     *         {@code left}。
     * @see Num#min
     */
    public static BinaryOperationIndicator min(final Indicator<Num> left, final Indicator<Num> right) {
        return new BinaryOperationIndicator(Operation.MIN, left, right);
    }

    /**
     * 返回 {@code left} 和 {@code right} 中的最大值，结果以 {@code Indicator} 表示。
     *
     * @param left  左操作数指标
     * @param right 右侧操作数指标
     * @return {@code Indicator} 的值等于 {@code left} 和 {@code right} 中较大的一个。如果它们相等，则返回
     *         {@code left}。
     * @see Num#max
     */
    public static BinaryOperationIndicator max(final Indicator<Num> left, final Indicator<Num> right) {
        return new BinaryOperationIndicator(Operation.MAX, left, right);
    }

    // 用于处理常量的重载方法

    /**
     * 返回一个 {@code Indicator}，其值为 {@code (indicator + addend)}。
     *
     * @param indicator 指标
     * @param addend    要添加的系数
     * @return {@code indicator + addend}，如有必要则进行四舍五入处理
     */
    public static BinaryOperationIndicator sum(final Indicator<Num> indicator, final Number addend) {
        final var constantIndicator = new ConstantIndicator<>(indicator.getBarSeries(),
                indicator.getBarSeries().numFactory().numOf(addend));
        return new BinaryOperationIndicator(Operation.PLUS, indicator, constantIndicator);
    }

    /**
     * 返回一个 {@code Indicator}，其值为 {@code (indicator - subtrahend)}。
     *
     * @param indicator  指标
     * @param subtrahend 被减数用于减法
     * @return {@code indicator - subtrahend}，如有必要则进行四舍五入处理
     */
    public static BinaryOperationIndicator difference(final Indicator<Num> indicator, final Number subtrahend) {
        final var constantIndicator = new ConstantIndicator<>(indicator.getBarSeries(),
                indicator.getBarSeries().numFactory().numOf(subtrahend));
        return new BinaryOperationIndicator(Operation.MINUS, indicator, constantIndicator);
    }

    /**
     * 返回一个 {@code Indicator}，其值为 {@code (indicator * coefficient)}。
     *
     * @param indicator   指标
     * @param coefficient 需要乘以的系数
     * @return {@code indicator * coefficient}，如有必要则进行四舍五入处理
     */
    public static BinaryOperationIndicator product(final Indicator<Num> indicator, final Number coefficient) {
        final var constantIndicator = new ConstantIndicator<>(indicator.getBarSeries(),
                indicator.getBarSeries().numFactory().numOf(coefficient));
        return new BinaryOperationIndicator(Operation.MULTIPLY, indicator, constantIndicator);
    }

    /**
     * 返回一个 {@code Indicator}，其值为 {@code (indicator / coefficient)}。
     *
     * @param indicator   指标
     * @param coefficient 需要除以的系数
     * @return {@code indicator / coefficient}，如有必要则进行四舍五入处理
     */
    public static BinaryOperationIndicator quotient(final Indicator<Num> indicator, final Number coefficient) {
        final var constantIndicator = new ConstantIndicator<>(indicator.getBarSeries(),
                indicator.getBarSeries().numFactory().numOf(coefficient));
        return new BinaryOperationIndicator(Operation.DIVIDE, indicator, constantIndicator);
    }

    /**
     * 返回 {@code indicator} 和 {@code constant} 中的最小值，结果以 {@code Indicator} 的形式呈现。
     *
     * @param indicator 指标
     * @param constant  需要比较的常数
     * @return {@code Indicator} 的值等于 {@code indicator} 和 {@code constant}
     *         中较小的一个。如果它们相等，则返回 {@code indicator}。
     */
    public static BinaryOperationIndicator min(final Indicator<Num> indicator, final Number constant) {
        final var constantIndicator = new ConstantIndicator<>(indicator.getBarSeries(),
                indicator.getBarSeries().numFactory().numOf(constant));
        return new BinaryOperationIndicator(Operation.MIN, indicator, constantIndicator);
    }

    /**
     * 返回 {@code indicator} 和 {@code constant} 中的最大值，结果以 {@code Indicator} 表示。
     *
     * @param indicator 指标
     * @param constant  需要比较的常数
     * @return {@code Indicator} 的值等于 {@code indicator} 和 {@code constant}
     *         中较大的一个。如果它们相等，则返回 {@code indicator}。
     */
    public static BinaryOperationIndicator max(final Indicator<Num> indicator, final Number constant) {
        final var constantIndicator = new ConstantIndicator<>(indicator.getBarSeries(),
                indicator.getBarSeries().numFactory().numOf(constant));
        return new BinaryOperationIndicator(Operation.MAX, indicator, constantIndicator);
    }

    private final Operation operation;
    private final BinaryOperator<Num> operator;
    private final Indicator<Num> left;
    private final Indicator<Num> right;

    /**
     * 用于序列化的构造方法。
     *
     * @param operation 操作类型
     * @param left      左操作数指标
     * @param right     右侧操作数指标
     */
    public BinaryOperationIndicator(final Operation operation, final Indicator<Num> left, final Indicator<Num> right) {
        this(validatedConfig(operation, left, right));
    }

    private BinaryOperationIndicator(Config config) {
        this.operation = config.operation();
        this.operator = config.operator();
        this.left = config.left();
        this.right = config.right();
    }

    private static Config validatedConfig(final Operation operation, final Indicator<Num> left,
            final Indicator<Num> right) {
        if (operation == null || left == null || right == null) {
            throw new IllegalArgumentException("Operation and indicators must not be null");
        }
        if (!left.getBarSeries().equals(right.getBarSeries())) {
            throw new IllegalArgumentException("Left and right indicators must share the same BarSeries");
        }
        return new Config(operation, getOperator(operation), left, right);
    }

    private static BinaryOperator<Num> getOperator(Operation operation) {
        return switch (operation) {
        case PLUS -> Num::plus;
        case MINUS -> Num::minus;
        case MULTIPLY -> Num::multipliedBy;
        case DIVIDE -> Num::dividedBy;
        case MIN -> Num::min;
        case MAX -> Num::max;
        };
    }

    @Override
    public Num getValue(final int index) {
        final var n1 = left.getValue(index);
        final var n2 = right.getValue(index);
        return operator.apply(n1, n2);
    }

    @Override
    public List<Indicator<?>> getDependencies() {
        return List.of(left, right);
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(left.getCountOfUnstableBars(), right.getCountOfUnstableBars());
    }

    @Override
    public BarSeries getBarSeries() {
        return left.getBarSeries(); // 两个指标使用相同的系列（在构造方法中已验证）
    }

    private record Config(Operation operation, BinaryOperator<Num> operator, Indicator<Num> left,
            Indicator<Num> right) {
    }
}
