/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.List;

import org.ta4j.core.num.Num;

/**
 * 拒绝那种第三波严格短于第 1 波和第 5 波的推动浪。
 */
final class Wave3NotShortestRule implements RelationshipRule {

    @Override
    public String id() {
        return "wave3-not-shortest";
    }

    @Override
    public RuleEvidence evaluate(final TopologyCandidate candidate) {
        if (candidate.grammar() != TopologyGrammar.MOTIVE_5 && candidate.grammar() != TopologyGrammar.CYCLE_5_3) {
            return RuleEvidence.notApplicable(id(), "wave 3 length comparison applies only to five-wave grammars");
        }
        if (candidate.pivots().size() < TopologyGrammar.MOTIVE_5.requiredPivots()) {
            return RuleEvidence.pending(id(), List.of(),
                    "wave 3 length comparison awaits the complete five-wave candidate");
        }

        // 在 Num 域中比较数值时；基于原生的溢出机制，不得将不同的分支合并为不确定的排序。
        final Num wave1Magnitude = magnitude(candidate.legSize(0));
        final Num wave3Magnitude = magnitude(candidate.legSize(2));
        final Num wave5Magnitude = magnitude(candidate.legSize(4));
        if (!Num.isFinite(wave1Magnitude) || !Num.isFinite(wave3Magnitude) || !Num.isFinite(wave5Magnitude)) {
            return RuleEvidence.unavailable(id(), "wave 3 length comparison requires finite leg magnitudes");
        }
        if (wave3Magnitude.isLessThan(wave1Magnitude) && wave3Magnitude.isLessThan(wave5Magnitude)) {
            return RuleEvidence.fail(id(), observations(wave1Magnitude, wave3Magnitude, wave5Magnitude),
                    "wave 3 is strictly the shortest motive wave");
        }
        return RuleEvidence.pass(id(), observations(wave1Magnitude, wave3Magnitude, wave5Magnitude),
                "wave 3 is not strictly the shortest motive wave");
    }

    private static List<String> observations(final Num wave1Magnitude, final Num wave3Magnitude,
            final Num wave5Magnitude) {
        return List.of("wave 1 magnitude=" + wave1Magnitude, "wave 3 magnitude=" + wave3Magnitude,
                "wave 5 magnitude=" + wave5Magnitude);
    }

    private static Num magnitude(final Num leg) {
        return leg.isNegative() ? leg.negate() : leg;
    }

}
