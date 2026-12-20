/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.List;
import java.util.function.Function;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

/**
 * 工厂用于硬式经典关系规则。
 */
final class ClassicalRelationshipRules {

    private ClassicalRelationshipRules() {
    }

    static List<RelationshipRule> classicalRelationships() {
        return List.of(new Wave2OriginRule(), new Wave3NotShortestRule(), new Wave4NonOverlapRule());
    }

    /**
     * 完整的“经典-全模式”预设：三个硬性规则，加上基于所提供的指标构建的动量-软波-5 divergence 规则。
     *
     * @param momentum 研究系列中的动量指标
     * @return 所有四个经典规则的不变列表
     */
    static List<RelationshipRule> classicalRelationships(final Indicator<Num> momentum) {
        return List.of(new Wave2OriginRule(), new Wave3NotShortestRule(), new Wave4NonOverlapRule(),
                new Wave5MomentumDivergenceRule(momentum));
    }

    /**
     * 带有每系列动量绑定的“经典-全部”预设：通过提供的工厂方法，每个评估的系列都会生成一个指标，因此单个运行实例可以研究多个序列，而无需交叉读取其他系列的指标。
     *
     * @param momentumFactory 为一系列产品创建动量指标的工厂
     * @return 所有四个经典规则的不变列表
     */
    static List<RelationshipRule> classicalRelationships(final Function<BarSeries, Indicator<Num>> momentumFactory) {
        return List.of(new Wave2OriginRule(), new Wave3NotShortestRule(), new Wave4NonOverlapRule(),
                new Wave5MomentumDivergenceRule(momentumFactory));
    }
}
