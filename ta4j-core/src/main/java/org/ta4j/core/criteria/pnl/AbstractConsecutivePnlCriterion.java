/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.AbstractAnalysisCriterion;
import org.ta4j.core.num.Num;

/**
 * 连续 PnL 分析指标的基类。
 * <p>
 * 它计算 {@link TradingRecord} 时间范围内的最佳累计收益： 子类定义了何为贡献性持仓（通过
 * {@link #accepts(Num)}），以及如何选择首选持续期值（通过 {@link #preferForStreak(Num, Num)}）。
 *
 * @since 0.19
 */
public abstract class AbstractConsecutivePnlCriterion extends AbstractAnalysisCriterion {

    /**
     * 盈利趋势为阳性，亏损趋势为阴性。
     */
    protected abstract boolean accepts(Num profit);

    /**
     * 盈利趋势选择较大的，亏损趋势选择较小的（更严重的）。
     */
    protected abstract boolean preferForStreak(Num candidate, Num best);

    /**
     * 返回该持仓的盈利或亏损。
     *
     * @param series   用于数字生成的 K 线序列
     * @param position 评估后的持仓
     * @return 该持仓的盈利或亏损，如果无盈利或亏损则为零。
     */
    @Override
    public Num calculate(BarSeries series, Position position) {
        var zero = series.numFactory().zero();
        if (position.isNew() || position.getEntry() == null) {
            return zero;
        }
        var profit = position.getProfit();
        return accepts(profit) ? profit : zero;
    }

    /**
     * 确定交易记录中连续盈利或亏损持仓的最大累计盈亏。
     *
     * @param series        用于数字生成的 K 线序列
     * @param tradingRecord 包含要扫描的持仓的交易记录。
     * @return 如果没有盈利或亏损，则连续盈利或亏损的最佳或最差情况为零
     */
    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        var zero = series.numFactory().zero();
        var current = zero;
        var best = zero;

        for (var position : tradingRecord.getContainedPositions(series)) {
            var contribution = position.isClosed() ? calculate(series, position) : zero;
            if (!contribution.isZero()) {
                current = current.plus(contribution);
                if (preferForStreak(current, best)) {
                    best = current;
                }
            } else {
                current = zero;
            }
        }
        return best;
    }
}
