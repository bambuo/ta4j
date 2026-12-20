/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;

/**
 * 启明星形态指标。
 *
 * <p>
 * 在 {@code index} 处检查 {@code index - 2}（第一根）、{@code index - 1}（星线）和
 * {@code index}（第三根）这三根 K 线是否构成启明星形态：
 *
 * <pre>
 * 第一根为长实体阴线：
 *     body(first) &gt; priorAverageBody(first)
 * 星线实体较短，且向下跳空，实体上沿严格低于第一根的实体下沿：
 *     body(star) &lt; 0.5 * priorAverageBody(star)
 *     bodyTop(star) &lt; bodyBottom(first)
 * 第三根为长实体阳线，收盘价深入第一根的实体，
 * 达到阈值即满足条件：
 *     body(third) &gt; priorAverageBody(third)
 *     close(third) &gt;= bodyBottom(first) + penetration * body(first)
 * </pre>
 *
 * <p>
 * {@code body} 是收盘价与开盘价之差的绝对值。{@code bodyTop} 和 {@code bodyBottom}
 * 分别取开盘价与收盘价中的较大值和较小值。实体阈值使用此前 {@code averagePeriod} 根 K
 * 线的共享自适应基准计算。长实体、短实体和实体跳空均采用严格比较。穿透条件包含边界，收盘价恰好达到穿透价位也满足条件。
 *
 * <p>
 * 默认构造方法使用 5 根 K 线计算基准（{@code averagePeriod} = 5），穿透比例 {@code penetration} 为
 * 0.5。
 *
 * <p>
 * 经过 {@code averagePeriod + 2} 根 K 线后指标才稳定。此前，或保留的历史数据不包含第一根 K 线时，返回
 * {@code false}。
 *
 * <p>
 * 传统上，出现在下跌趋势之后时被视为看涨反转信号。 本指标不判断前期趋势或其他方向条件，调用方须显式组合相应规则才能判断反转背景。
 *
 * @see <a href="https://www.investopedia.com/terms/m/morningstar.asp">
 *      https://www.investopedia.com/terms/m/morningstar.asp</a>
 * @since 0.22.2
 */
public class MorningStarIndicator extends CandlePatternIndicator {

    /** 第三根收盘价需要穿入第一根实体的默认比例。 */
    private static final double DEFAULT_PENETRATION = 0.5;

    private final int averagePeriod;
    private final double penetration;

    private final transient Num penetrationFactor;
    private final transient Num oneMinusPenetrationFactor;

    /**
     * 使用默认平均周期和穿透度的构造方法。
     *
     * @param series K 线序列
     */
    public MorningStarIndicator(final BarSeries series) {
        super(CandleThresholdSupport.validateSeriesAndAveragePeriodAndPenetration(series,
                CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD, DEFAULT_PENETRATION),
                CandleThresholdSupport.forSeries(series, CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD));
        this.averagePeriod = CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD;
        this.penetration = DEFAULT_PENETRATION;
        this.penetrationFactor = getBarSeries().numFactory().numOf(penetration);
        this.oneMinusPenetrationFactor = getBarSeries().numFactory().one().minus(penetrationFactor);
    }

    @Override
    int latestBaselineIndex(final int index) {
        return index - 2;
    }

    /**
     * 具有自定义平均周期和穿透性的构造方法。
     *
     * @param series        K 线序列
     * @param averagePeriod 之前 K 线的数量平均到每个实体的基线中
     * @param penetration   第一波上涨走势中，第三收盘点必须穿透该波上涨走势的一定比例。
     * @throws IllegalArgumentException 如果 {@code averagePeriod} 低于 1 或高于
     *                                  {@link CandleThresholdSupport#MAX_AVERAGE_PERIOD}，或者
     *                                  {@code penetration} 不是有限的，不是正的，或者超过 1
     * @since 0.24.2
     */
    public MorningStarIndicator(final BarSeries series, final int averagePeriod, final double penetration) {
        super(CandleThresholdSupport.validateSeriesAndAveragePeriodAndPenetration(series, averagePeriod, penetration),
                CandleThresholdSupport.forSeries(series, averagePeriod));
        this.averagePeriod = averagePeriod;
        this.penetration = penetration;
        this.penetrationFactor = getBarSeries().numFactory().numOf(penetration);
        this.oneMinusPenetrationFactor = getBarSeries().numFactory().one().minus(penetrationFactor);
    }

    @Override
    protected Boolean calculate(int index) {
        BarSeries series = getBarSeries();
        if (index < getCountOfUnstableBars() || index - 2 < series.getBeginIndex()) {
            return false;
        }
        Bar firstBar = series.getBar(index - 2);
        Bar starBar = series.getBar(index - 1);
        Bar thirdBar = series.getBar(index);
        Num firstBodyBottom = bodyBottom(firstBar);
        Num firstBodyTop = bodyTop(firstBar);
        Num penetrationLevel = CandleThresholdSupport.weightedPoint(firstBodyTop, penetrationFactor, firstBodyBottom,
                oneMinusPenetrationFactor);
        Num thirdClose = thirdBar.getClosePrice();
        // 在严格的间隙和包含性穿透边界处，带符号的零被规范化：DoubleNum 订单在 -0.0 以下，而 +0.0
        // 以上。因此，两个数值上相等的零端点绝不能形成间隙，并且必须满足包含性穿透水平。
        return firstBar.isBearish() && thresholds.isLongBody(index - 2) && thresholds.isShortBody(index - 1)
                && !(bodyTop(starBar).isZero() && firstBodyBottom.isZero())
                && bodyTop(starBar).isLessThan(firstBodyBottom) && thirdBar.isBullish()
                && Num.isFinite(thirdBar.getOpenPrice()) && Num.isFinite(thirdClose) && thresholds.isLongBody(index)
                && (thirdClose.isGreaterThanOrEqual(penetrationLevel)
                        || (thirdClose.isZero() && penetrationLevel.isZero()));
    }

    @Override
    public int getCountOfUnstableBars() {
        return averagePeriod + 2;
    }

    /**
     * @param bar K 线
     * @return 开盘价与收盘价中的较低者
     */
    private static Num bodyBottom(Bar bar) {
        return bar.getOpenPrice().min(bar.getClosePrice());
    }

    /**
     * @param bar K 线
     * @return 开盘价与收盘价中的较高者
     */
    private static Num bodyTop(Bar bar) {
        return bar.getOpenPrice().max(bar.getClosePrice());
    }
}
