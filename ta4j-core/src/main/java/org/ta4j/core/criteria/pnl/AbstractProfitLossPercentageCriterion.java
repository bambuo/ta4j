/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import java.util.Optional;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.AbstractAnalysisCriterion;
import org.ta4j.core.criteria.ReturnCriterion;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.ReturnRepresentationPolicy;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 利润/损失百分比分析指标的基类。
 * <p>
 * 计算每个持仓相对于开仓价格的累计利润或亏损百分比。处理输出 {@link ReturnRepresentation
 * representation}。内部，该分析指标以收益率（{@code 0.0} 的中性值）进行计算。在返回值给调用者之前，会应用这种表示方式。
 */
public abstract class AbstractProfitLossPercentageCriterion extends AbstractAnalysisCriterion
        implements ReturnCriterion {

    /**
     * 用于此分析指标的输出表示方式。
     */
    protected final ReturnRepresentation returnRepresentation;

    /**
     * {@link ReturnRepresentationPolicy#getDefaultRepresentation() global default
     * representation}的构造者。
     */
    protected AbstractProfitLossPercentageCriterion() {
        this(ReturnRepresentationPolicy.getDefaultRepresentation());
    }

    /**
     * 构造方法。
     *
     * @param returnRepresentation 要使用的收益率表示方式
     */
    protected AbstractProfitLossPercentageCriterion(ReturnRepresentation returnRepresentation) {
        this.returnRepresentation = returnRepresentation;
    }

    @Override
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        return Optional.of(returnRepresentation);
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        var numFactory = series.numFactory();
        if (position.isClosed()) {
            var entryValue = position.getEntry().getValue();
            if (entryValue.isZero()) {
                // 特殊情况：除以零 - 无论如何表示，返回值均为 0.0
                return numFactory.zero();
            }
            var rate = profit(position).dividedBy(entryValue);
            var totalReturn = rate.plus(numFactory.one());
            return convertTotalReturnToRepresentation(totalReturn, numFactory);
        }
        return getNeutralValue(numFactory);
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        var numFactory = series.numFactory();
        var zero = numFactory.zero();

        var positions = tradingRecord.getContainedPositions(series);
        var totalProfit = positions.stream().filter(Position::isClosed).map(this::profit).reduce(zero, Num::plus);

        var totalEntryPrice = positions.stream()
                .filter(Position::isClosed)
                .map(Position::getEntry)
                .map(Trade::getValue)
                .reduce(zero, Num::plus);

        if (totalEntryPrice.isZero()) {
            return getNeutralValue(numFactory);
        }
        var rate = totalProfit.dividedBy(totalEntryPrice);
        var totalReturn = rate.plus(numFactory.one());
        return convertTotalReturnToRepresentation(totalReturn, numFactory);
    }

    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }

    /**
     * 将总收益率转换为目标表示格式。在可能的情况下，进行了优化以避免不必要的加/减运算。
     *
     * @param totalReturn 总收益率（以 1 为基础）
     * @param numFactory  数值工厂
     * @return 按目标格式表示的收益率
     */
    private Num convertTotalReturnToRepresentation(Num totalReturn, NumFactory numFactory) {
        if (returnRepresentation == ReturnRepresentation.MULTIPLICATIVE) {
            return totalReturn;
        }
        var one = numFactory.one();
        var rateOfReturn = totalReturn.minus(one);

        if (returnRepresentation == ReturnRepresentation.DECIMAL) {
            return rateOfReturn;
        }
        if (returnRepresentation == ReturnRepresentation.PERCENTAGE) {
            return rateOfReturn.multipliedBy(numFactory.numOf(100));
        }
        if (returnRepresentation == ReturnRepresentation.LOG) {
            return totalReturn.log();
        }
        // 转换为其他方法的备选方案
        return returnRepresentation.toRepresentationFromTotalReturn(totalReturn);
    }

    /**
     * 以目标表示格式返回中性值（无返回值）。
     *
     * @param numFactory 数值工厂
     * @return 目标表示中的中立值
     */
    private Num getNeutralValue(NumFactory numFactory) {
        if (returnRepresentation == ReturnRepresentation.MULTIPLICATIVE) {
            return numFactory.one();
        }
        // 十进制、百分比和 LOG 都使用 0.0 作为中性值。
        return numFactory.zero();
    }

    /**
     * 返回给定持仓的盈利或亏损。
     *
     * @param position 持仓
     * @return 利润或亏损
     */
    protected abstract Num profit(Position position);
}
