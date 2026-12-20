/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.acceleration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BarSeries.BarSeriesChangeSnapshot;
import org.ta4j.core.Indicator;

/**
 * 为加速指标评估而设定的进入点。
 *
 * <p>
 * 提供者从不观察 ta4j 领域图。 A {@link KernelIndicator} 快照将连续的一系列决策索引转换为不可变版本的
 * {@link KernelRequest}，该版本仅由原语、工作负载形状和数字合约构建。
 * 提供者以原始数据（{@link KernelResult}）作为响应；运行时会验证这些原始数据，并通过指标的解码器将原始数据重构为领域值，并在出现故障时回退到
 * CPU 进行处理。 CPU 通道在相同的请求形态下运行指标自身的 {@link Kernel}，因此加速值就是 CPU 值。 评估操作从不初始化原生代码。
 *
 * <p>
 * 选择是基于成本的。每个被发现的提供商都会得到评估；支持的评估根据预测的最终端到端成本进行排序，并采用有文档记录的稳定仲裁方式解决冲突，然后与内核的标量基线（CPU
 * 交叉点）进行比较，最后采用最佳优先策略执行，并在每次尝试失败后采取回退措施。故障隔离取决于提供商、设备以及操作版本。
 *
 * <p>
 * 如果某个读取的索引无法开始批量处理——例如索引不可用、系列不再保留的窗口、或在处理过程中发生变化的系列——则计算将由 CPU
 * 负责，下一次读取会再次尝试。因此，早期读取的结果无法为后续范围中的其他读取启用加速功能。那些永远无法被批量处理的工作负载，以及任何提供者都不愿意接受的请求，都将由
 * CPU 负责处理。 提供者拒绝保留他们输入的诊断信息——提供者
 * ID、准确性或库要求、内存详情——而不是通用的代码。当没有任何提供者能够执行请求时，诊断结果将保留由第一个提供者导致的拒绝信息。
 *
 * <h2>符合条件的指标</h2>
 * <p>
 * 每个 {@link KernelIndicator}。今天就是
 * {@link org.ta4j.core.indicators.forecast.MonteCarloPriceForecastIndicator}，其核心为
 * {@link Operation#MONTE_CARLO_SHOCK_PATHS_V1}。其他所有指标始终在 CPU 上运行。
 *
 * <h2>控制</h2>
 * <ul>
 * <li>{@value #PROPERTY}: {@code auto} 或 {@code true} 启用范围；未设置时，{@code off} 或
 * {@code false}（默认选项）则保持所有操作在 CPU 上执行，而不涉及提供程序代码。</li>
 * <li>在类路径中实现的 {@link Provider}，通过 {@link ServiceLoader} 发现。如果没有这个实现，启用的范围将回退到
 * CPU 级别。</li>
 * <li>A scope: {@code BarSeriesManager} 在每次运行时都会打开一个；其他调用者则使用
 * {@link #open(BarSeries, int, int)}，并采用 try-with-resources 机制。 在范围之外读取的值在 CPU
 * 上进行计算。</li>
 * <li>{@value #MAX_DEVICE_BYTES_PROPERTY} 限定了每个请求的设备内存估计值（默认值为 1
 * GiB）；较大的工作负载会被分割或拒绝。</li>
 * <li>{@value #APPROXIMATE_TOLERANCE_PROPERTY} 的选项提供程序将批次处理成
 * {@link Determinism#APPROXIMATE} 的结果，且这一结果存在一个有限的允许误差范围；如果未设置此选项，则每个请求都将被视为
 * {@link Determinism#BITWISE_IDENTICAL}。详见
 * {@link #approximateTolerance()}。</li>
 * <li>{@link #lastDiagnostic()} 报告当前或上一次关闭时是否有加速现象，如果没有，则提供具体原因。</li>
 * </ul>
 *
 * @since 0.27.1
 */
public final class AccelerationRuntime {

    /**
     * 系统属性选择范围加速运行模式：{@code auto} 或 {@code true} 启用该模式，{@code off} 或 {@code false}
     * 则禁用该模式（不区分大小写）。已移除的 {@code cpu}、{@code metal}、{@code cuda}、{@code hybrid} 和
     * {@code required} 模式，以及任何其他值均被拒绝。
     *
     * @since 0.27.1
     */
    public static final String PROPERTY = "ta4j.acceleration.enabled";

    /**
     * 系统属性，限制每次请求时设备内存的估计值，以字节为单位，在联系任何提供者之前生效。默认值为 1 GiB。
     *
     * @since 0.27.1
     */
    public static final String MAX_DEVICE_BYTES_PROPERTY = "ta4j.acceleration.maxDeviceBytes";

    /**
     * 系统属性要求执行结果具有有限的正数近似容差，这是提供商必须针对标量事务处理器满足的条件。未设置（或无效）的情况下，仅允许采用完全相同的位运算方式来实现执行。
     *
     * @since 0.29.1
     */
    public static final String APPROXIMATE_TOLERANCE_PROPERTY = "ta4j.acceleration.approximateTolerance";

    private static final Logger LOG = LoggerFactory.getLogger(AccelerationRuntime.class);

    private static final long DEFAULT_MAX_DEVICE_BYTES = 1L << 30;

    /**
     * 在自动选择启用之前，相对于标量基线，预测的最终端到端加速最小值必须小于或等于标量估计值除以该因子后的结果。较小的预测收益仍属于标量范围，并带有
     * {@link DiagnosticCode#CPU_FASTER} 诊断标记。
     */
    static final double MIN_PREDICTED_SPEEDUP = 1.5d;

    private static final ThreadLocal<Context> CURRENT = new ThreadLocal<>();

    /**
     * 在此线程中，对最近关闭的自动范围进行了诊断，以便调用者能够检查为什么一个已完成的运行仍然停留在 CPU 上。
     */
    private static final ThreadLocal<Diagnostic> LAST_CLOSED_DIAGNOSTIC = new ThreadLocal<>();

    /**
     * 注意防范不断失败的提供者发现迭代器：在连续出现多次失败的情况下，发现过程会终止，而不是继续循环。
     */
    private static final int MAX_CONSECUTIVE_DISCOVERY_FAILURES = 64;

    private static volatile List<Provider> discoveredProviders;

