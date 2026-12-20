/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.mocks;

import java.util.List;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

public class MockAnalysisCriterion implements AnalysisCriterion {

    private final BarSeries series;
    private final List<Num> values;

    /**
     * 构造方法。
     *
     * @param series AnalysisCriterion 的 BarSeries
     * @param values AnalysisCriterion 数值
     */
    public MockAnalysisCriterion(BarSeries series, List<Num> values) {
        this.series = series;
        this.values = values;
    }

    /**
     * 获得最终指标值。
     *
     * @param series   BarSeries 被忽略
     * @param position 被忽略
     */
    @Override
    public Num calculate(BarSeries series, Position position) {
        return values.get(values.size() - 1);
    }

    /**
     * 获得最终指标值。
     *
     * @param series        BarSeries 被忽略
     * @param tradingRecord 被忽略
     */
    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        return values.get(values.size() - 1);
    }

    /**
     * 比较两个指标值，如果第一个值大于第二个值，则返回 true，否则返回 false。
     *
     * @param criterionValue1 第一个数值
     * @param criterionValue2 第二个值
     * @return 布尔值表示第一个值大于第二个值。
     */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }

    public BarSeries getSeries() {
        return series;
    }

}
