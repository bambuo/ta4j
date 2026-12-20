/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import org.ta4j.core.criteria.NumberOfWinningPositionsCriterion;

/**
 * 平均毛利润分析指标。
 */
public class GrossAverageProfitCriterion extends AbstractAveragePnlCriterion {

    public GrossAverageProfitCriterion() {
        super(new GrossProfitCriterion(), new NumberOfWinningPositionsCriterion());
    }

}
