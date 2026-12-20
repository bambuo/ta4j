/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.commissions;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.AbstractAnalysisCriterion;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.ReturnRepresentationPolicy;
import org.ta4j.core.criteria.pnl.GrossProfitLossCriterion;
import org.ta4j.core.num.Num;

/**
 * 衡量佣金如何减少毛利润的分析指标，以配置的 {@link ReturnRepresentation} 格式呈现。
 *
 * <p>
 * 该指标以毛利润或毛损失的百分比来表示佣金的影响。这有助于用户了解交易成本对策略表现的实际影响。
 *
 * <p>
 * <b>收益率表示方式：</b> 此分析指标默认采用
 * {@link ReturnRepresentation#DECIMAL}（比率通常表示为小数形式），但您可以通过构造方法进行覆盖。计算得出的比率（代表百分比影响）会被转换为配置的表示格式。
 *
 * <p>
 * <b>使用示例：</b>
 *
 * <pre>{@code
 * // 默认使用 DECIMAL 表示形式
 * var commissionImpact = new CommissionsImpactPercentageCriterion();
 * // 结果：0.05 意味着佣金使毛利润减少了 5%
 *
 * // PERCENTAGE 表示形式
 * var commissionImpactPercentage = new CommissionsImpactPercentageCriterion(ReturnRepresentation.PERCENTAGE);
 * // 结果：5.0 表示佣金使毛利润减少了 5%
 *
 * // 乘法表示法
 * var commissionImpactMultiplicative = new CommissionsImpactPercentageCriterion(ReturnRepresentation.MULTIPLICATIVE);
 * // 结果为 1.05，表示佣金使毛利润减少 5%（1 + 0.05 = 1.05）
 * }</pre>
 *
 * <p>
 * <b>比例格式示例：</b> 0.05 的比例（5%的佣金影响）可以表示为：
 * <ul>
 * <li><b>DECIMAL</b>: 0.05 (5%的影响)
 * <li><b>PERCENTAGE</b>：5.0（5%的影响）
 * <li><b>MULTIPLICATIVE</b>: 1.05 (1 + 0.05 = 1.05)
 * </ul>
 *
 * @see ReturnRepresentation
 * @see ReturnRepresentationPolicy
 * @since 0.19
 */
public final class CommissionsImpactPercentageCriterion extends AbstractAnalysisCriterion {

    private final ReturnRepresentation returnRepresentation;

    /**
     * 默认使用 {@link ReturnRepresentation#DECIMAL} 作为构造方法（百分比通常表示为小数形式）。
     * <p>
     * 比率输出将以十进制格式呈现（例如，0.05 表示 5%的佣金影响）。使用其他构造方法可以指定不同的表示形式。
     */
    public CommissionsImpactPercentageCriterion() {
        this(ReturnRepresentation.DECIMAL);
    }

    /**
     * 使用指定的收益率表示方式构造实例。
     * <p>
     * 使用此构造方法来指定比率输出的格式。该比率表示佣金对总利润的影响百分比。有关比率以不同格式表示的示例，请参阅类的 javadoc 文档。
     *
     * @param returnRepresentation 用于输出比率的收益率表示方式（例如，{@link ReturnRepresentation#DECIMAL}、{@link ReturnRepresentation#PERCENTAGE}、{@link ReturnRepresentation#MULTIPLICATIVE}）
     */
    public CommissionsImpactPercentageCriterion(ReturnRepresentation returnRepresentation) {
        this.returnRepresentation = returnRepresentation;
    }

    private static final GrossProfitLossCriterion GROSS_PROFIT_LOSS_CRITERION = new GrossProfitLossCriterion();
    private static final CommissionsCriterion COMMISSION_CRITERION = new CommissionsCriterion();

    /**
     * 该计算用于确定单个持仓的佣金百分比影响。
     *
     * @param s 用于数字生成的 K 线序列
     * @param p 评估后的持仓
     * @return 当没有毛利润时，佣金占毛利润的比例为零
     */
    @Override
    public Num calculate(BarSeries s, Position p) {
        var numFactory = s.numFactory();
        var zero = numFactory.zero();
        var entry = p.getEntry();
        if (entry == null) {
            return zero;
        }
        var gross = p.getGrossProfit().abs();
        var comm = zero;
        var model = entry.getCostModel();
        var transactionCost = model.calculate(p);
        if (transactionCost != null) {
            comm = transactionCost.abs();
        }
        if (gross.isZero()) {
            return zero;
        }
        // 计算作为收益率比率的比率（以 0 为基础）
        var ratio = comm.dividedBy(gross);
        // 将比例转换为配置的表示形式。
        return returnRepresentation.toRepresentationFromRateOfReturn(ratio);
    }

    /**
     * 计算交易记录中所有持仓的佣金百分比影响。
     *
     * @param s 用于数字生成的 K 线序列
     * @param r 包含待评估持仓信息的交易记录
     * @return 在配置的收益表示格式中，佣金比例相对于记录的总利润，或者在没有总利润的情况下为零。
     */
    @Override
    public Num calculate(BarSeries s, TradingRecord r) {
        var gross = GROSS_PROFIT_LOSS_CRITERION.calculate(s, r).abs();
        var comm = COMMISSION_CRITERION.calculate(s, r).abs();
        var numFactory = s.numFactory();
        if (gross.isZero()) {
            return numFactory.zero();
        }
        // 计算作为收益率比率的比率（以 0 为基础）
        var ratio = comm.dividedBy(gross);
        // 将比例转换为配置的表示形式。
        return returnRepresentation.toRepresentationFromRateOfReturn(ratio);
    }

    @Override
    public java.util.Optional<ReturnRepresentation> getReturnRepresentation() {
        return java.util.Optional.of(returnRepresentation);
    }

    /**
     * 表示第一个百分比是否优于第二个百分比。
     *
     * @param a 需要比较的第一个值
     * @param b 需要比较的第二个值
     * @return 当第一个数值较低时，设置为 {@code true}
     * @since 0.19
     */
    @Override
    public boolean betterThan(Num a, Num b) {
        return a.isLessThan(b);
    }

}
