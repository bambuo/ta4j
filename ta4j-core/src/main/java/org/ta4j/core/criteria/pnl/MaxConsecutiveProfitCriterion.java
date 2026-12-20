/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import org.ta4j.core.num.Num;

/**
 * 分析指标，用于找出最具有盈利潜力的连续持仓序列。
 *
 * <p>
 * 该分析指标汇总了所有正仓的收益，并返回所达到的最高值。
 * </p>
 *
 * @since 0.19
 */
public class MaxConsecutiveProfitCriterion extends AbstractConsecutivePnlCriterion {

    @Override
    protected boolean accepts(Num profit) {
        return profit.isPositive();
    }

    @Override
    protected boolean preferForStreak(Num candidate, Num best) {
        return candidate.isGreaterThan(best);
    }

    /**
     * 表示是否更倾向于第一次盈利连续期，而非第二次。
     *
     * @param a 需要比较的第一个值
     * @param b 需要比较的第二个值
     * @return {@code true} 当第一个数值较高时（收益较大）
     */
    @Override
    public boolean betterThan(Num a, Num b) {
        return a.isGreaterThan(b);
    }
}
