/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;

/**
 * 多个 {@link Rule rules} 的投票组合。
 *
 * <p>
 * 当至少满足所需数量的规则时感到满意。
 *
 * <p>
 * <b>警告：</b> 如果我们已经拥有足够的投票数，则提前终止。
 *
 * @since 0.19
 */
public class VoteRule extends AbstractRule {

    private final List<Rule> rules;
    private final int requiredVotes;

    /**
     * 具有所需投票数的构造方法
     *
     * @param requiredVotes 必须满足的最小规则数量。
     * @param rules         投票规则
     */
    public VoteRule(int requiredVotes, Rule... rules) {
        this(validatedConfig(requiredVotes, Arrays.asList(rules)));
    }

    /**
     * 具有所需投票数的构造方法
     *
     * @param requiredVotes 必须满足的最小规则数量。
     * @param rules         投票规则
     */
    public VoteRule(int requiredVotes, List<Rule> rules) {
        this(validatedConfig(requiredVotes, rules));
    }

    private VoteRule(Config config) {
        this.requiredVotes = config.requiredVotes();
        this.rules = config.rules();
    }

    private static Config validatedConfig(int requiredVotes, List<Rule> rules) {
        if (requiredVotes < 1) {
            throw new IllegalArgumentException("Required votes must be at least 1");
        }
        if (rules == null || rules.isEmpty()) {
            throw new IllegalArgumentException("At least one rule is required");
        }
        if (requiredVotes > rules.size()) {
            throw new IllegalArgumentException("Required votes cannot exceed number of rules");
        }

        for (Rule rule : rules) {
            Objects.requireNonNull(rule, "rule cannot be null");
        }
        return new Config(requiredVotes, List.copyOf(rules));
    }

    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        int count = 0;
        int evaluatedRules = 0;
        for (int i = 0; i < rules.size(); i++) {
            if (evaluateChildRule(rules.get(i), "rule" + i, index, tradingRecord)) {
                count++;
                // 如果我们已经拥有足够的投票数，则提前终止。
                if (count >= requiredVotes) {
                    evaluatedRules = i + 1;
                    break;
                }
            }
            evaluatedRules = i + 1;
        }

        final boolean satisfied = count >= requiredVotes;
        if (isTraceEnabled()) {
            traceIsSatisfied(index, satisfied,
                    traceContext("votes", count, "requiredVotes", requiredVotes, "evaluatedRules", evaluatedRules));
        }
        return satisfied;
    }

    /**
     * @return 规则列表
     */
    public List<Rule> getRules() {
        return List.copyOf(rules);
    }

    /**
     * @return 所需的投票数
     */
    public int getRequiredVotes() {
        return requiredVotes;
    }

    private record Config(int requiredVotes, List<Rule> rules) {
    }
}
