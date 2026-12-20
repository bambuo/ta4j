/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.event;

import java.util.Objects;

import org.ta4j.core.analysis.AnalysisContext;

/**
 * 不可变的 {@link EventMutualInformationEvaluator} 配置。
 *
 * <p>
 * 当索引为 {@code i} 的预测样本在 K 线窗口
 * {@code [i + targetWindowStartBars, i + targetWindowEndBars]}
 * 中出现至少一个目标事件时，该样本被标记为阳性。 两个偏移量都是非负数，且窗口是包含的，因此 {@code (0, 0)} 标记当前的一根 K 线，而
 * {@code (1, 3)} 标记接下来三根 K 线。 每个目标索引必须位于有效的评估范围内；那些目标窗口会超出范围边界的样本将被排除在外。
 * </p>
 *
 * @param targetWindowStartBars 目标窗口的包含下限，{@code >= 0}
 * @param targetWindowEndBars   目标窗口的包含上限，{@code >= targetWindowStartBars}
 * @param predictorBinCount     请求的预测器 bin 计数，至少为 2，最多为
 *                              {@link #MAX_PREDICTOR_BIN_COUNT}
 * @param binningStrategy       预测因子离散化
 * @param historyPolicy         如何处理超出可用范围的请求历史数据；
 *                              {@link AnalysisContext.MissingHistoryPolicy#CLAMP}
 *                              是默认设置
 * @since 0.24.2
 */
public record EventMutualInformationConfig(int targetWindowStartBars, int targetWindowEndBars, int predictorBinCount,
        BinningStrategy binningStrategy, AnalysisContext.MissingHistoryPolicy historyPolicy) {

    /**
     * 最大预测器 bin 计数。将联合计数数组限制在每个评估中固定几个兆字节，并确保 {@code effectiveBinCount * 2}
     * 不会遇到整数溢出问题。
     */
    public static final int MAX_PREDICTOR_BIN_COUNT = 1_000_000;

    /**
     * 创建一个配置，其缺失的历史数据将被限制在可用范围内（{@link AnalysisContext.MissingHistoryPolicy#CLAMP}）。
     *
     * @param targetWindowStartBars 目标窗口的包含下限
     * @param targetWindowEndBars   目标窗口的包含上限
     * @param predictorBinCount     请求的预测器 bin 计数
     * @param binningStrategy       预测因子离散化
     * @since 0.24.2
     */
    public EventMutualInformationConfig(int targetWindowStartBars, int targetWindowEndBars, int predictorBinCount,
            BinningStrategy binningStrategy) {
        this(targetWindowStartBars, targetWindowEndBars, predictorBinCount, binningStrategy,
                AnalysisContext.MissingHistoryPolicy.CLAMP);
    }

    /**
     * 验证配置是否正确。
     *
     * @throws IllegalArgumentException 如果
     *                                  {@code targetWindowStartBars < 0}、{@code targetWindowEndBars < targetWindowStartBars}
     *                                  或 {@code predictorBinCount < 2} 或
     *                                  {@code predictorBinCount > MAX_PREDICTOR_BIN_COUNT}
     * @throws NullPointerException     如果 {@code binningStrategy} 或
     *                                  {@code historyPolicy} 为空
     */
    public EventMutualInformationConfig {
        if (targetWindowStartBars < 0) {
            throw new IllegalArgumentException("targetWindowStartBars must be >= 0");
        }
        if (targetWindowEndBars < targetWindowStartBars) {
            throw new IllegalArgumentException("targetWindowEndBars must be >= targetWindowStartBars");
        }
        if (predictorBinCount < 2) {
            throw new IllegalArgumentException("predictorBinCount must be >= 2");
        }
        if (predictorBinCount > MAX_PREDICTOR_BIN_COUNT) {
            throw new IllegalArgumentException("predictorBinCount must be <= " + MAX_PREDICTOR_BIN_COUNT);
        }
        Objects.requireNonNull(binningStrategy, "binningStrategy");
        Objects.requireNonNull(historyPolicy, "historyPolicy");
    }
}
