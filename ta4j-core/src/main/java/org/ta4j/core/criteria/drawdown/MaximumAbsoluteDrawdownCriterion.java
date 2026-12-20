/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.drawdown;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.CumulativePnL;
import org.ta4j.core.analysis.EquityCurveMode;
import org.ta4j.core.analysis.OpenPositionHandling;
import org.ta4j.core.criteria.AbstractEquityCurveSettingsCriterion;
import org.ta4j.core.num.Num;

/**
 * 计算权益曲线<b>最大绝对回撤以及</b>的分析指标。
 * <p>
 * 最大绝对回撤是指从累计盈利峰到后续低谷之间观察到的最大回撤，以绝对数值而非相对百分比表示。它是衡量交易期间下行风险及资本暴露程度的指标。
 *
 * @since 0.19
 */
public final class MaximumAbsoluteDrawdownCriterion extends AbstractEquityCurveSettingsCriterion {

    /**
     * 默认使用 {@link EquityCurveMode#MARK_TO_MARKET} 作为构建器。
     */
    public MaximumAbsoluteDrawdownCriterion() {
        super();
    }

    /**
     * 使用特定股票曲线计算模式的构造方法。
     *
     * @param equityCurveMode 用于绘制回撤的权益曲线模式
     * @since 0.22.2
     */
    public MaximumAbsoluteDrawdownCriterion(EquityCurveMode equityCurveMode) {
        super(equityCurveMode);
    }

    /**
     * 构造方法使用提供的开仓处理方式。
     *
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public MaximumAbsoluteDrawdownCriterion(OpenPositionHandling openPositionHandling) {
        super(openPositionHandling);
    }

    /**
     * 构造方法使用特定的权益曲线和持仓处理。
     *
     * @param equityCurveMode      用于绘制回撤的权益曲线模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public MaximumAbsoluteDrawdownCriterion(EquityCurveMode equityCurveMode,
            OpenPositionHandling openPositionHandling) {
        super(equityCurveMode, openPositionHandling);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.19
     */
    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        CumulativePnL pnl = new CumulativePnL(series, tradingRecord, equityCurveMode, openPositionHandling);
        return Drawdown.amount(series, tradingRecord, pnl, false);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.19
     */
    @Override
    public Num calculate(BarSeries series, Position position) {
        if (position == null || position.getEntry() == null || position.getExit() == null) {
            return series.numFactory().zero();
        }
        CumulativePnL pnl = new CumulativePnL(series, position, equityCurveMode);
        return Drawdown.amount(series, null, pnl, false);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.19
     */
    @Override
    public boolean betterThan(Num first, Num second) {
        return first.isLessThan(second);
    }

}
