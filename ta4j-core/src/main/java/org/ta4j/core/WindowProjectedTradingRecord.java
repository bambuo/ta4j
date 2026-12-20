/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.Serial;
import java.util.List;

import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.analysis.cost.CostModel;

/**
 * 记录由明确的分析窗口投影生成。
 *
 * <p>
 * 该投影已经根据要求的
 * {@link org.ta4j.core.analysis.AnalysisContext.PositionInclusionPolicy}
 * 选出了其位置，因此 {@link #getContainedPositions(BarSeries)}
 * 会将其原封不动地返回，而不是重新应用更严格的记录范围限制。这样，窗口化结果就与是否直接调用某个分析指标或通过委托分析指标来调用该分析指标无关。
 * </p>
 */
final class WindowProjectedTradingRecord extends BaseTradingRecord {

    @Serial
    private static final long serialVersionUID = 1L;

    WindowProjectedTradingRecord(TradeType startingType, int startIndex, int endIndex, CostModel transactionCostModel,
            CostModel holdingCostModel) {
        super(startingType, startIndex, endIndex, transactionCostModel, holdingCostModel);
    }

    @Override
    public List<Position> getContainedPositions(BarSeries series) {
        return getPositions();
    }
}
