/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.BarSeries;

/**
 * 熊市中阳线 K 线图形态指标
 *
 * <p>
 * 当指数 {@code i} 的 K 线图其实体严格大于其前一个 {@code averagePeriod}K 线图平均实体的 1.0 倍时，且 K
 * 线图的上下影线长度均不超过该前一个窗口（包括该窗口）内相同窗口的平均高低范围的 0.1 倍时，该 K 线图即为熊势 K 线图（开盘价&gt; 收盘价）：
 *
 * <pre>
 * body_i &gt; 1.0 * average(body[i-averagePeriod] ... body[i-1])
 * upperShadow_i &lt;= 0.1 * average(range[i-averagePeriod] ... range[i-1])
 * lowerShadow_i &lt;= 0.1 * average(range[i-averagePeriod] ... range[i-1])
 * open_i &gt; close_i
 * </pre>
 *
 * 该指标仅评估 K 线图的几何形态；它并不评估趋势或方向背景。熊旗通常被视为强烈下跌趋势的标志，但能否预测后续走势则取决于使用该指标的上下文。
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/m/marubozo.asp">https://www.investopedia.com/terms/m/marubozo.asp</a>
 * @since 0.19
 */
public class BearishMarubozuIndicator extends AbstractMarubozuIndicator {

    /**
     * 创建一个熊势的 Marubozu 指标，默认阈值为：5 根 K
     * 线周期的实体和范围窗口，实体长度严格大于前一个平均实体长度，且影线不超过前一个平均范围长度的 10%。
     *
     * @param series K 线序列
     * @since 0.19
     */
    public BearishMarubozuIndicator(final BarSeries series) {
        super(series);
    }

    /**
     * 创建了一个具有自定义平均期的熊势图指标。
     *
     * @param series        K 线序列
     * @param averagePeriod 前段 K 线的数量会被平均计入主体部分，并作为范围基线
     * @since 0.24.2
     */
    public BearishMarubozuIndicator(final BarSeries series, final int averagePeriod) {
        super(series, averagePeriod);
    }

    /**
     * 创建一个熊势的 Marubozu 指标，该指标具有自定义的体型和体型相对影线的阈值。此兼容性重载要求体型必须严格超过
     * {@code bodyToAverageBodyRatio} 倍的前一平均体型，且每个影线的长度不得超过其对应的影线与体型的比例乘以当前体型。
     *
     * @param series                 K 线序列
     * @param averagePeriod          前一根 K 线的数量被平均到主体基线中
     * @param bodyToAverageBodyRatio 严格超过的体到体比；必须有限且为正
     * @param upperShadowToBodyRatio 包含性的上影与体積比例；必须是有限且非负的。
     * @param lowerShadowToBodyRatio 包含性的下影与体積比例；必须是有限且非负的。
     * @throws IllegalArgumentException 如果平均周期或阈值在其有效范围内
     * @since 0.19
     */
    public BearishMarubozuIndicator(final BarSeries series, final int averagePeriod,
            final double bodyToAverageBodyRatio, final double upperShadowToBodyRatio,
            final double lowerShadowToBodyRatio) {
        super(series, averagePeriod, bodyToAverageBodyRatio, upperShadowToBodyRatio, lowerShadowToBodyRatio);
    }

    @Override
    protected boolean isBullish() {
        return false;
    }
}
