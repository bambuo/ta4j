/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.research;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.research.ParameterResearch.ParameterDomain;
import org.ta4j.core.research.ParameterResearch.ParameterSet;

class GridSearchEngineTest {

    @Test
    void gridSearchPreservesCohortLimit() {
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 0, 65536)));
        GridSearchEngine engine = new GridSearchEngine(specs);

        assertThat(engine.propose(SearchEngine.MAX_COHORT_SIZE + 1)).hasSize(SearchEngine.MAX_COHORT_SIZE);
    }

    @Test
    void gridSearchProposesSmallDisjointBatches() {
        // 在迭代顺序和批量处理方面实现独立性，无需为单个断言实现数万种参数集。
        List<DomainSpec> specs = List.of(DomainSpec.of(ParameterDomain.integer("a", 0, 7)));
        GridSearchEngine engine = new GridSearchEngine(specs);

        List<ParameterSet> first = engine.propose(4);
        List<ParameterSet> second = engine.propose(4);

        assertThat(first).hasSize(4);
        assertThat(second).hasSize(4);
        assertThat(first.stream().map(ParameterSet::stableId))
                .doesNotContainAnyElementsOf(second.stream().map(ParameterSet::stableId).toList());
    }
}
