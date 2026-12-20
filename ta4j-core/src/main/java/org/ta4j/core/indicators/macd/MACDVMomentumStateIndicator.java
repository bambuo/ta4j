/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.macd;

import java.math.BigDecimal;
import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 将 MACD-V 值分类为动量状态。
 *
 * <p>
 * 在从源 MACD-V 指标继承来的不稳定窗口期间，该指标返回 {@link MACDVMomentumState#UNDEFINED}。
 *
 * @since 0.22.3
 */
public class MACDVMomentumStateIndicator extends CachedIndicator<MACDVMomentumState> {

    private final Indicator<Num> macdVIndicator;
    private final MACDVMomentumProfile momentumProfile;
    private final BigDecimal positiveRangeThreshold;
    private final BigDecimal positiveRiskThreshold;
    private final BigDecimal negativeRangeThreshold;
    private final BigDecimal negativeRiskThreshold;

    /**
     * 使用默认的阈值创建一个动量状态指标。
     *
     * @param macdVIndicator MACD-V 源指标
     * @since 0.22.3
     */
    public MACDVMomentumStateIndicator(Indicator<Num> macdVIndicator) {
        this(macdVIndicator, MACDVMomentumProfile.defaultProfile());
    }

    /**
     * 使用自定义曲线创建动量状态指标。
     *
     * @param macdVIndicator  MACD-V 源指标
     * @param momentumProfile 动量曲线
     * @since 0.22.3
     */
    public MACDVMomentumStateIndicator(Indicator<Num> macdVIndicator, MACDVMomentumProfile momentumProfile) {
        this(macdVIndicator, Objects.requireNonNull(momentumProfile, "momentumProfile").positiveRangeThreshold(),
                momentumProfile.positiveRiskThreshold(), momentumProfile.negativeRangeThreshold(),
                momentumProfile.negativeRiskThreshold());
    }

    /**
     * 创建一个具有明确阈值的动量状态指标。
     *
     * @param macdVIndicator         MACD-V 源指标
     * @param positiveRangeThreshold 正向趋势范围的下限
     * @param positiveRiskThreshold  正风险范围的下限
     * @param negativeRangeThreshold 负动量范围的上下限
     * @param negativeRiskThreshold  负风险范围的上限
     * @since 0.22.3
     */
    public MACDVMomentumStateIndicator(Indicator<Num> macdVIndicator, Number positiveRangeThreshold,
            Number positiveRiskThreshold, Number negativeRangeThreshold, Number negativeRiskThreshold) {
        super(Objects.requireNonNull(macdVIndicator, "macdVIndicator"));
        this.macdVIndicator = macdVIndicator;
        this.momentumProfile = new MACDVMomentumProfile(positiveRangeThreshold, positiveRiskThreshold,
                negativeRangeThreshold, negativeRiskThreshold);
        this.positiveRangeThreshold = toDecimal(momentumProfile.positiveRangeThreshold());
        this.positiveRiskThreshold = toDecimal(momentumProfile.positiveRiskThreshold());
        this.negativeRangeThreshold = toDecimal(momentumProfile.negativeRangeThreshold());
        this.negativeRiskThreshold = toDecimal(momentumProfile.negativeRiskThreshold());
    }

    private static BigDecimal toDecimal(Number threshold) {
        return new BigDecimal(threshold.toString());
    }

    @Override
    protected MACDVMomentumState calculate(int index) {
        Num value = macdVIndicator.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return MACDVMomentumState.UNDEFINED;
        }
        return momentumProfile.classify(value);
    }

    @Override
    public int getCountOfUnstableBars() {
        return macdVIndicator.getCountOfUnstableBars();
    }

    /**
     * @return 源 MACD-V 指标
     * @since 0.22.3
     */
    public Indicator<Num> getMacdVIndicator() {
        return macdVIndicator;
    }

    /**
     * @return 正向动量区间阈值
     * @since 0.22.3
     */
    public Number getPositiveRangeThreshold() {
        return positiveRangeThreshold;
    }

    /**
     * @return 正向风险范围阈值
     * @since 0.22.3
     */
    public Number getPositiveRiskThreshold() {
        return positiveRiskThreshold;
    }

    /**
     * @return 负向动量区间阈值
     * @since 0.22.3
     */
    public Number getNegativeRangeThreshold() {
        return negativeRangeThreshold;
    }

    /**
     * @return 负风险范围阈值
     * @since 0.22.3
     */
    public Number getNegativeRiskThreshold() {
        return negativeRiskThreshold;
    }

    /**
     * @return 该指标所表示的动量曲线。
     * @since 0.22.3
     */
    public MACDVMomentumProfile getMomentumProfile() {
        return momentumProfile;
    }
}
