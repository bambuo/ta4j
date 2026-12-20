/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.lppl;

import java.util.Objects;

/**
 * 不可变的校准设置，用于拟合因果 Log-Periodic 功率律。
 *
 * <p>
 * 从 {@link #defaults()} 开始，只替换那些需要调整的相应设置组。拟合窗口在需要评估的值前一根 K
 * 线结束，因此每个结果都可以在不提前查看的情况下使用。
 *
 * <p>
 * 每次拟合大约需要 {@code (grid points + maxEvaluations) * window}
 * 次模型评估，其中网格中每个搜索到的关键偏移点、指数和频率对应一个数据点。 当网格点数超过 100,000 个，优化器预算超过 10,000
 * 次评估，或者累计工作量超过 100,000,000 次模型评估时，配置文件将被拒绝。 默认情况下，使用的资金额远低于该预算的 1%。
 *
 * @since 0.23.1
 */
public final class LPPLCalibrationProfile {

    static final int MINIMUM_WINDOW = 5;
    static final int MAX_GRID_POINTS = 100_000;
    static final int MAX_EVALUATIONS = 10_000;
    static final long MAX_FIT_WORK = 100_000_000L;

    private final int window;
    private final double minM;
    private final double maxM;
    private final int mSteps;
    private final double minOmega;
    private final double maxOmega;
    private final int omegaSteps;
    private final int minCriticalOffset;
    private final int maxCriticalOffset;
    private final int criticalOffsetStep;
    private final int maxEvaluations;
    private final double minRSquared;

    LPPLCalibrationProfile(int window, double minM, double maxM, int mSteps, double minOmega, double maxOmega,
            int omegaSteps, int minCriticalOffset, int maxCriticalOffset, int criticalOffsetStep, int maxEvaluations,
            double minRSquared) {
        if (window < MINIMUM_WINDOW) {
            throw new IllegalArgumentException("window must be at least 5 bars");
        }
        if (!Double.isFinite(minM) || !Double.isFinite(maxM) || minM <= 0 || maxM <= minM || maxM >= 1) {
            throw new IllegalArgumentException("m bounds must satisfy 0 < minM < maxM < 1");
        }
        if (mSteps < 1) {
            throw new IllegalArgumentException("mSteps must be positive");
        }
        if (!Double.isFinite(minOmega) || !Double.isFinite(maxOmega) || minOmega <= 0 || maxOmega <= minOmega) {
            throw new IllegalArgumentException("omega bounds must satisfy 0 < minOmega < maxOmega");
        }
        if (omegaSteps < 1) {
            throw new IllegalArgumentException("omegaSteps must be positive");
        }
        if (minCriticalOffset < 1 || maxCriticalOffset < minCriticalOffset) {
            throw new IllegalArgumentException("critical-time offsets must be positive and ordered");
        }
        if (criticalOffsetStep < 1) {
            throw new IllegalArgumentException("criticalOffsetStep must be positive");
        }
        if (maxEvaluations < 1) {
            throw new IllegalArgumentException("maxEvaluations must be positive");
        }
        if (!Double.isFinite(minRSquared) || minRSquared < 0 || minRSquared > 1) {
            throw new IllegalArgumentException("minRSquared must be between 0 and 1");
        }
        if (maxEvaluations > MAX_EVALUATIONS) {
            throw new IllegalArgumentException("maxEvaluations must be at most " + MAX_EVALUATIONS);
        }
        long criticalSteps = ((long) maxCriticalOffset - minCriticalOffset) / criticalOffsetStep + 1L;
        // 首先限定每个轴的范围，将产品低于该范围的部分保持在长期范围内。
        if (criticalSteps > MAX_GRID_POINTS || mSteps > MAX_GRID_POINTS || omegaSteps > MAX_GRID_POINTS
                || criticalSteps * mSteps * omegaSteps > MAX_GRID_POINTS) {
            throw new IllegalArgumentException("grid search must have at most " + MAX_GRID_POINTS
                    + " points (critical offsets x mSteps x omegaSteps)");
        }
        long gridPoints = criticalSteps * mSteps * omegaSteps;
        if ((gridPoints + maxEvaluations) * window > MAX_FIT_WORK) {
            throw new IllegalArgumentException("(grid points + maxEvaluations) * window must be at most " + MAX_FIT_WORK
                    + " model evaluations per fit");
        }
        this.window = window;
        this.minM = minM;
        this.maxM = maxM;
        this.mSteps = mSteps;
        this.minOmega = minOmega;
        this.maxOmega = maxOmega;
        this.omegaSteps = omegaSteps;
        this.minCriticalOffset = minCriticalOffset;
        this.maxCriticalOffset = maxCriticalOffset;
        this.criticalOffsetStep = criticalOffsetStep;
        this.maxEvaluations = maxEvaluations;
        this.minRSquared = minRSquared;
    }

