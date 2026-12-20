/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.acceleration;

import java.util.Arrays;

interface OpenClNativeBridge {

    int ABI_VERSION = 3;

    OpenClProbeResult probe();

    OpenClEvaluationResult evaluate(NativeForecastRequest request);
}

record OpenClProbeResult(boolean available, String deviceName, int computeMajor, int computeMinor, long freeMemoryBytes,
        long totalMemoryBytes, int driverVersion, int runtimeVersion, boolean gpuDevice, String detail) {
}

record OpenClEvaluationResult(double totalMicros, double transferMicros, double kernelMicros, double reductionMicros,
        double[] logReturns) {

    OpenClEvaluationResult {
        logReturns = Arrays.copyOf(logReturns, logReturns.length);
    }

    /**
     * 返回 native 样本的拥有副本。
     *
     * @return 复制的对数收益率样本
     * @since 0.29.1
     */
    @Override
    public double[] logReturns() {
        return Arrays.copyOf(logReturns, logReturns.length);
    }
}

final class JniOpenClNativeBridge implements OpenClNativeBridge {

    private static final int HEADER_LENGTH = 4;

    /**
     * {@inheritDoc}
     *
     * @since 0.29.1
     */
    @Override
    public OpenClProbeResult probe() {
        return parseProbePayload(nativeProbe(ABI_VERSION));
    }

    static OpenClProbeResult parseProbePayload(String payload) {
        if (payload == null || payload.isBlank()) {
            return new OpenClProbeResult(false, "", 0, 0, 0L, 0L, 0, 0, false, "OpenCL probe returned no metadata");
        }
        // 固定尾随布局：主要部分|次要部分|空闲部分|总空间|驱动程序|运行时间|图形处理器|详细信息。
        // 设备名称（字段[1..]）可能本身包含'|'字符（原生 OK
        // 载荷会原封不动地嵌入该字符），因此后续字段必须从末尾开始定位，而不是假设名称恰好占据一个字段。
        String[] fields = payload.split("\\|", -1);
        if (fields.length < 10) {
            return new OpenClProbeResult(false, "", 0, 0, 0L, 0L, 0, 0, false, "Malformed OpenCL probe metadata");
        }
        int tail = fields.length - 8;
        if (!"OK".equals(fields[0])) {
            // 原生失败负载会让数字字段为空；最后一个字段包含可操作的详细信息，必须原样呈现。
            return new OpenClProbeResult(false, String.join("|", Arrays.copyOfRange(fields, 1, tail)), 0, 0, 0L, 0L, 0,
                    0, false, fields[fields.length - 1]);
        }
        try {
            return new OpenClProbeResult(true, String.join("|", Arrays.copyOfRange(fields, 1, tail)),
                    Integer.parseInt(fields[tail]), Integer.parseInt(fields[tail + 1]),
                    Long.parseLong(fields[tail + 2]), Long.parseLong(fields[tail + 3]),
                    Integer.parseInt(fields[tail + 4]), Integer.parseInt(fields[tail + 5]),
                    "1".equals(fields[tail + 6]), fields[tail + 7]);
        } catch (NumberFormatException exception) {
            return new OpenClProbeResult(false, "", 0, 0, 0L, 0L, 0, 0, false,
                    "Malformed OpenCL probe number: " + exception.getMessage());
        }
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.29.1
     */
    @Override
    public OpenClEvaluationResult evaluate(NativeForecastRequest request) {
        double[] payload = nativeEvaluate(ABI_VERSION, request.fromInclusive(), request.decisionCount(),
                request.horizon(), request.iterationCount(), request.lookbackBarCount(), request.seed(),
                request.shockModel(), request.volatilityMode(), request.volatilityDecayFactor(), request.means(),
                request.drifts(), request.variances(), request.historicalReturns());
        return parseEvaluationPayload(payload);
    }

    static OpenClEvaluationResult parseEvaluationPayload(double[] payload) {
        if (payload == null || payload.length < HEADER_LENGTH) {
            throw new IllegalStateException("OpenCL evaluation returned no result payload");
        }
        return new OpenClEvaluationResult(payload[0], payload[1], payload[2], payload[3],
                Arrays.copyOfRange(payload, HEADER_LENGTH, payload.length));
    }

    private static native String nativeProbe(int abiVersion);

    private static native double[] nativeEvaluate(int abiVersion, int fromInclusive, int decisionCount, int horizon,
            int iterationCount, int lookbackBarCount, long seed, int shockModel, int volatilityMode,
            double volatilityDecayFactor, double[] means, double[] drifts, double[] variances,
            double[] historicalReturns);
}
