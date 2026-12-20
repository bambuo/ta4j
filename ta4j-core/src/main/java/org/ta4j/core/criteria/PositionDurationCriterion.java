/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 持仓持续时间分析指标。
 *
 * <p>
 * 返回持仓持续时间的汇总统计。对于交易记录，仅包含在该记录逻辑结束时间之前平仓的持仓；之后的平仓操作仍然在该时间结束处被视为开放状态。
 *
 * @since 0.22.2
 */
public class PositionDurationCriterion extends AbstractAnalysisCriterion {

    private final Statistics statistics;

    /**
     * 默认构造方法使用平均持续时间。
     *
     * @since 0.22.2
     */
    public PositionDurationCriterion() {
        this(Statistics.MEAN);
    }

    /**
     * 构造方法。
     *
     * @param statistics 要返回的统计数据
     * @since 0.22.2
     */
    public PositionDurationCriterion(Statistics statistics) {
        this.statistics = statistics;
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        var numFactory = series.numFactory();
        if (position == null || !position.isClosed()) {
            return numFactory.zero();
        }
        var exitIndex = position.getExit().getIndex();
        var entryIndex = position.getEntry().getIndex();
        var indexDuration = exitIndex - entryIndex;
        var secondsPeriod = series.getFirstBar().getTimePeriod().toSeconds();
        return numFactory.numOf(indexDuration * secondsPeriod);
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        int endIndex = tradingRecord.getEndIndex(series);
        var durations = tradingRecord.getPositions()
                .stream()
                .filter(position -> position.isClosed() && position.getExit().getIndex() <= endIndex)
                .map(position -> calculate(series, position))
                .toArray(Num[]::new);
        return statistics.calculate(series.numFactory(), durations);
    }

    /**
     * 分析指标值越低越好。
     */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isLessThan(criterionValue2);
    }
}