    /**
     * @return 适用于 500 个交易周期的因果性 LPPL 拟合的每日股票默认值
     * @since 0.23.1
     */
    public static LPPLCalibrationProfile defaults() {
        return new LPPLCalibrationProfile(500, 0.1, 0.9, 5, 6.0, 13.0, 8, 1, 60, 5, 120, 0.75);
    }

    /**
     * @param window 在评估前使用现有的固定深度的 K 线进行模型校准
     * @return 使用提供的拟合窗口进行轮廓分析
     * @since 0.23.1
     */
    public LPPLCalibrationProfile withWindow(int window) {
        return copy(window, minM, maxM, mSteps, minOmega, maxOmega, omegaSteps, minCriticalOffset, maxCriticalOffset,
                criticalOffsetStep, maxEvaluations, minRSquared);
    }

    /**
     * @param minM  较低的幂律指数上限
     * @param maxM  较高的幂律指数上限
     * @param steps 网格搜索步骤
     * @return 使用提供的指数搜索进行筛选
     * @since 0.23.1
     */
    public LPPLCalibrationProfile withExponentSearch(double minM, double maxM, int steps) {
        return copy(window, minM, maxM, steps, minOmega, maxOmega, omegaSteps, minCriticalOffset, maxCriticalOffset,
                criticalOffsetStep, maxEvaluations, minRSquared);
    }

    /**
     * @param minOmega 较低的对数周期频率界限
     * @param maxOmega 较高的对数周期频率界限
     * @param steps    网格搜索步骤
     * @return 使用提供的频率搜索得到的轮廓
     * @since 0.23.1
     */
    public LPPLCalibrationProfile withFrequencySearch(double minOmega, double maxOmega, int steps) {
        return copy(window, minM, maxM, mSteps, minOmega, maxOmega, steps, minCriticalOffset, maxCriticalOffset,
                criticalOffsetStep, maxEvaluations, minRSquared);
    }

    /**
     * 临界偏移是从评估的 K 线开始测量的，而不是从最终校准的 K 线开始。
     *
     * @param minimumOffset 最小搜索临界时间偏移量
     * @param maximumOffset 最大搜索临界时间偏移量
     * @param step          网格搜索步长。
     * @return 使用提供的临界时间搜索的配置文件。
     * @since 0.23.1
     */
    public LPPLCalibrationProfile withCriticalTimeSearch(int minimumOffset, int maximumOffset, int step) {
        return copy(window, minM, maxM, mSteps, minOmega, maxOmega, omegaSteps, minimumOffset, maximumOffset, step,
                maxEvaluations, minRSquared);
    }

    /**
     * @param maxEvaluations 每次拟合的优化器评估预算
     * @param minRSquared    样本拟合质量的最低合格标准
     * @return 使用提供的优化器设置进行配置
     * @since 0.23.1
     */
    public LPPLCalibrationProfile withOptimizerSettings(int maxEvaluations, double minRSquared) {
        return copy(window, minM, maxM, mSteps, minOmega, maxOmega, omegaSteps, minCriticalOffset, maxCriticalOffset,
                criticalOffsetStep, maxEvaluations, minRSquared);
    }

