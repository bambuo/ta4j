/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules.elliott;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.elliott.ElliottPhase;
import org.ta4j.core.indicators.elliott.ElliottScenario;
import org.ta4j.core.indicators.elliott.ElliottScenarioSet;
import org.ta4j.core.indicators.elliott.ElliottSwing;
import org.ta4j.core.rules.AbstractRule;

/**
 * 检查第 2/4 轮交替检查的最小持续时间比例是否满足要求。
 *
 * @since 0.22.2
 */
public class ElliottScenarioAlternationRule extends AbstractRule {

    private final Indicator<ElliottScenarioSet> scenarioIndicator;
    private final double minAlternationRatio;

    /**
     * 创建一种替代规则。
     *
     * @param scenarioIndicator   提供情景集合的指标
     * @param minAlternationRatio 最短持续时间比（>= 1.0）
     * @since 0.22.2
     */
    public ElliottScenarioAlternationRule(final Indicator<ElliottScenarioSet> scenarioIndicator,
            final double minAlternationRatio) {
        this(validatedConfig(scenarioIndicator, minAlternationRatio));
    }

    private ElliottScenarioAlternationRule(final Config config) {
        this.scenarioIndicator = config.scenarioIndicator();
        this.minAlternationRatio = config.minAlternationRatio();
    }

    private static Config validatedConfig(final Indicator<ElliottScenarioSet> scenarioIndicator,
            final double minAlternationRatio) {
        Indicator<ElliottScenarioSet> validatedScenarioIndicator = Objects.requireNonNull(scenarioIndicator,
                "scenarioIndicator");
        if (minAlternationRatio < 1.0) {
            throw new IllegalArgumentException("minAlternationRatio must be >= 1.0");
        }
        return new Config(validatedScenarioIndicator, minAlternationRatio);
    }

    @Override
    public boolean isSatisfied(final int index, final TradingRecord tradingRecord) {
        ElliottScenario base = ElliottScenarioRuleSupport.baseScenario(scenarioIndicator, index);
        if (base == null) {
            traceIsSatisfied(index, false);
            return false;
        }
        List<ElliottSwing> swings = base.swings();
        if (swings == null || swings.size() < 4) {
            traceIsSatisfied(index, false);
            return false;
        }
        ElliottPhase phase = base.currentPhase();
        if (phase != null && !phase.isImpulse()) {
            traceIsSatisfied(index, false);
            return false;
        }
        ElliottSwing wave2 = swings.get(1);
        ElliottSwing wave4 = swings.get(3);
        int wave2Bars = wave2.length();
        int wave4Bars = wave4.length();
        if (wave2Bars <= 0 || wave4Bars <= 0) {
            traceIsSatisfied(index, false);
            return false;
        }
        double ratio = (double) wave4Bars / wave2Bars;
        if (Double.isNaN(ratio) || ratio <= 0.0) {
            traceIsSatisfied(index, false);
            return false;
        }
        double normalized = ratio >= 1.0 ? ratio : 1.0 / ratio;
        boolean satisfied = normalized >= minAlternationRatio;
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    private record Config(Indicator<ElliottScenarioSet> scenarioIndicator, double minAlternationRatio) {
    }
}
