/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.acceleration;

import static org.ta4j.core.indicators.forecast.MonteCarloKernel.INPUT_COUNT;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.INPUT_DRIFTS;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.INPUT_MEANS;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.INPUT_PRICES;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.INPUT_RETURNS;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.INPUT_VARIANCES;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.PARAM_COUNT;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.PARAM_DECAY;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.PARAM_HORIZON;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.PARAM_ITERATIONS;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.PARAM_LOOKBACK;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.PARAM_SHOCK_MODEL;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.PARAM_VOLATILITY_MODE;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.SHOCK_HISTORICAL_BOOTSTRAP;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.SHOCK_NORMAL;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.SHOCK_STANDARDIZED_EMPIRICAL;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.VOLATILITY_CONSTANT;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.VOLATILITY_EWMA;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.ta4j.core.acceleration.AccelerationRuntime;
import org.ta4j.core.acceleration.AccelerationRuntime.Assessment;
import org.ta4j.core.acceleration.AccelerationRuntime.Backend;
import org.ta4j.core.acceleration.AccelerationRuntime.Determinism;
import org.ta4j.core.acceleration.AccelerationRuntime.DiagnosticCode;
import org.ta4j.core.acceleration.AccelerationRuntime.KernelRequest;
import org.ta4j.core.acceleration.AccelerationRuntime.KernelResult;
import org.ta4j.core.acceleration.AccelerationRuntime.NumericEncoding;
import org.ta4j.core.acceleration.AccelerationRuntime.Operation;
import org.ta4j.core.acceleration.AccelerationRuntime.Provider;

/**
 * 版本化 {@link Operation#MONTE_CARLO_SHOCK_PATHS_V1} 内核合约背后的原生提供商的样本输出模板（参见
 * {@link org.ta4j.core.indicators.forecast.MonteCarloKernel}）。
 *
 * <p>
 * 该核心具备指标识别、资格验证、快照采集、验证、标量回退以及预测重建功能。提供者在不可变的 {@link KernelRequest}
 * 原语上仅回答两个问题：{@link #assess}，用于在不初始化原生代码的情况下预测总卸载成本；以及
 * {@link #execute}，用于返回每个样本的累计对数收益率。
 *
 * <p>
 * 评估过程不会加载库、创建上下文或分配请求缓冲区：库的可用性由配置和打包资源决定，内存拒绝仅在没有任何输入或输出材料化之前通过算术运算来执行，而近似精度仅在
 * {@link ShockPathErrorBound} 确认了该通道的精度要求时才会被接受。
 *
 * @since 0.29.1
 */
abstract class ShockPathKernelProvider implements Provider {

    /** 内核 ABI 的本地震动模型代码。 */
    private static final int NATIVE_BOOTSTRAP = 0;
    private static final int NATIVE_STANDARDIZED = 1;
    private static final int NATIVE_NORMAL = 2;

    /** 每条路径的设备工作区字节预算由原生通道分配。 */
    private static final long WORKSPACE_BYTES_PER_PATH = 68L;

    /**
     * 设备字节的一部分可能会被使用，除非 {@value AccelerationRuntime#MAX_DEVICE_BYTES_PROPERTY}
     * 设置了预算限制。
     */
    private static final long DEFAULT_DEVICE_BYTES = 512L * 1024L * 1024L;

    private final Backend backend;
    private final String providerId;
    private final boolean exactCapable;
    private final boolean approximateCapable;
    private final ShockPathErrorBound.Precision precision;
    private final ShockPathQualification qualification;

    private volatile boolean resident;
    private volatile String probedDevice;
    private volatile long probedCeilingBytes;

