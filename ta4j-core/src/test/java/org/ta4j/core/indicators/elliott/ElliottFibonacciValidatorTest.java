/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@link ElliottFibonacciValidator} 的测试。
 */
class ElliottFibonacciValidatorTest {

    private NumFactory numFactory;
    private ElliottFibonacciValidator validator;

    @BeforeEach
    void setUp() {
        numFactory = DecimalNumFactory.getInstance();
        validator = new ElliottFibonacciValidator(numFactory);
    }

    // ========== 第二波回调测试（0.382 - 0.786） ==========

    @Test
    void waveTwoRetracement_atLowerBound_shouldBeValid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第二阶段应回调 38.2% = 3.82
        var wave1 = swing(0, 3, 100, 110);
        var wave2 = swing(3, 5, 110, 106.18); // 振幅 3.82
        assertThat(validator.isWaveTwoRetracementValid(wave1, wave2)).isTrue();
    }

    @Test
    void waveTwoRetracement_atUpperBound_shouldBeValid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第二阶段应回溯 78.6% = 7.86
        var wave1 = swing(0, 3, 100, 110);
        var wave2 = swing(3, 5, 110, 102.14); // 振幅 7.86
        assertThat(validator.isWaveTwoRetracementValid(wave1, wave2)).isTrue();
    }

    @Test
    void waveTwoRetracement_atMiddle_shouldBeValid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第二波回调幅度为 50% = 5
        var wave1 = swing(0, 3, 100, 110);
        var wave2 = swing(3, 5, 110, 105); // 振幅 5
        assertThat(validator.isWaveTwoRetracementValid(wave1, wave2)).isTrue();
    }

    @Test
    void waveTwoRetracement_belowLowerBound_shouldBeInvalid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第二波反弹仅达到 20% = 2（低于 38.2%的容忍度）
        var wave1 = swing(0, 3, 100, 110);
        var wave2 = swing(3, 5, 110, 108); // 振幅 2
        assertThat(validator.isWaveTwoRetracementValid(wave1, wave2)).isFalse();
    }

    @Test
    void waveTwoRetracement_aboveUpperBound_shouldBeInvalid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第二波回调幅度为 90% = 9（超过 78.6% + 容差）
        var wave1 = swing(0, 3, 100, 110);
        var wave2 = swing(3, 5, 110, 101); // 幅度 9
        assertThat(validator.isWaveTwoRetracementValid(wave1, wave2)).isFalse();
    }

    // ========== 第三波扩展测试（1.0 - 2.618） ==========

    @Test
    void waveThreeExtension_atLowerBound_shouldBeValid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第三波扩展 100% = 10
        var wave1 = swing(0, 3, 100, 110);
        var wave3 = swing(5, 9, 105, 115); // 振幅 10
        assertThat(validator.isWaveThreeExtensionValid(wave1, wave3)).isTrue();
    }

    @Test
    void waveThreeExtension_atUpperBound_shouldBeValid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第三阶段延长了 261.8% = 26.18
        var wave1 = swing(0, 3, 100, 110);
        var wave3 = swing(5, 9, 105, 131.18); // 振幅 26.18
        assertThat(validator.isWaveThreeExtensionValid(wave1, wave3)).isTrue();
    }

    @Test
    void waveThreeExtension_at1618_shouldBeValid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第三波增长幅度为 161.8% = 16.18
        var wave1 = swing(0, 3, 100, 110);
        var wave3 = swing(5, 9, 105, 121.18); // 振幅 16.18
        assertThat(validator.isWaveThreeExtensionValid(wave1, wave3)).isTrue();
    }

    @Test
    void waveThreeExtension_belowLowerBound_shouldBeInvalid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第三波扩展范围仅为 80% = 8（低于 100% - 容差）
        var wave1 = swing(0, 3, 100, 110);
        var wave3 = swing(5, 9, 105, 113); // 振幅 8
        assertThat(validator.isWaveThreeExtensionValid(wave1, wave3)).isFalse();
    }

    @Test
    void waveThreeExtension_aboveUpperBound_shouldBeInvalid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第三波延伸幅度为 300% = 30（超过 261.8% + 容忍度）
        var wave1 = swing(0, 3, 100, 110);
        var wave3 = swing(5, 9, 105, 135); // 振幅 30
        assertThat(validator.isWaveThreeExtensionValid(wave1, wave3)).isFalse();
    }

    // ========== 第四波回调测试区间（0.236 - 0.786） ==========

    @Test
    void waveFourRetracement_atLowerBound_shouldBeValid() {
        // 第 3 波：105 -> 125（振幅 20）
        // 第四波回调幅度为 23.6% = 4.72
        var wave3 = swing(5, 9, 105, 125);
        var wave4 = swing(9, 11, 125, 120.28); // 振幅 4.72
        assertThat(validator.isWaveFourRetracementValid(wave3, wave4)).isTrue();
    }

    @Test
    void waveFourRetracement_at382_shouldBeValid() {
        // 第 3 波：105 -> 125（振幅 20）
        // 第四波回调幅度为 38.2% = 7.64
        var wave3 = swing(5, 9, 105, 125);
        var wave4 = swing(9, 11, 125, 117.36); // 振幅 7.64
        assertThat(validator.isWaveFourRetracementValid(wave3, wave4)).isTrue();
    }

    @Test
    void waveFourRetracement_belowLowerBound_shouldBeInvalid() {
        // 第 3 波：105 -> 125（振幅 20）
        // 第四波仅能追溯 10% = 2（低于 23.6% - 容忍度）
        var wave3 = swing(5, 9, 105, 125);
        var wave4 = swing(9, 11, 125, 123); // 振幅 2
        assertThat(validator.isWaveFourRetracementValid(wave3, wave4)).isFalse();
    }

    // ========== 第五波投影测试（0.618 - 1.618） ==========

    @Test
    void waveFiveProjection_atLowerBound_shouldBeValid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第五波项目为 61.8% = 6.18
        var wave1 = swing(0, 3, 100, 110);
        var wave5 = swing(11, 15, 118, 124.18); // 振幅 6.18
        assertThat(validator.isWaveFiveProjectionValid(wave1, wave5)).isTrue();
    }

    @Test
    void waveFiveProjection_at100_shouldBeValid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第五阶段项目 100% = 10
        var wave1 = swing(0, 3, 100, 110);
        var wave5 = swing(11, 15, 118, 128); // 振幅 10
        assertThat(validator.isWaveFiveProjectionValid(wave1, wave5)).isTrue();
    }

    @Test
    void waveFiveProjection_atUpperBound_shouldBeValid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第五阶段项目预计增长 161.8% = 16.18
        var wave1 = swing(0, 3, 100, 110);
        var wave5 = swing(11, 15, 118, 134.18); // 振幅 16.18
        assertThat(validator.isWaveFiveProjectionValid(wave1, wave5)).isTrue();
    }

    @Test
    void waveFiveProjection_belowLowerBound_shouldBeInvalid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第五波项目仅达到 40% = 4（低于 61.8% - 容忍度）
        var wave1 = swing(0, 3, 100, 110);
        var wave5 = swing(11, 15, 118, 122); // 振幅 4
        assertThat(validator.isWaveFiveProjectionValid(wave1, wave5)).isFalse();
    }

    @Test
    void waveFiveProjection_aboveUpperBound_shouldBeInvalid() {
        // 第 1 阶段：100 -> 110（振幅 10）
        // 第五波预测值超过 200% = 20（高于 161.8% + 容忍度）
        var wave1 = swing(0, 3, 100, 110);
        var wave5 = swing(11, 15, 118, 138); // 振幅 20
        assertThat(validator.isWaveFiveProjectionValid(wave1, wave5)).isFalse();
    }

    // ========== B 波回调测试（0.382 - 0.886） ==========

    @Test
    void waveBRetracement_atMiddle_shouldBeValid() {
        // 第一阶段：125 -> 110（振幅 15）
        // B 波回弹 50% = 7.5
        var waveA = swing(15, 18, 125, 110);
        var waveB = swing(18, 20, 110, 117.5); // 振幅 7.5
        assertThat(validator.isWaveBRetracementValid(waveA, waveB)).isTrue();
    }

    @Test
    void waveBRetracement_at618_shouldBeValid() {
        // 第一阶段：125 -> 110（振幅 15）
        // B 波回调 61.8% = 9.27
        var waveA = swing(15, 18, 125, 110);
        var waveB = swing(18, 20, 110, 119.27); // 振幅 9.27
        assertThat(validator.isWaveBRetracementValid(waveA, waveB)).isTrue();
    }

    @Test
    void waveBRetracement_belowLowerBound_shouldBeInvalid() {
        // 第一阶段：125 -> 110（振幅 15）
        // B 波仅回弹到 20% = 3（低于 38.2% - 容忍度）
        var waveA = swing(15, 18, 125, 110);
        var waveB = swing(18, 20, 110, 113); // 振幅 3
        assertThat(validator.isWaveBRetracementValid(waveA, waveB)).isFalse();
    }

    // ========== C 波扩展测试（1.0 - 1.618） ==========

    @Test
    void waveCExtension_at100_shouldBeValid() {
        // 第一阶段：125 -> 110（振幅 15）
        // C 波延伸 100% = 15
        var waveA = swing(15, 18, 125, 110);
        var waveC = swing(20, 24, 118, 103); // 振幅 15
        assertThat(validator.isWaveCExtensionValid(waveA, waveC)).isTrue();
    }

    @Test
    void waveCExtension_at1272_shouldBeValid() {
        // 第一阶段：125 -> 110（振幅 15）
        // C 波延长至 127.2% = 19.08
        var waveA = swing(15, 18, 125, 110);
        var waveC = swing(20, 24, 118, 98.92); // 振幅 19.08
        assertThat(validator.isWaveCExtensionValid(waveA, waveC)).isTrue();
    }

    @Test
    void waveCExtension_belowLowerBound_shouldBeInvalid() {
        // 第一阶段：125 -> 110（振幅 15）
        // C 波仅延伸了 80% = 12（低于 100% - 容忍度）
        var waveA = swing(15, 18, 125, 110);
        var waveC = swing(20, 24, 118, 106); // 振幅 12
        assertThat(validator.isWaveCExtensionValid(waveA, waveC)).isFalse();
    }

    @Test
    void waveCExtension_aboveUpperBound_shouldBeInvalid() {
        // 第一阶段：125 -> 110（振幅 15）
        // C 波上涨幅度为 200% = 30（高于 161.8% + 容忍度）
        var waveA = swing(15, 18, 125, 110);
        var waveC = swing(20, 24, 118, 88); // 振幅 30
        assertThat(validator.isWaveCExtensionValid(waveA, waveC)).isFalse();
    }

    // ========== 边缘案例测试 ==========

    @Test
    void validation_withNaNAmplitude_shouldReturnFalse() {
        var wave1 = swing(0, 3, 100, 110);
        var waveNaN = new ElliottSwing(3, 5, numFactory.numOf(110), NaN.NaN, ElliottDegree.MINOR);

        assertThat(validator.isWaveTwoRetracementValid(wave1, waveNaN)).isFalse();
        assertThat(validator.isWaveThreeExtensionValid(wave1, waveNaN)).isFalse();
    }

    @Test
    void validation_withZeroDenominator_shouldReturnFalse() {
        var waveZero = swing(0, 3, 100, 100); // 振幅 0
        var wave2 = swing(3, 5, 100, 95);

        assertThat(validator.isWaveTwoRetracementValid(waveZero, wave2)).isFalse();
    }

    @Test
    void validation_withCustomTolerance_shouldRespectTolerance() {
        var strictValidator = new ElliottFibonacciValidator(numFactory, numFactory.numOf(0.01));

        // 第 1 阶段：100 -> 110（振幅 10）
        // 第二波回调幅度为 35% = 3.5（超出 38.2%的幅度 - 0.01）
        var wave1 = swing(0, 3, 100, 110);
        var wave2 = swing(3, 5, 110, 106.5); // 振幅 3.5，比例 0.35

        assertThat(strictValidator.isWaveTwoRetracementValid(wave1, wave2)).isFalse();

        // 在默认容忍度为 0.05 的情况下，这一判断是有效的
        assertThat(validator.isWaveTwoRetracementValid(wave1, wave2)).isTrue();
    }

    @Test
    void getTolerance_shouldReturnConfiguredTolerance() {
        Num customTolerance = numFactory.numOf(0.25);
        ElliottFibonacciValidator customValidator = new ElliottFibonacciValidator(numFactory, customTolerance);

        assertThat(customValidator.getTolerance()).isEqualByComparingTo(customTolerance);
    }

    @Test
    void constructor_withNullNumFactory_shouldThrow() {
        assertThatThrownBy(() -> new ElliottFibonacciValidator(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void constructor_withNullTolerance_shouldThrow() {
        assertThatThrownBy(() -> new ElliottFibonacciValidator(numFactory, null))
                .isInstanceOf(NullPointerException.class);
    }

    // ========== 下跌浪测试 ==========

    @Test
    void waveTwoRetracement_bearish_shouldBeValid() {
        // 熊势第一波：110 -> 100（振幅 10）
        // 第二波反弹幅度为 50% = 5
        var wave1 = swing(0, 3, 110, 100);
        var wave2 = swing(3, 5, 100, 105); // 振幅 5
        assertThat(validator.isWaveTwoRetracementValid(wave1, wave2)).isTrue();
    }

    @Test
    void waveThreeExtension_bearish_shouldBeValid() {
        // 熊势第一波：110 -> 100（振幅 10）
        // 第三阶段向下延伸 161.8% = 16.18
        var wave1 = swing(0, 3, 110, 100);
        var wave3 = swing(5, 9, 105, 88.82); // 振幅 16.18
        assertThat(validator.isWaveThreeExtensionValid(wave1, wave3)).isTrue();
    }

    // ========== 辅助方法 ==========

    private ElliottSwing swing(int fromIndex, int toIndex, double fromPrice, double toPrice) {
        return new ElliottSwing(fromIndex, toIndex, numFactory.numOf(fromPrice), numFactory.numOf(toPrice),
                ElliottDegree.MINOR);
    }
}