    /**
     * @return K 线中的尾部校准窗口
     * @since 0.23.1
     */
    public int window() {
        return window;
    }

    /**
     * @return 较低的幂律指数上限
     * @since 0.23.1
     */
    public double minM() {
        return minM;
    }

    /**
     * @return 较高的幂律指数上限
     * @since 0.23.1
     */
    public double maxM() {
        return maxM;
    }

    /**
     * @return 指数网格搜索步骤
     * @since 0.23.1
     */
    public int mSteps() {
        return mSteps;
    }

    /**
     * @return 较低的对数周期频率界限
     * @since 0.23.1
     */
    public double minOmega() {
        return minOmega;
    }

    /**
     * @return 较高的对数周期频率界限
     * @since 0.23.1
     */
    public double maxOmega() {
        return maxOmega;
    }

    /**
     * @return 网格搜索步长
     * @since 0.23.1
     */
    public int omegaSteps() {
        return omegaSteps;
    }

    /**
     * @return 与评估的 K 线相关的最小临界时间偏移
     * @since 0.23.1
     */
    public int minCriticalOffset() {
        return minCriticalOffset;
    }

    /**
     * @return 与评估的 K 线相关的最大临界时间偏移
     * @since 0.23.1
     */
    public int maxCriticalOffset() {
        return maxCriticalOffset;
    }

    /**
     * @return 临界时间网格搜索步骤
     * @since 0.23.1
     */
    public int criticalOffsetStep() {
        return criticalOffsetStep;
    }

    /**
     * @return 优化器评估预算
     * @since 0.23.1
     */
    public int maxEvaluations() {
        return maxEvaluations;
    }

    /**
     * @return 最小限定决定系数
     * @since 0.23.1
     */
    public double minRSquared() {
        return minRSquared;
    }

    private LPPLCalibrationProfile copy(int window, double minM, double maxM, int mSteps, double minOmega,
            double maxOmega, int omegaSteps, int minCriticalOffset, int maxCriticalOffset, int criticalOffsetStep,
            int maxEvaluations, double minRSquared) {
        return new LPPLCalibrationProfile(window, minM, maxM, mSteps, minOmega, maxOmega, omegaSteps, minCriticalOffset,
                maxCriticalOffset, criticalOffsetStep, maxEvaluations, minRSquared);
    }

    @Override
    public boolean equals(Object object) {
        if (this == object) {
            return true;
        }
        if (!(object instanceof LPPLCalibrationProfile other)) {
            return false;
        }
        return window == other.window && Double.compare(minM, other.minM) == 0 && Double.compare(maxM, other.maxM) == 0
                && mSteps == other.mSteps && Double.compare(minOmega, other.minOmega) == 0
                && Double.compare(maxOmega, other.maxOmega) == 0 && omegaSteps == other.omegaSteps
                && minCriticalOffset == other.minCriticalOffset && maxCriticalOffset == other.maxCriticalOffset
                && criticalOffsetStep == other.criticalOffsetStep && maxEvaluations == other.maxEvaluations
                && Double.compare(minRSquared, other.minRSquared) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(window, minM, maxM, mSteps, minOmega, maxOmega, omegaSteps, minCriticalOffset,
                maxCriticalOffset, criticalOffsetStep, maxEvaluations, minRSquared);
    }

    @Override
    public String toString() {
        return "LPPLCalibrationProfile[window=" + window + ", minM=" + minM + ", maxM=" + maxM + ", mSteps=" + mSteps
                + ", minOmega=" + minOmega + ", maxOmega=" + maxOmega + ", omegaSteps=" + omegaSteps
                + ", minCriticalOffset=" + minCriticalOffset + ", maxCriticalOffset=" + maxCriticalOffset
                + ", criticalOffsetStep=" + criticalOffsetStep + ", maxEvaluations=" + maxEvaluations + ", minRSquared="
                + minRSquared + "]";
    }
}
