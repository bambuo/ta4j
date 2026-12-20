/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import java.util.Objects;
import java.util.function.BinaryOperator;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.Num;

/**
 * 结合指标。
 *
 * <p>
 * 通过运用常见的数学运算，将两个 Num 指标结合起来。
 *
 * @deprecated 将使用功能迁移到 BinaryOperationIndicator 中的相应功能中。此类功能将在即将发布的版本中删除。
 */
@Deprecated
public class CombineIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicatorLeft;
    private final Indicator<Num> indicatorRight;
    private final BinaryOperator<Num> combineFunction;

    /**
     * 结合了由两个指标组成的组合，这些指标都基于相同的 K 线序列，并且具有相同的数值工厂。
     *
     * @param indicatorLeft  计算左侧的指标
     * @param indicatorRight 计算右侧的指标
     * @param combination    一个 {@link BinaryOperator} 描述组合，用于合并指标的数值。
     * @throws NullPointerException     如果指标、其系列或运算符为空
     * @throws IllegalArgumentException 如果指标指向不同的 K 线序列
     */
    @Deprecated
    public CombineIndicator(Indicator<Num> indicatorLeft, Indicator<Num> indicatorRight,
            BinaryOperator<Num> combination) {
        Objects.requireNonNull(combination, "combination");
        super(IndicatorUtils.requireSameSeries(indicatorLeft, indicatorRight), indicatorLeft, indicatorRight);
        this.indicatorLeft = indicatorLeft;
        this.indicatorRight = indicatorRight;
        this.combineFunction = combination;
    }

    @Override
    @Deprecated
    protected Num calculate(int index) {
        return combineFunction.apply(indicatorLeft.getValue(index), indicatorRight.getValue(index));
    }

    @Override
    @Deprecated
    public int getCountOfUnstableBars() {
        return Math.max(indicatorLeft.getCountOfUnstableBars(), indicatorRight.getCountOfUnstableBars());
    }

    /**
     * 通过 indicatorLeft.plus(indicatorRight)将两个输入指标合并。
     */
    @Deprecated
    public static CombineIndicator plus(Indicator<Num> indicatorLeft, Indicator<Num> indicatorRight) {
        return new CombineIndicator(indicatorLeft, indicatorRight, Num::plus);
    }

    /**
     * 通过 indicatorLeft.minus(indicatorRight)将两个输入指标合并。
     */
    @Deprecated
    public static CombineIndicator minus(Indicator<Num> indicatorLeft, Indicator<Num> indicatorRight) {
        return new CombineIndicator(indicatorLeft, indicatorRight, Num::minus);
    }

    /**
     * 通过 indicatorLeft.dividedBy(indicatorRight)将两个输入指标合并。
     */
    @Deprecated
    public static CombineIndicator divide(Indicator<Num> indicatorLeft, Indicator<Num> indicatorRight) {
        return new CombineIndicator(indicatorLeft, indicatorRight, Num::dividedBy);
    }

    /**
     * 通过 indicatorLeft.multipliedBy(indicatorRight)将两个输入指标合并。
     */
    @Deprecated
    public static CombineIndicator multiply(Indicator<Num> indicatorLeft, Indicator<Num> indicatorRight) {
        return new CombineIndicator(indicatorLeft, indicatorRight, Num::multipliedBy);
    }

    /**
     * 通过 indicatorLeft.max(indicatorRight)将两个输入指标合并。
     */
    @Deprecated
    public static CombineIndicator max(Indicator<Num> indicatorLeft, Indicator<Num> indicatorRight) {
        return new CombineIndicator(indicatorLeft, indicatorRight, Num::max);
    }

    /**
     * 通过 indicatorLeft.min(indicatorRight)将两个输入指标合并。
     */
    @Deprecated
    public static CombineIndicator min(Indicator<Num> indicatorLeft, Indicator<Num> indicatorRight) {
        return new CombineIndicator(indicatorLeft, indicatorRight, Num::min);
    }

    @Override
    @Deprecated
    public String toString() {
        return getClass().getSimpleName();
    }
}
