/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.drawdown;

import java.util.Objects;
import java.util.Optional;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.CashFlow;
import org.ta4j.core.analysis.EquityCurveMode;
import org.ta4j.core.analysis.OpenPositionHandling;
import org.ta4j.core.criteria.AbstractEquityCurveSettingsCriterion;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.ReturnRepresentationPolicy;
import org.ta4j.core.criteria.pnl.NetReturnCriterion;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 收益风险比率分析指标（也称为“RoMaD”），以配置的 {@link ReturnRepresentation} 格式返回。
 *
 * <pre>
 * RoMaD = {@link NetReturnCriterion net return (without base)} / {@link MaximumDrawdownCriterion maximum drawdown}
 * </pre>
 *
 * <p>
 * <b>收益率表现：</b> 此分析指标默认值为
 * {@link ReturnRepresentation#DECIMAL}（比率通常以小数形式表示），但可以通过构造方法进行自定义。计算出的比率（表示每单位资金损失所能获得的收益率）会被转换为所配置的表示格式。
 *
 * <p>
 * <b>使用示例：</b>
 *
 * <pre>{@code
 * // 默认使用 DECIMAL 表示形式
 * ReturnOverMaxDrawdownCriterion romad = new ReturnOverMaxDrawdownCriterion();
 * // 结果：2.0 表示收益是最大回撤的 2 倍。
 *
 * // PERCENTAGE 表示形式
 * ReturnOverMaxDrawdownCriterion romadPercentage = new ReturnOverMaxDrawdownCriterion(ReturnRepresentation.PERCENTAGE);
 * // 结果：200.0 表示收益是最大回撤的 200%
 *
 * // 乘法表示法
 * ReturnOverMaxDrawdownCriterion romadMultiplicative = new ReturnOverMaxDrawdownCriterion(
 *         ReturnRepresentation.MULTIPLICATIVE);
 * // 结果为 3.0，表示收益率比回撤高 200%（1 + 2.0 = 3.0）
 * }</pre>
 *
 * <p>
 * <b>比率格式示例：</b> 一个 2.0 的比率（收益率是回撤的 2 倍）可以表示为：
 * <ul>
 * <li><b>DECIMAL</b>: 2.0（收益率是回撤的 2 倍）
 * <li><b>PERCENTAGE</b>：200.0（收益率是回撤的 200%）
 * <li><b>MULTIPLICATIVE</b>: 3.0 (1 + 2.0 = 3.0，意味着收益是损失的 200%)
 * </ul>
 *
 * <p>
 * <b>未平仓头寸：</b> 对于 {@link EquityCurveMode#MARK_TO_MARKET}
 * 中的交易记录，{@link OpenPositionHandling} 设置控制未平仓头寸是否计入收益计算。
 * {@link EquityCurveMode#REALIZED}
 * 始终忽略未平仓头寸，无论要求如何处理。对于没有记录平仓的未平仓头寸，持仓重载返回值为中性；在有效分析结束之后仍有记录平仓的情况，则视为在该分析结束点处仍有未平仓头寸。未平仓头寸会返回配置表示的中性值。
 *
 * @see ReturnRepresentation
 * @see ReturnRepresentationPolicy
 */
public class ReturnOverMaxDrawdownCriterion extends AbstractEquityCurveSettingsCriterion {

    private final ReturnRepresentation returnRepresentation;

    /**
     * 默认使用 {@link ReturnRepresentation#DECIMAL} 作为构造方法（比例通常表示为小数形式）。
     * <p>
     * 输出比例将以十进制格式表示（例如，2.0 表示收益率是下注金额的 2 倍）。使用其他构造方法可以指定不同的表示形式。
     */
    public ReturnOverMaxDrawdownCriterion() {
        this(ReturnRepresentation.DECIMAL);
    }

    /**
     * 使用指定的收益率表示方式构造实例。
     * <p>
     * 使用此构造方法可以指定比率输出的格式。该比率表示每单位资金投入所能获得的收益。有关不同格式下比率表示方式的示例，请参阅该类的类文档。
     *
     * @param returnRepresentation 用于输出比率的收益率表示方式（例如，{@link ReturnRepresentation#DECIMAL}、{@link ReturnRepresentation#PERCENTAGE}、{@link ReturnRepresentation#MULTIPLICATIVE}）
     */
    public ReturnOverMaxDrawdownCriterion(ReturnRepresentation returnRepresentation) {
        this(returnRepresentation, EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 使用特定股票曲线计算模式的构造方法。
     *
     * @param equityCurveMode 用于收益和亏损的权益曲线模式
     * @since 0.22.2
     */
    public ReturnOverMaxDrawdownCriterion(EquityCurveMode equityCurveMode) {
        this(ReturnRepresentation.DECIMAL, equityCurveMode, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 构造方法使用提供的开仓处理方式。
     *
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public ReturnOverMaxDrawdownCriterion(OpenPositionHandling openPositionHandling) {
        this(ReturnRepresentation.DECIMAL, EquityCurveMode.MARK_TO_MARKET, openPositionHandling);
    }

    /**
     * 构造方法使用特定的权益曲线和持仓处理。
     *
     * @param equityCurveMode      用于收益和亏损的权益曲线模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public ReturnOverMaxDrawdownCriterion(EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling) {
        this(ReturnRepresentation.DECIMAL, equityCurveMode, openPositionHandling);
    }

    /**
     * 具有明确的收益率表示方式和权益曲线设置的构造方法。
     *
     * @param returnRepresentation 用于输出比率的收益率表示方式
     * @param equityCurveMode      用于收益和亏损的权益曲线模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public ReturnOverMaxDrawdownCriterion(ReturnRepresentation returnRepresentation, EquityCurveMode equityCurveMode,
            OpenPositionHandling openPositionHandling) {
        super(equityCurveMode, openPositionHandling);
        this.returnRepresentation = Objects.requireNonNull(returnRepresentation, "returnRepresentation");
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        if (position == null || position.getEntry() == null || position.isOpened()) {
            return returnRepresentation.toRepresentationFromRateOfReturn(series.numFactory().zero());
        }
        return calculateTradingRecord(series, new BaseTradingRecord(position));
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        if (tradingRecord == null) {
            // 就像一个未完成的持仓：没有资产路径，因此数值为中性。
            return returnRepresentation.toRepresentationFromRateOfReturn(series.numFactory().zero());
        }
        return calculateTradingRecord(series, tradingRecord);
    }

    @Override
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        return Optional.of(returnRepresentation);
    }

    /** 分析指标值越高越好。 */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }

    private Num calculateTradingRecord(BarSeries series, TradingRecord tradingRecord) {
        CashFlow cashFlow = new CashFlow(series, tradingRecord, equityCurveMode, openPositionHandling);
        Num maxDrawdown = Drawdown.amount(series, tradingRecord, cashFlow);
        return toRepresentation(calculateNetReturn(cashFlow), maxDrawdown);
    }

    private Num calculateNetReturn(CashFlow cashFlow) {
        int beginIndex = cashFlow.getBeginIndex();
        int terminalIndex = cashFlow.getEndIndex();
        if (terminalIndex < beginIndex) {
            return cashFlow.getBarSeries().numFactory().zero();
        }
        Num one = cashFlow.getBarSeries().numFactory().one();
        // 仅显示第一个时间段内的实现结果；不包括窗口开启前的权益。
        Num startValue = cashFlow.getBaselineValue();
        Num terminalValue = cashFlow.getValue(terminalIndex);
        if (startValue.isNaN() || startValue.isZero() || terminalValue.isNaN()) {
            return NaN.NaN;
        }
        return terminalValue.dividedBy(startValue).minus(one);
    }

    private Num toRepresentation(Num netReturn, Num maxDrawdown) {
        if (maxDrawdown.isZero()) {
            return returnRepresentation.toRepresentationFromRateOfReturn(netReturn);
        }
        Num rawRatio = netReturn.dividedBy(maxDrawdown);
        return returnRepresentation.toRepresentationFromRateOfReturn(rawRatio);
    }
}
