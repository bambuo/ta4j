/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * 与“开仓并持有”基准相比，实际收益率情况如何。
 *
 * <p>
 * 该分析指标将策略 {@link ReturnCriterion return criterion}与在
 * {@link EnterAndHoldCriterion} 期间计算出的相同分析指标进行了比较。结果就是百分点的主动收益率：
 *
 * <pre>
 * activeReturn = strategyReturn - enterAndHoldReturn
 * </pre>
 *
 * <p>
 * 在 {@link ReturnRepresentation#PERCENTAGE}
 * 中，{@link ReturnRepresentation#DECIMAL} 或 {@code 0.0} 的 {@code 0.0}
 * 值表示策略符合“开仓并持有”的规则。正值表示策略的表现优于“开仓并持有”，而负值则表示策略的表现低于“开仓并持有”。
 * <p>
 * <b>示例：</b>
 * <ul>
 * <li>如果策略返回 {@code 15.5%}，而开仓并持有的收益率为 {@code 5.0%}，那么主动收益率为 {@code 10.5} 个百分点。
 * {@link ReturnRepresentation#PERCENTAGE} 代表
 * {@code 10.5}，{@link ReturnRepresentation#DECIMAL} 代表 {@code 0.105}，而
 * {@link ReturnRepresentation#MULTIPLICATIVE} 代表 {@code 1.105}。
 * <li>如果策略返回 {@code -33.5%}，而开仓并持有的收益率为 {@code -30.0%}，那么主动收益率为 {@code -3.5}
 * 个百分点。 {@link ReturnRepresentation#PERCENTAGE} 代表
 * {@code -3.5}，{@link ReturnRepresentation#DECIMAL} 代表 {@code -0.035}，而
 * {@link ReturnRepresentation#MULTIPLICATIVE} 代表 {@code 0.965}。
 * <li>如果策略和开仓并持有策略都返回
 * {@code 5.0%}，则当前收益率为均等。{@link ReturnRepresentation#PERCENTAGE} 和
 * {@link ReturnRepresentation#DECIMAL} 返回 {@code 0.0}，而
 * {@link ReturnRepresentation#MULTIPLICATIVE} 返回 {@code 1.0}。
 * </ul>
 *
 * <p>
 * 该分析指标将活跃返回的计算工作委托给 {@link ActiveReturnCriterion}。它与
 * {@link VersusEnterAndHoldCriterion} 有所不同，后者是将差异除以绝对进入和保持返回值来进行计算。
 *
 * @see ActiveReturnCriterion
 * @see EnterAndHoldCriterion
 * @see VersusEnterAndHoldCriterion
 * @since 0.22.7
 */
public class ActiveReturnVersusEnterAndHoldCriterion extends AbstractAnalysisCriterion {

    private final ActiveReturnCriterion activeReturnCriterion;
    private final ReturnRepresentation returnRepresentation;

    /**
     * 采用买入并持有的策略，买入金额为 {@code 1}，预期收益为 {@link ReturnRepresentation#DECIMAL}。
     *
     * @param criterion 用于与开仓并持有策略比较的收益率分析指标
     * @throws IllegalArgumentException 当 {@code criterion} 未提供
     *                                  {@link ReturnRepresentation}、未实现
     *                                  {@link ReturnCriterion} 或本身就是相对收益率分析指标时抛出
     * @throws NullPointerException     如果 {@code criterion} 等于 {@code null}
     * @since 0.22.7
     */
    public ActiveReturnVersusEnterAndHoldCriterion(AnalysisCriterion criterion) {
        this(TradeType.BUY, criterion);
    }

    /**
     * 构造方法在 {@code 1} 和 {@link ReturnRepresentation#DECIMAL} 的持仓量下产生收益。
     *
     * @param tradeType 基准策略开仓时使用的 {@link TradeType}
     * @param criterion 用于与开仓并持有策略比较的收益率分析指标
     * @throws IllegalArgumentException 当 {@code criterion} 未提供
     *                                  {@link ReturnRepresentation}、未实现
     *                                  {@link ReturnCriterion} 或本身就是相对收益率分析指标时抛出
     * @throws NullPointerException     如果 {@code tradeType} 或 {@code criterion} 等于
     *                                  {@code null}
     * @since 0.22.7
     */
    public ActiveReturnVersusEnterAndHoldCriterion(TradeType tradeType, AnalysisCriterion criterion) {
        this(tradeType, criterion, BigDecimal.ONE);
    }

    /**
     * {@link ReturnRepresentation#DECIMAL} 输出的构造方法。
     *
     * @param tradeType 基准策略开仓时使用的 {@link TradeType}
     * @param criterion 用于与开仓并持有策略比较的收益率分析指标
     * @param amount    用于基准持仓的金额
     * @throws IllegalArgumentException 当 {@code criterion} 未提供
     *                                  {@link ReturnRepresentation}、未实现
     *                                  {@link ReturnCriterion} 或本身就是相对收益率分析指标时抛出
     * @throws NullPointerException     如果任何参数为 {@code null}
     * @since 0.22.7
     */
    public ActiveReturnVersusEnterAndHoldCriterion(TradeType tradeType, AnalysisCriterion criterion,
            BigDecimal amount) {
        this(tradeType, criterion, amount, ReturnRepresentation.DECIMAL);
    }

    /**
     * 具有明确输出表示的构造方法。
     *
     * @param tradeType            基准策略开仓时使用的 {@link TradeType}
     * @param criterion            用于与开仓并持有策略比较的收益率分析指标
     * @param amount               用于基准持仓的金额
     * @param returnRepresentation 主动收益率的输出表示方式
     * @throws IllegalArgumentException 当 {@code criterion} 未提供
     *                                  {@link ReturnRepresentation}、未实现
     *                                  {@link ReturnCriterion} 或本身就是相对收益率分析指标时抛出
     * @throws NullPointerException     如果任何参数为 {@code null}
     * @since 0.22.7
     */
    public ActiveReturnVersusEnterAndHoldCriterion(TradeType tradeType, AnalysisCriterion criterion, BigDecimal amount,
            ReturnRepresentation returnRepresentation) {
        Objects.requireNonNull(tradeType, "tradeType");
        Objects.requireNonNull(criterion, "criterion");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(returnRepresentation, "returnRepresentation");

        EnterAndHoldCriterion enterAndHoldCriterion = new EnterAndHoldCriterion(tradeType, criterion, amount);
        this.activeReturnCriterion = new ActiveReturnCriterion(criterion, enterAndHoldCriterion, returnRepresentation);
        this.returnRepresentation = returnRepresentation;
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        if (series.isEmpty()) {
            return returnRepresentation.toRepresentationFromRateOfReturn(series.numFactory().zero());
        }
        return activeReturnCriterion.calculate(series, position);
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        if (series.isEmpty()) {
            return returnRepresentation.toRepresentationFromRateOfReturn(series.numFactory().zero());
        }
        return activeReturnCriterion.calculate(series, tradingRecord);
    }

    @Override
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        return activeReturnCriterion.getReturnRepresentation();
    }

    /** 主动收益率越高越好。 */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return activeReturnCriterion.betterThan(criterionValue1, criterionValue2);
    }
}