    private AccelerationRuntime() {
    }

    /**
     * 打开一个用于回测运行的加速范围，并将其绑定到当前线程。
     *
     * @param series 运行序列
     * @param from   包含运行开始索引
     * @param to     包含运行结束索引
     * @return 范围处理，返回到包含的范围
     * @since 0.27.1
     */
    public static Scope open(BarSeries series, int from, int to) {
        Objects.requireNonNull(series, "series must not be null");
        if (!enabled()) {
            Context previous = CURRENT.get();
            CURRENT.remove();
            return () -> CURRENT.set(previous);
        }
        Context previous = CURRENT.get();
        Context context = new Context(from, to, previous);
        CURRENT.set(context);
        return context;
    }

    /**
     * 返回当前范围已验证的批次所持有的索引值，当没有索引覆盖时，计划并执行从 {@code index} 开始的批次。
     *
     * @return 加速值，或用于 CPU 计算的 {@code null}
     */
    static <T> T batchValue(KernelIndicator<T> indicator, int index) {
        Context context = CURRENT.get();
        if (context == null || context.suspended) {
            return null;
        }
        return context.value(indicator, index);
    }

    /**
     * 构建从 {@code fromInclusive} 开始的 {@code rows} 个决策索引的请求，该请求由 CPU
     * 通道和提供程序批次共享，因此两者运行相同的请求格式。一个有限的正数 {@code tolerance} 选择
     * {@link Determinism#APPROXIMATE}；{@code NaN} 保留
     * {@link Determinism#BITWISE_IDENTICAL}。
     */
    static KernelRequest request(Kernel kernel, int fromInclusive, int rows, double[][] rowInputs, double[] window,
            double tolerance) {
        int windowLength = kernel.windowLength();
        List<double[]> inputs = new ArrayList<>(rowInputs.length + (windowLength > 0 ? 1 : 0));
        Collections.addAll(inputs, rowInputs);
        if (windowLength > 0) {
            inputs.add(window);
        }
        long scalarNanosPerRow = kernel.scalarNanosPerRow();
        long scalarNanos = scalarNanosPerRow <= 0L ? 0L : saturatedMultiply(scalarNanosPerRow, rows);
        long peakDeviceBytes = saturatedAdd(fixedDeviceBytes(kernel),
                saturatedMultiply(kernel.deviceBytesPerRow(), rows));
        Determinism determinism = Double.isNaN(tolerance) ? Determinism.BITWISE_IDENTICAL : Determinism.APPROXIMATE;
        return new KernelRequest(kernel.operation(), fromInclusive, fromInclusive + rows - 1, kernel.outputsPerRow(),
                NumericEncoding.FLOAT64, determinism, kernel.seed(), tolerance, kernel.params(), inputs, scalarNanos,
                peakDeviceBytes);
    }

    /** 窗口前缀中的设备字节，由一批中的每一行共享。 */
    private static long fixedDeviceBytes(Kernel kernel) {
        return Math.max(0L, kernel.windowLength() - 1L) * Double.BYTES;
    }

    private static long saturatedMultiply(long left, long right) {
        long high = Math.multiplyHigh(left, right);
        long low = left * right;
        return high == 0L && low >= 0L ? low : Long.MAX_VALUE;
    }

    private static long saturatedAdd(long left, long right) {
        long sum = left + right;
        return sum < 0L ? Long.MAX_VALUE : sum;
    }

    /**
     * 返回当前打开范围的诊断信息，或者当此线程中没有打开范围时，返回最近关闭的自动范围的诊断信息——例如在 {@code BarSeriesManager}
     * 返回之后。
     *
     * @return 当前或上一次关闭的诊断结果，或者当此线程中从未关闭自动范围时则为空。
     * @since 0.27.1
     */
    public static Optional<Diagnostic> lastDiagnostic() {
        Context context = CURRENT.get();
        if (context != null) {
            return Optional.of(context.diagnostic);
        }
        Diagnostic diagnostic = LAST_CLOSED_DIAGNOSTIC.get();
        return diagnostic == null ? Optional.empty() : Optional.of(diagnostic);
    }

    static long maxDeviceBytes() {
        String configured = System.getProperty(MAX_DEVICE_BYTES_PROPERTY);
        if (configured == null || configured.isBlank()) {
            return DEFAULT_MAX_DEVICE_BYTES;
        }
        try {
            long parsed = Long.parseLong(configured.trim());
            return parsed > 0 ? parsed : DEFAULT_MAX_DEVICE_BYTES;
        } catch (NumberFormatException exception) {
            LOG.warn("Invalid {}='{}'; using default {}", MAX_DEVICE_BYTES_PROPERTY, configured,
                    DEFAULT_MAX_DEVICE_BYTES);
            return DEFAULT_MAX_DEVICE_BYTES;
        }
    }

    /**
     * 返回已选择的近似容忍度，当要求精确且位相同的执行时，结果为 {@code NaN}。
     *
     * <p>
     * 该属性控制提供者批请求的确定性契约：一个有限的正数值会选择具有该容忍度的
     * {@link Determinism#APPROXIMATE}，而任何其他值——未设置、空白、非数字或非正数——都会保持
     * {@link Determinism#BITWISE_IDENTICAL}，并采用 {@code NaN} 的容忍度。
     * 无效的配置永远不会默默地提高准确性；它会退化为精确性。
     *
     * @return 有限的正数近似容忍度，或者对于精确要求则为 {@code NaN}
     * @since 0.29.1
     */
    public static double approximateTolerance() {
        String configured = System.getProperty(APPROXIMATE_TOLERANCE_PROPERTY);
        if (configured == null || configured.isBlank()) {
            return Double.NaN;
        }
        double tolerance;
        try {
            tolerance = Double.parseDouble(configured.trim());
        } catch (NumberFormatException exception) {
            LOG.warn("Invalid {}='{}'; using exact execution", APPROXIMATE_TOLERANCE_PROPERTY, configured);
            return Double.NaN;
        }
        if (Double.isNaN(tolerance)) {
            return Double.NaN;
        }
        if (!Double.isFinite(tolerance) || tolerance <= 0d) {
            LOG.warn("{} must be a finite positive tolerance, was '{}'; using exact execution",
                    APPROXIMATE_TOLERANCE_PROPERTY, configured);
            return Double.NaN;
        }
        return tolerance;
    }

