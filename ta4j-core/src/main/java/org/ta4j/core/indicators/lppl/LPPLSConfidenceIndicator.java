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
 * 正或负气泡 LPPLS 置信度在 {@code [0, 1]} 中：指扫描窗口中最终位于 K 线位置，且其拟合结果符合所要求的气泡方向的窗口比例。
 *
 * <p>
 * 使用 {@link LPPLSBubble#POSITIVE}（顶部风险）表示多头持仓，使用
 * {@link LPPLSBubble#NEGATIVE}（底部风险）表示空头持仓。 预热 K 线及无效价格窗口返回
 * {@link org.ta4j.core.num.NaN#NaN}。
 *
 * <p>
 * 构建 {@link LPPLSConfidenceScanIndicator} 一次，并传递给每个视图，以确保每根 K 线只被校准一次。
 *
 * @since 0.30.2
 */
public final class LPPLSConfidenceIndicator extends CachedIndicator<Num> {

    private final LPPLSConfidenceScanIndicator scanIndicator;
    private final LPPLSBubble bubble;

    /**
     * @param scanIndicator 共享的多窗口扫描
     * @param bubble        泡沫趋势
     * @since 0.30.2
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "The scan is shared on purpose so every view "
            + "reads one cached calibration per bar")
    public LPPLSConfidenceIndicator(LPPLSConfidenceScanIndicator scanIndicator, LPPLSBubble bubble) {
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
        double value = result.confidence(bubble);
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
