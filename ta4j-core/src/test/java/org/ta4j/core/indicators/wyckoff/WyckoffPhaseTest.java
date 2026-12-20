/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.wyckoff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

public class WyckoffPhaseTest {

    /**
     * 验证是否提供便利的修改器。
     */
    @Test
    public void shouldProvideConvenienceMutators() {
        WyckoffPhase base = new WyckoffPhase(WyckoffCycleType.ACCUMULATION, WyckoffPhaseType.PHASE_A, 0.4, 5);

        WyckoffPhase updatedConfidence = base.withConfidence(0.65);
        assertThat(updatedConfidence.confidence()).isEqualTo(0.65);
        assertThat(updatedConfidence.latestEventIndex()).isEqualTo(5);

        WyckoffPhase updatedEvent = base.withLatestEventIndex(12);
        assertThat(updatedEvent.latestEventIndex()).isEqualTo(12);
        assertThat(updatedEvent.confidence()).isEqualTo(0.4);
    }

    /**
     * 验证是否拒绝无效的置信度值。
     */
    @Test
    public void shouldRejectInvalidConfidenceValues() {
        assertThrows(IllegalArgumentException.class,
                () -> new WyckoffPhase(WyckoffCycleType.ACCUMULATION, WyckoffPhaseType.PHASE_A, -0.01, 3));
        assertThrows(IllegalArgumentException.class,
                () -> new WyckoffPhase(WyckoffCycleType.ACCUMULATION, WyckoffPhaseType.PHASE_A, 1.01, 3));
        assertThrows(IllegalArgumentException.class,
                () -> new WyckoffPhase(WyckoffCycleType.ACCUMULATION, WyckoffPhaseType.PHASE_A, Double.NaN, 3));
        assertThrows(IllegalArgumentException.class, () -> new WyckoffPhase(WyckoffCycleType.ACCUMULATION,
                WyckoffPhaseType.PHASE_A, Double.POSITIVE_INFINITY, 3));
    }

    /**
     * 验证是否拒绝空周期或相位。
     */
    @Test
    public void shouldRejectNullCycleOrPhase() {
        assertThrows(NullPointerException.class, () -> new WyckoffPhase(null, WyckoffPhaseType.PHASE_A, 0.4, 3));
        assertThrows(NullPointerException.class, () -> new WyckoffPhase(WyckoffCycleType.ACCUMULATION, null, 0.4, 3));
    }
}
