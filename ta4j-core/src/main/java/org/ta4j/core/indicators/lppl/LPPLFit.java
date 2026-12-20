/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.lppl;

import java.util.Objects;

/**
 * 将 LPPL 拟合到后窗口，并评估下一根 K 线的结果。
 *
 * <p>
 * 模型形式如下：
 *
 * <pre>
 * log(price(t)) = A + B * dt ^ m + C1 * dt ^ m * cos(omega * log(dt)) + C2 * dt ^ m * sin(omega * log(dt))
 * </pre>
 *
 * 其中 {@code dt = tc - t}。 归一化残差是指一步残差除以校准窗口内的最大绝对残差，并在相同的拟合轨迹下对该值进行 K 线分析。
 * 当该最大值与拟合的对数价格存在浮点噪声时（相对大小低于 {@code 1e-10}），该拟合被视为精确值，并且归一化的残差即为
 * {@code 0}：将四舍五入的噪声除以另一个四舍五入的噪声， otherwise 的话，该过程会在 {@code -1} 或 {@code 1}
 * 处饱和。
 *
 * @param window             trailing 校准窗口
 * @param status             拟合结果
 * @param a                  线性水平参数
 * @param b                  幂律负载
 * @param c1                 余弦载荷
 * @param c2                 正弦加载
 * @param criticalTime       在局部坐标中确定的关键时间
 * @param m                  幂律指数
 * @param omega              对数周期频率
 * @param rss                样本内残差平方和
 * @param rms                样本内残差均方根
 * @param rSquared           样本内决定系数
 * @param criticalOffset     从评估的 K 线开始的临界时间偏移
 * @param evaluations        优化器评估所消耗的时间
 * @param predictedLogPrice  评估后的 K 线预测对数价格
 * @param residual           实际观测的对数价格与预测值的差异
 * @param maxAbsResidual     拟合路径上的归一化分母
 * @param normalizedResidual 残差标准化为 {@code [-1, 1]}
 * @since 0.23.1
 */
