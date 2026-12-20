/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.BarSeries;

/**
 * 牛市中阳线 K 线图形态指标
 *
 * <p>
 * 当索引为 {@code i} 的 K 线其实体严格大于其前一个 {@code averagePeriod}K 线平均实体的 1.0 倍时，且 K
 * 线的上影线和下影线分别不超过该前一个窗口（包括该窗口）内相同 K 线平均高低的 0.1 倍时，该 K 线为看涨的 Marubozu 形态。此时，K
 * 线的收盘价应高于开盘价，即&gt;。
 *
 * <pre>
 * body_i &gt; 1.0 * average(body[i-averagePeriod] ... body[i-1])
 * upperShadow_i &lt;= 0.1 * average(range[i-averagePeriod] ... range[i-1])
 * lowerShadow_i &lt;= 0.1 * average(range[i-averagePeriod] ... range[i-1])
 * close_i &gt; open_i
 * </pre>
 *
 * 该指标仅评估 K
 * 线图的几何形态；它并不评估趋势或方向的相关信息。看涨的阴阳线传统上被解释为强劲上涨势头的标志，但能否预测后续走势则取决于使用该指标的上下文环境。
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/m/marubozo.asp">https://www.investopedia.com/terms/m/marubozo.asp</a>
 * @since 0.19
 */
public class BullishMarubozuIndicator extends AbstractMarubozuIndicator {

    /**
     * 创建一个看涨的阴阳线指标，默认阈值为：5 根 K 线周期的实体和范围窗口，实体长度严格大于前一个平均实体长度，且影线不超过前一个平均范围长度的 10%。
     *
     * @param series K 线序列
     * @since 0.19
     */
    public BullishMarubozuIndicator(final BarSeries series) {
        super(series);
    }

    /**
     * 创建一个看涨的阴阳线指标，具有自定义的平均周期。
     *
     * @param series        K 线序列
     * @param averagePeriod 前段 K 线的数量会被平均计入主体部分，并作为范围基线
     * @since 0.24.2
     */
    public BullishMarubozuIndicator(final BarSeries series, final int averagePeriod) {
        super(series, averagePeriod);
    }

    /**
     * 创建一个看涨的阴阳线指标，具有自定义的实体和实体相对影线的阈值。此兼容性重载要求实体必须严格超过
     * {@code bodyToAverageBodyRatio} 倍的前一平均实体，并且每个影线的长度不得超过其对应的影线与实体的比例乘以当前实体。
     *
     * @param series                 K 线序列
     * @param averagePeriod          前一根 K 线的数量被平均到主体基线中
     * @param bodyToAverageBodyRatio 严格超过的体到体比；必须有限且为正
     * @param upperShadowToBodyRatio 包含性的上影与体積比例；必须是有限且非负的。
     * @param lowerShadowToBodyRatio 包含性的下影与体積比例；必须是有限且非负的。
     * @throws IllegalArgumentException 如果平均周期或阈值在其有效范围内
     * @since 0.19
     */
    public BullishMarubozuIndicator(final BarSeries series, final int averagePeriod,
            final double bodyToAverageBodyRatio, final double upperShadowToBodyRatio,
            final double lowerShadowToBodyRatio) {
        super(series, averagePeriod, bodyToAverageBodyRatio, upperShadowToBodyRatio, lowerShadowToBodyRatio);
    }

    @Override
    protected boolean isBullish() {
        return true;
    }
}
