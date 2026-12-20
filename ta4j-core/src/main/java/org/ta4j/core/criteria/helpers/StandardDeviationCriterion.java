/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.helpers;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.AbstractAnalysisCriterion;
import org.ta4j.core.num.Num;

/**
 * 标准差分析指标。
 *
 * <p>
 * 计算分析指标的标准差。
 */
public class StandardDeviationCriterion extends AbstractAnalysisCriterion {

    /**
     * 如果为真，则指标值越低越好；反之，指标值越高越好。此属性仅用于 {@link #betterThan(Num, Num)}。
     */
    private final boolean lessIsBetter;

    private final VarianceCriterion varianceCriterion;

    /**
     * 构造方法，其中 {@link #lessIsBetter} = false。
     *
     * @param criterion 计算“标准差”的分析指标
     */
    public StandardDeviationCriterion(AnalysisCriterion criterion) {
        this.varianceCriterion = new VarianceCriterion(criterion);
        this.lessIsBetter = false;
    }

    /**
     * 构造方法。
     *
     * @param criterion    计算“标准差”的分析指标
     * @param lessIsBetter {@link #lessIsBetter}
     */
    public StandardDeviationCriterion(AnalysisCriterion criterion, boolean lessIsBetter) {
        this.varianceCriterion = new VarianceCriterion(criterion);
        this.lessIsBetter = lessIsBetter;
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        return varianceCriterion.calculate(series, position).sqrt();
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        if (tradingRecord.getContainedPositions(series).isEmpty()) {
            return series.numFactory().zero();
        }
        return varianceCriterion.calculate(series, tradingRecord).sqrt();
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
