/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.helpers;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.AbstractAnalysisCriterion;
import org.ta4j.core.criteria.NumberOfPositionsCriterion;
import org.ta4j.core.num.Num;

/**
 * 分析指标误差分析指标。
 *
 * <p>
 * 计算一个分析指标的误差值。
 */
public class StandardErrorCriterion extends AbstractAnalysisCriterion {

    /**
     * 如果为真，则指标值越低越好；反之，指标值越高越好。此属性仅用于 {@link #betterThan(Num, Num)}。
     */
    private final boolean lessIsBetter;

    private final StandardDeviationCriterion standardDeviationCriterion;
    private final NumberOfPositionsCriterion numberOfPositionsCriterion = new NumberOfPositionsCriterion();

    /**
     * 构造方法，其中 {@link #lessIsBetter} = 真。
     *
     * @param criterion 计算“标准差误差”的分析指标
     */
    public StandardErrorCriterion(AnalysisCriterion criterion) {
        this.standardDeviationCriterion = new StandardDeviationCriterion(criterion);
        this.lessIsBetter = true;
    }

    /**
     * 构造方法。
     *
     * @param criterion    计算“标准差误差”的分析指标
     * @param lessIsBetter {@link #lessIsBetter}
     */
    public StandardErrorCriterion(AnalysisCriterion criterion, boolean lessIsBetter) {
        this.standardDeviationCriterion = new StandardDeviationCriterion(criterion);
        this.lessIsBetter = lessIsBetter;
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        Num numberOfPositions = numberOfPositionsCriterion.calculate(series, position);
        return standardDeviationCriterion.calculate(series, position).dividedBy(numberOfPositions.sqrt());
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        if (tradingRecord.getContainedPositions(series).isEmpty()) {
            return series.numFactory().zero();
        }
        Num numberOfPositions = numberOfPositionsCriterion.calculate(series, tradingRecord);
        return standardDeviationCriterion.calculate(series, tradingRecord).dividedBy(numberOfPositions.sqrt());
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