    static synchronized void useProvidersForTests(List<Provider> providers) {
        discoveredProviders = List.copyOf(providers);
    }

    static synchronized void resetProvidersForTests() {
        discoveredProviders = null;
        CURRENT.remove();
        LAST_CLOSED_DIAGNOSTIC.remove();
    }

    private static boolean enabled() {
        String configured = System.getProperty(PROPERTY);
        if (configured == null || configured.isBlank()) {
            return false;
        }
        return switch (configured.trim().toLowerCase(Locale.ROOT)) {
        case "off", "false" -> false;
        case "auto", "true" -> true;
        default -> throw new IllegalArgumentException(
                PROPERTY + " must be 'auto', 'true', 'off' or 'false', but was '" + configured + "'");
        };
    }

    private static List<Provider> providers() {
        List<Provider> providers = discoveredProviders;
        if (providers != null) {
            return providers;
        }
        synchronized (AccelerationRuntime.class) {
            providers = discoveredProviders;
            if (providers == null) {
                List<Provider> loaded;
                try {
                    loaded = loadProviders(ServiceLoader.load(Provider.class).iterator());
                } catch (LinkageError | RuntimeException exception) {
                    LOG.warn("Acceleration provider discovery failed: {}", failureMessage(exception));
                    loaded = List.of();
                }
                providers = loaded;
                discoveredProviders = providers;
            }
        }
        return providers;
    }

    /**
     * 在迭代提供程序发现源时，跳过无法实例化的条目，而不是中断整个发现过程。同时，防止迭代器不断失败，并且始终返回结果列表，以避免重复进行失败的扫描。
     *
     * @param iterator 提供程序发现迭代器，通常来自 ServiceLoader
     * @return 不可修改的发现提供程序，可能为空
     * @since 0.27.1
     */
    static List<Provider> loadProviders(Iterator<Provider> iterator) {
        List<Provider> loaded = new ArrayList<>();
        int consecutiveFailures = 0;
        while (true) {
            Provider provider;
            try {
                if (!iterator.hasNext()) {
                    break;
                }
                provider = iterator.next();
            } catch (ServiceConfigurationError exception) {
                consecutiveFailures++;
                if (consecutiveFailures >= MAX_CONSECUTIVE_DISCOVERY_FAILURES) {
                    LOG.warn("Acceleration provider discovery aborted after {} consecutive failures; last error: {}",
                            consecutiveFailures, String.valueOf(exception.getMessage()));
                    break;
                }
                LOG.warn("Skipping acceleration provider entry: {}", String.valueOf(exception.getMessage()));
                continue;
            }
            consecutiveFailures = 0;
            if (provider != null) {
                loaded.add(provider);
            }
        }
        return List.copyOf(loaded);
    }

    /**
     * 可自动关闭的加速范围。
     *
     * @since 0.27.1
     */
    @FunctionalInterface
    public interface Scope extends AutoCloseable {

        /**
         * 关闭作用域并恢复任何包含的执行作用域。
         *
         * @since 0.27.1
         */
        @Override
        void close();
    }

    /**
     * 版本化的加速操作。仅核心可以接受新的操作。
     *
     * @since 0.27.1
     */
    public enum Operation {

        /**
         * 蒙特卡洛冲击路径核函数，合同版本 1。
         *
         * @since 0.27.1
         */
        MONTE_CARLO_SHOCK_PATHS_V1(1);

        private final int version;

        Operation(int version) {
            this.version = version;
        }

        /**
         * 返回操作合约版本。
         *
         * @return 合同版本
         * @since 0.27.1
         */
        public int version() {
            return version;
        }
    }

    /**
     * 原始数字编码的内核缓冲区。
     *
     * @since 0.27.1
     */
    public enum NumericEncoding {

        /**
         * IEEE-754 二进制 64，与 {@code DoubleNum} 标量语义相匹配。
         *
         * @since 0.27.1
         */
        FLOAT64
    }

    /**
     * 确定性要求核函数结果必须满足的条件。
     *
     * @since 0.27.1
     */
    public enum Determinism {

        /**
         * 与相同请求输入的标量 oracle 具有相同的位表示形式。
         *
         * @since 0.27.1
         */
        BITWISE_IDENTICAL,

        /**
         * 在标量预言机的明确请求的数值容忍范围内。使用此合约需要一个有限的正数内核请求容忍度。提供者有责任对标量预言机进行精度验证。运行时会验证输出形状、有限性和数据的新鲜度。
         * 它不会在每次执行中重新执行标量工作负载。
         *
         * @since 0.29.1
         */
        APPROXIMATE
    }

    /**
     * 有效的执行后端
     *
     * @since 0.27.1
     */
    public enum Backend {

        /**
         * 标准的标量 CPU 备用方案
         *
         * @since 0.27.1
         */
        CPU,

        /**
         * 苹果金属。
         *
         * @since 0.27.1
         */
        METAL,

        /**
         * NVIDIA CUDA.
         *
         * @since 0.27.1
         */
        CUDA,

        /**
         * 克洛诺斯 OpenCL。
         *
         * @since 0.27.1
         */
        OPENCL
    }

    /**
     * 提供器诊断信息已类型化。
     *
     * @param code       稳定代码
     * @param providerId 提供者标识符，或 {@code none}
     * @param detail     详细内容
     * @since 0.27.1
     */
    public record Diagnostic(DiagnosticCode code, String providerId, String detail) {

        /**
         * 进行诊断验证。
         *
         * @since 0.27.1
         */
        public Diagnostic {
            Objects.requireNonNull(code, "code must not be null");
            Objects.requireNonNull(providerId, "providerId must not be null");
            Objects.requireNonNull(detail, "detail must not be null");
        }
    }

    /**
     * 稳定的诊断和备用代码。
     *
     * @since 0.27.1
     */
    public enum DiagnosticCode {

        /**
         * 提供商的执行已完成。
         *
         * @since 0.27.1
         */
        ACCELERATED,

        /**
         * 没有可选的提供者产物存在。
         *
         * @since 0.27.1
         */
        NO_PROVIDER,

