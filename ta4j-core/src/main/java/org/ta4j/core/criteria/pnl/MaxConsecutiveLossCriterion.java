/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import org.ta4j.core.num.Num;

/**
 * 分析指标，用于找出连续亏损仓位数量最多的区间。
 *
 * <p>
 * 该分析指标将每次亏损的累计损失相加，并返回最低值。
 * </p>
 *
 * @since 0.19
 */
public class MaxConsecutiveLossCriterion extends AbstractConsecutivePnlCriterion {

    @Override
    protected boolean accepts(Num profit) {
        return profit.isNegative();
    }

    @Override
    protected boolean preferForStreak(Num candidate, Num best) {
        return candidate.isLessThan(best);
    }

    /**
     * 表明第一连败阶段是否优于第二阶段。
     *
     * @param a 需要比较的第一个值
     * @param b 需要比较的第二个值
     * @return {@code true} 当第一个值更高时（损失较小）
     */
    @Override
    public boolean betterThan(Num a, Num b) {
        return a.isGreaterThan(b);
    }
}
