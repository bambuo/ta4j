/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.acceleration;

import java.util.Map;

import org.ta4j.core.acceleration.AccelerationRuntime.Backend;

/**
 * 针对版本化的蒙特卡洛冲击路径内核，预测的总时间资格。每一行都根据操作版本、后端和设备系列进行区分，并预测了完整的卸载成本（包括上下文和库加载、分阶段处理、启动、内核、同步、返回以及核心侧解码等过程），以便运行时能够将各提供商的性能与标量基线进行比较。
 *
 * <p>
 * 每行数据必须附有已记录的基准证据：工作负载形态（决策、路径、时间范围、回溯期）、同一主机上原生通道和标量通道的冷启动和温启动总时间，以及已测量的源修订版本。
 * 没有该证据的行则缺失，并预测成本无限大，这使得请求标量以 {@code NOT_QUALIFIED} 诊断结果呈现，而不是使用不合格的装置。
 * 尚未有已发货的行被选中，因此自动选择时仍保留所有工作负载标量。
 *
 * @since 0.29.1
 */
final class ShockPathQualification {

    /** 在没有测量行的情况下，资格属性始终为标量。 */
    static final ShockPathQualification QUALIFIED = new ShockPathQualification(Map.of());

    /**
     * 测量一个合格区域的成本系数。
     *
     * @param coldBaseNanos 修正了首次执行时的成本问题
     * @param warmBaseNanos 居民执行的成本已修正
     * @param nanosPerStep  模拟路径步骤的边际成本。
     * @param nanosPerByte  每阶段字节的边际成本
     * @param minimumSteps  路径步骤中最小的有条件的作业量
     */
    record Coefficients(long coldBaseNanos, long warmBaseNanos, double nanosPerStep, double nanosPerByte,
            long minimumSteps) {
    }

    private final Map<String, Coefficients> rows;

    private ShockPathQualification(Map<String, Coefficients> rows) {
        this.rows = Map.copyOf(rows);
    }

    /**
     * 返回一个仅包含一行的条件；用于针对测量出的系数进行路由处理。
     */
    static ShockPathQualification of(Backend backend, int operationVersion, String family, Coefficients coefficients) {
        return new ShockPathQualification(Map.of(key(operationVersion, backend, family), coefficients));
    }

    /**
     * 预测一个请求的总卸载成本，即 {@link Long#MAX_VALUE}，当后端没有适用于该操作版本和设备族的合格记录时，或者当工作负载低于合格下限时。
     */
    long predictedTotalNanos(Backend backend, int operationVersion, String family, long steps, long stagedBytes,
            boolean resident) {
        Coefficients row = rows.get(key(operationVersion, backend, family));
        if (row == null || steps < minimumSteps(backend, operationVersion, family)) {
            return Long.MAX_VALUE;
        }
        double predicted = (resident ? row.warmBaseNanos() : row.coldBaseNanos()) + steps * row.nanosPerStep()
                + stagedBytes * row.nanosPerByte();
        if (!Double.isFinite(predicted) || predicted >= (double) Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        return Math.max(0L, (long) predicted);
    }

    /**
     * 返回了符合条件的行的最小步数计数，如果没有符合条件的行，则输出 {@link Long#MAX_VALUE}。
     */
    long minimumSteps(Backend backend, int operationVersion, String family) {
        Coefficients row = rows.get(key(operationVersion, backend, family));
        return row == null ? Long.MAX_VALUE : row.minimumSteps();
    }

    private static String key(int operationVersion, Backend backend, String family) {
        return operationVersion + "/" + backend.name() + "/" + family;
    }
}
