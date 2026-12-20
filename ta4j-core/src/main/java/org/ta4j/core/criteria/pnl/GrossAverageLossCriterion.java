/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import org.ta4j.core.criteria.NumberOfLosingPositionsCriterion;

/**
 * 平均毛损失分析指标。
 */
public class GrossAverageLossCriterion extends AbstractAveragePnlCriterion {

    public GrossAverageLossCriterion() {
        super(new GrossLossCriterion(), new NumberOfLosingPositionsCriterion());
    }
}