        /**
         * 工作负载永远无法分批处理，或者没有读取到任何内核指标。
         *
         * @since 0.27.1
         */
        UNSUPPORTED,

        /**
         * 提供程序或设备无法使用。
         *
         * @since 0.27.1
         */
        PROVIDER_UNAVAILABLE,

        /**
         * 预测 CPU 性能会更快。
         *
         * @since 0.27.1
         */
        CPU_FASTER,

        /**
         * 在提供商的加工过程中，该系列发生了变化。
         *
         * @since 0.27.1
         */
        STALE_SERIES,

        /**
         * 提供器执行失败。
         *
         * @since 0.27.1
         */
        PROVIDER_FAILURE,

        /**
         * 提供者的输出未能完全满足请求要求
         *
         * @since 0.27.1
         */
        INVALID_RESULT,

        /**
         * 某个提供商支持该工作负载，但在该设备上没有对其成本进行测量，因此运行时会优先使用 CPU 资源，而不是使用性能不佳的设备。 提供者通过预测
         * {@link Long#MAX_VALUE} 来发出信号。
         *
         * @since 0.29.1
         */
        NOT_QUALIFIED
    }

    /**
     * 不可变版本的核心请求，完全由原语、工作负载形态以及数字合同构建而成。提供者不会收到任何指标、序列、{@code Num} 图表或预测类型。
     *
     * @param operation               需要执行的操作
     * @param fromInclusive           这批中的第一个决策索引
     * @param toInclusive             批次中的最后一个决策索引
     * @param outputsPerIndex         每个决策指标的原始数值
     * @param numeric                 每个缓冲区的原始编码
     * @param determinism             确定性合约必须满足的条件
     * @param seed                    基础种子；按索引混合由操作合同定义
     * @param tolerance               对 {@link Determinism#APPROXIMATE} 请求的有限正容忍度；
     *                                {@code NaN} 对应
     *                                {@link Determinism#BITWISE_IDENTICAL}
     * @param params                  根据操作合同定义的操作参数（序数、计数、因子）
     * @param inputs                  只读原语输入缓冲区
     * @param estimatedScalarNanos    用于比较交叉点的标量基线估计值，在未知时结果为非正数。
     * @param peakDeviceBytesEstimate 以字节为单位表示的声明峰值设备内存
     * @since 0.27.1
     */
    public record KernelRequest(Operation operation, int fromInclusive, int toInclusive, int outputsPerIndex,
            NumericEncoding numeric, Determinism determinism, long seed, double tolerance, double[] params,
            List<double[]> inputs, long estimatedScalarNanos, long peakDeviceBytesEstimate) {
        /**
         * 验证并防御性地复制内核请求。
         *
         * @throws IllegalArgumentException 如果范围、输出宽度、峰值估计或确定性/容忍度配对无效
         * @since 0.27.1
         */
        public KernelRequest {
            Objects.requireNonNull(operation, "operation must not be null");
            Objects.requireNonNull(numeric, "numeric must not be null");
            Objects.requireNonNull(determinism, "determinism must not be null");
            Objects.requireNonNull(params, "params must not be null");
            Objects.requireNonNull(inputs, "inputs must not be null");
            if (fromInclusive > toInclusive || outputsPerIndex < 1) {
                throw new IllegalArgumentException(
                        "request range [" + fromInclusive + ", " + toInclusive + "] is invalid");
            }
            if (peakDeviceBytesEstimate < 0) {
                throw new IllegalArgumentException("peakDeviceBytesEstimate must be >= 0");
            }
            if (determinism == Determinism.APPROXIMATE ? !(Double.isFinite(tolerance) && tolerance > 0d)
                    : !Double.isNaN(tolerance)) {
                throw new IllegalArgumentException(determinism == Determinism.APPROXIMATE
                        ? "APPROXIMATE requests need a finite positive tolerance, was " + tolerance
                        : "BITWISE_IDENTICAL requests carry a NaN tolerance, was " + tolerance);
            }
            params = params.clone();
            List<double[]> copies = new ArrayList<>(inputs.size());
            for (double[] buffer : inputs) {
                copies.add(Objects.requireNonNull(buffer, "input buffer must not be null").clone());
            }
            inputs = List.copyOf(copies);
        }

        /**
         * 返回原始输入缓冲区的防御性副本。
         *
         * @return 不可修改的复制缓冲区列表
         * @since 0.27.1
         */
        @Override
        public List<double[]> inputs() {
            List<double[]> copies = new ArrayList<>(inputs.size());
            for (double[] buffer : inputs) {
                copies.add(buffer.clone());
            }
            return List.copyOf(copies);
        }

        /**
         * 返回批次中决策指标的个数。
         *
         * @since 0.27.1
         */
        public int size() {
            return Math.addExact(Math.subtractExact(toInclusive, fromInclusive), 1);
        }

        /**
         * 返回预期的原始输出长度。
         *
         * @return {@code size() * outputsPerIndex}
         * @since 0.27.1
         */
        public int expectedOutputLength() {
            return Math.multiplyExact(size(), outputsPerIndex);
        }

        /**
         * 返回输入缓冲区中的一个元素，而不复制它。
         *
         * @param buffer   输入缓冲索引
         * @param position 缓冲区内的元素位置
         * @return 输入值
         * @since 0.27.1
         */
        public double input(int buffer, int position) {
            return inputs.get(buffer)[position];
        }

        /**
         * 返回一个操作参数，而不复制参数数组。
         *
         * @param index 参数索引
         * @return 参数值
         * @since 0.27.1
         */
        public double param(int index) {
            return params[index];
        }

        /**
         * 返回操作参数的副本。
         *
         * @return 防御性复制，不进入实时缓冲区
         * @since 0.27.1
         */
        @Override
        public double[] params() {
            return params.clone();
        }
    }

    /**
     * 原始内核输出。数值为原始类型；领域重建由核心负责。
     *
     * @param outputs           行优先的原始输出，长度为
     *                          {@code request.size() * outputsPerIndex}
     * @param nativeInitialized 是否初始化了原生代码
     * @param elapsedNanos      提供商测量的内核时间
     * @since 0.27.1
     */
    public record KernelResult(double[] outputs, boolean nativeInitialized, long elapsedNanos) {

