/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.AbstractAnalysisCriterion;
import org.ta4j.core.criteria.ReturnCriterion;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.ReturnRepresentationPolicy;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import java.util.Optional;

/**
 * 基于收益率的分析指标的基础类别。
 * <p>
 * 负责计算各持仓之间的累计收益率，并输出到 {@link ReturnRepresentation
 * representation}中。在内部，该分析指标以总收益率为基础（{@code 1.0} 表示中性值）。在将数值返回给调用者之前，会先应用该表示方法。
 */
public abstract class AbstractReturnCriterion extends AbstractAnalysisCriterion implements ReturnCriterion {

    /**
     * 用于此分析指标的输出表示方式。
     */
    protected final ReturnRepresentation returnRepresentation;

    /**
     * {@link ReturnRepresentationPolicy#getDefaultRepresentation() global default
     * representation}的构造者。
     */
    protected AbstractReturnCriterion() {
        this(ReturnRepresentationPolicy.getDefaultRepresentation());
    }

    /**
     * 构造方法。
     *
     * @param addBase 是否包含基础百分比
     * @deprecated 使用 {@link #AbstractReturnCriterion(ReturnRepresentation)}
     *             来表示期望的收益率输出。这个构造方法将在未来的版本中移除。
     */
    @Deprecated(since = "0.24.0")
    protected AbstractReturnCriterion(boolean addBase) {
        this(ReturnRepresentation.fromAddBase(addBase));
    }

    /**
     * 构造方法。
     *
     * @param returnRepresentation 要使用的收益率表示方式
     */
    protected AbstractReturnCriterion(ReturnRepresentation returnRepresentation) {
        this.returnRepresentation = returnRepresentation;
    }

    @Override
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        return Optional.of(returnRepresentation);
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        if (position.isClosed()) {
            // 通过避免不必要的转换来优化单位置计算，一次性计算总收益率，然后直接转换为目标表示形式
            var totalReturn = calculateReturn(series, position);
            return convertTotalReturnToRepresentation(totalReturn);
        }
        // 持仓：直接在目标表示中返回中性值。
        return getNeutralValue(series.numFactory());
    }

    /**
     * 将总收益率转换为目标表示格式
     *
     * @param totalReturn 总收益率（以 1 为基础）
     * @return 按目标格式表示的收益率
     */
    private Num convertTotalReturnToRepresentation(Num totalReturn) {
        if (returnRepresentation == ReturnRepresentation.MULTIPLICATIVE) {
            return totalReturn;
        }
        var numFactory = totalReturn.getNumFactory();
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

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        var one = series.numFactory().one();
        var totalReturn = tradingRecord.getContainedPositions(series)
                .stream()
                .map(p -> calculateReturn(series, p))
                .reduce(one, Num::multipliedBy);
        return returnRepresentation.toRepresentationFromTotalReturn(totalReturn);
    }

    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }

    /**
     * 计算给定已平仓头寸的收益，包括基础收益。
     *
     * @param series   K 线序列
     * @param position 已平仓头寸
     * @return 持仓的总收益率（以 1 为基础）
     */
    protected abstract Num calculateReturn(BarSeries series, Position position);
}
