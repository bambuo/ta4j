/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import org.ta4j.core.criteria.NumberOfLosingPositionsCriterion;

/**
 * 平均净损失分析指标
 */
public class NetAverageLossCriterion extends AbstractAveragePnlCriterion {

    public NetAverageLossCriterion() {
        super(new NetLossCriterion(), new NumberOfLosingPositionsCriterion());
    }
}
