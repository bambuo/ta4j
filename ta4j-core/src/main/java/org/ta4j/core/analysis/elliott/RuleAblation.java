/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 构建一次只能注册一个规则的消融模式。
 *
 * <p>
 * 每个单一规则模式都拥有一个元素规则列表。驱动程序不会变异或共享由调用者拥有的可变列表，这使得规则在最终报告中能够明确分离。
 * </p>
 */
final class RuleAblation {

    private static final List<String> FROZEN_RULE_IDS = List.of("wave2-origin", "wave3-not-shortest",
            "wave4-nonoverlap", "wave5-divergence");

    private static final List<String> FROZEN_MODE_NAMES = List.of("topology-only", "+wave2-origin",
            "+wave3-not-shortest", "+wave4-nonoverlap", "+wave5-divergence", "classical-all");

    private RuleAblation() {
    }

    static List<Mode> modes() {
        return modes(ClassicalRelationshipRules.classicalRelationships(), "classical-all");
    }

    /**
     * 以协议顺序返回冻结的古典阶梯，不依赖于调用者提供的其他关系规则。
     *
     * @param suppliedRules 受冻结运行器约束的规则
     * @return 仅拓扑模式、单一规则模式以及经典模式
     */
    static List<Mode> frozenModes(final List<RelationshipRule> suppliedRules) {
        final List<RelationshipRule> supplied = List.copyOf(Objects.requireNonNull(suppliedRules, "suppliedRules"));
        final List<RelationshipRule> frozenRules = new ArrayList<>(4);
        for (final String ruleId : FROZEN_RULE_IDS) {
            final RelationshipRule rule = supplied.stream()
                    .filter(candidate -> ruleId.equals(candidate.id()))
                    .findFirst()
                    .orElseThrow(
                            () -> new IllegalArgumentException("frozen protocol requires relationship rule " + ruleId));
            frozenRules.add(rule);
        }
        return modes(frozenRules, "classical-all");
    }

    static List<String> frozenModeNames() {
        return FROZEN_MODE_NAMES;
    }

    static List<Mode> modes(final List<RelationshipRule> suppliedRules) {
        return modes(suppliedRules, "all-rules");
    }

    private static List<Mode> modes(final List<RelationshipRule> suppliedRules, final String allRulesModeName) {
        Objects.requireNonNull(suppliedRules, "suppliedRules");
        final List<RelationshipRule> rules = List.copyOf(suppliedRules);
        final List<Mode> modes = new ArrayList<>(rules.size() + 2);
        modes.add(new Mode("topology-only", List.of()));
        for (final RelationshipRule rule : rules) {
            Objects.requireNonNull(rule, "suppliedRules contains null");
            modes.add(new Mode("+" + rule.id(), List.of(rule)));
        }
        modes.add(new Mode(allRulesModeName, rules));
        return List.copyOf(modes);
    }

    /** 一种不可变消融模式及其相关规则。 */
    record Mode(String name, List<RelationshipRule> rules) {
        Mode {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("ablation mode name must not be blank");
            }
            rules = rules == null ? List.of() : List.copyOf(rules);
        }

        List<String> ruleIds() {
            return rules.stream().map(RelationshipRule::id).toList();
        }
    }
}
