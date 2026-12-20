/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.helpers;

import java.util.List;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.AbstractAnalysisCriterion;
import org.ta4j.core.criteria.NumberOfPositionsCriterion;
import org.ta4j.core.num.Num;

/**
 * 方差分析指标
 *
 * <p>
 * 计算一个分析指标的方差。
 */
public class VarianceCriterion extends AbstractAnalysisCriterion {

    /**
     * 如果为真，则指标值越低越好；反之，指标值越高越好。此属性仅用于 {@link #betterThan(Num, Num)}。
     */
    private final boolean lessIsBetter;

    private final AnalysisCriterion criterion;
    private final NumberOfPositionsCriterion numberOfPositionsCriterion = new NumberOfPositionsCriterion();

    /**
     * 构造方法，其中 {@link #lessIsBetter} = false。
     *
     * @param criterion 计算“方差”的分析指标。
     */
    public VarianceCriterion(AnalysisCriterion criterion) {
        this.criterion = criterion;
        this.lessIsBetter = false;
    }

    /**
     * 构造方法。
     *
     * @param criterion    计算“方差”的分析指标。
     * @param lessIsBetter {@link #lessIsBetter}
     */
    public VarianceCriterion(AnalysisCriterion criterion, boolean lessIsBetter) {
        this.criterion = criterion;
        this.lessIsBetter = lessIsBetter;
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        Num criterionValue = criterion.calculate(series, position);
        Num numberOfPositions = numberOfPositionsCriterion.calculate(series, position);

        Num variance = series.numFactory().zero();
        Num average = criterionValue.dividedBy(numberOfPositions);
        Num pow = criterion.calculate(series, position).minus(average).pow(2);
        variance = variance.plus(pow);
        variance = variance.dividedBy(numberOfPositions);
        return variance;
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        List<Position> positions = tradingRecord.getContainedPositions(series);
        if (positions.isEmpty()) {
            return series.numFactory().zero();
        }
        Num criterionValue = criterion.calculate(series, tradingRecord);
        Num numberOfPositions = numberOfPositionsCriterion.calculate(series, tradingRecord);

        Num variance = series.numFactory().zero();
        Num average = criterionValue.dividedBy(numberOfPositions);

        for (Position position : positions) {
            Num pow = criterion.calculate(series, position).minus(average).pow(2);
            variance = variance.plus(pow);
        }
        variance = variance.dividedBy(numberOfPositions);
        return variance;
    }

    /**
     * 如果 {@link #lessIsBetter} == false，那么指标值越低越好；反之，指标值越高越好。
     */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return lessIsBetter ? criterionValue1.isLessThan(criterionValue2)
                : criterionValue1.isGreaterThan(criterionValue2);
    }

}
