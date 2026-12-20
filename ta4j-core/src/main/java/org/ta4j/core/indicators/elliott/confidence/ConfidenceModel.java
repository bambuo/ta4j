/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.confidence;

import java.util.List;

import org.ta4j.core.indicators.elliott.ElliottChannel;
import org.ta4j.core.indicators.elliott.ElliottPhase;
import org.ta4j.core.indicators.elliott.ElliottSwing;
import org.ta4j.core.indicators.elliott.ScenarioType;

/**
 * 为艾略特情景的评分选择一种置信度配置文件。
 *
 * <p>
 * 在您需要针对不同的情景类型、市场状况或策略环境采用不同的评分配置时，需要实现此接口。默认实现为
 * {@link ScenarioTypeConfidenceModel}。
 *
 * @since 0.22.2
 */
public interface ConfidenceModel {

    /**
     * 为某个场景分配适当的配置文件。
     *
     * @param swings       波段序列
     * @param phase        当前阶段
     * @param channel      艾略特通道（可选）
     * @param scenarioType 情景类型分类
     * @return 置信度分解
     * @since 0.22.2
     */
    ElliottConfidenceBreakdown score(List<ElliottSwing> swings, ElliottPhase phase, ElliottChannel channel,
            ScenarioType scenarioType);
}
