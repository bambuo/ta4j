/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 仅用于测试的 {@link NumFactory} 通过单精度算术生成了 {@link FloatNum} 实例。
 *
 * <p>
 * 公共可见性是一个记录在案的特殊情况，它打破了仓库的“默认私有”准则：{@code indicators.statistics} 包中的浮点回归测试（如
 * DTW 和领先/滞后相关性）以及 {@code analysis.event}
 * 包中的互信息都重用了这个组件，而“私有”可见性无法跨包使用。这仅属于测试源代码，并不增加任何生产级的 API。
 * </p>
 */
public class SinglePrecisionNumFactory implements NumFactory {

    private static final long serialVersionUID = 1L;

    private static final SinglePrecisionNumFactory INSTANCE = new SinglePrecisionNumFactory();

    private SinglePrecisionNumFactory() {
    }

    public static SinglePrecisionNumFactory getInstance() {
        return INSTANCE;
    }

    @Override
    public Num minusOne() {
        return FloatNum.valueOf(-1);
    }

    @Override
    public Num zero() {
        return FloatNum.valueOf(0);
    }

    @Override
    public Num one() {
        return FloatNum.valueOf(1);
    }

    @Override
    public Num two() {
        return FloatNum.valueOf(2);
    }

    @Override
    public Num three() {
        return FloatNum.valueOf(3);
    }

    @Override
    public Num hundred() {
        return FloatNum.valueOf(100);
    }

    @Override
    public Num thousand() {
        return FloatNum.valueOf(1000);
    }

    @Override
    public Num numOf(final Number number) {
        return FloatNum.valueOf(number);
    }

    @Override
    public Num numOf(final String number) {
        return FloatNum.valueOf(number);
    }

    @Override
    public Num epsilon() {
        // 默认的 epsilon 值 1e-12 低于浮点数的舍入范围（ULP(1.0f)约为
        // 1.2e-7），因此，像相关性和归一化熵这样的精度保护机制会拒绝有效的舍入结果。1e-5f 是浮点域中默认 1e-12 双精度容差对应的数值。
        return FloatNum.valueOf(1.0e-5f);
    }
}
