/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.lppl;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 在以 {@code index - 1} 为结束的 trailing window 上校准 LPPL，并在 {@code index}
 * 处为一次性评估提供丰富的诊断信息。
 *
 * <p>
 * 使用 {@link LPPLResidualIndicator} 作为普通数值指标的路径。
 *
 * @since 0.23.1
 */
public final class LPPLFitIndicator extends CachedIndicator<LPPLFit> {

    private final Indicator<Num> priceIndicator;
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
    private final transient LPPLCalibrationProfile profile;
    private final transient LPPLFitCalibrator calibrator;

    /**
     * 使用默认设置，在收盘价上创建因果性 LPPL 拟合指标。
     *
     * @param series 基础 K 线序列
     * @since 0.23.1
     */
    public LPPLFitIndicator(BarSeries series) {
        this(new ClosePriceIndicator(Objects.requireNonNull(series, "series")));
    }

    /**
     * 基于收盘价创建因果 LPPL 拟合指标。
     *
     * @param series  基础 K 线序列
     * @param profile 校准曲线
     * @since 0.23.1
     */
    public LPPLFitIndicator(BarSeries series, LPPLCalibrationProfile profile) {
        this(new ClosePriceIndicator(Objects.requireNonNull(series, "series")), profile);
    }

    /**
     * 使用默认设置，在自定义价格源上创建一个因果 LPPL 拟合指标。
     *
     * @param priceIndicator 正向价格来源
     * @since 0.23.1
     */
    public LPPLFitIndicator(Indicator<Num> priceIndicator) {
        this(priceIndicator, LPPLCalibrationProfile.defaults());
    }

    /**
     * 在自定义价格源上创建一个因果性 LPPL 拟合指标。
     *
     * @param priceIndicator 正向价格来源
     * @param profile        校准曲线
     * @since 0.23.1
     */
    public LPPLFitIndicator(Indicator<Num> priceIndicator, LPPLCalibrationProfile profile) {
        this(priceIndicator, Objects.requireNonNull(profile, "profile").window(), profile.minM(), profile.maxM(),
                profile.mSteps(), profile.minOmega(), profile.maxOmega(), profile.omegaSteps(),
                profile.minCriticalOffset(), profile.maxCriticalOffset(), profile.criticalOffsetStep(),
                profile.maxEvaluations(), profile.minRSquared());
    }

    LPPLFitIndicator(Indicator<Num> priceIndicator, int window, double minM, double maxM, int mSteps, double minOmega,
            double maxOmega, int omegaSteps, int minCriticalOffset, int maxCriticalOffset, int criticalOffsetStep,
            int maxEvaluations, double minRSquared) {
        super(requirePriceIndicator(priceIndicator));
        this.priceIndicator = priceIndicator;
        this.profile = new LPPLCalibrationProfile(window, minM, maxM, mSteps, minOmega, maxOmega, omegaSteps,
                minCriticalOffset, maxCriticalOffset, criticalOffsetStep, maxEvaluations, minRSquared);
        this.window = this.profile.window();
        this.minM = this.profile.minM();
        this.maxM = this.profile.maxM();
        this.mSteps = this.profile.mSteps();
        this.minOmega = this.profile.minOmega();
        this.maxOmega = this.profile.maxOmega();
        this.omegaSteps = this.profile.omegaSteps();
        this.minCriticalOffset = this.profile.minCriticalOffset();
        this.maxCriticalOffset = this.profile.maxCriticalOffset();
        this.criticalOffsetStep = this.profile.criticalOffsetStep();
        this.maxEvaluations = this.profile.maxEvaluations();
        this.minRSquared = this.profile.minRSquared();
        this.calibrator = new LPPLFitCalibrator(this.profile);
    }

    private static Indicator<Num> requirePriceIndicator(Indicator<Num> priceIndicator) {
        Indicator<Num> source = Objects.requireNonNull(priceIndicator, "priceIndicator");
        if (source.getBarSeries() == null) {
            throw new IllegalArgumentException("priceIndicator must expose a backing BarSeries");
        }
        return source;
    }

