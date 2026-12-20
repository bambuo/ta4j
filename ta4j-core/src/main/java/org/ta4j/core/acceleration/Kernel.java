/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.acceleration;

import org.ta4j.core.acceleration.AccelerationRuntime.KernelRequest;
import org.ta4j.core.acceleration.AccelerationRuntime.Operation;

/**
 * {@link KernelIndicator} 背后的原始计算方式，即其数值的定义，由指标本身在 CPU 上运行，并作为具有相同形态的
 * {@link KernelRequest} 形式提供给加速提供者。
 *
 * <p>
 * 一个请求会批量处理连续的决策索引 {@code request.fromInclusive() .. request.toInclusive()}。
 * 它的输入是 {@link #inputsPerRow()} 行缓冲区，每行包含一个值；当 {@link #windowLength()}
 * 为正时，接着是一个长度为 {@code request.size() + windowLength() - 1} 的共享窗口缓冲区：决策行
 * {@code r} 会读取窗口
 * {@code window[r .. r + windowLength() - 1]}，该窗口的最后一个元素属于决策索引本身。
 *
 * <p>
 * {@link #run(KernelRequest, int, double[])} 只读取请求内容，因此通过提供者的请求来运行它，可以精确再现 CPU
 * 计算的结果。只有当每个值都是有限时，才接受提供者的原始输出；如果内核为某一行报告了非有限值，那么该值仍然会在 CPU
 * 上进行计算，而指标则负责对其进行解码。
 *
 * @since 0.27.1
 */
public interface Kernel {

    /**
     * 返回版本化的操作提供程序实现。
     *
     * @return 操作
     * @since 0.27.1
     */
    Operation operation();

    /**
     * 返回复制到每个请求中的基础种子值
     *
     * @return 基础种子，{@code 0} 用于无随机性的确定性内核
     * @since 0.27.1
     */
    long seed();

    /**
     * 返回复制到每个请求中的操作参数。
     *
     * @return 由操作合约定义的新参数数组
     * @since 0.27.1
     */
    double[] params();

    /**
     * 返回行缓冲区的数量，每个缓冲区在决策行中存储一个值。
     *
     * @return 非负行缓冲计数
     * @since 0.27.1
     */
    int inputsPerRow();

    /**
     * 返回每个决策行读取的连续窗口值的数量，直到决策索引为止。
     *
     * @return 非负窗口长度；当请求不携带窗口缓冲区时，{@code 0}
     * @since 0.27.1
     */
    int windowLength();

    /**
     * 返回每决策行中的原始输出值数量。
     *
     * @return 正向输出计数。
     * @since 0.27.1
     */
    int outputsPerRow();

    /**
     * 返回一个决策行所需的设备字节数，包括其输入、输出和工作区；{@code windowLength() - 1} 值的共享窗口前缀需单独计算。
     *
     * @return 非负字节计数，{@link Long#MAX_VALUE} 表示溢出情况
     * @since 0.27.1
     */
    long deviceBytesPerRow();

    /**
     * 返回的是决策行所需的 CPU 时间的量级估计，基线加速器必须能够超越这一数值。
     *
     * @return 估计的纳秒数，当未知时结果为非正数
     * @since 0.27.1
     */
    long scalarNanosPerRow();

    /**
     * 计算一个决策行的原始输出。
     *
     * @param request 请求的唯一数据包括种子、参数和输入
     * @param row     决策行，{@code 0 <= row < request.size()}
     * @param outputs 长度 {@link #outputsPerRow()} 的目标位置
     * @since 0.27.1
     */
    void run(KernelRequest request, int row, double[] outputs);
}
