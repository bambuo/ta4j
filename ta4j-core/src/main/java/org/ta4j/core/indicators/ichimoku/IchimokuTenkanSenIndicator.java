/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.ichimoku;

import org.ta4j.core.BarSeries;

/**
 * 一目均衡云：Tenkan-sen（转换线）指标。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:ichimoku_cloud">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:ichimoku_cloud</a>
 */
public class IchimokuTenkanSenIndicator extends IchimokuLineIndicator {

    /**
     * Constructor 的 {@code barCount} = 9。
     *
     * @param series K 线序列
     */
    public IchimokuTenkanSenIndicator(BarSeries series) {
        this(series, 9);
    }

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 时间周期（通常为 9 小时）
     */
    public IchimokuTenkanSenIndicator(BarSeries series, int barCount) {
        super(series, barCount);
    }

    IchimokuTenkanSenIndicator copy() {
        return new IchimokuTenkanSenIndicator(getBarSeries(), getBarCount());
    }
}
