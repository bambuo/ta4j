/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import org.ta4j.core.criteria.NumberOfWinningPositionsCriterion;

/**
 * 平均净利润分析指标。
 */
public class NetAverageProfitCriterion extends AbstractAveragePnlCriterion {

    public NetAverageProfitCriterion() {
        super(new NetProfitCriterion(), new NumberOfWinningPositionsCriterion());
    }

}
