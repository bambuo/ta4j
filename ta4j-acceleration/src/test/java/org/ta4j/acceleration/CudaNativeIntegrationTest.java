/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.acceleration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * 练习 CUDA 设备的资格认证以及真实提供商的样本分发。 在转换为原生内核时，不同的操作触发代码必须保持其标准化的、历史性的以及正常的语义。
 *
 * <p>
 * 由于原生库无法在 macOS 上构建，因此该测试被 {@code @Tag("integration")} +
 * {@code @Tag("requires-cuda")} 排除在规范门控之外，而是由
 * {@code scripts/acceleration/windows-cuda-handoff.ps1} 和
 * {@code scripts/acceleration/linux-cuda-handoff.sh} 在 CUDA 主机上驱动。
 */
@Tag("integration")
@Tag("requires-cuda")
class CudaNativeIntegrationTest {

    @Test
    void nativeProbeSelfTestReportsAvailableDevice() {
        ShockPathReference.assumeCudaLane();

        CudaProbeResult probe = new JniCudaNativeBridge().probe();
        assertThat(probe.available()).as(probe.detail()).isTrue();
        assertThat(probe.deviceName()).isNotBlank();
        // 累计对数收益率必须与双精度合同的数值在允许的非严格 transcendental 舍入范围内一致。
        ShockPathReference.assertFp64LaneMatchesReference(new CudaAccelerationProvider(), 1e-12d);
    }
}