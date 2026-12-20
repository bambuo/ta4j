/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.analysis.frequency.SampleSummary;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 用于比率分析指标的年度化模式。
 *
 * @since 0.22.2
 */
public enum Annualization {
    PERIOD, ANNUALIZED;

    /**
     * 如果需要，会对每周期比率进行年化处理。
     *
     * @param perPeriod  每周期比率值
     * @param summary    用于年度化因子的摘要元数据
     * @param numFactory 用于计算的数值生成器。
     * @return 年度化比率或在不要求年度化时的输入值。
     * @since 0.22.2
     */
    public Num apply(Num perPeriod, SampleSummary summary, NumFactory numFactory) {
        if (this == PERIOD) {
            return perPeriod;
        }
        return summary.annualizationFactor(numFactory).map(perPeriod::multipliedBy).orElse(perPeriod);
    }
}