        /**
         * 验证并防御性地复制内核结果。
         *
         * @since 0.27.1
         */
        public KernelResult {
            Objects.requireNonNull(outputs, "outputs must not be null");
            outputs = outputs.clone();
            if (elapsedNanos < 0L) {
                throw new IllegalArgumentException("elapsedNanos must be >= 0");
            }
        }

        /**
         * 返回原始内核输出的副本。
         *
         * @return 防御性复制，不进入实时缓冲区
         * @since 0.27.1
         */
        @Override
        public double[] outputs() {
            return outputs.clone();
        }
    }

    /**
     * 对某一提供商的评估及请求。在初始化原生代码或产生可观察的副作用的情况下生成。
     *
     * @param supported           提供者是否能够执行该请求
     * @param backend             提供者将使用的后端
     * @param deviceId            稳定的设备标识符
     * @param predictedTotalNanos 预测的端到端纳秒时间，包括传输和启动的额外时间；或者
     *                            {@link Long#MAX_VALUE}，当提供者对这项工作负载和设备的成本没有测量数据时（记为
     *                            {@link DiagnosticCode#NOT_QUALIFIED}）
     * @param peakDeviceBytes     已确认的峰值设备内存
     * @param deterministic       提供商是否符合请求确定性合同
     * @param diagnostic          不支持时的说明
     * @since 0.27.1
     */
    public record Assessment(boolean supported, Backend backend, String deviceId, long predictedTotalNanos,
            long peakDeviceBytes, boolean deterministic, Diagnostic diagnostic) {

        /**
         * 验证评估结果。
         *
         * @since 0.27.1
         */
        public Assessment {
            Objects.requireNonNull(backend, "backend must not be null");
            Objects.requireNonNull(deviceId, "deviceId must not be null");
            Objects.requireNonNull(diagnostic, "diagnostic must not be null");
        }

        /**
         * 创建一份支持性的评估。
         *
         * @since 0.27.1
         */
        public static Assessment supported(Backend backend, String deviceId, long predictedTotalNanos,
                long peakDeviceBytes, boolean deterministic) {
            return new Assessment(true, backend, deviceId, predictedTotalNanos, peakDeviceBytes, deterministic,
                    new Diagnostic(DiagnosticCode.ACCELERATED, "assessed", "supported"));
        }

        /**
         * 创建一种不支持的评估方式。
         *
         * @since 0.27.1
         */
        public static Assessment unsupported(Backend backend, String deviceId, DiagnosticCode code, String providerId,
                String detail) {
            return new Assessment(false, backend, deviceId, Long.MAX_VALUE, Long.MAX_VALUE, false,
                    new Diagnostic(code, providerId, detail));
        }
    }

    /**
     * 提供方服务接口。实现仅处理 {@link KernelRequest} 原语，并以原始原语进行响应。
     *
     * <p>
     * 提供者构造方法不得探测设备或加载原生库，且 {@link #assess(KernelRequest)} 不得初始化原生代码。
     *
     * @since 0.27.1
     */
    public interface Provider {

        /**
         * 返回稳定的提供者标识符，默认为类名。
         *
         * @return 提供方 ID
         * @since 0.27.1
         */
        default String providerId() {
            return getClass().getName();
        }

        /**
         * 在不初始化原生代码的情况下评估请求。
         *
         * @param request 不可变内核请求
         * @return 成本评估
         * @since 0.27.1
         */
        Assessment assess(KernelRequest request);

        /**
         * 执行请求并返回原始数据
         *
         * <p>
         * 实施方必须执行请求中的数字和确定性合同条款，包括近似容差。仅返回有限的结果不足以满足合规性要求。运行时结构验证并非独立的数字精度检查。
         *
         * @param request 不可变内核请求
         * @return 原始内核输出
         * @since 0.27.1
         */
        KernelResult execute(KernelRequest request);
    }

    private static final class Context implements Scope {

        private final int fromInclusive;
        private final int toInclusive;
        private final Context previous;
        private final long memoryLimitBytes;
        private final long startedNanos = System.nanoTime();
        private final IdentityHashMap<Indicator<?>, CachedBatch> batches = new IdentityHashMap<>();
        private final Set<Indicator<?>> scalarFallback = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Map<String, String> quarantine = new HashMap<>();

        private boolean suspended;
        private boolean requested;
        private Backend effectiveBackend = Backend.CPU;
        private String providerInUse = "none";
        private boolean nativeInitialized;
        private long providerElapsedNanos;
        private Diagnostic diagnostic = new Diagnostic(DiagnosticCode.UNSUPPORTED, "none",
                "no eligible acceleration request");

        private Context(int fromInclusive, int toInclusive, Context previous) {
            this.fromInclusive = fromInclusive;
            this.toInclusive = toInclusive;
            this.previous = previous;
            this.memoryLimitBytes = maxDeviceBytes();
        }

        @SuppressWarnings("unchecked")
        private <T> T value(KernelIndicator<T> indicator, int index) {
            Objects.requireNonNull(indicator, "indicator must not be null");
            if (index < fromInclusive || index > toInclusive || scalarFallback.contains(indicator)) {
                return null;
            }
            BarSeries indicatorSeries = indicator.getBarSeries();
            CachedBatch cached = batches.get(indicator);
            if (cached != null && (!cached.matchesCurrentSeries(indicatorSeries) || index > cached.toInclusive)) {
                batches.remove(indicator);
                cached = null;
            }
            if (cached == null) {
                Evaluation evaluation = evaluate(indicator, index);
                if (evaluation.batch() == null) {
                    if (evaluation.permanent()) {
                        scalarFallback.add(indicator);
                    }
                    return null;
                }
                batches.put(indicator, evaluation.batch());
                cached = evaluation.batch();
            }
            return (T) cached.value(index);
        }

