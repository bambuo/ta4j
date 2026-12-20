/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.risk;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.AbstractAnalysisCriterion;
import org.ta4j.core.num.Num;

/**
 * 基于每笔交易风险的R 倍数分析指标。
 *
 * <p>
 * 使用提供的 {@link PositionRiskModel} 计算每个已平仓头寸的
 * {@code profit / risk}。对于交易记录，该指标会返回具有有效风险值的已平仓头寸的平均R 倍数。
 *
 * @since 0.22.3
 */
public class RMultipleCriterion extends AbstractAnalysisCriterion {

    private final PositionRiskModel riskModel;

    /**
     * 构造方法。
     *
     * @param riskModel 提供每笔交易风险金额的模型
     */
    public RMultipleCriterion(PositionRiskModel riskModel) {
        this(validatedConfig(riskModel));
    }

    private RMultipleCriterion(Config config) {
        this.riskModel = config.riskModel();
    }

    private static Config validatedConfig(PositionRiskModel riskModel) {
        if (riskModel == null) {
            throw new IllegalArgumentException("riskModel must not be null");
        }
        return new Config(riskModel);
    }

    /**
     * 计算单个已平仓头寸的 R 倍数。
     *
     * @param series   K 线序列
     * @param position 需要评估的持仓
     * @return {@code profit / risk} 代表该持仓的量化数据，如果不可用则为零。
     * @since 0.22.3
     */
    @Override
    public Num calculate(BarSeries series, Position position) {
        PositionEvaluation evaluation = evaluatePosition(series, position);
        return evaluation.rMultiple();
    }

    /**
     * 计算交易记录中所有已平仓头寸的平均 R 倍数。
     *
     * @param series        K 线序列
     * @param tradingRecord 用于评估的交易记录。
     * @return 跨所有有效正风险持仓的均值R 倍数
     * @since 0.22.3
     */
    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        Num zero = series.numFactory().zero();
        if (tradingRecord == null) {
            return zero;
        }
        Num sum = zero;
        int count = 0;
        for (Position position : tradingRecord.getContainedPositions(series)) {
            PositionEvaluation evaluation = evaluatePosition(series, position);
            if (!evaluation.validForAverage()) {
                continue;
            }
            sum = sum.plus(evaluation.rMultiple());
            count++;
        }
        if (count == 0) {
            return zero;
        }
        return sum.dividedBy(series.numFactory().numOf(count));
    }

    private PositionEvaluation evaluatePosition(BarSeries series, Position position) {
        Num zero = series.numFactory().zero();
        if (position == null || !position.isClosed()) {
            return new PositionEvaluation(zero, false);
        }
        Num risk = riskModel.risk(series, position);
        if (risk == null || risk.isZero() || risk.isNegative()) {
            return new PositionEvaluation(zero, false);
        }
        return new PositionEvaluation(position.getProfit().dividedBy(risk), true);
    }

    private record PositionEvaluation(Num rMultiple, boolean validForAverage) {
    }

    /**
     * 表明R 倍数越高越好。
     *
     * @param criterionValue1 第一个数值
     * @param criterionValue2 第二个值
     * @return 当第一个数值大于 {@code true} 时。
     */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }

    private record Config(PositionRiskModel riskModel) {
    }
}
