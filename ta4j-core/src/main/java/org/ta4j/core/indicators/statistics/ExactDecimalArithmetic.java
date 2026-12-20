/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@link CusumIndicator} 和 {@link EwmaVarianceIndicator} 的亚正常幅度恢复路径所共享的精确十进制算术。
 *
 * <p>
 * 差异形式的 EWMA 风格更新 {@code previous + (1 - decay) * (current - previous)}
 * 会将其与中间值进行乘积计算，并采用四舍五入的方式处理。
 * 在较低的活跃原始网格处，一个低于正常幅度的结果或更新差异可以使一个较晚的正常幅度结果移动一个原始网格。 在双网格上，低于正常水平的 ulp 为
 * {@code Double.MIN_VALUE} 本身，因此累积误差可能会使结果完全偏向错误的一侧：{@code 0.5 * MIN_VALUE}
 * 降为零，而 {@code 1.5 * MIN_VALUE} 则显示 {@code MIN_VALUE}，尽管正确四舍五入后的单个结果应为
 * {@code 0} 和 {@code 2 * MIN_VALUE}。 恢复路径还涵盖了一个位于最小正常边界以上的活跃网格
 * ulp，在该网格上，中间产品可能会错误地得出一个正确的最小正常结果。
 *
 * <p>
 * 确切的操作数包括 {@link BigDecimal} 的扩展：{@link Float} 和
 * {@link Double}，这些代理携带确切的二进制值，而 {@link org.ta4j.core.num.DecimalNum}
 * 则携带可能超出双精度范围的精确十进制数。确切操作数的扩展绝不能经过
 * {@link Num#doubleValue()}；只有次网格分类才会故意使用原始代理。
 */
final class ExactDecimalArithmetic {

    /**
     * “精确”恢复运算的运算精度。每个产品和两个双精度数的求和都能用更少的数字表示，因此基于原生的恢复运算仍然保持精确性；具有极高指数的十进制运算数（例如
     * {@code 1e-999999999}）在这里会被四舍五入，而不是展开到数百万位。
     */
    static final MathContext RECOVERY_CONTEXT = new MathContext(10_000, RoundingMode.HALF_EVEN);

    private ExactDecimalArithmetic() {
        // 实用类。
    }

    /**
     * 测试活跃的原生网格，以识别低于正常水平的幅度、最小正常边界及其紧邻的正常值：{@link Float}
     * 级别的代表使用浮点网格，而所有其他值仍保留双精度网格分类。 包含零值；排除非有限值和 NaN 值。
     * 这是一次恢复分类，而非验证，因此超出双精度范围的有限十进制值 simply 会返回 {@code false}。
     *
     * @param value 需要分类的值
     * @return {@code true} 当幅度低于正常水平、处于最低正常水平，或活跃网格 ULP 高于最低正常水平时
     */
    static boolean isSubnormalMagnitude(Num value) {
        if (value.getDelegate() instanceof Float floatValue) {
            return Math.abs(floatValue) <= Math.nextUp(Float.MIN_NORMAL);
        }
        return Math.abs(value.doubleValue()) <= Math.nextUp(Double.MIN_NORMAL);
    }

    /**
     * 测试了一种针对低幅度主动网格计算的差异更新方式，这种更新需要精确重组的回退机制。有限的低幅度差异可能会导致正常结果出现一个网格 ulp
     * 的偏差，因此仅检查已经四舍五入的结果是不够的。
     *
     * @param result       四舍五入后的差异形式结果。
     * @param intermediate 有限差分形式的中间值
     * @return {@code true} 当任一操作数需要精确恢复时
     */
    static boolean requiresExactRecovery(Num result, Num intermediate) {
        return isSubnormalMagnitude(result) || isSubnormalMagnitude(intermediate);
    }

    /**
     * {@code value} 的精确展开为 {@link BigDecimal}：{@link Float} 或 {@link Double}
     * 代表的精确二进制值，任何其他 {@link Num} 实现的精确十进制展开形式。
     *
     * @param value 要扩展的有限值
     * @return 精确的十进制展开
     */
    static BigDecimal exactValueOf(Num value) {
        Number delegate = value.getDelegate();
        if (delegate instanceof Double || delegate instanceof Float) {
            return new BigDecimal(delegate.doubleValue());
        }
        return value.bigDecimalValue();
    }

    /**
     * 凸组合
     * {@code first * (1 - secondWeight) + second * secondWeight}，在不进行中间四舍五入处理且经过一次缩小后变为
     * {@code factory}。第一个精确权重来源于所提供的、实际应用的第二个权重：在粗略的工厂中，独立缩小的互补 {@link Num}
     * 值之和不必等于一。
     *
     * @param factory      用于缩小精确总和的工厂。
     * @param first        第一个操作数的确切数值
     * @param second       第二个操作数的确切展开
     * @param secondWeight 实际应用的第二个凸度权重
     * @return 精确组合后的加权总和
     */
    static Num exactWeightedSum(NumFactory factory, BigDecimal first, BigDecimal second, Num secondWeight) {
        return exactWeightedSum(factory, first, second, exactValueOf(secondWeight));
    }

    /**
     * 凸组合
     * {@code first * (1 - exactSecondWeight) + second * exactSecondWeight}，在不进行中间四舍五入处理的情况下，经过一次缩小后变为
     * {@code factory}。与 {@link Num} 的过载情况不同，第二个权重已经是精确的 {@link BigDecimal}，因此像
     * {@code 1e-400} 这样的衰减补数，在每一个活跃的原型工厂中都会缩小到零，这仍然能够驱动精确的更新。
     *
     * @param factory           用于缩小精确总和的工厂。
     * @param first             第一个操作数的确切数值
     * @param second            第二个操作数的确切展开
     * @param exactSecondWeight 精确的第二次凸度权重
     * @return 精确组合后的加权总和
     */
    static Num exactWeightedSum(NumFactory factory, BigDecimal first, BigDecimal second, BigDecimal exactSecondWeight) {
        BigDecimal exactFirstWeight = BigDecimal.ONE.subtract(exactSecondWeight, RECOVERY_CONTEXT);
        return factory.numOf(first.multiply(exactFirstWeight, RECOVERY_CONTEXT)
                .add(second.multiply(exactSecondWeight, RECOVERY_CONTEXT), RECOVERY_CONTEXT));
    }
}
