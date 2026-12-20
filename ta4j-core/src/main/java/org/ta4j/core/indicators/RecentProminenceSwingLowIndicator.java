/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.analysis.elliott.swing.ProminenceSwingConfig;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 该设置报告了最近一次被确认的低位波动，其具有边界的地形显著性达到了设定的阈值。
 *
 * <p>
 * 当局部最小值也必须明显低于其周围基线时，这种方法非常有用。与 ZigZag
 * 不同，它不需要从低谷开始有完整的反转距离；也与分形不同，它能够排除那些局部显著但无足轻重的噪声。
 *
 * @since 0.23.1
 */
public final class RecentProminenceSwingLowIndicator extends AbstractRecentProminenceSwingIndicator {

    /**
     * 创建一个具有 OHLC 意识的指标，{@link ProminenceSwingConfig#defaults()} 为相关编号。
     *
     * @param series 源 K 线序列
     * @since 0.23.1
     */
    public RecentProminenceSwingLowIndicator(final BarSeries series) {
        this(series, ProminenceSwingConfig.defaults());
    }

    /**
     * 创建一个具有 OHLC 信息的指标，该指标具有以 ATR 为缩放单位的显著性阈值。
     *
     * @param series 源 K 线序列
     * @param config 突出度配置
     * @since 0.23.1
     */
    public RecentProminenceSwingLowIndicator(final BarSeries series, final ProminenceSwingConfig config) {
        this(new LowPriceIndicator(series), atrProminence(series, config), config);
    }

    /**
     * 使用自定义的价格和最小显著性来源创建指标。
     *
     * @param priceIndicator    候选值和基准值
     * @param minimumProminence 价格单位中所需的最低 prominence 值
     * @param config            突出度配置
     * @since 0.23.1
     */
    public RecentProminenceSwingLowIndicator(final Indicator<Num> priceIndicator,
            final Indicator<Num> minimumProminence, final ProminenceSwingConfig config) {
        super(priceIndicator, minimumProminence, config, FractalDetectionHelper.Direction.LOW);
    }

    RecentProminenceSwingLowIndicator(final Indicator<Num> minimumProminence, final Indicator<Num> priceIndicator,
            final int lookbackBars, final int confirmationBars, final int allowedEqualBars, final int atrPeriod,
            final double minAtrProminence) {
        this(priceIndicator, minimumProminence, new ProminenceSwingConfig(lookbackBars, confirmationBars,
                allowedEqualBars, atrPeriod, minAtrProminence));
    }

    /**
     * @return 突出度配置
     * @since 0.23.1
     */
    public ProminenceSwingConfig getConfig() {
        return config();
    }
}
