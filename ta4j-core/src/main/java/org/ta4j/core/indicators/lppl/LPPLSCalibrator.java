/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.lppl;

import org.apache.commons.math3.exception.MathIllegalStateException;
import org.apache.commons.math3.exception.TooManyEvaluationsException;
import org.apache.commons.math3.optim.InitialGuess;
import org.apache.commons.math3.optim.MaxEval;
import org.apache.commons.math3.optim.SimpleValueChecker;
import org.apache.commons.math3.optim.nonlinear.scalar.GoalType;
import org.apache.commons.math3.optim.nonlinear.scalar.ObjectiveFunction;
import org.apache.commons.math3.optim.nonlinear.scalar.noderiv.NelderMeadSimplex;
import org.apache.commons.math3.optim.nonlinear.scalar.noderiv.SimplexOptimizer;

/**
 * Filimonov-Sornette LPPLS 校准的一个窗口，以及 {@link LPPLSConfidenceScanIndicator} 所使用的
 * Filter 1 资格认证。
 *
 * <p>
 * 时间被标准化，因此第一个窗口的 K 线是 {@code t1 = 0}，最后一个则是 {@code t2 = 1}（{@code dt = 1}）。只有
 * {@code (tc, m, omega)} 被搜索到； 线性参数 {@code A, B, C1, C2}
 * 通过普通最小二乘法为每个候选值求解。确定性网格作为搜索的起始点，而最佳的 {@value #REFINED_SEEDS} 起始点则通过
 * Nelder-Mead 方法进行优化。没有使用随机采样，因此相同的输入总是产生相同的拟合结果。
 *
 * <p>
 * 因为搜索在 {@code tc} 和 {@code t2} 之前进行，模型使用 {@code |tc - t|}（在
 * {@value #DISTANCE_FLOOR} 处平铺），就像参考实现那样。
 *
 * <p>
 * 所有算术运算都是基础性的 {@code double}：非线性搜索和 Commons Math
 * 优化器都是基于基础数组进行操作的，而输入数据已经压缩为对数中心化形式。
 */
final class LPPLSCalibrator {

    /** 搜索空间：{@code tc in [t2 - 0.2dt, t2 + 0.2dt]}. */
    static final double SEARCH_MIN_TC = 0.8;
    static final double SEARCH_MAX_TC = 1.2;
    /** 搜索空间：{@code m in [0, 2]}. */
    static final double SEARCH_MIN_M = 0.0;
    static final double SEARCH_MAX_M = 2.0;
    /** 搜索空间：{@code omega in [1, 50]}. */
    static final double SEARCH_MIN_OMEGA = 1.0;
    static final double SEARCH_MAX_OMEGA = 50.0;

    static final int TC_GRID = 15;
    static final int M_GRID = 8;
    static final int OMEGA_GRID = 12;
    static final int REFINED_SEEDS = 3;
    static final int MAX_REFINEMENT_EVALUATIONS = 300;

    /** 过滤器 1（冻结的文献值；不在数据上进行调整）。 */
    static final double FILTER_MIN_M = 0.01;
    static final double FILTER_MAX_M = 1.2;
    static final double FILTER_MIN_OMEGA = 2.0;
    static final double FILTER_MAX_OMEGA = 25.0;
    static final double FILTER_MIN_TC = 0.95;
    static final double FILTER_MAX_TC = 1.1;
    static final double FILTER_MIN_OSCILLATIONS = 2.5;
    static final double FILTER_MIN_DAMPING = 0.8;

    static final double DISTANCE_FLOOR = 1e-9;
    private static final double PIVOT_TOLERANCE = 1e-12;

    private LPPLSCalibrator() {
    }

