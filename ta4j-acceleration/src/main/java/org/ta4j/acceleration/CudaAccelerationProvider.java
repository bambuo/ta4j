/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.acceleration;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import org.ta4j.core.acceleration.AccelerationRuntime.Backend;

/**
 * NVIDIA CUDA 提供程序，用于 {@code MONTE_CARLO_SHOCK_PATHS_V1}。
 *
 * <p>
 * FP64 原生路径返回以行式排列的逐样本累积对数收益率。 评估仍然很迟缓；只有当选择提供方时，才会进行加载和探测操作。
 *
 * @since 0.29.1
 */
public final class CudaAccelerationProvider extends ShockPathKernelProvider {

    private final Object kernelLock = new Object();
    private volatile SampleKernel kernel;

    /**
     * 创建一个懒加载的 CUDA 提供程序。
     *
     * @since 0.29.1
     */
    public CudaAccelerationProvider() {
        super(Backend.CUDA, "cuda", false, true, ShockPathErrorBound.Precision.FP64, ShockPathQualification.QUALIFIED);
    }

    @Override
    boolean libraryPresent() {
        String configured = System.getProperty(CudaNativeLibrary.LIBRARY_PROPERTY, "").trim();
        if (configured.isEmpty()) {
            return CudaNativeLibrary.packagedResourcePresent();
        }
        try {
            Path path = Path.of(configured);
            return path.isAbsolute() && Files.isRegularFile(path);
        } catch (InvalidPathException exception) {
            return false;
        }
    }

    @Override
    String libraryDetail() {
        return "CUDA library not found: set -D" + CudaNativeLibrary.LIBRARY_PROPERTY
                + "=<path> or ship the platform classifier";
    }

    @Override
    SampleKernel ensureKernel() {
        SampleKernel installed = kernel;
        if (installed != null) {
            return installed;
        }
        synchronized (kernelLock) {
            installed = kernel;
            if (installed != null) {
                return installed;
            }
            CudaNativeLibrary.LoadResult load = CudaNativeLibrary.load();
            if (!load.loaded()) {
                throw new NativeProviderException("cuda", load.detail());
            }
            CudaNativeBridge nativeBridge = new JniCudaNativeBridge();
            CudaProbeResult probe;
            try {
                probe = nativeBridge.probe();
            } catch (LinkageError | RuntimeException exception) {
                throw new NativeProviderException("cuda", exception);
            }
            if (!probe.available()) {
                throw new NativeProviderException("cuda", probe.detail());
            }
            recordProbe(probe.deviceName(), probe.freeMemoryBytes());
            installed = sampleKernel(nativeBridge);
            kernel = installed;
            return installed;
        }
    }

    /**
     * 适配 CUDA 桥接；其 FP64 对数收益率路径保持不变，因此没有任何可表示的值被缩小、归零或溢出。
     */
    static SampleKernel sampleKernel(CudaNativeBridge nativeBridge) {
        return request -> {
            CudaEvaluationResult result = nativeBridge.evaluate(request);
            return new SampleKernel.SampleResult(result.logReturns(), result.totalMicros());
        };
    }
}
