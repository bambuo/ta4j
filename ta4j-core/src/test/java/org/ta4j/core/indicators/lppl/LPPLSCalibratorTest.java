/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.lppl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class LPPLSCalibratorTest {

    @Test
    void recoversKnownParametersFromNoisyPositiveBubble() {
        for (int window : new int[] { 120, 300 }) {
            double[] prices = LPPLSTestFixtures.bubblePrices(window, 2.0, 1);
            LPPLSCalibrator.Fit fit = LPPLSCalibrator.fit(LPPLSTestFixtures.logWindow(prices, window));
            double expectedTc = 1.0 + 2.0 / (window - 1);
            double expectedB = LPPLSTestFixtures.B * Math.pow(window - 1, LPPLSTestFixtures.M);

            assertThat(fit.tc()).as("tc, window %d", window).isCloseTo(expectedTc, within(0.01));
            assertThat(fit.m()).as("m, window %d", window).isCloseTo(LPPLSTestFixtures.M, within(0.05));
            assertThat(fit.omega()).as("omega, window %d", window).isCloseTo(LPPLSTestFixtures.OMEGA, within(0.5));
            assertThat(fit.b()).as("B, window %d", window).isCloseTo(expectedB, within(Math.abs(expectedB) * 0.1));
            assertThat(fit.qualify()).isEqualTo(LPPLSBubble.POSITIVE);
        }
    }

    @Test
    void mirroredSeriesQualifiesAsNegativeBubble() {
        double[] prices = LPPLSTestFixtures.bubblePrices(120, 2.0, -1);
        LPPLSCalibrator.Fit fit = LPPLSCalibrator.fit(LPPLSTestFixtures.logWindow(prices, 120));

        assertThat(fit.b()).isPositive();
        assertThat(fit.qualify()).isEqualTo(LPPLSBubble.NEGATIVE);
    }

    @Test
    void randomWalkDoesNotQualifyAndFitIsDeterministic() {
        double[] logPrices = LPPLSTestFixtures.logWindow(LPPLSTestFixtures.randomWalkPrices(120), 120);

        LPPLSCalibrator.Fit fit = LPPLSCalibrator.fit(logPrices);

        assertThat(fit.qualify()).isNull();
        assertThat(LPPLSCalibrator.fit(logPrices)).isEqualTo(fit);
    }

    @Test
    void filterOneAppliesFrozenBoundsAndSign() {
        // tc = 1.05，m = 0.5，omega = 9 时，得到 4.4 次振荡；|C| = 0.05 时，得到
        // 阻尼系数 1.11。
        LPPLSCalibrator.Fit positive = new LPPLSCalibrator.Fit(1.05, 0.5, 9.0, 0.0, -1.0, 0.03, 0.04, 0.0);
        assertThat(positive.qualify()).isEqualTo(LPPLSBubble.POSITIVE);
        assertThat(positive.criticalTimeOffset()).isCloseTo(0.05, within(1e-12));
        assertThat(new LPPLSCalibrator.Fit(1.05, 0.5, 9.0, 0.0, 1.0, 0.03, 0.04, 0.0).qualify())
                .isEqualTo(LPPLSBubble.NEGATIVE);
        assertThat(new LPPLSCalibrator.Fit(1.05, 0.5, 9.0, 0.0, 0.0, 0.03, 0.04, 0.0).qualify()).isNull();

        // 阻尼系数 m|B|/(omega|C|) = 0.5 / (9 * 0.1) = 0.56 < 0.8
        assertThat(new LPPLSCalibrator.Fit(1.05, 0.5, 9.0, 0.0, -1.0, 0.06, 0.08, 0.0).qualify()).isNull();
        // tc 在t2 + 0.1dt 之后，且不在t2 - 0.05dt 之前
        assertThat(new LPPLSCalibrator.Fit(1.11, 0.5, 9.0, 0.0, -1.0, 0.03, 0.04, 0.0).qualify()).isNull();
        assertThat(new LPPLSCalibrator.Fit(0.94, 0.5, 9.0, 0.0, -1.0, 0.03, 0.04, 0.0).qualify()).isNull();
        // m 和 omega 在[0.01, 1.2]和[2, 25]的范围内
        assertThat(new LPPLSCalibrator.Fit(1.05, 1.21, 9.0, 0.0, -1.0, 0.03, 0.04, 0.0).qualify()).isNull();
        assertThat(new LPPLSCalibrator.Fit(1.05, 0.5, 25.5, 0.0, -1.0, 0.003, 0.004, 0.0).qualify()).isNull();
        // omega = 2.5，tc = 1.1，完成的振荡次数达到 0.95 次，小于 2.5 次振荡。
        LPPLSCalibrator.Fit slow = new LPPLSCalibrator.Fit(1.1, 0.5, 2.5, 0.0, -1.0, 0.03, 0.04, 0.0);
        assertThat(slow.oscillations()).isLessThan(2.5);
        assertThat(slow.qualify()).isNull();
    }
}
