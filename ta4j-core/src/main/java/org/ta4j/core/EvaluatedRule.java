/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.util.Objects;
import java.util.function.BiFunction;

/**
 * 一个 {@link Rule}，其 {@link #evaluate(int, TradingRecord)} 返回不可变的、非空的结果快照，并且其
 * {@link #toBoolean(Object)} 在不重新评估的情况下投影该快照。{@code isSatisfied} 仅评估并投影一次；应为子类
 * {@link org.ta4j.core.rules.AbstractEvaluatedRule}，而不是重写它。
 *
 * @param <R> 评估结果类型。
 * @since 0.30.2
 */
public interface EvaluatedRule<R> extends Rule {

    /**
     * 评估这一规则，并返回一个不可更改的结果快照。
     *
     * @param index         K 线索引
     * @param tradingRecord 交易记录，可能为 {@code null}
     * @return 评估结果，绝不可能是 {@code null}
     * @since 0.30.2
     */
    R evaluate(int index, TradingRecord tradingRecord);

    /**
     * 将此评估结果应用于该规则的布尔决策。
     *
     * @param result {@link #evaluate(int, TradingRecord)} 之前返回的非空结果
     * @return {@code true} 如果结果满足此规则
     * @since 0.30.2
     */
    boolean toBoolean(R result);

    /**
     * 在不考虑交易记录的情况下评估此规则。
     *
     * @param index K 线索引
     * @return 评估结果，绝不可能是 {@code null}
     * @since 0.30.2
     */
    default R evaluate(int index) {
        return evaluate(index, null);
    }

    /**
     * 将两条评估后的规则用“AND”连接在一起，同时保留调用者定义的数据。 与 {@link #and(Rule)}
     * 不同，两个操作数总是会被计算。组合规则无法被序列化或复制。
     *
     * @param <S>    忽略另一个操作数的快照类型
     * @param <T>    已连接的负载类型
     * @param other  右侧操作数
     * @param joiner 将左右快照合并成一个非空负载
     * @return 一个包含有效载荷和捕获的 AND 决策的评估规则。
     * @throws NullPointerException 如果 {@code other} 或 {@code joiner} 为
     *                              null，或者评估或连接操作返回 null
     * @since 0.30.2
     */
    default <S, T> EvaluatedRule<JoinedResult<T>> and(EvaluatedRule<S> other,
            BiFunction<? super R, ? super S, ? extends T> joiner) {
        Objects.requireNonNull(other, "other");
        Objects.requireNonNull(joiner, "joiner");
        return new JoinedEvaluatedRule<>(this, other, joiner, true);
    }

    /**
     * 将两条经过评估的规则用“或”连接起来；参见 {@link #and(EvaluatedRule, BiFunction)}。
     *
     * @param <S>    忽略另一个操作数的快照类型
     * @param <T>    已连接的负载类型
     * @param other  右侧操作数
     * @param joiner 将左右快照合并成一个非空负载
     * @return 包含有效载荷的评估规则，以及捕获的或决策。
     * @throws NullPointerException 如果 {@code other} 或 {@code joiner} 为
     *                              null，或者评估或连接操作返回 null
     * @since 0.30.2
     */
    default <S, T> EvaluatedRule<JoinedResult<T>> or(EvaluatedRule<S> other,
            BiFunction<? super R, ? super S, ? extends T> joiner) {
        Objects.requireNonNull(other, "other");
        Objects.requireNonNull(joiner, "joiner");
        return new JoinedEvaluatedRule<>(this, other, joiner, false);
    }

    /**
     * 将有效载荷与其操作数中的决策进行合并。
     *
     * @param <T>       不可变的有效载荷类型
     * @param value     非空连接负载
     * @param satisfied 捕获的 AND 或 OR 决策
     * @since 0.30.2
     */
    record JoinedResult<T>(T value, boolean satisfied) {

        /**
         * 创建合并的快照。
         *
         * @throws NullPointerException 如果 {@code value} 为空
         * @since 0.30.2
         */
        public JoinedResult {
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * 该规则被评估一次，并预测其结果。{@link #toBoolean(Object)} 一次。
     *
     * @param index         K 线索引
     * @param tradingRecord 交易记录，可能为 {@code null}
     * @return 评估结果的逻辑投影
     * @throws NullPointerException 如果 {@link #evaluate(int, TradingRecord)} 返回
     *                              {@code null}
     * @since 0.30.2
     */
    @Override
    default boolean isSatisfied(int index, TradingRecord tradingRecord) {
        R result = Objects.requireNonNull(evaluate(index, tradingRecord), "evaluate(...) must not return null");
        return toBoolean(result);
    }
}
