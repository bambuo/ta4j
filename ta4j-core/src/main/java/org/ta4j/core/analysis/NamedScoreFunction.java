/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.util.function.Function;

/**
 * 用于命名评分函数的共享合约
 *
 * <p>
 * 实现功能时，需要提供稳定的显示名称，并为输入负载计算一个类似评分的输出结果。
 * </p>
 *
 * @param <I> 输入负载类型
 * @param <S> 评分/输出类型
 * @since 0.22.4
 */
public interface NamedScoreFunction<I, S> extends Function<I, S> {

    /**
     * @return 易于人类阅读的函数名称
     * @since 0.22.4
     */
    String name();

    /**
     * 根据提供的输入数据计算输出结果
     *
     * @param input 输入负载
     * @return 计算输出
     * @since 0.22.4
     */
    S score(I input);

    /**
     * {@link #score(Object)} 的函数风格别名
     *
     * @param input 输入负载
     * @return 计算输出
     * @since 0.22.4
     */
    @Override
    default S apply(I input) {
        return score(input);
    }
}
