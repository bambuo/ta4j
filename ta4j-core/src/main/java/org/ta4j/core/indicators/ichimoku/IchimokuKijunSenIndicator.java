/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.ichimoku;

import org.ta4j.core.BarSeries;

/**
 * 伊吉莫克云：基分线指标。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:ichimoku_cloud">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:ichimoku_cloud</a>
 */
public class IchimokuKijunSenIndicator extends IchimokuLineIndicator {

    /**
     * 构造方法，{@code barCount} = 26。
     *
     * @param series K 线序列
     */
    public IchimokuKijunSenIndicator(BarSeries series) {
        super(series, 26);
    }

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 时间周期（通常为 26）
     */
    public IchimokuKijunSenIndicator(BarSeries series, int barCount) {
        super(series, barCount);
    }

    IchimokuKijunSenIndicator copy() {
        return new IchimokuKijunSenIndicator(getBarSeries(), getBarCount());
    }
}
