/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.lppl;

import static org.ta4j.core.num.NaN.NaN;

import java.util.Objects;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * LPPLS 在 {@code [0, 1]} 中的临界时间邻近性：
 * 在那些适合请求的气泡方向的窗口上，{@code 1 - clip(median((tc - t2) / dt), 0, 1)} 的值会超过其他值。
 *
 * <p>
 * 位于 {@code 1} 附近的值表示符合条件的拟合结果将奇点定位在当前 K 线或之后的位置。{@code tc}
 * 的识别效果不佳，因此仅将其作为近似特征使用，切勿将其作为日期。没有符合条件的拟合结果、预热 K 线以及无效价格窗口的 K 线将返回
 * {@link org.ta4j.core.num.NaN#NaN}。
 *
 * <p>
 * 构建 {@link LPPLSConfidenceScanIndicator} 一次，并传递给每个视图，以确保每根 K 线只被校准一次。
 *
 * @since 0.30.2
 */
public final class LPPLSCriticalTimeProximityIndicator extends CachedIndicator<Num> {

    private final LPPLSConfidenceScanIndicator scanIndicator;
    private final LPPLSBubble bubble;

    /**
     * @param scanIndicator 共享的多窗口扫描
     * @param bubble        泡沫趋势
     * @since 0.30.2
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "The scan is shared on purpose so every view "
            + "reads one cached calibration per bar")
    public LPPLSCriticalTimeProximityIndicator(LPPLSConfidenceScanIndicator scanIndicator, LPPLSBubble bubble) {
        super(Objects.requireNonNull(scanIndicator, "scanIndicator"));
        this.scanIndicator = scanIndicator;
        this.bubble = Objects.requireNonNull(bubble, "bubble");
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        LPPLSConfidence result = scanIndicator.getValue(index);
        double value = result.criticalTimeProximity(bubble);
        return Double.isFinite(value) ? getBarSeries().numFactory().numOf(value) : NaN;
    }

    /**
     * @return 共享的多窗口扫描
     * @since 0.30.2
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "Returns the shared scan so callers can reuse "
            + "its cached calibrations")
    public LPPLSConfidenceScanIndicator getScanIndicator() {
        return scanIndicator;
    }

    /**
     * @return 泡沫趋势
     * @since 0.30.2
     */
    public LPPLSBubble getBubble() {
        return bubble;
    }

    /**
     * @return 扫描中的不稳定 K 线
     * @since 0.30.2
     */
    @Override
    public int getCountOfUnstableBars() {
        return scanIndicator.getCountOfUnstableBars();
    }
}
