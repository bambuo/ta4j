/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

@FunctionalInterface
public interface CriterionFactory {

    /**
     * 将参数应用于 CriterionFactory，并返回 AnalysisCriterion。
     *
     * @param params 分析指标参数
     * @return 应用了参数的 AnalysisCriterion
     */
    AnalysisCriterion getCriterion(Object... params);

}