    /**
     * 校准一个窗口。
     *
     * @param logPrices 窗口内有限的对数价格， oldest first
     * @return 最佳匹配，或者当没有候选方案能够提供解决方案时的 {@code null}
     */
    static Fit fit(double[] logPrices) {
        int n = logPrices.length;
        double[] times = new double[n];
        double scale = n - 1.0;
        for (int i = 0; i < n; i++) {
            times[i] = i / scale;
        }
        Workspace workspace = new Workspace(times, logPrices);
        Fit[] seeds = gridSeeds(workspace);
        Fit best = null;
        for (Fit seed : seeds) {
            if (seed == null) {
                continue;
            }
            Fit refined = refine(workspace, seed);
            if (best == null || refined.rss() < best.rss()) {
                best = refined;
            }
        }
        return best;
    }

    private static Fit[] gridSeeds(Workspace workspace) {
        int n = workspace.times.length;
        Fit[] seeds = new Fit[REFINED_SEEDS];
        double[] logDistance = new double[n];
        double[][] cos = new double[OMEGA_GRID][n];
        double[][] sin = new double[OMEGA_GRID][n];
        double[] power = new double[n];
        double[] omegas = new double[OMEGA_GRID];
        for (int w = 0; w < OMEGA_GRID; w++) {
            omegas[w] = midpoint(SEARCH_MIN_OMEGA, SEARCH_MAX_OMEGA, OMEGA_GRID, w);
        }
        double[] normal = new double[14];
        for (int k = 0; k < TC_GRID; k++) {
            double tc = SEARCH_MIN_TC + (SEARCH_MAX_TC - SEARCH_MIN_TC) * k / (TC_GRID - 1.0);
            for (int i = 0; i < n; i++) {
                logDistance[i] = Math.log(Math.max(Math.abs(tc - workspace.times[i]), DISTANCE_FLOOR));
            }
            for (int w = 0; w < OMEGA_GRID; w++) {
                for (int i = 0; i < n; i++) {
                    double phase = omegas[w] * logDistance[i];
                    cos[w][i] = Math.cos(phase);
                    sin[w][i] = Math.sin(phase);
                }
            }
            for (int j = 0; j < M_GRID; j++) {
                double m = midpoint(SEARCH_MIN_M, SEARCH_MAX_M, M_GRID, j);
                for (int i = 0; i < n; i++) {
                    power[i] = Math.exp(m * logDistance[i]);
                }
                for (int w = 0; w < OMEGA_GRID; w++) {
                    accumulate(workspace.logPrices, power, cos[w], sin[w], normal);
                    double[] beta = solve(normal);
                    if (beta == null) {
                        continue;
                    }
                    double rss = workspace.sumSquares - (beta[0] * normal[10] + beta[1] * normal[11]
                            + beta[2] * normal[12] + beta[3] * normal[13]);
                    if (Double.isFinite(rss)) {
                        insertSeed(seeds, new Fit(tc, m, omegas[w], beta[0], beta[1], beta[2], beta[3], rss));
                    }
                }
            }
        }
        return seeds;
    }

    private static Fit refine(Workspace workspace, Fit seed) {
        BestTracker tracker = new BestTracker(seed);
        ObjectiveFunction objective = new ObjectiveFunction(point -> {
            Fit candidate = solveAt(workspace, point[0], point[1], point[2]);
            if (candidate == null) {
                return Double.MAX_VALUE;
            }
            tracker.offer(candidate);
            return candidate.rss();
        });
        SimplexOptimizer optimizer = new SimplexOptimizer(new SimpleValueChecker(1e-10, 1e-14));
        try {
            optimizer.optimize(new MaxEval(MAX_REFINEMENT_EVALUATIONS), objective, GoalType.MINIMIZE,
                    new InitialGuess(new double[] { seed.tc(), seed.m(), seed.omega() }),
                    new NelderMeadSimplex(new double[] { 0.02, 0.1, 1.0 }));
        } catch (TooManyEvaluationsException e) {
            // 跟踪器会记录在预算范围内能看到的最佳可接受点。
        } catch (MathIllegalStateException e) {
            // 退化单纯形：退回到迄今为止看到的最佳点。
        }
        return tracker.best;
    }

