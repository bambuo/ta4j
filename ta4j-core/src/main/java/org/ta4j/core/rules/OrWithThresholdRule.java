/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;

/**
 * 两个 {@link Rule rules} 的 OR 组合。
 *
 * <p>
 * 当至少有一条规则得到满足时，结果为“Satisfied”
 *
 * <p>
 * <b>警告：</b> 如果满足第一条规则，则不会测试第二条规则。
 *
 * @since 0.22.2
 */
public class OrWithThresholdRule extends AbstractRule {

    private final Rule rule1;
    private final Rule rule2;

    /**
     * 满足规则所需的 K 线数量。当前索引已包含在内。
     */
    private final int threshold;

    /** 支持系列，或者 {@code null}，当没有规则能够揭示这一点时。 */
    private final BarSeries series;

    /**
     * 构造方法。
     *
     * @param rule1     一个交易规则
     * @param rule2     另一条交易规则
     * @param threshold 至少一条规则必须成立的 K 线数量，包含当前索引
     */
    public OrWithThresholdRule(Rule rule1, Rule rule2, int threshold) {
        this(validatedConfig(rule1, rule2, threshold));
    }

    private OrWithThresholdRule(Config config) {
        this.rule1 = config.rule1();
        this.rule2 = config.rule2();
        this.threshold = config.threshold();
        this.series = RuleCopies.findBarSeries(rule1).or(() -> RuleCopies.findBarSeries(rule2)).orElse(null);
        setName(createCompositeName(getClass().getSimpleName(), rule1, rule2));
    }

    private static Config validatedConfig(Rule rule1, Rule rule2, int threshold) {
        if (threshold < 1) {
            throw new IllegalArgumentException("Threshold must be at least 1");
        }
        return new Config(Objects.requireNonNull(rule1, "rule1 cannot be null"),
                Objects.requireNonNull(rule2, "rule2 cannot be null"), threshold);
    }

    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        int beginIndex = series == null ? 0 : series.getBeginIndex();
        int windowStart = index - this.threshold + 1;
        if (windowStart < beginIndex) {
            if (isTraceEnabled()) {
                traceIsSatisfied(index, false, traceContext("threshold", threshold, "windowStart",
                        Math.max(beginIndex, windowStart), "windowEnd", index, "reason", "insufficientBars"));
            }
            return false;
        }

        boolean isFirstSatisfied = false;
        boolean isSecondSatisfied = false;
        for (int i = windowStart; i <= index; i++) {
            if (!isFirstSatisfied) {
                isFirstSatisfied = evaluateChildRule(rule1, "rule1", i, tradingRecord);
            }
            if (!isSecondSatisfied) {
                isSecondSatisfied = evaluateChildRule(rule2, "rule2", i, tradingRecord);
            }

            if (isFirstSatisfied || isSecondSatisfied) {
                break;
            }
        }
        final boolean satisfied = isFirstSatisfied || isSecondSatisfied;
        if (isTraceEnabled()) {
            traceIsSatisfied(index, satisfied,
                    traceContext("threshold", threshold, "windowStart", windowStart, "windowEnd", index, "rule1",
                            isFirstSatisfied, "rule2", isSecondSatisfied, "reason",
                            satisfied ? null : "allRulesFalse"));
        }
        return satisfied;
    }

    /** @return 第一条规则 */
    public Rule getRule1() {
        return RuleCopies.copy(rule1);
    }

    /** @return 第二条规则 */
    public Rule getRule2() {
        return RuleCopies.copy(rule2);
    }

    private record Config(Rule rule1, Rule rule2, int threshold) {
    }
}
