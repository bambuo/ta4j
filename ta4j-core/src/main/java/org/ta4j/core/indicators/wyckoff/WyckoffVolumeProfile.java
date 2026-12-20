/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

import static org.ta4j.core.num.NaN.NaN;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.num.Num;

/**
 * 提供相对成交量数据，以支持 Wyckoff 事件检测。
 *
 * <p>
 * 这是由 {@link WyckoffPhaseIndicator} 以及更高级别的进入点 {@link WyckoffCycleFacade} 和
 * {@link WyckoffCycleAnalysisRunner} 所使用的较低级别的构建模块。
 *
 * @since 0.22.3
 */
public final class WyckoffVolumeProfile {

    private final SMAIndicator shortSma;
    private final SMAIndicator longSma;
    private final VolumeIndicator volumeIndicator;
    private final Num climaxThreshold;
    private final Num dryUpThreshold;

    /**
     * 创建一份对比短期和长期成交量平均值的报告。
     *
     * @param series          要分析的 K 线序列
     * @param shortWindow     快速移动平均窗口的大小
     * @param longWindow      慢速移动平均窗口的大小
     * @param climaxThreshold 超过该比例的数据量被视为高潮期
     * @param dryUpThreshold  将低于此比例的成交量视为正在减少
     * @since 0.22.3
     */
    public WyckoffVolumeProfile(BarSeries series, int shortWindow, int longWindow, Num climaxThreshold,
            Num dryUpThreshold) {
        if (shortWindow < 1) {
            throw new IllegalArgumentException("shortWindow must be greater than 0");
        }
        if (longWindow < shortWindow) {
            throw new IllegalArgumentException("longWindow must be greater than or equal to shortWindow");
        }
        this.volumeIndicator = new VolumeIndicator(series);
        this.shortSma = new SMAIndicator(volumeIndicator, shortWindow);
        this.longSma = new SMAIndicator(volumeIndicator, longWindow);
        this.climaxThreshold = Objects.requireNonNull(climaxThreshold, "climaxThreshold");
        this.dryUpThreshold = Objects.requireNonNull(dryUpThreshold, "dryUpThreshold");
        if (!Num.isFinite(this.climaxThreshold) || !Num.isFinite(this.dryUpThreshold)) {
            throw new IllegalArgumentException("Volume thresholds must be valid numbers");
        }
    }

    /**
     * 返回相对成交量状态的快照。
     *
     * @param index K 线索引
     * @return 捕捉当前相对成交量状况的快照。
     * @since 0.22.3
     */
    public VolumeSnapshot snapshot(int index) {
        final Num rawVolume = volumeIndicator.getValue(index);
        if (!Num.isFinite(rawVolume)) {
            return VolumeSnapshot.empty();
        }
        final Num shortAverage = shortSma.getValue(index);
        final Num longAverage = longSma.getValue(index);
        if (!Num.isFinite(shortAverage) || !Num.isFinite(longAverage) || longAverage.isZero()) {
            return new VolumeSnapshot(rawVolume, NaN, false, false);
        }
        final Num ratio = shortAverage.dividedBy(longAverage);
        final boolean climax = Num.isFinite(ratio) && ratio.isGreaterThan(climaxThreshold);
        final boolean dryUp = Num.isFinite(ratio) && ratio.isLessThan(dryUpThreshold);
        return new VolumeSnapshot(rawVolume, ratio, climax, dryUp);
    }

    /**
     * 当前成交量模式的不可变视图。
     *
     * @param volume         {@code index} 处的原始成交量
     * @param relativeVolume 短期均值与长期均值之比
     * @param climax         判断该比率是否表明成交量达到顶峰。
     * @param dryUp          比率是否表示成交量减少
     * @since 0.22.3
     */
    public record VolumeSnapshot(Num volume, Num relativeVolume, boolean climax, boolean dryUp) {

        /**
         * 实现为空。
         */
        private static VolumeSnapshot empty() {
            return new VolumeSnapshot(NaN, NaN, false, false);
        }
    }

}
