/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.acceleration;

import java.util.Arrays;

interface CudaNativeBridge {

    int ABI_VERSION = 3;

    CudaProbeResult probe();

    CudaEvaluationResult evaluate(NativeForecastRequest request);
}

record CudaProbeResult(boolean available, String deviceName, int computeMajor, int computeMinor, long freeMemoryBytes,
        long totalMemoryBytes, int driverVersion, int runtimeVersion, String detail) {
}

record CudaEvaluationResult(double totalMicros, double transferMicros, double kernelMicros, double reductionMicros,
        double[] logReturns) {
}

final class JniCudaNativeBridge implements CudaNativeBridge {

    private static final int HEADER_LENGTH = 4;

    /**
     * {@inheritDoc}
     *
     * @since 0.29.1
     */
    @Override
    public CudaProbeResult probe() {
        return parseProbePayload(nativeProbe(ABI_VERSION));
    }

    static CudaProbeResult parseProbePayload(String payload) {
        if (payload == null || payload.isBlank()) {
            return new CudaProbeResult(false, "", 0, 0, 0L, 0L, 0, 0, "CUDA probe returned no metadata");
        }
        // 固定尾随布局：主要部分|次要部分|自由部分|总计|驱动程序|运行时间|详细信息。
        // 将末尾的字段固定住，这样设备名称中的“|”符号就不会影响数字字段的位置。
        String[] fields = payload.split("\\|", -1);
        if (fields.length < 9) {
            return new CudaProbeResult(false, "", 0, 0, 0L, 0L, 0, 0, "Malformed CUDA probe metadata");
        }
        int tail = fields.length - 7;
        if (!"OK".equals(fields[0])) {
            // 原生失败负载会让数字字段为空；最后一个字段包含可操作的详细信息，必须原样呈现。
            return new CudaProbeResult(false, String.join("|", Arrays.copyOfRange(fields, 1, tail)), 0, 0, 0L, 0L, 0, 0,
                    fields[fields.length - 1]);
        }
        try {
            return new CudaProbeResult(true, String.join("|", Arrays.copyOfRange(fields, 1, tail)),
                    Integer.parseInt(fields[tail]), Integer.parseInt(fields[tail + 1]),
                    Long.parseLong(fields[tail + 2]), Long.parseLong(fields[tail + 3]),
                    Integer.parseInt(fields[tail + 4]), Integer.parseInt(fields[tail + 5]), fields[tail + 6]);
        } catch (NumberFormatException exception) {
            return new CudaProbeResult(false, "", 0, 0, 0L, 0L, 0, 0,
                    "Malformed CUDA probe number: " + exception.getMessage());
        }
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.29.1
     */
    @Override
    public CudaEvaluationResult evaluate(NativeForecastRequest request) {
        double[] payload = nativeEvaluate(ABI_VERSION, request.fromInclusive(), request.decisionCount(),
                request.horizon(), request.iterationCount(), request.lookbackBarCount(), request.seed(),
                request.shockModel(), request.volatilityMode(), request.volatilityDecayFactor(), request.means(),
                request.drifts(), request.variances(), request.historicalReturns());
        return parseEvaluationPayload(payload);
    }

    static CudaEvaluationResult parseEvaluationPayload(double[] payload) {
        if (payload == null || payload.length < HEADER_LENGTH) {
            throw new IllegalStateException("CUDA evaluation returned no result payload");
        }
        return new CudaEvaluationResult(payload[0], payload[1], payload[2], payload[3],
                Arrays.copyOfRange(payload, HEADER_LENGTH, payload.length));
    }

    private static native String nativeProbe(int abiVersion);

    private static native double[] nativeEvaluate(int abiVersion, int fromInclusive, int decisionCount, int horizon,
            int iterationCount, int lookbackBarCount, long seed, int shockModel, int volatilityMode,
            double volatilityDecayFactor, double[] means, double[] drifts, double[] variances,
            double[] historicalReturns);
}
