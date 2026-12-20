/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules.elliott;

import java.util.List;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.elliott.ElliottPhase;
import org.ta4j.core.indicators.elliott.ElliottScenario;
import org.ta4j.core.indicators.elliott.ElliottScenarioSet;
import org.ta4j.core.indicators.elliott.ScenarioType;
import org.ta4j.core.rules.AbstractRule;

/**
 * 检查基础场景是否为允许范围内的冲动阶段。
 *
 * @since 0.22.2
 */
public class ElliottImpulsePhaseRule extends AbstractRule {

    private final Indicator<ElliottScenarioSet> scenarioIndicator;
    private final Set<ElliottPhase> allowedPhases;

    /**
     * 创建一个规则，以匹配所提供的阶段中的冲动场景。
     *
     * @param scenarioIndicator 提供情景集合的指标
     * @param phases            可接受的脉冲阶段
     * @since 0.22.2
     */
    public ElliottImpulsePhaseRule(final Indicator<ElliottScenarioSet> scenarioIndicator,
            final ElliottPhase... phases) {
        this(validatedConfig(scenarioIndicator, phases));
    }

    private ElliottImpulsePhaseRule(final Config config) {
        this.scenarioIndicator = config.scenarioIndicator();
        this.allowedPhases = config.allowedPhases();
    }

    private static Config validatedConfig(final Indicator<ElliottScenarioSet> scenarioIndicator,
            final ElliottPhase... phases) {
        Indicator<ElliottScenarioSet> validatedScenarioIndicator = Objects.requireNonNull(scenarioIndicator,
                "scenarioIndicator");
        if (phases == null || phases.length == 0) {
            throw new IllegalArgumentException("phases must not be empty");
        }
        return new Config(validatedScenarioIndicator, EnumSet.copyOf(List.of(phases)));
    }

    @Override
    public boolean isSatisfied(final int index, final TradingRecord tradingRecord) {
        ElliottScenario base = ElliottScenarioRuleSupport.baseScenario(scenarioIndicator, index);
        boolean satisfied = base != null && base.type() == ScenarioType.IMPULSE
                && allowedPhases.contains(base.currentPhase());
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    private record Config(Indicator<ElliottScenarioSet> scenarioIndicator, Set<ElliottPhase> allowedPhases) {
    }
}