    /**
     * 解决一个非线性点的线性参数，并计算精确的残差平方和。
     *
     * @return 该拟合结果，或者 {@code null} 超出搜索空间时，或者当线性系统出现奇异性的情况下。
     */
    static Fit solveAt(Workspace workspace, double tc, double m, double omega) {
        if (!(tc >= SEARCH_MIN_TC && tc <= SEARCH_MAX_TC && m >= SEARCH_MIN_M && m <= SEARCH_MAX_M
                && omega >= SEARCH_MIN_OMEGA && omega <= SEARCH_MAX_OMEGA)) {
            return null;
        }
        int n = workspace.times.length;
        double[] power = new double[n];
        double[] cos = new double[n];
        double[] sin = new double[n];
        for (int i = 0; i < n; i++) {
            double logDistance = Math.log(Math.max(Math.abs(tc - workspace.times[i]), DISTANCE_FLOOR));
            power[i] = Math.exp(m * logDistance);
            double phase = omega * logDistance;
            cos[i] = Math.cos(phase);
            sin[i] = Math.sin(phase);
        }
        double[] normal = new double[14];
        accumulate(workspace.logPrices, power, cos, sin, normal);
        double[] beta = solve(normal);
        if (beta == null) {
            return null;
        }
        double rss = 0.0;
        for (int i = 0; i < n; i++) {
            double p = power[i];
            double predicted = beta[0] + beta[1] * p + beta[2] * p * cos[i] + beta[3] * p * sin[i];
            double residual = workspace.logPrices[i] - predicted;
            rss += residual * residual;
        }
        if (!Double.isFinite(rss)) {
            return null;
        }
        return new Fit(tc, m, omega, beta[0], beta[1], beta[2], beta[3], rss);
    }

    /**
     * 累积 {@code X'X}（索引 0..9，行优先）和 {@code X'y}（索引 10..13）的上三角区域，作为基础
     * {@code [1, p, p cos, p sin]}。
     */
    private static void accumulate(double[] y, double[] power, double[] cos, double[] sin, double[] normal) {
        double s00 = 0, s01 = 0, s02 = 0, s03 = 0, s11 = 0, s12 = 0, s13 = 0, s22 = 0, s23 = 0, s33 = 0;
        double y0 = 0, y1 = 0, y2 = 0, y3 = 0;
        for (int i = 0; i < y.length; i++) {
            double f1 = power[i];
            double f2 = f1 * cos[i];
            double f3 = f1 * sin[i];
            double yi = y[i];
            s00 += 1.0;
            s01 += f1;
            s02 += f2;
            s03 += f3;
            s11 += f1 * f1;
            s12 += f1 * f2;
            s13 += f1 * f3;
            s22 += f2 * f2;
            s23 += f2 * f3;
            s33 += f3 * f3;
            y0 += yi;
            y1 += f1 * yi;
            y2 += f2 * yi;
            y3 += f3 * yi;
        }
        normal[0] = s00;
        normal[1] = s01;
        normal[2] = s02;
        normal[3] = s03;
        normal[4] = s11;
        normal[5] = s12;
        normal[6] = s13;
        normal[7] = s22;
        normal[8] = s23;
        normal[9] = s33;
        normal[10] = y0;
        normal[11] = y1;
        normal[12] = y2;
        normal[13] = y3;
    }

