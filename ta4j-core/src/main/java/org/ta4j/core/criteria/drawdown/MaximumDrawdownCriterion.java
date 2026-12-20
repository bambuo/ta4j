/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.drawdown;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.AnalysisContext;
import org.ta4j.core.analysis.AnalysisWindow;
import org.ta4j.core.analysis.CashFlow;
import org.ta4j.core.analysis.EquityCurveMode;
import org.ta4j.core.analysis.OpenPositionHandling;
import org.ta4j.core.criteria.AbstractEquityCurveSettingsCriterion;
import org.ta4j.core.num.Num;

/**
 * 最大回撤分析指标，以小数形式返回
 *
 * <p>
 * 最大回撤衡量的是最大损失。其值可以在[0,1]的范围内，例如，最大回撤为 {@code +1}（= +100%）意味着全部损失，而最大回撤为
 * {@code 0}（= 0%）则意味着没有损失。
 *
 * <p>
 * <b>未平仓头寸：</b> 使用 {@link EquityCurveMode#MARK_TO_MARKET}
 * 时，{@link OpenPositionHandling}
 * 设置决定了未平仓头寸对亏损的贡献程度。{@link EquityCurveMode#REALIZED} 会忽略未平仓头寸，无论要求如何处理。
 *
 * <pre>{@code
 * MaximumDrawdownCriterion markToMarket = new MaximumDrawdownCriterion(EquityCurveMode.MARK_TO_MARKET,
 *         OpenPositionHandling.MARK_TO_MARKET);
 * MaximumDrawdownCriterion ignoreOpen = new MaximumDrawdownCriterion(EquityCurveMode.MARK_TO_MARKET,
 *         OpenPositionHandling.IGNORE);
 * }</pre>
 *
 * @see <a href=
 *      "http://en.wikipedia.org/wiki/Drawdown_%28economics%29">https://en.wikipedia.org/wiki/Drawdown_(economics)</a>
 */
public class MaximumDrawdownCriterion extends AbstractEquityCurveSettingsCriterion {

    /**
     * 默认使用 {@link EquityCurveMode#MARK_TO_MARKET} 作为构建器。
     */
    public MaximumDrawdownCriterion() {
        super();
    }

    /**
     * 使用特定股票曲线计算模式的构造方法。
     *
     * @param equityCurveMode 用于绘制回撤的权益曲线模式
     * @since 0.22.2
     */
    public MaximumDrawdownCriterion(EquityCurveMode equityCurveMode) {
        super(equityCurveMode);
    }

    /**
     * 构造方法使用提供的开仓处理方式。
     *
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public MaximumDrawdownCriterion(OpenPositionHandling openPositionHandling) {
        super(openPositionHandling);
    }

    /**
     * 构造方法使用特定的权益曲线和持仓处理。
     *
     * @param equityCurveMode      用于绘制回撤的权益曲线模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public MaximumDrawdownCriterion(EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling) {
        super(equityCurveMode, openPositionHandling);
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        if (position == null || position.getEntry() == null || position.isOpened()) {
            return series.numFactory().zero();
        }
        return calculate(series, new BaseTradingRecord(position));
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        CashFlow cashFlow = new CashFlow(series, tradingRecord, equityCurveMode, openPositionHandling);
        return Drawdown.amount(series, tradingRecord, cashFlow);
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord, AnalysisWindow window,
            AnalysisContext context) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(tradingRecord, "tradingRecord");
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(context, "context");
        if (series.isEmpty()) {
            return calculate(series, tradingRecord);
        }

        AtomicReference<TradingRecord> projectedRecordRef = new AtomicReference<>();
        AnalysisCriterion projectionCapture = new AnalysisCriterion() {
            @Override
            public Num calculate(BarSeries capturedSeries, Position position) {
                return capturedSeries.numFactory().zero();
            }

            @Override
            public Num calculate(BarSeries capturedSeries, TradingRecord projectedRecord) {
                projectedRecordRef.set(projectedRecord);
                return capturedSeries.numFactory().zero();
            }

            @Override
            public boolean betterThan(Num criterionValue1, Num criterionValue2) {
                return false;
            }
        };
        projectionCapture.calculate(series, tradingRecord, window, context);

        TradingRecord projectedRecord = Objects.requireNonNull(projectedRecordRef.get(), "projectedRecord");
        int windowStartIndex = projectedRecord.getStartIndex(series);
        int windowEndIndex = projectedRecord.getEndIndex(series);
        CashFlow cashFlow = new CashFlow(series, projectedRecord, windowStartIndex, windowEndIndex, equityCurveMode,
                openPositionHandling);
        return Drawdown.amount(series, projectedRecord, cashFlow);
    }

    /**
     * 分析指标值越低越好。
     */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isLessThan(criterionValue2);
    }

}
