/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.ichimoku;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 一目云：Senkou Span B（领先一目云）指标。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:ichimoku_cloud">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:ichimoku_cloud</a>
 */
public class IchimokuSenkouSpanBIndicator extends CachedIndicator<Num> {

    /** Ichimoku 平均线指标。 */
    private final transient IchimokuLineIndicator lineIndicator;

    /** 时间周期 */
    private final int barCount;

    /** 图表上的位移（通常为 26）。 */
    private final int offset;

    /**
     * 构造方法为 {@code barCount} = 52 且 {@code offset} = 26。
     *
     * @param series K 线序列
     */
    public IchimokuSenkouSpanBIndicator(BarSeries series) {
        this(series, 52, 26);
    }

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 时间周期（通常为 52 个周期）
     */
    public IchimokuSenkouSpanBIndicator(BarSeries series, int barCount) {
        this(series, barCount, 26);
    }

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 时间周期（通常为 52 个周期）
     * @param offset   图表上的位移
     */
    public IchimokuSenkouSpanBIndicator(BarSeries series, int barCount, int offset) {
        super(series);
        this.barCount = barCount;
        this.lineIndicator = new IchimokuLineIndicator(series, barCount);
        this.offset = offset;
    }

    @Override
    protected Num calculate(int index) {
        int spanIndex = index - offset + 1;
        if (spanIndex >= getBarSeries().getBeginIndex()) {
            return lineIndicator.getValue(spanIndex);
        } else {
            return NaN.NaN;
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        return lineIndicator.getCountOfUnstableBars() + offset - 1;
    }
}
