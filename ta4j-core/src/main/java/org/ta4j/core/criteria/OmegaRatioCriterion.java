/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.EquityCurveMode;
import org.ta4j.core.analysis.OpenPositionHandling;
import org.ta4j.core.analysis.Returns;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import java.util.Objects;
import java.util.Optional;

/**
 * 计算欧米茄比率。
 *
 * <p>
 * <b>定义：</b> 对于收益 {@code r_i} 和阈值 {@code tau}：
 *
 * <pre>
 * Omega(tau) = sum(max(r_i - tau, 0)) / sum(max(tau - r_i, 0))
 * </pre>
 *
 * <p>
 * 分子汇总了超过阈值的上涨超额收益率，而分母则汇总了低于阈值的下跌损失。
 *
 * <p>
 * <b>实施细节。</b> 该分析指标重用 {@link Returns} 和
 * {@link ReturnRepresentation#DECIMAL}，以获得用于比率的收益率序列。
 *
 * <p>
 * <b>未平仓头寸：</b> 在使用 {@link EquityCurveMode#MARK_TO_MARKET}
 * 时，{@link OpenPositionHandling}
 * 的设置决定了未平仓头寸是否计入收益观测值。{@link EquityCurveMode#REALIZED} 无论要求如何处理，都会忽略未平仓头寸。
 *
 * <p>
 * 如果下跌不足为零而上涨过剩存在，则理论比例是无界的；此实现返回 {@link NaN#NaN}。如果上涨和下跌均为零，则返回零。
 *
 * @see <a href=
 *      "https://en.wikipedia.org/wiki/Omega_ratio">https://en.wikipedia.org/wiki/Omega_ratio</a>
 * @since 0.22.5
 */
public class OmegaRatioCriterion extends AbstractEquityCurveSettingsCriterion {

    private final double threshold;
    private final ReturnRepresentation returnRepresentation;

    /**
     * 构造方法具有零阈值。
     *
     * @since 0.22.5
     */
    public OmegaRatioCriterion() {
        this(validateSettings(ReturnRepresentation.DECIMAL, 0d, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET));
    }

    /**
     * 以明确的比例表示返回值。
     *
     * @param returnRepresentation 最终分析指标值采用的收益率表示方式
     * @since 0.22.5
     */
    public OmegaRatioCriterion(ReturnRepresentation returnRepresentation) {
        this(validateSettings(returnRepresentation, 0d, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET));
    }

    /**
     * 具有明确阈值的构造方法。
     *
     * @param threshold 以小数形式表示的返回阈值（例如 {@code 0.01} 表示 1%）
     * @since 0.22.5
     */
    public OmegaRatioCriterion(double threshold) {
        this(validateSettings(ReturnRepresentation.DECIMAL, threshold, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET));
    }

    /**
     * 具有明确阈值和比例收益率表示的建仓者。
     *
     * @param threshold            以小数形式表示的返回阈值
     * @param returnRepresentation 最终分析指标值采用的收益率表示方式
     * @since 0.22.5
     */
    public OmegaRatioCriterion(double threshold, ReturnRepresentation returnRepresentation) {
        this(validateSettings(returnRepresentation, threshold, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET));
    }

    /**
     * 使用特定股票曲线计算模式的构造方法。
     *
     * @param equityCurveMode 要使用的权益曲线模式
     * @since 0.22.5
     */
    public OmegaRatioCriterion(EquityCurveMode equityCurveMode) {
        this(validateSettings(ReturnRepresentation.DECIMAL, 0d, equityCurveMode, OpenPositionHandling.MARK_TO_MARKET));
    }

    /**
     * 具有明确比例收益表示和权益曲线模式的构造方法。
     *
     * @param returnRepresentation 最终分析指标值采用的收益率表示方式
     * @param equityCurveMode      要使用的权益曲线模式
     * @since 0.22.5
     */
    public OmegaRatioCriterion(ReturnRepresentation returnRepresentation, EquityCurveMode equityCurveMode) {
        this(validateSettings(returnRepresentation, 0d, equityCurveMode, OpenPositionHandling.MARK_TO_MARKET));
    }

    /**
     * 构造方法使用提供的开仓处理方式。
     *
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.5
     */
    public OmegaRatioCriterion(OpenPositionHandling openPositionHandling) {
        this(validateSettings(ReturnRepresentation.DECIMAL, 0d, EquityCurveMode.MARK_TO_MARKET, openPositionHandling));
    }

    /**
     * 具有明确比例收益率表示和持仓管理的建造者。
     *
     * @param returnRepresentation 最终分析指标值采用的收益率表示方式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.5
     */
    public OmegaRatioCriterion(ReturnRepresentation returnRepresentation, OpenPositionHandling openPositionHandling) {
        this(validateSettings(returnRepresentation, 0d, EquityCurveMode.MARK_TO_MARKET, openPositionHandling));
    }

    /**
     * 构造方法使用特定的阈值、权益曲线和持仓处理。
     *
     * @param threshold            以小数形式表示的返回阈值
     * @param equityCurveMode      要使用的权益曲线模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.5
     */
    public OmegaRatioCriterion(double threshold, EquityCurveMode equityCurveMode,
            OpenPositionHandling openPositionHandling) {
        this(validateSettings(ReturnRepresentation.DECIMAL, threshold, equityCurveMode, openPositionHandling));
    }

