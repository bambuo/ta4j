/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.acceleration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * 通过操作级 ABI，对 OpenCL 设备进行资格认证，并派遣真实供应商样本。结果必须包含终端样本，而不是缩减后的预测行。
 *
 * <p>
 * 原生库无法在 macOS 上构建，因此该测试被 {@code @Tag("integration")} +
 * {@code @Tag("requires-opencl")} 排除在规范门控之外，并由
 * {@code scripts/acceleration/validate-opencl-linux.sh} 在 PoCL 容器中驱动。
 */
@Tag("integration")
@Tag("requires-opencl")
class OpenClNativeIntegrationTest {

    @Test
    void nativeProbeSelfTestReportsAvailableDevice() {
        ShockPathReference.assumeOpenClLane();

        OpenClProbeResult probe = new JniOpenClNativeBridge().probe();
        assertThat(probe.available()).as(probe.detail()).isTrue();
        assertThat(probe.deviceName()).isNotBlank();
        // 累计对数收益率必须与双精度合同的数值在允许的非严格 transcendental 舍入范围内一致。
        ShockPathReference.assertFp64LaneMatchesReference(new OpenClAccelerationProvider(), 1e-12d);
    }
}