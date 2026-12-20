/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

/**
 * 红三兵形态指标。
 *
 * <p>
 * 在 {@code index} 处检查 {@code index - 2}、{@code index - 1} 和 {@code index} 这三根 K
 * 线是否构成红三兵形态：
 *
 * <pre>
 * 三根 K 线均为阳线
 * 收盘价逐根严格递增：
 *     close(index - 1) &gt; close(index - 2) &amp;&amp; close(index) &gt; close(index - 1)
 * 第二根和第三根的开盘价都在前一根实体范围内（含两端）：
 *     open(index - 1) in [open(index - 2), close(index - 2)]
 *     open(index) in [open(index - 1), close(index - 1)]
 * 每根 K 线的上影线都很短（含边界）：
 *     upperShadow(k) &lt;= 0.1 * priorAverageRange(k) for k in {index - 2, index - 1, index}
 * </pre>
 *
 * <p>
 * 实体包含条件和上影线条件均包含边界。开盘价恰好位于前一根实体端点、上影线长度恰好等于自适应阈值时，均满足相应条件。收盘价则必须严格递增。上影线阈值使用此前
 * {@code averagePeriod} 根 K 线的共享自适应基准计算。
 *
 * <p>
 * 默认构造方法使用 5 根 K 线计算基准（{@code averagePeriod} = 5）。
 *
 * <p>
 * 本实现采用标准的三根 K 线形态，不要求此前出现阴线。旧版强制要求前面有一根阴线，实际采用了更严格的四根 K 线变体。当前文档和实现均采用三根 K
 * 线模型。
 *
 * <p>
 * 偏移量 0 至 2 处的三根阳线都需检查阈值，因此经过 {@code averagePeriod + 2} 根 K
 * 线后指标才稳定。此前，或保留的历史数据不包含第一根阳线时，返回 {@code false}。
 *
 * <p>
 * 传统上，出现在下跌趋势之后时被视为看涨反转信号。 本指标不判断前期趋势或其他方向条件，调用方须显式组合相应规则才能判断反转背景。
 *
 * @see <a href="http://www.investopedia.com/terms/t/three_white_soldiers.asp">
 *      http://www.investopedia.com/terms/t/three_white_soldiers.asp</a>
 */
public class ThreeWhiteSoldiersIndicator extends CandlePatternIndicator {

    /** preceding candles 的数量被平均到上影线的基线中。 */
    private final int averagePeriod;

    private final transient Indicator<Num> upperShadow;

    /**
     * 默认平均期的构造方法
     *
     * @param series K 线序列
     * @since 0.24.2
     */
    public ThreeWhiteSoldiersIndicator(BarSeries series) {
        super(CandleThresholdSupport.validateSeriesAndAveragePeriod(series,
                CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD),
                CandleThresholdSupport.forSeries(series, CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD));
        this.averagePeriod = CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD;
        this.upperShadow = thresholds.upperShadow();
    }

    @Override
    int latestBaselineIndex(final int index) {
        return index - 2;
    }

    /**
     * 具有自定义平均期的构造方法。
     *
     * @param series        K 线序列
     * @param averagePeriod 前一支 K 线的数量被平均到上影线基线中
     * @throws IllegalArgumentException 如果 {@code averagePeriod} 低于 1 或高于
     *                                  {@link CandleThresholdSupport#MAX_AVERAGE_PERIOD}
     * @since 0.24.2
     */
    public ThreeWhiteSoldiersIndicator(BarSeries series, int averagePeriod) {
        super(CandleThresholdSupport.validateSeriesAndAveragePeriod(series, averagePeriod),
                CandleThresholdSupport.forSeries(series, averagePeriod));
        this.averagePeriod = averagePeriod;
        this.upperShadow = thresholds.upperShadow();
    }

    @Override
    protected Boolean calculate(int index) {
        BarSeries series = getBarSeries();
        if (index < getCountOfUnstableBars() || index - 2 < series.getBeginIndex()) {
            return false;
        }
        Bar firstBar = series.getBar(index - 2);
        Bar secondBar = series.getBar(index - 1);
        Bar thirdBar = series.getBar(index);
        if (!Num.isFinite(firstBar.getOpenPrice()) || !Num.isFinite(firstBar.getClosePrice())
                || !Num.isFinite(secondBar.getOpenPrice()) || !Num.isFinite(secondBar.getClosePrice())
                || !Num.isFinite(thirdBar.getOpenPrice()) || !Num.isFinite(thirdBar.getClosePrice())) {
            return false;
        }
        if (!firstBar.isBullish() || !secondBar.isBullish() || !thirdBar.isBullish()) {
            return false;
        }
        // 可选的 OHLC 端点不携带上影几何信息；影线指标会在非有限保护区内引用一个空高值。
        if (firstBar.getHighPrice() == null || secondBar.getHighPrice() == null || thirdBar.getHighPrice() == null) {
            return false;
        }

        if (!Num.isFinite(upperShadow.getValue(index - 2)) || !Num.isFinite(upperShadow.getValue(index - 1))
                || !Num.isFinite(upperShadow.getValue(index))) {
            return false;
        }
        return secondBar.getClosePrice().isGreaterThan(firstBar.getClosePrice())
                && thirdBar.getClosePrice().isGreaterThan(secondBar.getClosePrice())
                && openWithinBody(secondBar, firstBar) && openWithinBody(thirdBar, secondBar)
                && thresholds.isShortShadow(index - 2, upperShadow) && thresholds.isShortShadow(index - 1, upperShadow)
                && thresholds.isShortShadow(index, upperShadow);
    }

    @Override
    public int getCountOfUnstableBars() {
        return averagePeriod + 2;
    }

    /**
     * @param bar   那个开盘价被检查的 K 线
     * @param prior 前一根 K 线的实体位于包含窗口内
     * @return 如果 {@code bar} 的开盘价在 {@code prior} 的实体范围内，包括端点；符号为零的端点被视为相等，则结果为 true
     */
    private static boolean openWithinBody(Bar bar, Bar prior) {
        Num open = bar.getOpenPrice();
        Num priorBodyBottom = prior.getOpenPrice().min(prior.getClosePrice());
        Num priorBodyTop = prior.getOpenPrice().max(prior.getClosePrice());
        // 在双端限定的范围内，带符号的零被标准化为+0.0 到-0.0。因此，两个数值上相等的零端点仍然应被视为包含关系。
        return (open.isGreaterThanOrEqual(priorBodyBottom) || (open.isZero() && priorBodyBottom.isZero()))
                && (open.isLessThanOrEqual(priorBodyTop) || (open.isZero() && priorBodyTop.isZero()));
    }
}
