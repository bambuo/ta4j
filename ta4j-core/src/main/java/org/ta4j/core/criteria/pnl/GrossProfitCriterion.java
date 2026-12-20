/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import org.ta4j.core.num.Num;
import org.ta4j.core.Position;

/**
 * 毛利润分析指标
 */
public class GrossProfitCriterion extends AbstractPnlCriterion {

    @Override
    protected Num calculatePosition(Position position) {
        return profit(grossPnL(position));
    }

}
