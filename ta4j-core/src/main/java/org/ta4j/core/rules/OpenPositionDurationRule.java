/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.num.Num;

/**
 * 一条规则，用于检查当前持仓是否至少已持有相同数量的 K 线。
 *
 * <p>
 * 此规则使用 {@code tradingRecord}。
 *
 * @since 0.22.2
 */
public class OpenPositionDurationRule extends AbstractRule {

    private final Indicator<Num> minBarsIndicator;

    /**
     * 构造方法。
     *
     * @param minBarsIndicator 提供最少条数的 K 线的指标
     */
    public OpenPositionDurationRule(final Indicator<Num> minBarsIndicator) {
        this.minBarsIndicator = Objects.requireNonNull(minBarsIndicator, "minBarsIndicator");
    }

    /**
     * 构造方法。
     *
     * @param indicator 提供 K 线序列上下文的指标
     * @param minBars   持有持仓所需的 K 线最小数量
     */
    public OpenPositionDurationRule(final Indicator<?> indicator, final Number minBars) {
        this(new ConstantIndicator<>(indicator.getBarSeries(), indicator.getBarSeries().numFactory().numOf(minBars)));
    }

    /** 此规则使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(final int index, final TradingRecord tradingRecord) {
        if (tradingRecord == null || tradingRecord.isClosed()) {
            traceIsSatisfied(index, false);
            return false;
        }
        Position position = tradingRecord.getCurrentPosition();
        Trade entry = position == null ? null : position.getEntry();
        if (entry == null) {
            traceIsSatisfied(index, false);
            return false;
        }
        int barsOpen = index - entry.getIndex();
        if (barsOpen <= 0) {
            traceIsSatisfied(index, false);
            return false;
        }
        Num minBars = minBarsIndicator.getValue(index);
        if (Num.isNaNOrNull(minBars)) {
            traceIsSatisfied(index, false);
            return false;
        }
        Num barsOpenNum = minBars.getNumFactory().numOf(barsOpen);
        boolean satisfied = barsOpenNum.isGreaterThanOrEqual(minBars);
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }
}