        private <T> Evaluation evaluate(KernelIndicator<T> indicator, int index) {
            requested = true;
            BarSeries indicatorSeries = indicator.getBarSeries();
            if (indicatorSeries.getBarHistoryRevision() < 0L) {
                diagnostic = new Diagnostic(DiagnosticCode.UNSUPPORTED, "none",
                        "series does not track bar-data revisions; accelerated batches cannot be invalidated");
                return Evaluation.unsupported();
            }
            BarSeriesChangeSnapshot beforePlanning = indicatorSeries.getBarSeriesChangeSnapshot(-1L);
            KernelRequest request;
            try {
                Plan plan = plan(indicator, index);
                if (plan.ineligibleReason() != null) {
                    diagnostic = new Diagnostic(DiagnosticCode.UNSUPPORTED, "none", plan.ineligibleReason());
                    return Evaluation.unsupported();
                }
                request = plan.request();
            } catch (LinkageError | RuntimeException exception) {
                diagnostic = new Diagnostic(DiagnosticCode.UNSUPPORTED, "none", "planning failed for "
                        + indicator.getClass().getSimpleName() + ": " + failureMessage(exception));
                return Evaluation.unsupported();
            }
            if (request == null) {
                return Evaluation.declined();
            }
            if (request.peakDeviceBytesEstimate() > memoryLimitBytes) {
                diagnostic = new Diagnostic(DiagnosticCode.UNSUPPORTED, "none", "peak device estimate "
                        + request.peakDeviceBytesEstimate() + " exceeds budget " + memoryLimitBytes);
                return Evaluation.unsupported();
            }
            List<Provider> providers = providers();
            if (providers.isEmpty()) {
                diagnostic = new Diagnostic(DiagnosticCode.NO_PROVIDER, "none",
                        "no acceleration provider was discovered");
                return Evaluation.unsupported();
            }
            List<RankedProvider> candidates = assess(request, providers);
            if (candidates.isEmpty()) {
                // assess() 已经记录了决定性的提供者下降情况。
                return Evaluation.unsupported();
            }
            int quarantinedSkipped = 0;
            for (RankedProvider candidate : candidates) {
                if (quarantine.containsKey(quarantineKey(candidate, request))) {
                    quarantinedSkipped++;
                    continue;
                }
                if (!matchesSeriesState(indicatorSeries, beforePlanning)) {
                    diagnostic = new Diagnostic(DiagnosticCode.STALE_SERIES, candidate.providerId,
                            "series changed after planning and before provider execution");
                    return Evaluation.declined();
                }
                KernelResult result = null;
                suspended = true;
                long started = System.nanoTime();
                try {
                    result = Objects.requireNonNull(candidate.provider.execute(request),
                            "acceleration provider returned null");
                    nativeInitialized |= result.nativeInitialized();
                } catch (LinkageError | RuntimeException exception) {
                    quarantine.put(quarantineKey(candidate, request), failureMessage(exception));
                    diagnostic = new Diagnostic(DiagnosticCode.PROVIDER_FAILURE, candidate.providerId,
                            failureMessage(exception));
                } finally {
                    providerElapsedNanos += System.nanoTime() - started;
                    suspended = false;
                }
                BarSeriesChangeSnapshot after = indicatorSeries.getBarSeriesChangeSnapshot(beforePlanning.revision());
                if (!sameSeriesState(beforePlanning, after)) {
                    diagnostic = new Diagnostic(DiagnosticCode.STALE_SERIES, candidate.providerId,
                            "series changed while the provider was evaluating");
                    return Evaluation.declined();
                }
                if (result == null) {
                    continue;
                }
                double[] rawOutputs = result.outputs;
                if (rawOutputs.length != request.expectedOutputLength() || !allFinite(rawOutputs)) {
                    quarantine.put(quarantineKey(candidate, request), "malformed raw output");
                    diagnostic = new Diagnostic(DiagnosticCode.INVALID_RESULT, candidate.providerId,
                            "provider output was malformed or non-finite for [%d, %d]"
                                    .formatted(request.fromInclusive(), request.toInclusive()));
                    continue;
                }
                List<Object> decoded;
                try {
                    decoded = decodeAll(request, rawOutputs, indicator);
                } catch (LinkageError | RuntimeException exception) {
                    quarantine.put(quarantineKey(candidate, request), failureMessage(exception));
                    diagnostic = new Diagnostic(DiagnosticCode.INVALID_RESULT, candidate.providerId,
                            failureMessage(exception));
                    continue;
                }
                // 解码可以重建每个领域的值，并且可以运行任意算法
                // 核心自有代码；发布要求捕获的修订版本仍需保持最新状态，因此在解码过程中的任何变更都不能将第一个过期的预测信息泄露到交易记录中。
                BarSeriesChangeSnapshot published = indicatorSeries.getBarSeriesChangeSnapshot(after.revision());
                if (!sameSeriesState(after, published)) {
                    diagnostic = new Diagnostic(DiagnosticCode.STALE_SERIES, candidate.providerId,
                            "series changed while decoded results were being prepared");
                    return Evaluation.declined();
                }
                effectiveBackend = candidate.assessment.backend();
                providerInUse = candidate.providerId;
                diagnostic = new Diagnostic(DiagnosticCode.ACCELERATED, providerInUse,
                        candidate.assessment.backend().name().toLowerCase(Locale.ROOT) + "/"
                                + candidate.assessment.deviceId() + " executed " + request.operation());
                return Evaluation.accelerated(
                        new CachedBatch(request.fromInclusive(), request.toInclusive(), decoded, published));
            }
            if (quarantinedSkipped == candidates.size()) {
                diagnostic = new Diagnostic(DiagnosticCode.PROVIDER_FAILURE, "none",
                        "every eligible provider is quarantined in this scope");
            }
            return Evaluation.unsupported();
        }

