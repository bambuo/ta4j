/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.indicators.CachedIndicator;

/**
 * 当当前艾略特波浪计数突破规范无效级别时，进行标记。
 *
 * <p>
 * 典型的无效验证包括：第二浪超过第一浪的起始点，或者第四浪与第一浪的边界重叠。下游消费者可以在该指标返回 {@code true} 时重置其状态。
 *
 * <p>
 * 当您只需要一个布尔无效信号时，可以使用此指标。如果您需要确切的价格水平，请选择
 * {@link ElliottInvalidationLevelIndicator}。
 *
 * @since 0.22.0
 */
public class ElliottInvalidationIndicator extends CachedIndicator<Boolean> {

    private final ElliottPhaseIndicator phaseIndicator;

    /**
     * @param phaseIndicator 相位指标显示当前波浪状态
     * @since 0.22.0
     */
    public ElliottInvalidationIndicator(final ElliottPhaseIndicator phaseIndicator) {
        this(new Config(Objects.requireNonNull(phaseIndicator, "phaseIndicator").copy()));
    }

    private ElliottInvalidationIndicator(final Config config) {
        super(config.phaseIndicator());
        this.phaseIndicator = config.phaseIndicator();
    }

    @Override
    protected Boolean calculate(final int index) {
        final ElliottSwingMetadata metadata = phaseIndicator.metadata(index);
        if (!metadata.isValid()) {
            return Boolean.FALSE;
        }

        final ElliottPhaseIndicator.ImpulseAssessment impulse = phaseIndicator.assessImpulse(metadata);
        final List<ElliottSwing> swings = impulse.segment();
        if (swings.isEmpty()) {
            return Boolean.FALSE;
        }

        boolean invalid = false;
        if (swings.size() >= 2) {
            invalid = !phaseIndicator.isWaveTwoValid(swings.get(0), swings.get(1), impulse.rising());
        }
        if (!invalid && swings.size() >= 3) {
            invalid = !phaseIndicator.isWaveThreeValid(swings.get(0), swings.get(2), impulse.rising());
        }
        if (!invalid && swings.size() >= 4) {
            invalid = !phaseIndicator.isWaveFourValid(swings.get(0), swings.get(2), swings.get(3), impulse.rising());
        }
        if (!invalid && swings.size() >= 5) {
            invalid = !phaseIndicator.isWaveFiveValid(swings.get(0), swings.get(2), swings.get(4), impulse.rising());
        }
        return Boolean.valueOf(invalid);
    }

    @Override
    public int getCountOfUnstableBars() {
        return phaseIndicator.getCountOfUnstableBars();
    }

    ElliottInvalidationIndicator copy() {
        return new ElliottInvalidationIndicator(new Config(phaseIndicator.copy()));
    }

    private record Config(ElliottPhaseIndicator phaseIndicator) {
    }
}
