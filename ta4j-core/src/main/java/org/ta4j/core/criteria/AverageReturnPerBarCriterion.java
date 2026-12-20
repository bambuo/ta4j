/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import java.util.Optional;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.ReturnRepresentationPolicy;
import org.ta4j.core.criteria.pnl.NetReturnCriterion;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 根据配置的收益表示法，计算每根 K 线的平均收益分析指标。
 *
 * <p>
 * 它使用以下公式来准确捕捉指定数量 K 线周期内的收益复合效应：
 *
 * <pre>
 * AverageReturnPerBar = pow({@link NetReturnCriterion net return}, 1/ {@link NumberOfBarsCriterion number of bars})
 * </pre>
 */
public class AverageReturnPerBarCriterion extends AbstractAnalysisCriterion implements ReturnCriterion {

    private final NetReturnCriterion netReturn;
    private final ReturnRepresentation returnRepresentation;
    private final NumberOfBarsCriterion numberOfBars = new NumberOfBarsCriterion();

    public AverageReturnPerBarCriterion() {
        this(ReturnRepresentationPolicy.getDefaultRepresentation());
    }

    public AverageReturnPerBarCriterion(ReturnRepresentation returnRepresentation) {
        this.returnRepresentation = returnRepresentation;
        this.netReturn = new NetReturnCriterion(returnRepresentation);
    }

    @Override
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        return Optional.of(returnRepresentation);
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        Num bars = numberOfBars.calculate(series, position);
        // 如果采用简单的除法计算（即净收益/K 线），则不会考虑复利因素，这会导致计算结果出现偏差。
        // 因此，我们需要使用“pow”来准确捕捉复利效应。
        NumFactory numFactory = series.numFactory();
        if (bars.isZero()) {
            return getNeutralValue(numFactory);
        }
        Num representedReturn = netReturn.calculate(series, position);
        Num totalReturn = returnRepresentation.toTotalReturn(representedReturn);
        Num one = numFactory.one();
        Num perBarTotalReturn = totalReturn.pow(one.dividedBy(bars));
        return convertTotalReturnToRepresentation(perBarTotalReturn, numFactory);
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        Num bars = numberOfBars.calculate(series, tradingRecord);
        NumFactory numFactory = series.numFactory();
        if (bars.isZero()) {
            return getNeutralValue(numFactory);
        }
        Num representedReturn = this.netReturn.calculate(series, tradingRecord);
        Num totalReturn = returnRepresentation.toTotalReturn(representedReturn);
        Num one = numFactory.one();
        Num perBarTotalReturn = totalReturn.pow(one.dividedBy(bars));
        return convertTotalReturnToRepresentation(perBarTotalReturn, numFactory);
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
        Num one = numFactory.one();
        Num rateOfReturn = totalReturn.minus(one);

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

    /** 分析指标值越高越好。 */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }
}