    /**
     * 具有明确比例收益率表示、阈值、权益曲线模式以及持仓处理功能的构造方法。
     *
     * @param returnRepresentation 最终分析指标值采用的收益率表示方式
     * @param threshold            以小数形式表示的返回阈值
     * @param equityCurveMode      要使用的权益曲线模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.5
     */
    public OmegaRatioCriterion(ReturnRepresentation returnRepresentation, double threshold,
            EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling) {
        this(validateSettings(returnRepresentation, threshold, equityCurveMode, openPositionHandling));
    }

    private OmegaRatioCriterion(ValidatedSettings settings) {
        super(settings.equityCurveMode(), settings.openPositionHandling());
        this.returnRepresentation = settings.returnRepresentation();
        this.threshold = settings.threshold();
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        NumFactory numFactory = series.numFactory();
        if (position == null || position.getEntry() == null) {
            return numFactory.zero();
        }
        return calculate(series, new BaseTradingRecord(position));
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        NumFactory numFactory = series.numFactory();
        Num zero = numFactory.zero();
        if (tradingRecord == null) {
            return zero;
        }
        return calculateTradingRecord(series, tradingRecord, zero);
    }

    private Num calculateTradingRecord(BarSeries series, TradingRecord tradingRecord, Num zero) {
        if (series.isEmpty()) {
            return zero;
        }

        Returns returns = new Returns(series, tradingRecord, ReturnRepresentation.DECIMAL, equityCurveMode,
                openPositionHandling);
        // 边界值来自捕获的返回窗口，而不是实时序列，因此，在素材化之后继续滚动的序列无法改变这些边界值。
        Integer explicitStartIndex = tradingRecord.getStartIndex();
        int beginIndex = explicitStartIndex == null ? returns.getBeginIndex()
                : Math.max(explicitStartIndex, returns.getBeginIndex());
        if (returns.getEndIndex() < beginIndex) {
            return zero;
        }

        Num thresholdNum = series.numFactory().numOf(threshold);
        Num upsideExcess = zero;
        Num downsideShortfall = zero;

        // 返回值会在第一个索引位置设置一个零占位符；只有当交易记录在窗口开始处有平仓或符合条件的标记时，才包含该零占位符。
        boolean includeOpenPositionMarks = equityCurveMode != EquityCurveMode.REALIZED
                && openPositionHandling != OpenPositionHandling.IGNORE;
        long firstRateIndex = marksAt(tradingRecord, beginIndex, returns.getEndIndex(), includeOpenPositionMarks)
                ? beginIndex
                : beginIndex + 1L;
        for (long i = firstRateIndex; i <= returns.getEndIndex(); i++) {
            Num returnRate = returns.getValue((int) i);
            if (returnRate.isNaN()) {
                continue;
            }

            Num excess = returnRate.minus(thresholdNum);
            if (excess.isGreaterThan(zero)) {
                upsideExcess = upsideExcess.plus(excess);
            } else if (excess.isLessThan(zero)) {
                downsideShortfall = downsideShortfall.plus(excess.negate());
            }
        }

        if (downsideShortfall.isZero()) {
            return upsideExcess.isZero() ? zero : NaN.NaN;
        }
        Num ratio = upsideExcess.dividedBy(downsideShortfall);
        return toRepresentation(ratio);
    }

    /** 返回该记录是否在有限起始点处具有标记或平仓标志。 */
    private static boolean marksAt(TradingRecord tradingRecord, int index, int analysisEndIndex,
            boolean includeOpenPositionMarks) {
        for (Position position : tradingRecord.getPositions()) {
            if (position.getExit() == null) {
                continue;
            }
            int exitIndex = position.getExit().getIndex();
            if (exitIndex == index || includeOpenPositionMarks && exitIndex > analysisEndIndex
                    && analysisEndIndex == index && position.getEntry().getIndex() <= index) {
                return true;
            }
        }
        Position current = tradingRecord.getCurrentPosition();
        return includeOpenPositionMarks && current != null && current.isOpened() && analysisEndIndex == index
                && current.getEntry().getIndex() <= index;
    }

    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }

    @Override
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        return Optional.of(returnRepresentation);
    }

    private Num toRepresentation(Num omegaRatio) {
        if (omegaRatio.isNaN()) {
            return NaN.NaN;
        }
        return returnRepresentation.toRepresentationFromRateOfReturn(omegaRatio);
    }

    private static ValidatedSettings validateSettings(ReturnRepresentation returnRepresentation, double threshold,
            EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling) {
        ReturnRepresentation validatedReturnRepresentation = Objects.requireNonNull(returnRepresentation,
                "returnRepresentation must not be null");
        EquityCurveMode validatedEquityCurveMode = Objects.requireNonNull(equityCurveMode, "equityCurveMode");
        OpenPositionHandling validatedOpenPositionHandling = Objects.requireNonNull(openPositionHandling,
                "openPositionHandling");
        if (!Double.isFinite(threshold)) {
            throw new IllegalArgumentException("threshold must be finite");
        }
        return new ValidatedSettings(validatedReturnRepresentation, threshold, validatedEquityCurveMode,
                validatedOpenPositionHandling);
    }

    private record ValidatedSettings(ReturnRepresentation returnRepresentation, double threshold,
            EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling) {
    }
}
