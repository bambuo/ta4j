/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.Returns;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import java.util.List;
import java.util.Optional;

/**
 * 风险价值分析指标，遵循配置的收益率表示方式。
 *
 * @see <a href=
 *      "https://en.wikipedia.org/wiki/Value_at_risk">https://en.wikipedia.org/wiki/Value_at_risk</a>
 */
public class ValueAtRiskCriterion extends AbstractAnalysisCriterion {

    /** 置信度作为绝对值（例如 0.95） */
    private final Double confidence;

    private final ReturnRepresentation returnRepresentation;

    /**
     * 构造方法。
     *
     * @param confidence 置信度水平
     */
    public ValueAtRiskCriterion(Double confidence) {
        this(confidence, ReturnRepresentationPolicy.getDefaultRepresentation());
    }

    /**
     * 构造方法。
     *
     * @param confidence           置信度水平
     * @param returnRepresentation 用于结果的表示方式
     */
    public ValueAtRiskCriterion(Double confidence, ReturnRepresentation returnRepresentation) {
        this.confidence = confidence;
        this.returnRepresentation = returnRepresentation;
    }

    @Override
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        return Optional.of(returnRepresentation);
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        if (position == null || !position.isClosed()) {
            return RiskTailSupport.neutralValue(series.numFactory(), returnRepresentation);
        }
        Returns returns = new Returns(series, position, ReturnRepresentation.LOG);
        return calculateVaR(returns, confidence, returnRepresentation);
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        Returns returns = new Returns(series, tradingRecord, ReturnRepresentation.LOG);
        return calculateVaR(returns, confidence, returnRepresentation);
    }

    /**
     * 计算返回序列上的 VaR。
     *
     * @param returns    对应的收益率
     * @param confidence 置信度水平
     * @return 相对风险值
     */
    private Num calculateVaR(Returns returns, double confidence, ReturnRepresentation representation) {
        NumFactory numFactory = returns.getBarSeries().numFactory();
        // 不包括初始占位符的原始收益率，按升序排列
        List<Num> returnRates = RiskTailSupport.sortedRates(returns);
        if (returnRates == null) {
            return NaN.NaN;
        }
        if (returnRates.isEmpty()) {
            return RiskTailSupport.neutralValue(numFactory, returnRepresentation);
        }

        Num zero = numFactory.zero();
        Num valueAtRisk = zero;
        // F(x_var) >= alpha (=1-置信度)
        int nInTail = RiskTailSupport.nInTail(returnRates.size(), confidence);

        // 这个序列并不为空，nInTail > 0
        valueAtRisk = returnRates.get(nInTail - 1);

        // VaR 为非正值
        if (valueAtRisk.isGreaterThan(zero)) {
            valueAtRisk = zero;
        }
        // 根据表示方式对最终结果进行格式化
        return representation.toRepresentationFromLogReturn(valueAtRisk);
    }

    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        // 因为代表了亏损，VaR 是非正的
        return criterionValue1.isGreaterThan(criterionValue2);
    }
}