    ShockPathKernelProvider(Backend backend, String providerId, boolean exactCapable, boolean approximateCapable,
            ShockPathErrorBound.Precision precision, ShockPathQualification qualification) {
        this.backend = Objects.requireNonNull(backend, "backend must not be null");
        this.providerId = Objects.requireNonNull(providerId, "providerId must not be null");
        this.exactCapable = exactCapable;
        this.approximateCapable = approximateCapable;
        this.precision = Objects.requireNonNull(precision, "precision must not be null");
        this.qualification = Objects.requireNonNull(qualification, "qualification must not be null");
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.29.1
     */
    @Override
    public final Assessment assess(KernelRequest request) {
        // 请求验证在原生加载之前进行；一个输入快照同时用于形状和近似精度检查。
        RequestValidation validation = validateShape(request);
        if (validation.supported()) {
            validation = validateInputs(request, validation, request.inputs());
        }
        if (!validation.supported()) {
            return unsupported(validation.code(), validation.detail());
        }
        Dimensions dimensions = validation.dimensions();
        if (!libraryPresent()) {
            return unsupported(DiagnosticCode.PROVIDER_UNAVAILABLE, libraryDetail());
        }
        long ceiling = memoryCeiling();
        if (dimensions.bytesPerDecision() > ceiling - dimensions.fixedBytes()) {
            return unsupported(DiagnosticCode.PROVIDER_UNAVAILABLE, perDecisionDetail(dimensions, ceiling));
        }
        String family = deviceFamily();
        long predicted = qualification.predictedTotalNanos(backend, request.operation().version(), family,
                dimensions.steps(), dimensions.stagedBytes(), resident);
        long peak = Math.min(dimensions.peakBytes(), ceiling);
        boolean exact = request.determinism() == Determinism.BITWISE_IDENTICAL;
        return Assessment.supported(backend, deviceId(), predicted, peak, exact ? exactCapable : approximateCapable);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.29.1
     */
    @Override
    public final KernelResult execute(KernelRequest request) {
        RequestValidation validation = validateShape(request);
        List<double[]> inputs = validation.supported() ? request.inputs() : List.of();
        if (validation.supported()) {
            validation = validateInputs(request, validation, inputs);
        }
        if (!validation.supported()) {
            throw new NativeProviderException(backendName(), validation.detail());
        }
        long started = System.nanoTime();
        Dimensions dimensions = validation.dimensions();
        long ceiling = memoryCeiling();
        if (dimensions.bytesPerDecision() > ceiling - dimensions.fixedBytes()) {
            throw new NativeProviderException(backendName(), perDecisionDetail(dimensions, ceiling));
        }
        SampleKernel kernel = ensureKernel();
        double[] raw = new double[request.expectedOutputLength()];
        int offset = 0;
        while (offset < dimensions.decisions()) {
            int count = Math.min(decisionsPerChunk(dimensions, memoryCeiling()), dimensions.decisions() - offset);
            NativeForecastRequest nativeRequest = nativeChunk(request, validation, inputs, offset, count);
            SampleKernel.SampleResult chunkResult;
            try {
                chunkResult = kernel.evaluateSamples(nativeRequest);
            } catch (LinkageError | RuntimeException exception) {
                throw new NativeProviderException(backendName(), exception);
            }
            double[] samples = chunkResult.logReturns();
            int expected = Math.multiplyExact(count, dimensions.iterations());
            if (samples.length != expected) {
                throw new NativeProviderException(backendName() + " returned " + samples.length + " samples, expected "
                        + expected + " for " + count + " decisions");
            }
            System.arraycopy(samples, 0, raw, offset * dimensions.iterations(), samples.length);
            offset += count;
        }
        resident = true;
        return new KernelResult(raw, true, System.nanoTime() - started);
    }

    private RequestValidation validateShape(KernelRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        if (request.operation() != Operation.MONTE_CARLO_SHOCK_PATHS_V1) {
            return RequestValidation.unsupported(DiagnosticCode.UNSUPPORTED,
                    providerId + " implements only MONTE_CARLO_SHOCK_PATHS_V1, not " + request.operation());
        }
        if (request.numeric() != NumericEncoding.FLOAT64) {
            return RequestValidation.unsupported(DiagnosticCode.UNSUPPORTED,
                    providerId + " consumes FLOAT64 buffers, not " + request.numeric());
        }
        double[] params = request.params();
        if (params.length != PARAM_COUNT) {
            return RequestValidation.unsupported(DiagnosticCode.UNSUPPORTED,
                    providerId + " expects " + PARAM_COUNT + " kernel params, not " + params.length);
        }
        int shockModel = (int) params[PARAM_SHOCK_MODEL];
        int nativeShockModel = nativeShockModel(shockModel);
        if (shockModel != params[PARAM_SHOCK_MODEL] || nativeShockModel < 0) {
            return RequestValidation.unsupported(DiagnosticCode.UNSUPPORTED,
                    providerId + " supports historical bootstrap, standardized empirical, and normal shocks");
        }
        int volatilityMode = (int) params[PARAM_VOLATILITY_MODE];
        double decay = params[PARAM_DECAY];
        if (volatilityMode != params[PARAM_VOLATILITY_MODE]
                || volatilityMode != VOLATILITY_CONSTANT && volatilityMode != VOLATILITY_EWMA
                || !(decay > 0d && decay < 1d)) {
            return RequestValidation.unsupported(DiagnosticCode.UNSUPPORTED,
                    providerId + " needs a constant or EWMA volatility mode with a decay in (0, 1)");
        }
        boolean exact = request.determinism() == Determinism.BITWISE_IDENTICAL;
        if (exact ? !exactCapable : !approximateCapable) {
            return RequestValidation.unsupported(DiagnosticCode.PROVIDER_UNAVAILABLE, accuracyDetail(request, exact));
        }
        Dimensions dimensions;
        try {
            dimensions = dimensions(request, params);
        } catch (ArithmeticException exception) {
            return RequestValidation.unsupported(DiagnosticCode.UNSUPPORTED,
                    providerId + " request dimensions overflow: " + exception.getMessage());
        }
        if (request.outputsPerIndex() != dimensions.iterations()) {
            return RequestValidation.unsupported(DiagnosticCode.UNSUPPORTED, providerId + " returns "
                    + dimensions.iterations() + " outputs per index, not " + request.outputsPerIndex());
        }
        return RequestValidation.supported(nativeShockModel, volatilityMode, decay, dimensions);
    }

    /**
     * 验证请求输入缓冲区的快照：它们的形状，对于近似请求，还有已认证的误差范围。
     */
    private RequestValidation validateInputs(KernelRequest request, RequestValidation validation,
            List<double[]> inputs) {
        Dimensions dimensions = validation.dimensions();
        boolean exact = request.determinism() == Determinism.BITWISE_IDENTICAL;
        int shockModel = (int) request.params()[PARAM_SHOCK_MODEL];
        String shapeProblem = inputShapeProblem(inputs, dimensions);
        if (shapeProblem != null) {
            return RequestValidation.unsupported(DiagnosticCode.UNSUPPORTED, providerId + " " + shapeProblem);
        }
        if (!exact) {
            String reason = ShockPathErrorBound.uncertifiableReason(precision, shockModel, validation.volatilityMode(),
                    dimensions.horizon(), inputs);
            if (reason != null) {
                return RequestValidation.unsupported(DiagnosticCode.UNSUPPORTED,
                        providerId + " cannot certify an approximate tolerance: " + reason + "; scalar path");
            }
            double bound = ShockPathErrorBound.maxRelativePriceError(precision, shockModel, dimensions.horizon(),
                    inputs);
            if (!(bound <= request.tolerance())) {
                return RequestValidation.unsupported(DiagnosticCode.UNSUPPORTED,
                        providerId + " cannot certify approximate tolerance " + request.tolerance()
                                + " for these inputs:" + " its " + precision.name().toLowerCase(Locale.ROOT)
                                + " lane may differ from the scalar price by a relative " + bound + "; raise -D"
                                + AccelerationRuntime.APPROXIMATE_TOLERANCE_PROPERTY + " or run the scalar path");
            }
        }
        return validation;
    }

    private static int nativeShockModel(int shockModel) {
        return switch (shockModel) {
        case SHOCK_HISTORICAL_BOOTSTRAP -> NATIVE_BOOTSTRAP;
        case SHOCK_STANDARDIZED_EMPIRICAL -> NATIVE_STANDARDIZED;
        case SHOCK_NORMAL -> NATIVE_NORMAL;
        default -> -1;
        };
    }

    private static String inputShapeProblem(List<double[]> inputs, Dimensions dimensions) {
        if (inputs.size() != INPUT_COUNT) {
            return "expects " + INPUT_COUNT + " input buffers, not " + inputs.size();
        }
        int decisions = dimensions.decisions();
        for (int buffer : new int[] { INPUT_PRICES, INPUT_MEANS, INPUT_DRIFTS, INPUT_VARIANCES }) {
            if (inputs.get(buffer).length != decisions) {
                return "expects " + decisions + " values in input buffer " + buffer + ", not "
                        + inputs.get(buffer).length;
            }
        }
        long returns = (long) decisions + dimensions.lookback() - 1L;
        if (inputs.get(INPUT_RETURNS).length != returns) {
            return "expects a shared returns buffer of " + returns + " values, not " + inputs.get(INPUT_RETURNS).length;
        }
        return null;
    }

    /**
     * 无需加载原生代码即可访问答案库：通过明确配置的路径或打包的分类器资源实现。
     */
    abstract boolean libraryPresent();

    /** 当没有库存在时，关于不可用诊断的详细信息。 */
    abstract String libraryDetail();

    /** 加载库，探测设备，并返回样本内核。 */
    abstract SampleKernel ensureKernel();

    /** 在尚未运行任何探针时，用于资格鉴定的设备系列。 */
    String deviceFamily() {
        return "generic";
    }

    /** 评估中报告的设备标签。 */
    String deviceId() {
        String probed = probedDevice;
        return backendName() + "/" + (probed == null ? deviceFamily() : probed);
    }

    /** 从原生探针中获取的设备名称，或在首次执行前为空。 */
    final String probedDevice() {
        return probedDevice;
    }

    /**
     * 记录一次成功的原生探测；后续评估会报告设备情况并确认其上限。
     */
    final void recordProbe(String device, long ceilingBytes) {
        probedDevice = Objects.requireNonNull(device, "device must not be null");
        probedCeilingBytes = Math.max(1L, ceilingBytes);
    }

    private String backendName() {
        return backend.name().toLowerCase(Locale.ROOT);
    }

    private Assessment unsupported(DiagnosticCode code, String detail) {
        return Assessment.unsupported(backend, deviceId(), code, providerId, detail);
    }

    private String perDecisionDetail(Dimensions dimensions, long ceiling) {
        return providerId + " needs %,d bytes per decision plus %,d shared bytes, above the %,d-byte device budget"
                .formatted(dimensions.bytesPerDecision(), dimensions.fixedBytes(), ceiling);
    }

    /**
     * 解释了为什么某个请求的精度模式不受支持。那些原生通道无法处理版本化样本输出的后端会覆盖此特性。
     */
    String accuracyDetail(KernelRequest request, boolean exact) {
        if (exact) {
            return providerId + " is not exact-capable; exact requests stay scalar"
                    + (approximateCapable
                            ? " unless -D" + AccelerationRuntime.APPROXIMATE_TOLERANCE_PROPERTY
                                    + " opts into an approximate tolerance"
                            : "");
        }
        return providerId + " serves exact requests only and declines approximate tolerance " + request.tolerance();
    }

    private static long deviceBudget() {
        long configured = Long.getLong(AccelerationRuntime.MAX_DEVICE_BYTES_PROPERTY, DEFAULT_DEVICE_BYTES);
        return configured > 0L ? configured : DEFAULT_DEVICE_BYTES;
    }

    private long memoryCeiling() {
        long budget = deviceBudget();
        long probed = probedCeilingBytes;
        return probed <= 0L ? budget : Math.min(budget, probed);
    }

    /**
     * 仅从请求原语中派生出分块尺寸。这里不分配缓冲区；拒绝操作在物质化之前进行。每个决策行包含三个状态双数加一个新的共享返回值，而
     * {@code lookback - 1} 开头的返回值由分块的每一行共享。
     */
    private Dimensions dimensions(KernelRequest request, double[] params) {
        int horizon = (int) params[PARAM_HORIZON];
        int iterations = (int) params[PARAM_ITERATIONS];
        int lookback = (int) params[PARAM_LOOKBACK];
        if (horizon < 1 || horizon != params[PARAM_HORIZON] || iterations < 1 || iterations != params[PARAM_ITERATIONS]
                || lookback < 1 || lookback != params[PARAM_LOOKBACK]) {
            throw new ArithmeticException("kernel dimensions must be positive integers");
        }
        int decisions = request.size();
        int outputCells = Math.multiplyExact(decisions, iterations);
        long steps = Math.multiplyExact((long) outputCells, horizon);
        long perDecisionInputs = 4L * Double.BYTES;
        long fixedBytes = Math.multiplyExact(lookback - 1L, 2L * Double.BYTES);
        long stagedBytes = Math
                .addExact(Math.multiplyExact(Math.multiplyExact((long) decisions, perDecisionInputs), 2L), fixedBytes);
        long outputBytes = Math.multiplyExact((long) outputCells, Double.BYTES);
        long bytesPerDecision = Math.addExact(perDecisionInputs * 2L,
                Math.multiplyExact((long) iterations, Double.BYTES + WORKSPACE_BYTES_PER_PATH));
        long peakBytes = Math.addExact(Math.addExact(stagedBytes, outputBytes), 256L);
        return new Dimensions(decisions, horizon, iterations, lookback, steps, stagedBytes, fixedBytes,
                bytesPerDecision, peakBytes);
    }

    private int decisionsPerChunk(Dimensions dimensions, long ceiling) {
        long capacity = (ceiling - dimensions.fixedBytes()) / dimensions.bytesPerDecision();
        long nativeCellCapacity = Integer.MAX_VALUE / (long) dimensions.iterations();
        long nativeHistoryCapacity = Integer.MAX_VALUE - (dimensions.lookback() - 1L);
        capacity = Math.min(capacity, Math.min(nativeCellCapacity, nativeHistoryCapacity));
        if (capacity < 1L) {
            throw new NativeProviderException(perDecisionDetail(dimensions, ceiling));
        }
        return (int) Math.min(capacity, Integer.MAX_VALUE);
    }

    private NativeForecastRequest nativeChunk(KernelRequest request, RequestValidation validation,
            List<double[]> inputs, int base, int count) {
        Dimensions dimensions = validation.dimensions();
        double[] returns = inputs.get(INPUT_RETURNS);
        // 行r 读取了 returns[r .. r + lookback - 1]的值，因此会有若干行数据。
        // [base, base + count)需要共享的切片[base, base + count + lookback - 1)。
        double[] chunkReturns = Arrays.copyOfRange(returns, base, base + count + dimensions.lookback() - 1);
        return new NativeForecastRequest(Math.addExact(request.fromInclusive(), base), count, dimensions.horizon(),
                dimensions.iterations(), dimensions.lookback(), request.seed(), validation.nativeShockModel(),
                validation.volatilityMode(), validation.decay(),
                Arrays.copyOfRange(inputs.get(INPUT_MEANS), base, base + count),
                Arrays.copyOfRange(inputs.get(INPUT_DRIFTS), base, base + count),
                Arrays.copyOfRange(inputs.get(INPUT_VARIANCES), base, base + count), chunkReturns);
    }

    private record Dimensions(int decisions, int horizon, int iterations, int lookback, long steps, long stagedBytes,
            long fixedBytes, long bytesPerDecision, long peakBytes) {
    }

    private record RequestValidation(int nativeShockModel, int volatilityMode, double decay, Dimensions dimensions,
            DiagnosticCode code, String detail) {

        static RequestValidation supported(int nativeShockModel, int volatilityMode, double decay,
                Dimensions dimensions) {
            return new RequestValidation(nativeShockModel, volatilityMode, decay, dimensions, null, null);
        }

        static RequestValidation unsupported(DiagnosticCode code, String detail) {
            return new RequestValidation(-1, -1, Double.NaN, null, code, detail);
        }

        boolean supported() {
            return code == null;
        }
    }
}
