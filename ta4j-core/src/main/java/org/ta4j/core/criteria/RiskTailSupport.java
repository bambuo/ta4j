/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.ta4j.core.analysis.Returns;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 为 {@link ValueAtRiskCriterion} 和 {@link ExpectedShortfallCriterion}
 * 提供共享的尾部选择支持。
 * <p>
 * 两种风险分析指标都基于相同的收益序列视图：原始收益，不包括索引 0 中的初始占位值，按升序排列，尾部大小由置信度水平决定。
 */
final class RiskTailSupport {

    private RiskTailSupport() {
    }

    /**
     * 返回给定序列的原始收益率，按升序排序，如果分布中的任何收益率未定义，则输出 {@code null}。
     * 根据已实现的收益率计数，排除了之前未关闭的领先持仓；任何其他未定义的收益率（例如，种子第一个时段的入口价格为零）会导致尾部无法定义，而不是被排序到任意持仓或被静默丢弃。
     *
     * @param returns 返回序列
     * @return 排序后的原始收益率，或者如果未定义则使用 {@code null}
     */
    static List<Num> sortedRates(Returns returns) {
        List<Num> rawValues = returns.getRawValues();
        List<Num> returnRates = new ArrayList<>(
                rawValues.subList(rawValues.size() - returns.getSize(), rawValues.size()));
        for (Num rate : returnRates) {
            if (rate.isNaN()) {
                return null;
            }
        }
        Collections.sort(returnRates);
        return returnRates;
    }

    /**
     * 返回给定置信度下分布尾部的回弹次数（F(x_var) &gt;= alpha，其中 alpha = 1 - 置信度）。
     *
     * @param size       收益系列的大小
     * @param confidence 置信度水平
     * @return 尾部收益率次数
     */
    static int nInTail(int size, double confidence) {
        int nInBody = (int) (size * confidence);
        return size - nInBody;
    }

    /**
     * 以目标表示格式返回中性值（无返回值）。
     *
     * @param numFactory           数值工厂
     * @param returnRepresentation 收益率表示方式
     * @return 目标表示中的中立值
     */
    static Num neutralValue(NumFactory numFactory, ReturnRepresentation returnRepresentation) {
        if (returnRepresentation == ReturnRepresentation.MULTIPLICATIVE) {
            return numFactory.one();
        }
        // 十进制、百分比和 LOG 都使用 0.0 作为中性值。
        return numFactory.zero();
    }
}
