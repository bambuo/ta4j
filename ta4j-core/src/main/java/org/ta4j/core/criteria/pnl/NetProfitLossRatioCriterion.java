/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

/** 净利润/亏损比率分析指标。 */
public class NetProfitLossRatioCriterion extends AbstractProfitLossRatioCriterion {

    public NetProfitLossRatioCriterion() {
        super(new NetAverageProfitCriterion(), new NetAverageLossCriterion());
    }
}
