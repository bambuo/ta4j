/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.EvaluatedRule;
import org.ta4j.core.TradingRecord;

/**
 * {@link EvaluatedRule} 实现的基类，具有一个最终版本的 {@code isSatisfied} 桥接，该桥接用于评估、预测和跟踪。
 *
 * @param <R> 评估结果类型。
 * @since 0.30.2
 */
public abstract class AbstractEvaluatedRule<R> extends AbstractRule implements EvaluatedRule<R> {

    /**
     * 评估一次，将结果预测一次，并追踪决策过程。
     *
     * @param index         K 线索引
     * @param tradingRecord 交易记录，可能为 {@code null}
     * @return 评估结果的逻辑投影
     * @throws NullPointerException 如果 {@link #evaluate(int, TradingRecord)} 返回
     *                              {@code null}
     * @since 0.30.2
     */
    @Override
    public final boolean isSatisfied(int index, TradingRecord tradingRecord) {
        boolean satisfied = EvaluatedRule.super.isSatisfied(index, tradingRecord);
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }
}
