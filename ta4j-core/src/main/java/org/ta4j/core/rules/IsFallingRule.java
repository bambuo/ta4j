/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 当 {@link Indicator indicator} 的值在 {@code barCount} 内下降时感到满意。
 *
 * <p>
 * 此规则未使用 {@code tradingRecord}。
 */
public class IsFallingRule extends AbstractRule {

    /** 实际指标 */
    private final Indicator<Num> ref;

    /** barCount */
    private final int barCount;

    /** 下降过程中所需的最小强度 */
    private final double minStrength;
    private final transient TrendStrengthIndicator trend;

    /**
     * 构造方法。
     *
     * @param ref      指标
     * @param barCount 计算周期
     */
    public IsFallingRule(Indicator<Num> ref, int barCount) {
        this(ref, barCount, 1.0);
    }

    /**
     * 构造方法。
     *
     * @param ref         指标
     * @param barCount    计算周期
     * @param minStrenght 最小所需下跌强度（介于'0'和'1'之间，例如'1'表示严格下跌）
     */
    public IsFallingRule(Indicator<Num> ref, int barCount, double minStrenght) {
        this.ref = ref;
        this.barCount = barCount;
        this.minStrength = minStrenght >= 1 ? 0.99 : minStrenght;
        this.trend = ref == null || ref.getBarSeries() == null ? null
                : new TrendStrengthIndicator(ref, barCount, false);
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        var series = ref.getBarSeries();
        int beginIndex = Math.max(0, series == null ? 0 : series.getBeginIndex());
        int start = Math.max(beginIndex, index - barCount + 1);
        int count;
        if (trend != null && barCount > 1 && start > beginIndex) {
            count = trend.count(index);
        } else {
            count = 0;
            for (int i = start; i <= index; i++) {
                if (ref.getValue(i).isLessThan(ref.getValue(Math.max(beginIndex, i - 1)))) {
                    count += 1;
                }
            }
        }

        double ratio = count / (double) barCount;

        final boolean satisfied = ratio >= minStrength;
        if (isTraceEnabled()) {
            traceIsSatisfied(index, satisfied,
                    traceContext("currentValue", ref.getValue(index), "previousValue",
                            ref.getValue(Math.max(beginIndex, index - 1)), "fallingCount", count, "barCount", barCount,
                            "ratio", ratio, "minStrength", minStrength, "windowStart", start, "windowEnd", index,
                            "reason", satisfied ? "fallingStrengthMet" : "fallingStrengthTooWeak"));
        }
        return satisfied;
    }
}
