/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.drawdown;

import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.CashFlow;
import org.ta4j.core.analysis.EquityCurveMode;
import org.ta4j.core.analysis.OpenPositionHandling;
import org.ta4j.core.criteria.AbstractEquityCurveSettingsCriterion;
import org.ta4j.core.num.Num;

/**
 * 计算策略最长回撤的持续时间，用权益曲线从峰值到随后回撤低点之间的 K 线根数表示。
 * <p>
 * {@code MaximumDrawdownCriterion} 衡量回撤深度，此指标衡量最长一次回撤的<b>持续时间</b>。
 * </p>
 *
 * @since 0.19
 */
public class MaximumDrawdownBarLengthCriterion extends AbstractEquityCurveSettingsCriterion {

    /**
     * 默认使用 {@link EquityCurveMode#MARK_TO_MARKET} 作为构建器。
     */
    public MaximumDrawdownBarLengthCriterion() {
        super();
    }

    /**
     * 使用特定股票曲线计算模式的构造方法。
     *
     * @param equityCurveMode 用于绘制回撤的权益曲线模式
     * @since 0.22.2
     */
    public MaximumDrawdownBarLengthCriterion(EquityCurveMode equityCurveMode) {
        super(equityCurveMode);
    }

    /**
     * 构造方法使用提供的开仓处理方式。
     *
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public MaximumDrawdownBarLengthCriterion(OpenPositionHandling openPositionHandling) {
        super(openPositionHandling);
    }

    /**
     * 构造方法使用特定的权益曲线和持仓处理。
     *
     * @param equityCurveMode      用于绘制回撤的权益曲线模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public MaximumDrawdownBarLengthCriterion(EquityCurveMode equityCurveMode,
            OpenPositionHandling openPositionHandling) {
        super(equityCurveMode, openPositionHandling);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.19
     */
    @Override
    public Num calculate(BarSeries series, Position position) {
        if (position == null || position.getEntry() == null || position.isOpened()) {
            return series.numFactory().zero();
        }
        return calculate(series, new BaseTradingRecord(position));
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.19
     */
    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        CashFlow cashFlow = new CashFlow(series, tradingRecord, equityCurveMode, openPositionHandling);
        return Drawdown.length(series, tradingRecord, cashFlow);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.19
     */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isLessThan(criterionValue2);
    }

}
