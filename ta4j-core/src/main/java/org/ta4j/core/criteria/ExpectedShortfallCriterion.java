/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import java.util.List;
import java.util.Optional;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.Returns;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.ReturnRepresentationPolicy;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 预期亏损分析指标，遵循配置的收益表示方式。
 *
 * <p>
 * 衡量策略对数收益率时间序列的预期亏损。
 *
 * @see <a href=
 *      "https://en.wikipedia.org/wiki/Expected_shortfall">https://en.wikipedia.org/wiki/Expected_shortfall</a>
 *
 */
public class ExpectedShortfallCriterion extends AbstractAnalysisCriterion {

    /** 置信度作为绝对值（例如 0.95） */
    private final double confidence;

    private final ReturnRepresentation returnRepresentation;

    /**
     * 构造方法。
     *
     * @param confidence 置信度水平
     */
    public ExpectedShortfallCriterion(double confidence) {
        this(confidence, ReturnRepresentationPolicy.getDefaultRepresentation());
    }

    /**
     * 构造方法。
     *
     * @param confidence           置信度水平
     * @param returnRepresentation 用于结果的表示方式
     */
    public ExpectedShortfallCriterion(double confidence, ReturnRepresentation returnRepresentation) {
        this.confidence = confidence;
        this.returnRepresentation = returnRepresentation;
    }

    @Override
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        return Optional.of(returnRepresentation);
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        if (position == null || position.getEntry() == null || position.getExit() == null) {
            return RiskTailSupport.neutralValue(series.numFactory(), returnRepresentation);
        }
        Returns returns = new Returns(series, position, ReturnRepresentation.LOG);
        return calculateES(returns, confidence, returnRepresentation);
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        Returns returns = new Returns(series, tradingRecord, ReturnRepresentation.LOG);
        return calculateES(returns, confidence, returnRepresentation);
    }

    /**
     * 计算收益序列的预期亏损。
     *
     * @param returns    对应的收益率
     * @param confidence 置信度水平
     * @return 相对预期亏损。
     */
    private Num calculateES(Returns returns, double confidence, ReturnRepresentation representation) {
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
        Num expectedShortfall = zero;
        // F(x_var) >= alpha (=1-置信度)
        int nInTail = RiskTailSupport.nInTail(returnRates.size(), confidence);

        // 计算平均尾部损失
        Num sum = zero;
        for (Num tailEvent : returnRates.subList(0, nInTail)) {
            sum = sum.plus(tailEvent);
        }
        expectedShortfall = sum.dividedBy(numFactory.numOf(nInTail));

        // ES 不为正值
        if (expectedShortfall.isGreaterThan(zero)) {
            expectedShortfall = zero;
        }

        // 根据表示方式对最终结果进行格式化
        return representation.toRepresentationFromLogReturn(expectedShortfall);
    }

    /** 分析指标值越高越好。 */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }
}