        /**
         * 截取从 {@code index} 开始、符合主机和设备内存预算的、最长的可用决策索引序列。
         *
         * @return 请求，当 {@code index} 本身不可用时则属于 {@code null} 请求，或者由于原因无法分批处理工作负载
         */
        private Plan plan(KernelIndicator<?> indicator, int index) {
            Kernel kernel = indicator.kernel();
            int windowLength = kernel.windowLength();
            int inputsPerRow = kernel.inputsPerRow();
            int outputsPerRow = kernel.outputsPerRow();
            long deviceBytesPerRow = kernel.deviceBytesPerRow();
            if (windowLength < 0 || inputsPerRow < 0 || outputsPerRow < 1 || deviceBytesPerRow < 0L) {
                return Plan.ineligible("kernel declares an invalid row shape");
            }
            BarSeries series = indicator.getBarSeries();
            long windowStart = (long) index - windowLength + 1L;
            if (index < series.getBeginIndex() || windowStart < series.getBeginIndex()) {
                return Plan.unavailable();
            }
            int prefixLength = Math.max(0, windowLength - 1);
            long rowHostBytes = (inputsPerRow + (windowLength > 0 ? 1L : 0L)) * Double.BYTES * 3L
                    + (long) outputsPerRow * Double.BYTES * 4L;
            long fixedHostBytes = (long) prefixLength * Double.BYTES * 3L;
            long hostRows = (Runtime.getRuntime().maxMemory() / 4L - fixedHostBytes) / rowHostBytes;
            long deviceRows = deviceBytesPerRow == 0L ? Long.MAX_VALUE
                    : (memoryLimitBytes - fixedDeviceBytes(kernel)) / deviceBytesPerRow;
            long arrayRows = Math.min(Integer.MAX_VALUE - (long) prefixLength, Integer.MAX_VALUE / outputsPerRow);
            long fittingRows = Math.min(Math.min(hostRows, deviceRows), arrayRows);
            if (fittingRows < 1L) {
                return Plan.ineligible("a single " + kernel.operation() + " row exceeds the host, device ("
                        + memoryLimitBytes + " bytes) or array budget");
            }
            int maxRows = (int) Math.min(fittingRows, (long) Math.min(toInclusive, series.getEndIndex()) - index + 1L);
            if (maxRows < 1) {
                return Plan.unavailable();
            }
            double[] rowInputs = new double[inputsPerRow];
            if (!indicator.snapshot(index, rowInputs)) {
                return Plan.unavailable();
            }
            double[] window = new double[prefixLength + Math.min(maxRows, 1024)];
            for (int offset = 0; offset < prefixLength; offset++) {
                double value = indicator.windowValue((int) windowStart + offset);
                if (Double.isNaN(value)) {
                    return Plan.unavailable();
                }
                window[offset] = value;
            }
            double[][] columns = new double[inputsPerRow][Math.min(maxRows, 1024)];
            int rows = 0;
            while (true) {
                int decisionIndex = index + rows;
                if (windowLength > 0) {
                    double newest = indicator.windowValue(decisionIndex);
                    if (Double.isNaN(newest)) {
                        break;
                    }
                    if (prefixLength + rows == window.length) {
                        window = Arrays.copyOf(window, prefixLength + grownCapacity(rows, maxRows));
                    }
                    window[prefixLength + rows] = newest;
                }
                if (inputsPerRow > 0 && rows == columns[0].length) {
                    int capacity = grownCapacity(rows, maxRows);
                    for (int buffer = 0; buffer < inputsPerRow; buffer++) {
                        columns[buffer] = Arrays.copyOf(columns[buffer], capacity);
                    }
                }
                for (int buffer = 0; buffer < inputsPerRow; buffer++) {
                    columns[buffer][rows] = rowInputs[buffer];
                }
                rows++;
                if (rows == maxRows || !indicator.snapshot(index + rows, rowInputs)) {
                    break;
                }
            }
            if (rows == 0) {
                return Plan.unavailable();
            }
            for (int buffer = 0; buffer < inputsPerRow; buffer++) {
                columns[buffer] = Arrays.copyOf(columns[buffer], rows);
            }
            double[] rowWindow = windowLength > 0 ? Arrays.copyOf(window, prefixLength + rows) : null;
            return new Plan(request(kernel, index, rows, columns, rowWindow, indicator.approximateTolerance()), null);
        }

        private static int grownCapacity(int rows, int maxRows) {
            return (int) Math.min(maxRows, Math.max(1L, rows * 2L));
        }

        private List<RankedProvider> assess(KernelRequest request, List<Provider> providers) {
            List<RankedProvider> candidates = new ArrayList<>();
            Diagnostic decline = null;
            boolean cpuFasterObserved = false;
            String cpuFasterProvider = "none";
            String cpuFasterDetail = "";
            String notQualifiedProvider = null;
            String notQualifiedDetail = "";
            for (Provider provider : providers) {
                Assessment assessment;
                String providerId;
                suspended = true;
                try {
                    providerId = Objects.requireNonNull(provider.providerId(), "providerId must not be null");
                    assessment = provider.assess(request);
                } catch (LinkageError | RuntimeException exception) {
                    String fallbackId = provider.getClass().getName();
                    decline = decline == null
                            ? new Diagnostic(DiagnosticCode.PROVIDER_FAILURE, fallbackId, failureMessage(exception))
                            : decline;
                    LOG.debug("Provider {} assessment failed: {}", fallbackId, exception.getMessage());
                    continue;
                } finally {
                    suspended = false;
                }
                Diagnostic rejection = assessmentRejection(request, providerId, assessment);
                if (rejection != null) {
                    // 保留第一个由提供程序说明的解释：已安装提供程序的准确性、内存或资格信息必须保留到范围诊断中，而不是变成“无提供程序支持”。
                    decline = decline == null ? rejection : decline;
                    continue;
                }
                long baseline = request.estimatedScalarNanos();
                if (assessment.predictedTotalNanos() == Long.MAX_VALUE) {
                    if (notQualifiedProvider == null) {
                        notQualifiedProvider = providerId;
                        notQualifiedDetail = "no measured cost for " + request.operation() + " on "
                                + assessment.deviceId() + "; it stays on the CPU until the provider is qualified";
                    }
                    continue;
                }
                if (baseline > 0
                        && (double) assessment.predictedTotalNanos() * MIN_PREDICTED_SPEEDUP > (double) baseline) {
                    cpuFasterObserved = true;
                    cpuFasterProvider = providerId;
                    cpuFasterDetail = "predicted " + assessment.predictedTotalNanos() + "ns vs scalar baseline "
                            + baseline + "ns; automatic selection needs a " + MIN_PREDICTED_SPEEDUP
                            + "x predicted speedup";
                    continue;
                }
                candidates.add(new RankedProvider(provider, providerId, assessment));
            }
            candidates.sort(
                    Comparator.comparingLong((RankedProvider candidate) -> candidate.assessment.predictedTotalNanos())
                            .thenComparing(candidate -> candidate.assessment.backend().name())
                            .thenComparing(candidate -> candidate.assessment.deviceId())
                            .thenComparing(candidate -> candidate.providerId));
            if (candidates.isEmpty()) {
                if (decline != null) {
                    diagnostic = decline;
                } else if (cpuFasterObserved) {
                    diagnostic = new Diagnostic(DiagnosticCode.CPU_FASTER, cpuFasterProvider, cpuFasterDetail);
                } else if (notQualifiedProvider != null) {
                    diagnostic = new Diagnostic(DiagnosticCode.NOT_QUALIFIED, notQualifiedProvider, notQualifiedDetail);
                } else {
                    diagnostic = new Diagnostic(DiagnosticCode.UNSUPPORTED, "none",
                            "no provider accepted " + request.operation());
                }
            }
            return candidates;
        }

