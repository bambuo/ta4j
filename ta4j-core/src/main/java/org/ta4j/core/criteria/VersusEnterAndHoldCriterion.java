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
import org.ta4j.core.num.NumFactory;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * 与“开仓并持有”分析指标相对，后者以配置的 {@link ReturnRepresentation} 格式返回。
 *
 * <p>
 * 使用以下公式来比较提供的 {@link AnalysisCriterion criterion}的值与
 * {@link EnterAndHoldCriterion} 的值：
 *
 * <pre>
 * xVersusEnterAndHold = (rate_x - rate_enterAndHold) / abs(rate_enterAndHold)
 * </pre>
 *
 * <p>
 * 该分析指标通过调用 {@link AbstractAnalysisCriterion#getReturnRepresentation()}
 * 来自动检测所提供的分析指标是否使用了 {@link ReturnRepresentation}。 对于使用
 * {@link ReturnRepresentation#MULTIPLICATIVE} 表示法的分析指标，在比较之前会先将这些值转换为比率（通过减去
 * 1），以确保所有表示法之间结果在语义上的一致性。 对于其他表示形式（十进制、百分比、对数）或不使用收益率表示方式的分析指标，数值将直接作为比率使用。
 *
 * <p>
 * <b>收益率表示方式：</b> 计算出的比率（表示该策略与“进场并持有”策略相比的优劣程度）被转换为配置的
 * {@link ReturnRepresentation} 格式。此分析指标默认采用 {@link ReturnRepresentationPolicy}
 * 中的全局默认值，但您可以通过构造方法对每个实例进行自定义。
 *
 * <p>
 * <b>使用示例：</b>
 *
 * <pre>{@code
 * // 默认表示形式（源自 ReturnRepresentationPolicy）
 * var vsBuyHold = new VersusEnterAndHoldCriterion(TradeType.BUY,
 *         new GrossReturnCriterion(ReturnRepresentation.DECIMAL));
 *
 * // 显式十进制表示法（比例数据的默认格式）
 * var vsBuyHoldDecimal = new VersusEnterAndHoldCriterion(TradeType.BUY,
 *         new GrossReturnCriterion(ReturnRepresentation.DECIMAL), BigDecimal.ONE, ReturnRepresentation.DECIMAL);
 * // 结果：0.5 表示该策略比“买入并持有”策略好 50%
 *
 * // PERCENTAGE 表示形式
 * var vsBuyHoldPercentage = new VersusEnterAndHoldCriterion(TradeType.BUY,
 *         new GrossReturnCriterion(ReturnRepresentation.PERCENTAGE), BigDecimal.ONE, ReturnRepresentation.PERCENTAGE);
 * // 结果：50.0 表示该策略比“买入并持有”策略好 50%。
 *
 * // 乘法表示法
 * var vsBuyHoldMultiplicative = new VersusEnterAndHoldCriterion(TradeType.BUY,
 *         new GrossReturnCriterion(ReturnRepresentation.MULTIPLICATIVE), BigDecimal.ONE,
 *         ReturnRepresentation.MULTIPLICATIVE);
 * // 结果为 1.5，表示策略表现好 50%（1 + 0.5 = 1.5）
 * }</pre>
 *
 * <p>
 * <b>比例格式示例：</b> 0.5 的比例（策略比“买入并持有”更优 50%）可以表示为：
 * <ul>
 * <li><b>DECIMAL</b>: 0.5（性能提升 50%）
 * <li><b>PERCENTAGE</b>: 50.0（优于 50%）
 * <li><b>MULTIPLICATIVE</b>: 1.5（1 + 0.5 = 1.5，意味着性能提升 50%）
 * <li><b>LOG</b>: ln(1.5) ≈ 0.405（对数表示）
 * </ul>
 *
 * <p>
 * <b>计算示例：</b>
 * <ul>
 * <li>十进制：策略 0.155 vs 持有策略 0.05 → (0.155 - 0.05) / 0.05 = 2.1（高出 210%）
 * <li>乘法策略：1.155 对比买入并持有 1.05 → 自动转换为比率：(0.155 - 0.05) / 0.05 = 2.1（高出
 * 210%）——语义结果相同
 * <li>绝对值：(400 美元 / 500 美元) - 1 = -0.2（比原值差 20%）
 * </ul>
 *
 * @see ReturnRepresentation
 * @see ReturnRepresentationPolicy
 */
public class VersusEnterAndHoldCriterion extends AbstractAnalysisCriterion {

    private final AnalysisCriterion criterion;
    private final EnterAndHoldCriterion enterAndHoldCriterion;
    private final ReturnRepresentation returnRepresentation;

    /**
     * 持有量为 {@code 1} 和 {@link ReturnRepresentationPolicy#getDefaultRepresentation()
     * global default representation}的建仓者。
     *
     * @param criterion 需要比较的分析指标为 {@link EnterAndHoldCriterion}
     */
    public VersusEnterAndHoldCriterion(AnalysisCriterion criterion) {
        this(TradeType.BUY, criterion);
    }

    /**
     * 持有量为 {@code 1} 和 {@link ReturnRepresentationPolicy#getDefaultRepresentation()
     * global default representation}的建仓者。
     *
     * @param tradeType 第 {@link TradeType} 个用于开仓
     * @param criterion 需要比较的分析指标为 {@link EnterAndHoldCriterion}
     */
    public VersusEnterAndHoldCriterion(TradeType tradeType, AnalysisCriterion criterion) {
        this(tradeType, criterion, BigDecimal.ONE);
    }

    /**
     * {@link ReturnRepresentationPolicy#getDefaultRepresentation() global default
     * representation}的构造者。
     *
     * @param tradeType 第 {@link TradeType} 个用于开仓
     * @param criterion 需要比较的分析指标为 {@link EnterAndHoldCriterion}
     * @param amount    用于持有开仓持仓的金额；如果 {@code null}，则使用 {@code 1}。
     * @throws NullPointerException 如果 {@code amount} 等于 {@code null}
     */
    public VersusEnterAndHoldCriterion(TradeType tradeType, AnalysisCriterion criterion, BigDecimal amount) {
        this(tradeType, criterion, amount, ReturnRepresentationPolicy.getDefaultRepresentation());
    }

    /**
     * 使用指定的收益率表示方式构造实例。
     * <p>
     * 使用此构造方法可以指定比率输出的格式。该比率表示该策略与“开仓并持有”策略相比的优劣程度。有关比率以不同格式表示的示例，请参阅该类的 javadoc
     * 文档。
     *
     * @param tradeType            第 {@link TradeType} 个用于开仓
     * @param criterion            需要比较的分析指标为 {@link EnterAndHoldCriterion}
     * @param amount               用于持有开仓持仓的金额； 如果 {@code null}，则使用 {@code 1}。
     * @param returnRepresentation 用于输出比率的收益率表示方式（例如，{@link ReturnRepresentation#DECIMAL}、{@link ReturnRepresentation#PERCENTAGE}、{@link ReturnRepresentation#MULTIPLICATIVE}）
     * @throws NullPointerException 如果 {@code amount} 或 {@code returnRepresentation}
     *                              等于 {@code null}
     */
    public VersusEnterAndHoldCriterion(TradeType tradeType, AnalysisCriterion criterion, BigDecimal amount,
            ReturnRepresentation returnRepresentation) {
        this.criterion = criterion;
        this.enterAndHoldCriterion = new EnterAndHoldCriterion(tradeType, criterion, amount);
        this.returnRepresentation = returnRepresentation;
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        var x = criterion.calculate(series, position);
        var enterAndHold = enterAndHoldCriterion.calculate(series, position);
        return calculateComparison(x, enterAndHold, series.numFactory());
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        if (series.isEmpty()) {
            return series.numFactory().one();
        }

        var x = criterion.calculate(series, tradingRecord);
        var enterAndHold = enterAndHoldCriterion.calculate(series, tradingRecord);
        return calculateComparison(x, enterAndHold, series.numFactory());
    }

    /**
     * 计算比较比率，首先将乘法值转换为比率，以确保结果在语义上的一致性。然后将该比率转换为配置的 {@link ReturnRepresentation}
     * 格式。
     *
     * @param x            策略价值
     * @param enterAndHold 开仓并持有策略的指标值
     * @param numFactory   数值工厂
     * @return 以配置的收益率表示形式呈现的比较比率
     */
    private Num calculateComparison(Num x, Num enterAndHold, NumFactory numFactory) {
        // 计算作为收益率比率的比率（以 0 为基础）
        Num ratio;

        // 检查该分析指标是否使用乘法表示法
        Optional<ReturnRepresentation> representation = getReturnRepresentation(criterion);
        if (representation.isPresent() && representation.get() == ReturnRepresentation.MULTIPLICATIVE) {
            // 在比较之前，将乘法值转换为比率。这样可以保证语义的一致性：1.155 与 1.05 的结果应与 0.155 与 0.05 的结果相同（两者都表示
            // 15.5% 与 5% 的收益率）。
            var one = numFactory.one();
            var rateX = x.minus(one);
            var rateEnterAndHold = enterAndHold.minus(one);
            var absRateEnterAndHold = rateEnterAndHold.abs();
            if (absRateEnterAndHold.isZero()) {
                // 避免除以零的情况——如果“开仓并持有”策略没有收益率，则返回 0。
                ratio = numFactory.zero();
            } else {
                ratio = rateX.minus(rateEnterAndHold).dividedBy(absRateEnterAndHold);
            }
        } else {
            // 对于非倍数型表示，使用标准公式
            var absEnterAndHold = enterAndHold.abs();
            if (absEnterAndHold.isZero()) {
                // 避免除以零的错误
                ratio = numFactory.zero();
            } else {
                var one = numFactory.one();
                if (enterAndHold.isNegative()) {
                    ratio = x.dividedBy(absEnterAndHold).plus(one);
                } else {
                    ratio = x.dividedBy(absEnterAndHold).minus(one);
                }
            }
        }

        // 将比率（即收益率）转换为配置后的表示形式
        return returnRepresentation.toRepresentationFromRateOfReturn(ratio);
    }

    /**
     * 如果适用，获取由分析指标使用的 ReturnRepresentation。
     *
     * @param criterion 用于检查的分析指标
     * @return ReturnRepresentation，或如果不适用则为空
     */
    private Optional<ReturnRepresentation> getReturnRepresentation(AnalysisCriterion criterion) {
        if (criterion instanceof AbstractAnalysisCriterion) {
            return ((AbstractAnalysisCriterion) criterion).getReturnRepresentation();
        }
        return Optional.empty();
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

    @Override
    public String toString() {
        return criterion.getClass().getSimpleName() + " vs. " + enterAndHoldCriterion.getClass().getSimpleName();
    }

}