public record LPPLFit(int window, LPPLFitStatus status, double a, double b, double c1, double c2, double criticalTime,
        double m, double omega, double rss, double rms, double rSquared, int criticalOffset, int evaluations,
        double predictedLogPrice, double residual, double maxAbsResidual, double normalizedResidual) {

    private static final double CONSISTENCY_TOLERANCE = 1e-12;

    /**
     * 创建一个经过验证的拟合结果。
     *
     * @since 0.23.1
     */
    public LPPLFit {
        if (window < 0) {
            throw new IllegalArgumentException("window must be non-negative");
        }
        Objects.requireNonNull(status, "status");
        if (status == LPPLFitStatus.VALID && window < LPPLCalibrationProfile.MINIMUM_WINDOW) {
            throw new IllegalArgumentException("valid fits require at least five bars");
        }
        if (evaluations < 0) {
            throw new IllegalArgumentException("evaluations must be non-negative");
        }
        if (status == LPPLFitStatus.VALID) {
            if (!finite(a, b, c1, c2, criticalTime, m, omega, rss, rms, rSquared, predictedLogPrice, residual,
                    maxAbsResidual, normalizedResidual)) {
                throw new IllegalArgumentException("valid fits require finite diagnostics");
            }
            if (criticalTime <= window || m <= 0.0 || m >= 1.0 || omega <= 0.0) {
                throw new IllegalArgumentException("valid fits require admissible LPPL parameters");
            }
            if (rss < 0.0 || rms < 0.0 || rSquared > 1.0 || maxAbsResidual < 0.0
                    || Math.abs(residual) > maxAbsResidual) {
                throw new IllegalArgumentException("valid fits require consistent non-negative diagnostics");
            }
            int expectedCriticalOffset = (int) Math.round(criticalTime - window);
            if (criticalOffset < 1 || criticalOffset != expectedCriticalOffset) {
                throw new IllegalArgumentException("criticalOffset must match criticalTime relative to window");
            }
            double expectedRms = Math.sqrt(rss / window);
            if (!nearlyEqual(rms, expectedRms)) {
                throw new IllegalArgumentException("rms must equal sqrt(rss / window)");
            }
            double expectedNormalizedResidual = normalizeResidual(residual, maxAbsResidual, predictedLogPrice);
            if (!nearlyEqual(normalizedResidual, expectedNormalizedResidual)) {
                throw new IllegalArgumentException("normalizedResidual must match residual / maxAbsResidual");
            }
        }
    }

    /**
     * 低于该值的相对大小，残差主要是拟合对数价格的浮点噪声，而非与轨迹的真实偏差。
     */
    static final double RESIDUAL_NOISE_FLOOR = 1e-10;

    /**
     * 通过路径最大值对残差进行归一化，当最大值仅是拟合对数价格的四舍五入噪声时，返回 {@code 0}。
     */
    static double normalizeResidual(double residual, double maxAbsResidual, double predictedLogPrice) {
        if (maxAbsResidual <= RESIDUAL_NOISE_FLOOR * Math.max(1.0, Math.abs(predictedLogPrice))) {
            return 0.0;
        }
        return Math.max(-1.0, Math.min(1.0, residual / maxAbsResidual));
    }

    /**
     * @return 当存在有限拟合和评估诊断时，{@code true}
     * @since 0.23.1
     */
    public boolean isConverged() {
        return status == LPPLFitStatus.VALID && finite(a, b, c1, c2, criticalTime, m, omega, rss, rms, rSquared,
                predictedLogPrice, residual, maxAbsResidual, normalizedResidual);
    }

    /**
     * 测试拟合结果是否通过轮廓图的结构质量过滤器。 资格评级并不用于评估价值或预测市场崩盘。
     *
     * @param profile 用于解释拟合结果的校准轮廓
     * @return {@code true} 当拟合结果有限且通过了所有配置的过滤器时
     * @since 0.23.1
     */
    public boolean isQualified(LPPLCalibrationProfile profile) {
        Objects.requireNonNull(profile, "profile");
        return isConverged() && window == profile.window() && rSquared >= profile.minRSquared() && m >= profile.minM()
                && m <= profile.maxM() && omega >= profile.minOmega() && omega <= profile.maxOmega() && b != 0.0
                && criticalOffset >= profile.minCriticalOffset() && criticalOffset <= profile.maxCriticalOffset();
    }

    /**
     * 在局部时间坐标下，评估拟合的对数价格轨迹。
     *
     * @param time 本地时间，其中评估的 K 线为 {@code window}
     * @return 拟合的对数价格，或奇点处或之后的 {@link Double#NaN}
     * @since 0.23.1
     */
    public double fittedLogPriceAt(double time) {
        if (!isConverged()) {
            return Double.NaN;
        }
        double dt = criticalTime - time;
        if (!Double.isFinite(dt) || dt <= 0.0) {
            return Double.NaN;
        }
        double power = Math.pow(dt, m);
        double logDt = Math.log(dt);
        return a + b * power + c1 * power * Math.cos(omega * logDt) + c2 * power * Math.sin(omega * logDt);
    }

    static LPPLFit invalid(int window, LPPLFitStatus status) {
        return new LPPLFit(window, status, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                Double.NaN, Double.NaN, Double.NaN, Double.NaN, -1, 0, Double.NaN, Double.NaN, Double.NaN, Double.NaN);
    }

    private static boolean finite(double... values) {
        for (double value : values) {
            if (!Double.isFinite(value)) {
                return false;
            }
        }
        return true;
    }

    private static boolean nearlyEqual(double left, double right) {
        double scale = Math.max(1.0, Math.max(Math.abs(left), Math.abs(right)));
        return Math.abs(left - right) <= CONSISTENCY_TOLERANCE * scale;
    }
}
