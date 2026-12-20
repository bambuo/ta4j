/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 计算亏损或盈利持仓的百分比，以配置的 {@link ReturnRepresentation} 格式返回。
 *
 * <ul>
 * <li>对于 {@link #positionFilter} = {@link PositionFilter#PROFIT}：
 * <code>盈利持仓数 / 持仓总数</code>
 * <li>对于 {@link #positionFilter} = {@link PositionFilter#LOSS}：
 * <code>亏损持仓数 / 持仓总数</code>
 * </ul>
 *
 * <p>
 * <b>收益率表示方式：</b> 此分析指标默认采用
 * {@link ReturnRepresentation#DECIMAL}（比率通常表示为小数形式），但您可以通过构造方法进行覆盖。计算得出的比率（代表持仓的百分比）会被转换为配置的表示格式。
 *
 * <p>
 * <b>使用示例：</b>
 *
 * <pre>{@code
 * // 默认使用 DECIMAL 表示形式
 * var winRatio = PositionsRatioCriterion.winningPositionsRatioCriterion();
 * // 结果：0.5 表示 50%的仓位是盈利的
 *
 * // PERCENTAGE 表示形式
 * var winRatioPercentage = new PositionsRatioCriterion(PositionFilter.PROFIT, ReturnRepresentation.PERCENTAGE);
 * // 结果：50.0 表示有 50% 的持仓是盈利的
 *
 * // 乘法表示法
 * var winRatioMultiplicative = new PositionsRatioCriterion(PositionFilter.PROFIT, ReturnRepresentation.MULTIPLICATIVE);
 * // 结果为 1.5，表示盈利持仓占 50%（1 + 0.5 = 1.5）
 * }</pre>
 *
 * <p>
 * <b>比率格式示例：</b> 0.5 的比率（50%的盈利仓位）可以表示为：
 * <ul>
 * <li><b>DECIMAL</b>: 0.5 (50% 的持仓)
 * <li><b>PERCENTAGE</b>: 50.0 (50% 的持仓)
 * <li><b>MULTIPLICATIVE</b>: 1.5 (1 + 0.5 = 1.5)
 * </ul>
 *
 * @see ReturnRepresentation
 * @see ReturnRepresentationPolicy
 */
public class PositionsRatioCriterion extends AbstractAnalysisCriterion {

    private final PositionFilter positionFilter;
    private final AnalysisCriterion numberOfPositionsCriterion;
    private final ReturnRepresentation returnRepresentation;

    /**
     * @return {@link PositionsRatioCriterion} 与 {@link PositionFilter#PROFIT} 和
     *         {@link ReturnRepresentationPolicy#getDefaultRepresentation() global
     *         default representation}
     */
    public static PositionsRatioCriterion winningPositionsRatioCriterion() {
        return new PositionsRatioCriterion(PositionFilter.PROFIT);
    }

    /**
     * @return {@link PositionsRatioCriterion} 与 {@link PositionFilter#LOSS} 和
     *         {@link ReturnRepresentationPolicy#getDefaultRepresentation() global
     *         default representation}
     */
    public static PositionsRatioCriterion losingPositionsRatioCriterion() {
        return new PositionsRatioCriterion(PositionFilter.LOSS);
    }

    /**
     * 默认使用 {@link ReturnRepresentation#DECIMAL} 作为构造方法（比例通常表示为小数形式）。
     * <p>
     * 比率输出将以十进制格式呈现（例如，0.5 表示 50%的仓位为盈利/亏损）。使用其他构造方法可以指定不同的表示形式。
     *
     * @param positionFilter 考虑盈利或亏损持仓
     */
    public PositionsRatioCriterion(PositionFilter positionFilter) {
        this(positionFilter, ReturnRepresentation.DECIMAL);
    }

    /**
     * 使用指定的收益率表示方式构造实例。
     * <p>
     * 使用此构造方法来指定比率输出的格式。该比率表示盈利或亏损持仓的百分比。有关比率以不同格式表示的示例，请参阅类的 javadoc 文档。
     *
     * @param positionFilter       考虑盈利或亏损持仓
     * @param returnRepresentation 用于输出比率的收益率表示方式（例如，{@link ReturnRepresentation#DECIMAL}、{@link ReturnRepresentation#PERCENTAGE}、{@link ReturnRepresentation#MULTIPLICATIVE}）
     */
    public PositionsRatioCriterion(PositionFilter positionFilter, ReturnRepresentation returnRepresentation) {
        this.positionFilter = positionFilter;
        this.returnRepresentation = returnRepresentation;
        if (positionFilter == PositionFilter.PROFIT) {
            this.numberOfPositionsCriterion = new NumberOfWinningPositionsCriterion();
        } else {
            this.numberOfPositionsCriterion = new NumberOfLosingPositionsCriterion();
        }
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        Num count = numberOfPositionsCriterion.calculate(series, position);
        // 每持仓的收益率是针对单个持仓的收益率
        // 分母；对其进行转换，使位置级别和记录级别的结果与配置的表示形式一致。
        return returnRepresentation.toRepresentationFromRateOfReturn(count);
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        var numFactory = series.numFactory();
        Num numberOfPositions = numberOfPositionsCriterion.calculate(series, tradingRecord);
        // 计算作为收益率比率的比率（以 0 为基础）
        var ratio = numberOfPositions.dividedBy(numFactory.numOf(tradingRecord.getContainedPositions(series).size()));
        // 将比例转换为配置的表示形式。
        return returnRepresentation.toRepresentationFromRateOfReturn(ratio);
    }

    @Override
    public java.util.Optional<ReturnRepresentation> getReturnRepresentation() {
        return java.util.Optional.of(returnRepresentation);
    }

    /**
     * <ul>
     * <li>对于 {@link PositionFilter#PROFIT}：指标值越高越好。
     * <li>对于 {@link PositionFilter#LOSS}：指标值越低越好。
     * </ul>
     */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return positionFilter == PositionFilter.PROFIT ? criterionValue1.isGreaterThan(criterionValue2)
                : criterionValue1.isLessThan(criterionValue2);
    }
}
