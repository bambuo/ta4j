/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.acceleration;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.acceleration.AccelerationRuntime.KernelRequest;
import org.ta4j.core.indicators.CachedIndicator;

/**
 * 一个指标，其每个数值都是某个 {@link Kernel} 行解码后的输出结果，因此像 GPU 这样的加速提供者可以在
 * {@link AccelerationRuntime} 范围内批量计算其数值。
 *
 * <p>
 * 指标负责领域逻辑。它为每个决策索引生成基本类型的输入行（{@linkplain #snapshot(int, double[])
 * snapshots}），提供共享窗口值（{@linkplain #windowValue(int) window
 * values}），再将内核原始输出解码为指标值（{@linkplain #decode(int, double[]) decodes}）。
 * 核心部分负责计算。 在加速批次之外，{@link #calculate(int)} 在 CPU
 * 上对一个请求的一行数据执行相同的处理，因此两个通道会逐位地评估同一个定义，并达成一致。
 *
 * <p>
 * 决策指数不可用，{@link #unavailable(int)} 在快照值下降时提供其值，当其窗口在 {@code 0}
 * 指数之前达到，或者其任何窗口值达到 {@code NaN} 时。运行时仅对连续可用的指数进行批量处理，而将其他指数留给 CPU 处理。
 *
 * <p>
 * 子类只能从这个指标的 {@link #getBarSeries() series} 中读取输入数据，这是运行时在计算批次时唯一关注的序列。
 *
 * @param <T> 指标值类型
 * @since 0.27.1
 */
public abstract class KernelIndicator<T> extends CachedIndicator<T> {

    private final Kernel kernel;
    // 运行时执行策略，而非指标参数： transient 会将其排除在描述符序列化之外，而反序列化后的实例会重新捕获该值。
    private transient Double approximateTolerance = AccelerationRuntime.approximateTolerance();

    /**
     * 直接创建包含 {@code series} 的 K 线指标的核指标。
     *
     * @param kernel 计算每个值的核心
     * @param series K 线序列
     * @since 0.27.1
     */
    protected KernelIndicator(Kernel kernel, BarSeries series) {
        super(series);
        this.kernel = Objects.requireNonNull(kernel, "kernel must not be null");
    }

    /**
     * 创建一个基于一个系列原始指标的核指标。
     *
     * @param kernel            计算每个值的核心
     * @param firstSource       第一个指标
     * @param additionalSources 其他来源指标
     * @since 0.27.1
     */
    protected KernelIndicator(Kernel kernel, Indicator<?> firstSource, Indicator<?>... additionalSources) {
        super(firstSource, additionalSources);
        this.kernel = Objects.requireNonNull(kernel, "kernel must not be null");
    }

    /**
     * 返回该指标中每个值的计算内核。
     *
     * @return 内核
     * @since 0.27.1
     */
    public final Kernel kernel() {
        return kernel;
    }

    /**
     * 返回创建此指标时捕获的合约准确性：有限正近似容忍度，对于完全相同的结果，则为 {@code NaN}。
     * <p>
     * 该指标提供商的批量处理操作始终使用此合约，因此该指标缓存的值不会混合容忍度。稍后更改
     * {@value AccelerationRuntime#APPROXIMATE_TOLERANCE_PROPERTY} 只会影响之后创建的指标。
     *
     * @return 捕获的近似容忍度，或 {@code NaN} 用于精确执行
     * @since 0.29.1
     */
    public final double approximateTolerance() {
        Double captured = approximateTolerance;
        if (captured == null) {
            captured = AccelerationRuntime.approximateTolerance();
            approximateTolerance = captured;
        }
        return captured;
    }

    /**
     * 捕获一个决策指标的行输入
     *
     * @param index     决策索引
     * @param rowInputs 长度 {@link Kernel#inputsPerRow()} 的目标位置
     * @return 当索引不可用时，使用 {@code false}
     * @since 0.27.1
     */
    protected abstract boolean snapshot(int index, double[] rowInputs);

    /**
     * 返回一根 K 线的窗口值
     *
     * @param barIndex K 线索引，永远不为负
     * @return 窗口值，{@code NaN} 在不可用时使用。
     * @since 0.27.1
     */
    protected abstract double windowValue(int barIndex);

    /**
     * 从原始内核输出中重构一个决策指标的值。该输出数组在调用返回后可以被重用。
     *
     * @param index   决策索引
     * @param outputs 长度为 {@link Kernel#outputsPerRow()} 的原始输出
     * @return 解码后的数值，永远不为 {@code null}
     * @since 0.27.1
     */
    protected abstract T decode(int index, double[] outputs);

    /**
     * 返回不可用的决策指标的值。
     *
     * @param index 决策索引
     * @return 在不运行内核的情况下报告数值。
     * @since 0.27.1
     */
    protected abstract T unavailable(int index);

    /**
     * 返回当前作用域的批次的加速值，或者在此索引的 CPU 上运行内核。
     *
     * @since 0.27.1
     */
    @Override
    protected final T calculate(int index) {
        T accelerated = AccelerationRuntime.batchValue(this, index);
        if (accelerated != null) {
            return accelerated;
        }
        int windowLength = kernel.windowLength();
        double[] rowInputs = new double[kernel.inputsPerRow()];
        if ((long) index - windowLength + 1L < 0L || !snapshot(index, rowInputs)) {
            return unavailable(index);
        }
        double[] window = new double[windowLength];
        for (int offset = 0; offset < windowLength; offset++) {
            double value = windowValue(index - windowLength + 1 + offset);
            if (Double.isNaN(value)) {
                return unavailable(index);
            }
            window[offset] = value;
        }
        double[][] rows = new double[rowInputs.length][];
        for (int buffer = 0; buffer < rowInputs.length; buffer++) {
            rows[buffer] = new double[] { rowInputs[buffer] };
        }
        KernelRequest request = AccelerationRuntime.request(kernel, index, 1, rows, window, Double.NaN);
        double[] outputs = new double[kernel.outputsPerRow()];
        kernel.run(request, 0, outputs);
        return decode(index, outputs);
    }
}
