/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.indicators.elliott.ElliottSwing;
import org.ta4j.core.num.Num;

/**
 * 过滤掉振幅低于最大振幅百分比的波动。
 *
 * <p>
 * 使用此过滤器在计数波浪或生成场景之前消除微波动。这对于噪声数据或高频数据尤其有用。
 *
 * @since 0.22.2
 */
public final class MinMagnitudeSwingFilter implements SwingFilter {

    private final double minRelativeMagnitude;

    /**
     * @param minRelativeMagnitude 相对阈值（0.0 - 1.0]
     * @since 0.22.2
     */
    public MinMagnitudeSwingFilter(final double minRelativeMagnitude) {
        if (minRelativeMagnitude <= 0.0 || minRelativeMagnitude > 1.0) {
            throw new IllegalArgumentException("minRelativeMagnitude must be in (0.0, 1.0]");
        }
        this.minRelativeMagnitude = minRelativeMagnitude;
    }

    @Override
    public List<ElliottSwing> filter(final List<ElliottSwing> swings) {
        Objects.requireNonNull(swings, "swings");
        if (swings.isEmpty()) {
            return List.of();
        }
        Num maxAmplitude = null;
        for (final ElliottSwing swing : swings) {
            if (swing == null) {
                continue;
            }
            final Num amplitude = swing.amplitude();
            if (Num.isNaNOrNull(amplitude)) {
                continue;
            }
            if (maxAmplitude == null || amplitude.isGreaterThan(maxAmplitude)) {
                maxAmplitude = amplitude;
            }
        }
        if (maxAmplitude == null) {
            return List.of();
        }
        final Num threshold = maxAmplitude.multipliedBy(maxAmplitude.getNumFactory().numOf(minRelativeMagnitude));
        final List<ElliottSwing> filtered = new ArrayList<>(swings.size());
        for (final ElliottSwing swing : swings) {
            if (swing == null) {
                continue;
            }
            if (Num.isNaNOrNull(swing.amplitude())) {
                continue;
            }
            if (!swing.amplitude().isLessThan(threshold)) {
                filtered.add(swing);
            }
        }
        return List.copyOf(filtered);
    }

    /**
     * @return 此过滤器使用的相对阈值
     * @since 0.22.2
     */
    public double getMinRelativeMagnitude() {
        return minRelativeMagnitude;
    }
}
