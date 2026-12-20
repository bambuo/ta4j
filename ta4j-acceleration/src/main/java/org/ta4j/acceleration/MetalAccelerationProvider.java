/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.acceleration;

import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.ta4j.core.acceleration.AccelerationRuntime.Backend;

/**
 * Apple Metal 样本输出提供者，用于 {@code MONTE_CARLO_SHOCK_PATHS_V1}。
 *
 * <p>
 * FP32 Metal 内核无法逐位再现 float64 标量结果，因此对于精确要求的请求，系统会将其标记为标量，并给出相应的诊断信息。 近似请求仅在
 * {@code -Dta4j.acceleration.approximateTolerance=<value>} 被设置时由
 * {@code AccelerationRuntime} 发出，并且仅在 {@link ShockPathErrorBound}
 * 证明了对单精度的容忍度以及设备系列具有合格的交叉行时才生效。 公共构造方法仅用于
 * {@link java.util.ServiceLoader}，并不执行任何探测或原生加载操作。
 *
 * @since 0.29.1
 */
public final class MetalAccelerationProvider extends ShockPathKernelProvider {

    private final Supplier<MetalNativeLibrary.LoadResult> libraryLoader;
    private final MetalNativeBridge nativeBridge;
    private final Supplier<String> cpuFamilyDetector;
    private final Object kernelLock = new Object();
    private volatile SampleKernel kernel;

    /**
     * 创建了一个懒惰的 Metal 提供程序。
     *
     * @since 0.29.1
     */
    public MetalAccelerationProvider() {
        this(MetalNativeLibrary::load, new JniMetalNativeBridge());
    }

    MetalAccelerationProvider(Supplier<MetalNativeLibrary.LoadResult> libraryLoader, MetalNativeBridge nativeBridge) {
        this(libraryLoader, nativeBridge, ShockPathQualification.QUALIFIED);
    }

    MetalAccelerationProvider(Supplier<MetalNativeLibrary.LoadResult> libraryLoader, MetalNativeBridge nativeBridge,
            ShockPathQualification qualification) {
        this(libraryLoader, nativeBridge, qualification, MetalAccelerationProvider::detectCpuBrand);
    }

    MetalAccelerationProvider(Supplier<MetalNativeLibrary.LoadResult> libraryLoader, MetalNativeBridge nativeBridge,
            ShockPathQualification qualification, Supplier<String> cpuFamilyDetector) {
        super(Backend.METAL, "metal", false, true, ShockPathErrorBound.Precision.FP32, qualification);
        this.libraryLoader = Objects.requireNonNull(libraryLoader, "libraryLoader must not be null");
        this.nativeBridge = Objects.requireNonNull(nativeBridge, "nativeBridge must not be null");
        this.cpuFamilyDetector = Objects.requireNonNull(cpuFamilyDetector, "cpuFamilyDetector must not be null");
    }

    @Override
    boolean libraryPresent() {
        String configured = System.getProperty(MetalNativeLibrary.LIBRARY_PROPERTY, "").trim();
        if (configured.isEmpty()) {
            return MetalNativeLibrary.packagedResourcePresent();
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
        return "Metal library not found: set -D" + MetalNativeLibrary.LIBRARY_PROPERTY
                + "=<path> or ship the macos-aarch64 classifier";
    }

    @Override
    String deviceFamily() {
        String probed = probedDevice();
        if (probed != null) {
            return normalizeFamily(probed);
        }
        // 冷启动修复：在内核加载之前先确定设备族，否则第一次评估会显示“通用”，通用资格行会预测为 LongMAX_VALUE，CPU 通道会获胜，而
        // ensureKernel()永远不会运行能够发现真实设备的探针。sysctl 是设备识别，而非原生加载。
        if (!sysctlAttempted) {
            String detected = cpuFamilyDetector.get();
            sysctlFamily = detected == null ? "" : detected;
            sysctlAttempted = true;
        }
        if (!sysctlFamily.isEmpty()) {
            return sysctlFamily;
        }
        return "generic";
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
            MetalNativeLibrary.LoadResult load = libraryLoader.get();
            if (!load.loaded()) {
                throw new NativeProviderException("metal", load.detail());
            }
            MetalProbeResult probe;
            try {
                probe = nativeBridge.probe();
            } catch (LinkageError | RuntimeException exception) {
                throw new NativeProviderException("metal", exception);
            }
            if (!probe.available()) {
                throw new NativeProviderException("metal", probe.detail());
            }
            recordProbe(probe.deviceName(), Math.max(1L, probe.recommendedMaxWorkingSetBytes() / 2L));
            installed = request -> {
                MetalEvaluationResult result = nativeBridge.evaluate(request);
                // FP32 通道在其自身边界处扩展；准入已确认了对单精度浮点数的容差。
                float[] samples = result.logReturns();
                double[] logReturns = new double[samples.length];
                for (int index = 0; index < samples.length; index++) {
                    logReturns[index] = samples[index];
                }
                return new SampleKernel.SampleResult(logReturns, result.totalMicros());
            };
            kernel = installed;
            return installed;
        }
    }

    private static String normalizeFamily(String deviceName) {
        String normalized = deviceName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (normalized.contains("m5max")) {
            return "m5max";
        }
        return normalized;
    }

    private volatile boolean sysctlAttempted;
    private volatile String sysctlFamily = "";

    private static String detectCpuBrand() {
        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!osName.contains("mac")) {
            return null;
        }
        Process process;
        try {
            process = new ProcessBuilder("sysctl", "-n", "machdep.cpu.brand_string")
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
        } catch (IOException exception) {
            return null;
        }
        try {
            // 品牌字符串远小于管道缓冲区，因此在读取之前进行等待不会使进程停滞，并且它保持了 2 秒的缓冲时间，这是如果 sysctl 挂起会导致阻塞读取而丢失的时间。
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }
            byte[] output = process.getInputStream().readAllBytes();
            String brand = new String(output, StandardCharsets.UTF_8).trim();
            return brand.isEmpty() ? null : normalizeFamily(brand);
        } catch (IOException exception) {
            return null;
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            return null;
        } finally {
            closeQuietly(process.getOutputStream());
            closeQuietly(process.getInputStream());
        }
    }

    private static void closeQuietly(Closeable stream) {
        try {
            stream.close();
        } catch (IOException exception) {
            // 该探针已有答案；失败的关闭操作不会留下任何可挽回的损失。
        }
    }
}
