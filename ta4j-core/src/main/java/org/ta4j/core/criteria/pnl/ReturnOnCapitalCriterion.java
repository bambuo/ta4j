/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.AbstractAnalysisCriterion;
import org.ta4j.core.criteria.ReturnCriterion;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.ReturnRepresentationPolicy;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 已平仓头寸的净收益或损失，扣除成本后，除以固定的承诺资本。与 {@link NetReturnCriterion}
 * 不同，分母不会随持仓规模变化而变化，杠杆损失可能会超过资本。
 * 如果利润或收益率的算术结果无法在当前的数字环境中表示，包括在无限小数的上下文中无法表示非终止商，则返回 {@link NaN#NaN}。
 *
 * @since 0.30.2
 */
public final class ReturnOnCapitalCriterion extends AbstractAnalysisCriterion implements ReturnCriterion {

    private static final NetProfitLossCriterion NET_PROFIT_LOSS = new NetProfitLossCriterion();

    private final BigDecimal capital;
    private final ReturnRepresentation representation;

    /**
     * 使用当前全局默认表示形式来创建分析指标。
     *
     * @param capital 正值，有限的承诺资本
     * @throws NullPointerException     如果资本为 null
     * @throws IllegalArgumentException 如果资本不为正值且有限
     * @since 0.30.2
     */
    public ReturnOnCapitalCriterion(Number capital) {
        this(capital, ReturnRepresentationPolicy.getDefaultRepresentation());
    }

    /**
     * 创建一个具有明确输出表示的分析指标
     *
     * @param capital        正值，有限的承诺资本
     * @param representation 输出表示形式
     * @throws NullPointerException     如果任一参数为空
     * @throws IllegalArgumentException 如果资本不为正值且有限
     * @since 0.30.2
     */
    public ReturnOnCapitalCriterion(Number capital, ReturnRepresentation representation) {
        this.capital = new BigDecimal(Objects.requireNonNull(capital, "capital").toString());
        if (this.capital.signum() <= 0) {
            throw new IllegalArgumentException("Capital must be positive and finite");
        }
        this.representation = Objects.requireNonNull(representation, "representation");
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.30.2
     */
    @Override
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        return Optional.of(representation);
    }

    /**
     * {@inheritDoc}
     *
     * @throws IllegalArgumentException 如果该序列无法代表资本
     * @since 0.30.2
     */
    @Override
    public Num calculate(BarSeries series, Position position) {
        return represent(series, () -> NET_PROFIT_LOSS.calculate(series, position));
    }

    /**
     * {@inheritDoc}
     *
     * @throws IllegalArgumentException 如果该序列无法代表资本
     * @since 0.30.2
     */
    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        return represent(series, () -> NET_PROFIT_LOSS.calculate(series, tradingRecord));
    }

    private Num represent(BarSeries series, Supplier<Num> netProfit) {
        Num denominator = series.numFactory().numOf(capital);
        if (!Num.isFinite(denominator) || !denominator.isPositive()) {
            throw new IllegalArgumentException(
                    "Capital must remain positive and finite in the series' numeric context");
        }
        try {
            Num rate = netProfit.get().dividedBy(denominator);
            if (!Num.isFinite(rate)) {
                return NaN.NaN;
            }
            Num represented = representation.toRepresentationFromRateOfReturn(rate);
            return Num.isFinite(represented) ? represented : NaN.NaN;
        } catch (ArithmeticException e) {
            // 精确的十进制算术可能无法表示出具体的结果。
            return NaN.NaN;
        }
    }

    /**
     * 返回第一个返回值是否高于第二个返回值。
     *
     * @since 0.30.2
     */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }
}
