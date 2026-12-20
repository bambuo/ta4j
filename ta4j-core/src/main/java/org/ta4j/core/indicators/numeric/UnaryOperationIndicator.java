/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.numeric;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

import java.util.List;
import java.util.function.UnaryOperator;

/**
 * 此类对象会推迟对一元运算符的评估，例如 sqrt()。
 * <p>
 * 在 Num 上可能还有其他一元操作可以添加到此处。
 */
public class UnaryOperationIndicator implements Indicator<Num> {

    /**
     * 支持的一元运算的枚举。
     */
    public enum Operation {
        ABS, SQRT, LOG, POW, SUBSTITUTE
    }

    @SuppressWarnings("unused") // 通过反射进行序列化
    private final Operation operation;
    private final UnaryOperator<Num> operator;
    private final Indicator<Num> operand;
    @SuppressWarnings("unused") // 通过反射进行序列化
    private final Num exponent; // 对于 POW 操作：
    @SuppressWarnings("unused") // 通过反射进行序列化
    private final Num valueToReplace; // 用于替代操作
    @SuppressWarnings("unused") // 通过反射进行序列化
    private final Num replacementValue; // 用于替代操作

    /**
     * 用于序列化的构造方法。
     *
     * @param operation 操作类型
     * @param operand   操作数指标
     */
    public UnaryOperationIndicator(final Operation operation, final Indicator<Num> operand) {
        this(validatedConfig(operation, operand, null, null, null));
    }

    /**
     * 幂运算的构造方法，带有指数。
     *
     * @param operation 操作类型（必须为 POW）
     * @param operand   操作数指标
     * @param exponent  POW 运算的指数
     */
    public UnaryOperationIndicator(final Operation operation, final Indicator<Num> operand, final Number exponent) {
        this(validatedPowConfig(operation, operand, exponent));
    }

    /**
     * 用于 SUBSTITUTE 操作的构造方法，带有替换值。
     *
     * @param operation        操作类型（必须是替代操作）
     * @param operand          操作数指标
     * @param valueToReplace   要替换的值
     * @param replacementValue 替换价值
     */
    public UnaryOperationIndicator(final Operation operation, final Indicator<Num> operand, final Num valueToReplace,
            final Num replacementValue) {
        this(validatedSubstituteConfig(operation, operand, valueToReplace, replacementValue));
    }

    private UnaryOperationIndicator(Config config) {
        this.operation = config.operation();
        this.operand = config.operand();
        this.exponent = config.exponent();
        this.valueToReplace = config.valueToReplace();
        this.replacementValue = config.replacementValue();
        this.operator = config.operator();
    }

    private static Config validatedConfig(final Operation operation, final Indicator<Num> operand, final Num exponent,
            final Num valueToReplace, final Num replacementValue) {
        if (operation == null || operand == null) {
            throw new IllegalArgumentException("Operation and operand must not be null");
        }
        return new Config(operation, getOperator(operation, exponent, valueToReplace, replacementValue), operand,
                exponent, valueToReplace, replacementValue);
    }

    private static Config validatedPowConfig(final Operation operation, final Indicator<Num> operand,
            final Number exponent) {
        if (operation != Operation.POW) {
            throw new IllegalArgumentException("Exponent parameter is only valid for POW operation");
        }
        Num convertedExponent = operand.getBarSeries().numFactory().numOf(exponent);
        return validatedConfig(operation, operand, convertedExponent, null, null);
    }

    private static Config validatedSubstituteConfig(final Operation operation, final Indicator<Num> operand,
            final Num valueToReplace, final Num replacementValue) {
        if (operation != Operation.SUBSTITUTE) {
            throw new IllegalArgumentException("Replacement values are only valid for SUBSTITUTE operation");
        }
        return validatedConfig(operation, operand, null, valueToReplace, replacementValue);
    }

    private static UnaryOperator<Num> getOperator(Operation operation, Num exponent, Num valueToReplace,
            Num replacementValue) {
        return switch (operation) {
        case ABS -> Num::abs;
        case SQRT -> Num::sqrt;
        case LOG -> Num::log;
        case POW -> {
            if (exponent == null) {
                throw new IllegalArgumentException("Exponent is required for POW operation");
            }
            yield val -> val.pow(exponent);
        }
        case SUBSTITUTE -> {
            if (valueToReplace == null || replacementValue == null) {
                throw new IllegalArgumentException(
                        "ValueToReplace and replacementValue are required for SUBSTITUTE operation");
            }
            yield operandValue -> operandValue.equals(valueToReplace) ? replacementValue : operandValue;
        }
        };
    }

    /**
     * 返回一个 {@code Indicator}，其值为 {@code √(operand)}。
     *
     * @param operand 操作数指标
     * @return {@code √(operand)}
     * @see Num#sqrt
     */
    public static UnaryOperationIndicator sqrt(Indicator<Num> operand) {
        return new UnaryOperationIndicator(Operation.SQRT, operand);
    }

    /**
     * 返回一个 {@code Indicator}，其值为 {@code operand} 的绝对值。
     *
     * @param operand 操作数指标
     * @return {@code abs(operand)}
     * @see Num#abs
     */
    public static UnaryOperationIndicator abs(Indicator<Num> operand) {
        return new UnaryOperationIndicator(Operation.ABS, operand);
    }

    /**
     * 返回一个 {@code Indicator}，其值为 {@code operand^exponent}。
     *
     * @param operand  操作数指标
     * @param exponent 功率指数
     * @return {@code operand^exponent}
     * @see Num#pow
     */
    public static UnaryOperationIndicator pow(Indicator<Num> operand, Number exponent) {
        return new UnaryOperationIndicator(Operation.POW, operand, exponent);
    }

    /**
     * 返回一个 {@code Indicator}，其值为 {@code log(operand)}。
     *
     * @param operand 操作数指标
     * @return {@code log(operand)}
     */
    public static UnaryOperationIndicator log(Indicator<Num> operand) {
        return new UnaryOperationIndicator(Operation.LOG, operand);
    }

    /**
     * 返回一个 {@code Indicator}，用替代值替换给定的操作数值。
     *
     * @param operand          该指标提供原始数值以供检查
     * @param valueToReplace   当该值与当前值完全匹配时，触发替换操作
     * @param replacementValue 在生成的指标中替代 {@code valueToReplace} 的值
     * @return a 一元操作指标，反映原始数值，并替换任何精确匹配的值
     */
    public static UnaryOperationIndicator substitute(final Indicator<Num> operand, final Num valueToReplace,
            final Num replacementValue) {
        return new UnaryOperationIndicator(Operation.SUBSTITUTE, operand, valueToReplace, replacementValue);
    }

    @Override
    public Num getValue(int index) {
        Num n = operand.getValue(index);
        return operator.apply(n);
    }

    @Override
    public List<Indicator<?>> getDependencies() {
        return List.of(operand);
    }

    @Override
    public int getCountOfUnstableBars() {
        return operand.getCountOfUnstableBars();
    }

    @Override
    public BarSeries getBarSeries() {
        return operand.getBarSeries();
    }

    private record Config(Operation operation, UnaryOperator<Num> operator, Indicator<Num> operand, Num exponent,
            Num valueToReplace, Num replacementValue) {
    }
}
