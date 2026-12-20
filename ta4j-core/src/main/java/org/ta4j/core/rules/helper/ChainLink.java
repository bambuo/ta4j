/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules.helper;

import java.util.Objects;

import org.ta4j.core.Rule;
import org.ta4j.core.rules.RuleCopies;

/**
 * {@code ChainLink} 是 {@link org.ta4j.core.rules.ChainRule ChainRule} 的一部分。每个
 * Chainlink 都包含 {@link Rule} 和 {@code threshold}。 ChainLinks 在交易中被评估，它们被添加到
 * ChainRule 中，并且规则必须在指定的“K 线数量（=阈值）”内得到满足。
 */
public class ChainLink {

    /** {@link Rule}，必须在阈值范围内得到满足。 */
    private Rule rule;

    /**
     * 满足规则所需的 K 线数量。当前索引已包含在内。
     */
    private int threshold = 0;

    private transient int ruleVersion;

    /**
     * 阈值表示前一条规则成立后，指定规则必须在多少根 K 线内成立。
     *
     * @param rule      必须满足 {@link Rule} 阈值要求。
     * @param threshold 满足规则的 K 线数量。当前索引包括在内。
     */
    public ChainLink(Rule rule, int threshold) {
        setRule(rule);
        this.threshold = threshold;
    }

    /**
     * @return {@link #rule}
     */
    public Rule getRule() {
        return RuleCopies.copy(rule);
    }

    /**
     * @param rule {@link #rule}
     */
    public void setRule(Rule rule) {
        this.rule = Objects.requireNonNull(rule, "rule cannot be null");
        this.ruleVersion++;
    }

    /**
     * {@link #setRule(Rule)} 计数代表调用次数，因此从 {@link #getRule()} 获得的副本持有者可以知道该副本何时已过时。
     *
     * @return 当规则被替换时发生变化的值
     * @since 0.30.2
     */
    public int getRuleVersion() {
        return ruleVersion;
    }

    /**
     * @return {@link #threshold}
     */
    public int getThreshold() {
        return threshold;
    }

    /**
     * @param threshold {@link #threshold}
     */
    public void setThreshold(int threshold) {
        this.threshold = threshold;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o)
            return true;
        if (!(o instanceof ChainLink))
            return false;
        ChainLink chainLink = (ChainLink) o;
        return getThreshold() == chainLink.getThreshold() && Objects.equals(rule, chainLink.rule);
    }

    @Override
    public int hashCode() {
        return Objects.hash(rule, getThreshold());
    }

    @Override
    public String toString() {
        return "ChainLink{" + "rule=" + rule + ", threshold=" + threshold + '}';
    }
}