    /**
     * 通过 Cholesky 分解法求解 4x4 正规方程。
     *
     * @return {@code [A, B, C1, C2]}，或者当系统数值上不是正定的时候为 {@code null}
     */
    private static double[] solve(double[] normal) {
        double[][] a = { { normal[0], normal[1], normal[2], normal[3] }, { normal[1], normal[4], normal[5], normal[6] },
                { normal[2], normal[5], normal[7], normal[8] }, { normal[3], normal[6], normal[8], normal[9] } };
        double[][] l = new double[4][4];
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j <= i; j++) {
                double sum = a[i][j];
                for (int k = 0; k < j; k++) {
                    sum -= l[i][k] * l[j][k];
                }
                if (i == j) {
                    if (!(sum > PIVOT_TOLERANCE * Math.max(1.0, a[i][i]))) {
                        return null;
                    }
                    l[i][i] = Math.sqrt(sum);
                } else {
                    l[i][j] = sum / l[j][j];
                }
            }
        }
        double[] b = { normal[10], normal[11], normal[12], normal[13] };
        double[] z = new double[4];
        for (int i = 0; i < 4; i++) {
            double sum = b[i];
            for (int k = 0; k < i; k++) {
                sum -= l[i][k] * z[k];
            }
            z[i] = sum / l[i][i];
        }
        double[] x = new double[4];
        for (int i = 3; i >= 0; i--) {
            double sum = z[i];
            for (int k = i + 1; k < 4; k++) {
                sum -= l[k][i] * x[k];
            }
            x[i] = sum / l[i][i];
        }
        for (double value : x) {
            if (!Double.isFinite(value)) {
                return null;
            }
        }
        return x;
    }

    private static void insertSeed(Fit[] seeds, Fit candidate) {
        for (int i = 0; i < seeds.length; i++) {
            if (seeds[i] == null || candidate.rss() < seeds[i].rss()) {
                System.arraycopy(seeds, i, seeds, i + 1, seeds.length - i - 1);
                seeds[i] = candidate;
                return;
            }
        }
    }

    private static double midpoint(double min, double max, int steps, int index) {
        return min + (max - min) * (index + 0.5) / steps;
    }

    /** 每个候选评估中共享的窗口输入。 */
    static final class Workspace {

        final double[] times;
        final double[] logPrices;
        final double sumSquares;

        Workspace(double[] times, double[] logPrices) {
            this.times = times;
            this.logPrices = logPrices;
            double sum = 0.0;
            for (double value : logPrices) {
                sum += value * value;
            }
            this.sumSquares = sum;
        }
    }

    private static final class BestTracker {

        private Fit best;

        private BestTracker(Fit seed) {
            this.best = seed;
        }

        private void offer(Fit candidate) {
            if (candidate.rss() < best.rss()) {
                best = candidate;
            }
        }
    }

    /**
     * 在标准化时间中的一个校准窗口（{@code t1 = 0}, {@code t2 = 1}）。
     *
     * @param tc    关键时间
     * @param m     幂律指数
     * @param omega 对数周期角频率
     * @param a     水平
     * @param b     幂律加载；负值对应正气泡
     * @param c1    余弦载荷
     * @param c2    正弦加载
     * @param rss   残差平方和
     */
    record Fit(double tc, double m, double omega, double a, double b, double c1, double c2, double rss) {

        /** @return t1 到t2 之间对数周期振荡的次数 */
        double oscillations() {
            return omega / (2.0 * Math.PI) * Math.log(Math.abs(tc) / Math.abs(tc - 1.0));
        }

        /** @return 阻尼比 {@code m|B| / (omega|C|)} */
        double damping() {
            return m * Math.abs(b) / (omega * Math.hypot(c1, c2));
        }

        /** @return {@code (tc - t2) / dt} */
        double criticalTimeOffset() {
            return tc - 1.0;
        }

        /**
         * 应用过滤器 1.
         *
         * @return 当拟合不符合标准时，使用 {@code null} 类型的气泡类型。
         */
        LPPLSBubble qualify() {
            if (!(m >= FILTER_MIN_M && m <= FILTER_MAX_M && omega >= FILTER_MIN_OMEGA && omega <= FILTER_MAX_OMEGA
                    && tc >= FILTER_MIN_TC && tc <= FILTER_MAX_TC)) {
                return null;
            }
            if (!(oscillations() >= FILTER_MIN_OSCILLATIONS) || !(damping() >= FILTER_MIN_DAMPING)) {
                return null;
            }
            if (b < 0.0) {
                return LPPLSBubble.POSITIVE;
            }
            if (b > 0.0) {
                return LPPLSBubble.NEGATIVE;
            }
            return null;
        }
    }
}
