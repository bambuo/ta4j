/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.commissions;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.AbstractAnalysisCriterion;
import org.ta4j.core.num.Num;

/**
 * 汇总所有持仓中支付的佣金的分析指标。
 *
 * <p>
 * 该分析指标依赖于每个持仓成本模型来确定已支付的佣金，并将这些佣金加总以形成交易记录。
 * </p>
 *
 * @since 0.19
 */
public class CommissionsCriterion extends AbstractAnalysisCriterion {

    /**
     * 计算单个持仓所支付的佣金。
     *
     * @param series   用于数字生成的 K 线序列
     * @param position 评估后的持仓
     * @return 为所提供的持仓支付的佣金
     */
    @Override
    public Num calculate(BarSeries series, Position position) {
        if (position.isClosed()) {
            var model = position.getEntry().getCostModel();
            return model.calculate(position);
        }
        if (position.isOpened()) {
            var model = position.getEntry().getCostModel();
            var finalIndex = series.getEndIndex();
            return model.calculate(position, finalIndex);
        }
        return series.numFactory().zero();
    }

    /**
     * 计算交易记录中各个持仓所支付的总佣金。 记录中包含在逻辑范围内的已平仓头寸将获得全额佣金；在逻辑终点仍然开放的持仓将获得截至该终点的累计佣金。
     *
     * @param series        用于数字生成的 K 线序列
     * @param tradingRecord 包含待评估持仓信息的交易记录
     * @return 为记录支付的佣金总额
     */
    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        var model = tradingRecord.getTransactionCostModel();
        var commissions = tradingRecord.getContainedPositions(series)
                .stream()
                .filter(Position::isClosed)
                .map(model::calculate)
                .reduce(series.numFactory().zero(), Num::plus);

        int endIndex = tradingRecord.getEndIndex(series);
        for (Position openPosition : positionsOpenAtEnd(series, tradingRecord)) {
            commissions = commissions.plus(model.calculate(openPosition, endIndex));
        }
        return commissions;
    }

    /**
     * 表示第一个佣金值是否优于第二个。
     *
     * @param v1 需要比较的第一个值
     * @param v2 需要比较的第二个值
     * @return 当第一个数值较低时，设置为 {@code true}
     */
    @Override
    public boolean betterThan(Num v1, Num v2) {
        return v1.isLessThan(v2);
    }
}
