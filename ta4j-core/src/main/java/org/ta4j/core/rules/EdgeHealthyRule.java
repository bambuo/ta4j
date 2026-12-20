/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.num.Num;

/**
 * 在允许进入之前，需要有一个边缘指标保持在设定的阈值以上。
 *
 * <p>
 * 该规则可以强制执行最低收益水平以及可选的最低收益斜率，这使得它适用于根据绝对质量以及该质量是否仍在改善或至少不会过快恶化来触发交易信号。
 * </p>
 *
 * @since 0.22.7
 */
public class EdgeHealthyRule extends AbstractRule {

    private final Indicator<Num> edgeIndicator;
    private final Indicator<Num> minimumEdgeIndicator;
    private final Indicator<Num> edgeSlopeIndicator;
    private final Indicator<Num> minimumSlopeIndicator;

    /**
     * 创建一个仅基于阈值的边缘规则。
     *
     * @param edgeIndicator 用于评估的边界指标。
     * @param minimumEdge   最小可接受收益值
     * @since 0.22.7
     */
    public EdgeHealthyRule(Indicator<Num> edgeIndicator, Number minimumEdge) {
        this(edgeIndicator,
                new ConstantIndicator<>(Objects.requireNonNull(edgeIndicator, "edgeIndicator").getBarSeries(),
                        edgeIndicator.getBarSeries().numFactory().numOf(minimumEdge)),
                null, null);
    }

    /**
     * 包含可选的斜率过滤功能的边缘规则。
     *
     * @param edgeIndicator         用于评估的边界指标。
     * @param minimumEdgeIndicator  提供最小可接受利润的指标
     * @param edgeSlopeIndicator    可选的边缘斜率指标
     * @param minimumSlopeIndicator 可选的最小可接受斜率；如果省略了此参数且提供了斜率指标，则默认值为零。
     * @since 0.22.7
     */
    public EdgeHealthyRule(Indicator<Num> edgeIndicator, Indicator<Num> minimumEdgeIndicator,
            Indicator<Num> edgeSlopeIndicator, Indicator<Num> minimumSlopeIndicator) {
        this.edgeIndicator = Objects.requireNonNull(edgeIndicator, "edgeIndicator");
        this.minimumEdgeIndicator = Objects.requireNonNull(minimumEdgeIndicator, "minimumEdgeIndicator");
        this.edgeSlopeIndicator = edgeSlopeIndicator;
        this.minimumSlopeIndicator = minimumSlopeIndicator;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.7
     */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        Num edge = edgeIndicator.getValue(index);
        Num minimumEdge = minimumEdgeIndicator.getValue(index);
        if (Num.isNaNOrNull(edge) || Num.isNaNOrNull(minimumEdge) || edge.isLessThan(minimumEdge)) {
            traceIsSatisfied(index, false);
            return false;
        }
        if (edgeSlopeIndicator != null) {
            Num slope = edgeSlopeIndicator.getValue(index);
            if (Num.isNaNOrNull(slope)) {
                traceIsSatisfied(index, false);
                return false;
            }
            Num minimumSlope = minimumSlopeIndicator == null ? slope.getNumFactory().zero()
                    : minimumSlopeIndicator.getValue(index);
            if (Num.isNaNOrNull(minimumSlope) || slope.isLessThan(minimumSlope)) {
                traceIsSatisfied(index, false);
                return false;
            }
        }
        traceIsSatisfied(index, true);
        return true;
    }

    /**
     * @return 边缘指标
     * @since 0.22.7
     */
    public Indicator<Num> getEdgeIndicator() {
        return edgeIndicator;
    }

    /**
     * @return 最小可接受的边缘指标。
     * @since 0.22.7
     */
    public Indicator<Num> getMinimumEdgeIndicator() {
        return minimumEdgeIndicator;
    }

    /**
     * @return 可选的收益斜率指标
     * @since 0.22.7
     */
    public Indicator<Num> getEdgeSlopeIndicator() {
        return edgeSlopeIndicator;
    }

    /**
     * @return 可选的最小斜率指标
     * @since 0.22.7
     */
    public Indicator<Num> getMinimumSlopeIndicator() {
        return minimumSlopeIndicator;
    }
}