        /**
         * 返回了提供商拒绝请求的类型化原因，或者在评估得到支持且符合预算范围内时，结果为 {@code null}。
         */
        private Diagnostic assessmentRejection(KernelRequest request, String providerId, Assessment assessment) {
            if (assessment == null) {
                return new Diagnostic(DiagnosticCode.INVALID_RESULT, providerId, "provider returned no assessment");
            }
            if (!assessment.supported()) {
                return assessment.diagnostic();
            }
            if (!assessment.deterministic()) {
                return new Diagnostic(DiagnosticCode.UNSUPPORTED, providerId,
                        "assessment does not meet the " + request.determinism() + " contract");
            }
            if (assessment.predictedTotalNanos() < 0) {
                return new Diagnostic(DiagnosticCode.INVALID_RESULT, providerId,
                        "assessment predicted a negative cost");
            }
            long peakBytes = Math.max(request.peakDeviceBytesEstimate(), assessment.peakDeviceBytes());
            if (peakBytes > memoryLimitBytes) {
                return new Diagnostic(DiagnosticCode.UNSUPPORTED, providerId,
                        "assessment peak of " + peakBytes + " bytes exceeds the " + memoryLimitBytes + "-byte budget");
            }
            return null;
        }

        private static List<Object> decodeAll(KernelRequest request, double[] rawOutputs,
                KernelIndicator<?> indicator) {
            List<Object> decoded = new ArrayList<>(request.size());
            // 一个切片在多个索引中重复使用；解码器不得保留它。
            double[] slice = new double[request.outputsPerIndex()];
            for (int position = 0; position < request.size(); position++) {
                int index = request.fromInclusive() + position;
                System.arraycopy(rawOutputs, position * request.outputsPerIndex(), slice, 0, slice.length);
                Object value = indicator.decode(index, slice);
                if (value == null) {
                    throw new IllegalStateException(
                            "decoder returned null for index " + index + " of " + request.operation());
                }
                decoded.add(value);
            }
            return decoded;
        }

        private static String quarantineKey(RankedProvider candidate, KernelRequest request) {
            return candidate.providerId + "|" + candidate.assessment.deviceId() + "|" + request.operation() + "/v"
                    + request.operation().version();
        }

        /**
         * 关闭此作用域并记录其最终诊断结果。
         *
         * @since 0.27.1
         */
        @Override
        public void close() {
            if (CURRENT.get() == this) {
                if (previous == null) {
                    CURRENT.remove();
                } else {
                    CURRENT.set(previous);
                }
            }
            LAST_CLOSED_DIAGNOSTIC.set(diagnostic);
            long scopeNanos = System.nanoTime() - startedNanos;
            if (requested) {
                LOG.debug(
                        "ta4j acceleration requested=auto effectiveBackend={} provider={} code={} nativeInitialized={} providerNanos={} scopeNanos={} range=[{},{}] detail={}",
                        effectiveBackend.name().toLowerCase(Locale.ROOT), diagnostic.providerId(), diagnostic.code(),
                        nativeInitialized, providerElapsedNanos, scopeNanos, fromInclusive, toInclusive,
                        diagnostic.detail());
            }
        }
    }

    private static boolean allFinite(double[] outputs) {
        for (double output : outputs) {
            if (!Double.isFinite(output)) {
                return false;
            }
        }
        return true;
    }

    private record RankedProvider(Provider provider, String providerId, Assessment assessment) {
    }

    private static boolean sameSeriesState(BarSeriesChangeSnapshot left, BarSeriesChangeSnapshot right) {
        return left.revision() == right.revision() && left.removedThroughIndex() == right.removedThroughIndex()
                && left.maximumBarCount() == right.maximumBarCount() && left.endIndex() == right.endIndex();
    }

    private static boolean matchesSeriesState(BarSeries series, BarSeriesChangeSnapshot snapshot) {
        return sameSeriesState(series.getBarSeriesChangeSnapshot(snapshot.revision()), snapshot);
    }

    /**
     * 计划中的一项决策指标请求：当该指标不可用时，即视为 {@code null} 请求；或者由于原因，无法将工作负载分批处理。
     */
    private record Plan(KernelRequest request, String ineligibleReason) {

        private static Plan unavailable() {
            return new Plan(null, null);
        }

        private static Plan ineligible(String reason) {
            return new Plan(null, reason);
        }
    }

    /**
     * 一次运行评估的结果：一个可发布的批次、一个永久性的下跌，该结果将指标发送到 CPU 以处理整个范围，或者一个短暂的下跌，仅计算 CPU 当前的读取值。
     */
    private record Evaluation(CachedBatch batch, boolean permanent) {

        private static Evaluation accelerated(CachedBatch batch) {
            return new Evaluation(batch, false);
        }

        private static Evaluation unsupported() {
            return new Evaluation(null, true);
        }

        private static Evaluation declined() {
            return new Evaluation(null, false);
        }
    }

    private record CachedBatch(int fromInclusive, int toInclusive, List<?> values, BarSeriesChangeSnapshot snapshot) {

        private CachedBatch {
            values = List.copyOf(values);
            Objects.requireNonNull(snapshot, "snapshot must not be null");
        }

        private Object value(int index) {
            int offset = index - fromInclusive;
            return offset < 0 || offset >= values.size() ? null : values.get(offset);
        }

        private boolean matchesCurrentSeries(BarSeries series) {
            return matchesSeriesState(series, snapshot);
        }
    }

    private static String failureMessage(Throwable failure) {
        String message = failure.getMessage();
        return failure.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : ": " + message);
    }
}
