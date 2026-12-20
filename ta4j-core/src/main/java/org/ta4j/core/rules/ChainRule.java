/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.LinkedList;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.rules.helper.ChainLink;

/**
 * A {@code ChainRule} 有一个初始规则，在评估 {@link ChainLink chain
 * links}的列表之前必须满足该规则。如果初始规则得到满足，那么 {@link ChainRule#rulesInChain chain
 * links}中的每个规则都必须在指定的“条数（=阈值）”内得到满足。
 */
public class ChainRule extends AbstractRule {

    private final Rule initialRule;
    private final LinkedList<ChainLink> rulesInChain = new LinkedList<>();
    /**
     * 链接规则副本，仅在链接的规则被替换时更新。 {@link ChainLink#getRule()}
     * 在每次调用时都会返回一个新的副本，因此每次评估时读取它都会通过序列化为每根 K 线和阈值步骤重新构建每个链接规则，并会丢弃状态存储链接规则的状态。
     */
    private transient Rule[] linkRules;
    private transient int[] linkRuleVersions;

    /** 用于解析实时开始索引的辅助序列，或称为 {@code null}。 */
    private final BarSeries series;

    /**
     * @param initialRule 在评估 {@link ChainLink} 之前，必须满足的第一条规则是：
     * @param chainLinks  在初始规则之后，必须满足 {@link ChainLink} 条件，且需符合其阈值。
     */
    public ChainRule(Rule initialRule, ChainLink... chainLinks) {
        this.initialRule = Objects.requireNonNull(initialRule, "initialRule cannot be null");
        Objects.requireNonNull(chainLinks, "chainLinks cannot be null");
        for (ChainLink chainLink : chainLinks) {
            this.rulesInChain.add(Objects.requireNonNull(chainLink, "chainLink cannot be null"));
        }
        this.series = findBarSeries(initialRule, rulesInChain.stream().map(ChainLink::getRule).toArray(Rule[]::new));
    }

    private Rule linkRule(final ChainLink link, final int linkIndex) {
        if (linkRules == null) {
            // 此外，在 Java 反序列化后还会重新生成副本。
            linkRules = new Rule[rulesInChain.size()];
            linkRuleVersions = new int[rulesInChain.size()];
        }
        final int version = link.getRuleVersion();
        if (linkRules[linkIndex] == null || linkRuleVersions[linkIndex] != version) {
            linkRules[linkIndex] = link.getRule();
            linkRuleVersions[linkIndex] = version;
        }
        return linkRules[linkIndex];
    }

    private static BarSeries findBarSeries(Rule initialRule, Rule[] linkRules) {
        return RuleCopies.findBarSeries(initialRule)
                .or(() -> java.util.Arrays.stream(linkRules)
                        .map(RuleCopies::findBarSeries)
                        .flatMap(Optional::stream)
                        .findFirst())
                .orElse(null);
    }

    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        // 在评估时解析保留的起始索引：在滚动序列中，由于条目的移除，构造时设定的值会失效，表现为 K 线。索引则保持不变。
        final int beginIndex = series == null ? 0 : series.getBeginIndex();
        int lastRuleWasSatisfiedAfterBars = 0;
        int startIndex = index;

        if (!evaluateChildRule(initialRule, "initialRule", index, tradingRecord)) {
            if (isTraceEnabled()) {
                traceIsSatisfied(index, false, traceContext("initialRule", false));
            }
            return false;
        }

        int linkIndex = 0;
        for (ChainLink link : rulesInChain) {
            boolean satisfiedWithinThreshold = false;
            startIndex = startIndex - lastRuleWasSatisfiedAfterBars;
            lastRuleWasSatisfiedAfterBars = 0;

            for (int i = 0; i <= link.getThreshold(); i++) {
                int resultingIndex = startIndex - i;
                if (resultingIndex < beginIndex) {
                    break;
                }

                satisfiedWithinThreshold = evaluateChildRule(linkRule(link, linkIndex), "chainRule" + linkIndex,
                        resultingIndex, tradingRecord);

                if (satisfiedWithinThreshold) {
                    break;
                }

                lastRuleWasSatisfiedAfterBars++;
            }

            if (!satisfiedWithinThreshold) {
                if (isTraceEnabled()) {
                    traceIsSatisfied(index, false, traceContext("initialRule", true, "failedChainRule", linkIndex,
                            "threshold", link.getThreshold()));
                }
                return false;
            }
            linkIndex++;
        }

        if (isTraceEnabled()) {
            traceIsSatisfied(index, true, traceContext("initialRule", true, "chainRules", rulesInChain.size()));
        }
        return true;
    }
}
