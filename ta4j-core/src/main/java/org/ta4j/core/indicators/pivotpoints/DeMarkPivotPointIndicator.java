/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.pivotpoints;

import static org.ta4j.core.num.NaN.NaN;

import java.util.List;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;

/**
 * DeMark 枢轴点指标
 *
 * <p>
 * {@link java.time.Instant
 * UTC}代表时间轴上的一个时间点，通常以毫秒为单位进行测量。它不依赖于时区、星期几或月份。然而，这一规则会将 UTC 转换为
 * ZonedDateTime，以便在该时区中确定日期、星期和月份。
 *
 * @see <a href=
 *      "https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-overlays/pivot-points">
 *      https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-overlays/pivot-points</a>
 */
public class DeMarkPivotPointIndicator extends AbstractPivotPointIndicator {

    private final Num two;
    private final Num four;

    /**
     * 构造方法。
     *
     * 根据时间级别参数计算 deMark 转折点。
     *
     * @param series      在给定时间级别上，具有足够 endTime 的 K 线序列。
     * @param timeLevelId 用于枢轴点计算的相应时间级别：
     *                    <ul>
     *                    <li>1 分钟、5 分钟、10 分钟和 15
     *                    分钟图表使用前几天的高点、低点和收盘价：<b>timeLevelId</b> =
     *                    PIVOT_TIME_LEVEL_ID_DAY（即 1）</li>
     *                    <li>30- 60- 和 120 分钟图表使用上周的高点、低点和收盘价：<b>timeLevelId</b> =
     *                    PIVOT_TIME_LEVEL_ID_WEEK（= 2）</li>
     *                    <li>日常图表中的支撑位和阻力位使用上个月的 highs、lows 和
     *                    closes：<b>timeLevelId</b> = PIVOT_TIME_LEVEL_ID_MONTH（即
     *                    3）</li>
     *                    <li>周线和月线的枢轴点使用前一年的最高价、最低价和收盘价：<b>timeLevelId</b> =
     *                    PIVOT_TIME_LEVEL_ID_YEAR（= 4）</li>
     *                    <li>如果您只想使用最后一根 K 线的数据： <b>timeLevelId</b> =
     *                    PIVOT_TIME_LEVEL_ID_BARBASED (= 0)</li>
     *                    </ul>
     *                    用户必须确保有足够的先前数据，以便在第一个重要的数据条上计算出正确的转折点。例如，对于
     *                    PIVOT_TIME_LEVEL_ID_MONTH，只有在第一个完整月份之后，才会得到正确的转折点数值（以及反转情况）。
     */
    public DeMarkPivotPointIndicator(BarSeries series, TimeLevel timeLevelId) {
        super(series, timeLevelId);
        this.two = getBarSeries().numFactory().two();
        this.four = getBarSeries().numFactory().numOf(4);
    }

    DeMarkPivotPointIndicator copy() {
        return new DeMarkPivotPointIndicator(getBarSeries(), timeLevel);
    }

    @Override
    protected Num calcPivotPoint(List<Integer> barsOfPreviousPeriod) {
        if (barsOfPreviousPeriod.isEmpty())
            return NaN;
        Bar bar = getBarSeries().getBar(barsOfPreviousPeriod.get(0));
        Num open = getBarSeries().getBar(barsOfPreviousPeriod.get(barsOfPreviousPeriod.size() - 1)).getOpenPrice();
        Num close = bar.getClosePrice();
        Num high = bar.getHighPrice();
        Num low = bar.getLowPrice();

        for (int i : barsOfPreviousPeriod) {
            Bar iBar = getBarSeries().getBar(i);
            high = iBar.getHighPrice().max(high);
            low = iBar.getLowPrice().min(low);
        }

        Num x;
        if (close.isLessThan(open)) {
            x = high.plus(two.multipliedBy(low)).plus(close);
        } else if (close.isGreaterThan(open)) {
            x = two.multipliedBy(high).plus(low).plus(close);
        } else {
            x = high.plus(low).plus(two.multipliedBy(close));
        }

        return x.dividedBy(four);
    }

}
