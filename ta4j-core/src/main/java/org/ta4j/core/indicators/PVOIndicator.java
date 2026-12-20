/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.helpers.VolumeIndicator;

/**
 * 百分比成交量振荡器（PVO）指标。
 *
 * <pre>
 * ((成交量的 12 日 EMA - 成交量的 26 日 EMA) / 成交量的 26 日 EMA) x 100
 * </pre>
 *
 * @see <a href=
 *      "https://school.stockcharts.com/doku.php?id=technical_indicators:percentage_volume_oscillator_pvo">
 *      https://school.stockcharts.com/doku.php?id=technical_indicators:percentage_volume_oscillator_pvo
 *      </a>
 */
public class PVOIndicator extends PPOIndicator {

    /**
     * 使用以下默认参数构造指标：
     *
     * <ul>
     * <li>{@code shortBarCount} = 12
     * <li>{@code longBarCount} = 26
     * </ul>
     *
     * @param series K 线序列 {@link BarSeries}
     */
    public PVOIndicator(BarSeries series) {
        super(new VolumeIndicator(series));
    }

    /**
     * 使用以下默认参数构造指标：
     *
     * <ul>
     * <li>{@code shortBarCount} = 12
     * <li>{@code longBarCount} = 26
     * </ul>
     *
     * @param series         K 线序列 {@link BarSeries}。
     * @param volumeBarCount {@link VolumeIndicator} 的 K 线计数
     */
    public PVOIndicator(BarSeries series, int volumeBarCount) {
        super(new VolumeIndicator(series, volumeBarCount));
    }

    /**
     * @param series        K 线序列 {@link BarSeries}。
     * @param shortBarCount PPO 短时间周期
     * @param longBarCount  PPO 长期框架。
     */
    public PVOIndicator(BarSeries series, int shortBarCount, int longBarCount) {
        super(new VolumeIndicator(series), shortBarCount, longBarCount);
    }

    /**
     * @param series         K 线序列 {@link BarSeries}。
     * @param volumeBarCount 成交量指标 K 线计数。
     * @param shortBarCount  PPO 短时间周期
     * @param longBarCount   PPO 长期框架。
     */
    public PVOIndicator(BarSeries series, int volumeBarCount, int shortBarCount, int longBarCount) {
        super(new VolumeIndicator(series, volumeBarCount), shortBarCount, longBarCount);
    }

}
