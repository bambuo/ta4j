/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.lppl;

import static org.ta4j.core.num.NaN.NaN;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.serialization.ComponentDescriptor;

/**
 * 因果归一化的 LPPL 预测残差在 {@code [-1, 1]} 范围内。
 *
 * <p>
 * 在指数 {@code t} 时，模型仅通过 {@code t - 1} 进行校准。返回的值是在 {@code t}
 * 时观察到的与预测的对数价格残差，该值通过该固定拟合轨迹中的最大绝对残差进行归一化。正值表示位于 LPPL
 * 路径之上，负值则表示位于其下方。该值本身并不构成估值判断或市场崩溃的预测。
 *
 * <p>
 * 预热数据、无效价格、失败的优化结果，以及不符合配置文件质量过滤条件的拟合结果，都会返回
 * {@link org.ta4j.core.num.NaN#NaN}。
 *
 * @since 0.23.1
 */
public final class LPPLResidualIndicator extends CachedIndicator<Num> {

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
    private final transient Indicator<LPPLFit> fitIndicator;

    /**
     * 使用默认设置，根据收盘价创建一个 LPPL 残差。
     *
     * @param series 基础 K 线序列
     * @since 0.23.1
     */
    public LPPLResidualIndicator(BarSeries series) {
        this(new ClosePriceIndicator(Objects.requireNonNull(series, "series")));
    }

    /**
     * 基于收盘价创建 LPPL 残差。
     *
     * @param series  基础 K 线序列
     * @param profile 校准曲线
     * @since 0.23.1
     */
    public LPPLResidualIndicator(BarSeries series, LPPLCalibrationProfile profile) {
        this(new ClosePriceIndicator(Objects.requireNonNull(series, "series")), profile);
    }

    /**
     * 使用默认设置，在自定义的正价格源上创建一个 LPPL 残差。
     *
     * @param priceIndicator 正向价格来源
     * @since 0.23.1
     */
    public LPPLResidualIndicator(Indicator<Num> priceIndicator) {
        this(priceIndicator, LPPLCalibrationProfile.defaults());
    }

    /**
     * 在自定义正值源上创建了一个 LPPL 残差。
     *
     * @param priceIndicator 正向价格来源
     * @param profile        校准曲线
     * @since 0.23.1
     */
    public LPPLResidualIndicator(Indicator<Num> priceIndicator, LPPLCalibrationProfile profile) {
        this(priceIndicator, Objects.requireNonNull(profile, "profile").window(), profile.minM(), profile.maxM(),
                profile.mSteps(), profile.minOmega(), profile.maxOmega(), profile.omegaSteps(),
                profile.minCriticalOffset(), profile.maxCriticalOffset(), profile.criticalOffsetStep(),
                profile.maxEvaluations(), profile.minRSquared());
    }

    LPPLResidualIndicator(Indicator<Num> priceIndicator, int window, double minM, double maxM, int mSteps,
            double minOmega, double maxOmega, int omegaSteps, int minCriticalOffset, int maxCriticalOffset,
            int criticalOffsetStep, int maxEvaluations, double minRSquared) {
        this(new LPPLFitIndicator(priceIndicator, window, minM, maxM, mSteps, minOmega, maxOmega, omegaSteps,
                minCriticalOffset, maxCriticalOffset, criticalOffsetStep, maxEvaluations, minRSquared));
    }

    private LPPLResidualIndicator(LPPLFitIndicator fitIndicator) {
        super(fitIndicator.getPriceIndicator());
        this.fitIndicator = fitIndicator;
        this.priceIndicator = fitIndicator.getPriceIndicator();
        this.profile = fitIndicator.getProfile();
        this.window = profile.window();
        this.minM = profile.minM();
        this.maxM = profile.maxM();
        this.mSteps = profile.mSteps();
        this.minOmega = profile.minOmega();
        this.maxOmega = profile.maxOmega();
        this.omegaSteps = profile.omegaSteps();
        this.minCriticalOffset = profile.minCriticalOffset();
        this.maxCriticalOffset = profile.maxCriticalOffset();
        this.criticalOffsetStep = profile.criticalOffsetStep();
        this.maxEvaluations = profile.maxEvaluations();
        this.minRSquared = profile.minRSquared();
    }

    @Override
    protected Num calculate(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return NaN;
        }
        LPPLFit fit = fitIndicator.getValue(index);
        if (!fit.isQualified(profile)) {
            return NaN;
        }
        return getBarSeries().numFactory().numOf(fit.normalizedResidual());
    }

    /**
     * @return 源价格指标
     * @since 0.23.1
     */
    public Indicator<Num> getPriceIndicator() {
        return priceIndicator;
    }

    /**
     * 返回此残差指标所使用的诊断指标。
     *
     * <p>
     * 返回的视图委托给 {@link #getValue(int)}
     * 所使用的精确缓存组件。在需要同时处理数值残差和拟合诊断时，重复使用该视图，以避免对相同的索引进行两次校准。该视图不暴露可变的缓存本身。
     *
     * @return 支持 LPPL 的拟合指标
     * @since 0.23.1
     */
    public Indicator<LPPLFit> getFitIndicator() {
        return new Indicator<>() {

            @Override
            public LPPLFit getValue(int index) {
                return fitIndicator.getValue(index);
            }

            @Override
            public int getCountOfUnstableBars() {
                return fitIndicator.getCountOfUnstableBars();
            }

            @Override
            public BarSeries getBarSeries() {
                return fitIndicator.getBarSeries();
            }

            @Override
            public String toJson() {
                return fitIndicator.toJson();
            }

            @Override
            public ComponentDescriptor toDescriptor() {
                return fitIndicator.toDescriptor();
            }
        };
    }

    /**
     * @return 不可更改的校准曲线
     * @since 0.23.1
     */
    public LPPLCalibrationProfile getProfile() {
        return profile;
    }

    /**
     * @return 从潜在的因果拟合指标中获取不稳定的 K 线数量
     * @since 0.23.1
     */
    @Override
    public int getCountOfUnstableBars() {
        return fitIndicator.getCountOfUnstableBars();
    }
}
