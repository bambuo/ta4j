/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.criteria.AbstractAnalysisCriterion;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.ReturnRepresentationPolicy;
import org.ta4j.core.num.Num;

/**
 * 利润/损失比率分析指标的基准类别
 * <p>
 * 计算平均利润与平均损失的比率，结果以配置的 {@link ReturnRepresentation}
 * 格式呈现。这一比率反映了每单位损失所实现的利润，是评估策略质量的关键指标。
 *
 * <p>
 * <b>收益率表示方式：</b> 此分析指标默认采用
 * {@link ReturnRepresentation#DECIMAL}（比率通常表示为小数形式），但您可以通过构造方法进行覆盖。计算出的比率将被转换为所配置的表示格式。
 *
 * <p>
 * <b>使用示例：</b>
 *
 * <pre>{@code
 * // 默认十进制表示形式（由 GrossProfitLossRatioCriterion、NetProfitLossRatioCriterion 使用）
 * var profitLossRatio = new GrossProfitLossRatioCriterion();
 * // 结果：2.0 表示平均利润是平均损失的 2 倍。
 *
 * // PERCENTAGE 表示形式
 * var profitLossRatioPercentage = new GrossProfitLossRatioCriterion(ReturnRepresentation.PERCENTAGE);
 * // 结果：100.0 表示平均利润比平均损失高出 100%（即 2 倍）。
 *
 * // 乘法表示法
 * var profitLossRatioMultiplicative = new GrossProfitLossRatioCriterion(ReturnRepresentation.MULTIPLICATIVE);
 * // 结果为 3.0，表示平均盈利比平均亏损高 200%（1 + 2.0 = 3.0）
 * }</pre>
 *
 * <p>
 * <b>比例格式示例：</b> 2.0 的比例（收益是损失的 2 倍）可以表示为：
 * <ul>
 * <li><b>DECIMAL</b>: 2.0（收益是损失的 2 倍）
 * <li><b>PERCENTAGE</b>: 100.0（盈利比亏损好 100%，即(2.0 - 1) * 100）
 * <li><b>MULTIPLICATIVE</b>: 3.0（1 + 2.0 = 3.0，意味着收益比损失高出 200%）
 * </ul>
 *
 * <p>
 * <b>特殊案例：</b>
 * <ul>
 * <li>如果没有亏损（averageLoss = 0），该比率将被设定为 1.0（中性，即收益等于损失）。
 * <li>如果没有利润（averageProfit = 0），则比例为 0.0
 * </ul>
 *
 * @see ReturnRepresentation
 * @see ReturnRepresentationPolicy
 * @see org.ta4j.core.criteria.pnl.GrossProfitLossRatioCriterion
 * @see org.ta4j.core.criteria.pnl.NetProfitLossRatioCriterion
 */
public abstract class AbstractProfitLossRatioCriterion extends AbstractAnalysisCriterion {

    private final AnalysisCriterion averageProfitCriterion;
    private final AnalysisCriterion averageLossCriterion;
    private final ReturnRepresentation returnRepresentation;

    /**
     * 默认使用 {@link ReturnRepresentation#DECIMAL} 作为构造方法（比例通常表示为小数形式）。
     * <p>
     * 比率输出将以十进制格式呈现（例如，2.0 表示收益是损失的 2 倍）。使用其他构造方法可以指定不同的表示形式。
     *
     * @param averageProfitCriterion 平均利润的分析指标
     * @param averageLossCriterion   平均损失的分析指标
     */
    protected AbstractProfitLossRatioCriterion(AnalysisCriterion averageProfitCriterion,
            AnalysisCriterion averageLossCriterion) {
        this(averageProfitCriterion, averageLossCriterion, ReturnRepresentation.DECIMAL);
    }

    /**
     * 使用指定的收益率表示方式构造实例。
     * <p>
     * 使用此构造方法来指定比率输出的格式。比率表示每单位损失所实现的利润。有关比率以不同格式表示的示例，请参阅类的 javadoc。
     *
     * @param averageProfitCriterion 平均利润的分析指标
     * @param averageLossCriterion   平均损失的分析指标
     * @param returnRepresentation   用于输出比率的收益率表示方式（例如，{@link ReturnRepresentation#DECIMAL}、{@link ReturnRepresentation#PERCENTAGE}、{@link ReturnRepresentation#MULTIPLICATIVE}）
     */
    protected AbstractProfitLossRatioCriterion(AnalysisCriterion averageProfitCriterion,
            AnalysisCriterion averageLossCriterion, ReturnRepresentation returnRepresentation) {
        this.averageProfitCriterion = averageProfitCriterion;
        this.averageLossCriterion = averageLossCriterion;
        this.returnRepresentation = returnRepresentation;
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        var averageProfit = averageProfitCriterion.calculate(series, position);
        var averageLoss = averageLossCriterion.calculate(series, position);
        return calculateRatio(series, averageProfit, averageLoss);
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        var averageProfit = averageProfitCriterion.calculate(series, tradingRecord);
        var averageLoss = averageLossCriterion.calculate(series, tradingRecord);
        return calculateRatio(series, averageProfit, averageLoss);
    }

    private Num calculateRatio(BarSeries series, Num averageProfit, Num averageLoss) {
        var numFactory = series.numFactory();
        if (averageProfit.isZero()) {
            return numFactory.zero();
        }
        // 计算原始比例（例如，2.0 表示收益是损失的 2 倍）。处理除以零的情况：如果 averageLoss 为零，则比例实际上为无穷大，但我们将其限制在
        // 1.0 以内，以表示“中性”（收益等于损失）。
        Num rawRatio;
        if (averageLoss.isZero()) {
            rawRatio = numFactory.one(); // 无损失时采用中立比例
        } else {
            rawRatio = averageProfit.dividedBy(averageLoss).abs();
        }

        // 在盈利/亏损比率中，我们将其视为一个纯粹的比率。2.0 的比率意味着盈利是亏损的 2 倍，可以表示为：
        // - DECIMAL: 2.0（收益是损失的 2 倍）
        // - 百分比：100.0（收益比损失好 100%，即(2.0 - 1) * 100)
        // - 乘法：3.0（1 + 2.0 = 3.0，意味着利润比之前高出 200%）
        // （亏损）
        if (returnRepresentation == ReturnRepresentation.DECIMAL) {
            return rawRatio;
        }
        if (returnRepresentation == ReturnRepresentation.MULTIPLICATIVE) {
            // 对于乘法操作，返回 1 + rawRatio，以表示乘法因子。比率 2.0 相当于 3.0（1 + 2.0），这意味着利润增加了 200%
            var one = numFactory.one();
            return rawRatio.plus(one);
        }
        // 对于百分比，将（比率 - 1）转换为收益率。这代表了利润比损失好多少。
        var one = numFactory.one();
        var excess = rawRatio.minus(one);
        return returnRepresentation.toRepresentationFromRateOfReturn(excess);
    }

    @Override
    public java.util.Optional<ReturnRepresentation> getReturnRepresentation() {
        return java.util.Optional.of(returnRepresentation);
    }

    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }
}
