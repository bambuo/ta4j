/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

/** 毛利润/亏损比率分析指标。 */
public class GrossProfitLossRatioCriterion extends AbstractProfitLossRatioCriterion {

    public GrossProfitLossRatioCriterion() {
        super(new GrossAverageProfitCriterion(), new GrossAverageLossCriterion());
    }
}