    @Override
    protected LPPLFit calculate(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return LPPLFit.invalid(window, LPPLFitStatus.INSUFFICIENT_DATA);
        }
        double[] trainingLogPrices = new double[window];
        int startIndex = index - window;
        Num priceLevel = priceIndicator.getValue(startIndex);
        if (!Num.isFinite(priceLevel) || !priceLevel.isPositive()) {
            return LPPLFit.invalid(window, LPPLFitStatus.INVALID_INPUT);
        }
        Num logPriceLevel = priceLevel.log();
        if (!Num.isFinite(logPriceLevel)) {
            return LPPLFit.invalid(window, LPPLFitStatus.INVALID_INPUT);
        }
        for (int i = 0; i < window; i++) {
            double centeredLogPrice = centeredLogPrice(startIndex + i, priceLevel, logPriceLevel);
            if (!Double.isFinite(centeredLogPrice)) {
                return LPPLFit.invalid(window, LPPLFitStatus.INVALID_INPUT);
            }
            trainingLogPrices[i] = centeredLogPrice;
        }
        double centeredEvaluationLogPrice = centeredLogPrice(index, priceLevel, logPriceLevel);
        double primitiveLogPriceLevel = logPriceLevel.doubleValue();
        if (!Double.isFinite(centeredEvaluationLogPrice) || !Double.isFinite(primitiveLogPriceLevel)) {
            return LPPLFit.invalid(window, LPPLFitStatus.INVALID_INPUT);
        }
        LPPLFit centeredFit = calibrator.fit(trainingLogPrices, centeredEvaluationLogPrice);
        return restoreLogPriceLevel(centeredFit, primitiveLogPriceLevel);
    }

    private double centeredLogPrice(int index, Num priceLevel, Num logPriceLevel) {
        Num value = priceIndicator.getValue(index);
        if (!Num.isFinite(value) || !value.isPositive()) {
            return Double.NaN;
        }
        Num ratio = value.dividedBy(priceLevel);
        Num centeredLogValue;
        if (Num.isFinite(ratio) && ratio.isPositive()) {
            centeredLogValue = ratio.log();
        } else {
            Num logValue = value.log();
            if (!Num.isFinite(logValue)) {
                return Double.NaN;
            }
            centeredLogValue = logValue.minus(logPriceLevel);
        }
        if (!Num.isFinite(centeredLogValue)) {
            return Double.NaN;
        }
        // Commons Math 会校准原始数组；只有在对数压缩和水平居中之后才会进行转换，因此即使原始值溢出，有限的 DecimalNum
        // 价格也能保留其相对路径。
        double primitiveLogValue = centeredLogValue.doubleValue();
        return Double.isFinite(primitiveLogValue) ? primitiveLogValue : Double.NaN;
    }

    private LPPLFit restoreLogPriceLevel(LPPLFit fit, double logPriceLevel) {
        if (!fit.isConverged()) {
            return fit;
        }
        return new LPPLFit(fit.window(), fit.status(), fit.a() + logPriceLevel, fit.b(), fit.c1(), fit.c2(),
                fit.criticalTime(), fit.m(), fit.omega(), fit.rss(), fit.rms(), fit.rSquared(), fit.criticalOffset(),
                fit.evaluations(), fit.predictedLogPrice() + logPriceLevel, fit.residual(), fit.maxAbsResidual(),
                fit.normalizedResidual());
    }

    /**
     * @return 来源：不稳定 K 线加上后验校准窗口
     * @since 0.23.1
     */
    @Override
    public int getCountOfUnstableBars() {
        return priceIndicator.getCountOfUnstableBars() + window;
    }

    /**
     * @return 源价格指标
     * @since 0.23.1
     */
    public Indicator<Num> getPriceIndicator() {
        return priceIndicator;
    }

    /**
     * @return 不可更改的校准曲线
     * @since 0.23.1
     */
    public LPPLCalibrationProfile getProfile() {
        return profile;
    }
}
