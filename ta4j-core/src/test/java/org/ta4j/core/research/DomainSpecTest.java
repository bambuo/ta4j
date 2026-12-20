/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.research;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.ta4j.core.research.ParameterResearch.ParameterDomain;

class DomainSpecTest {

    @Test
    void decimalDomainAcceptsExactlyMaximumValueCount() {
        // 0..2147483646.5 step 1 声明了以下整数值：MAX_VALUE 个持仓：
        // 原始比率超过每个领域的限制，但按楼层计数的位置数量是合法的，不应被拒绝。
        DomainSpec spec = DomainSpec.of(ParameterDomain.decimal("a", 0, 2147483646.5, 1));

        assertThat(spec.cardinality()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    void projectIndexClampsExtremePositionsToTheNearestBoundary() {
        // Math.round(double)在 LongMAX_VALUE 处达到饱和；将那个长数值缩短为 int 类型后，在边界检查中会将低 32
        // 位截断为-1，并且会将异常坐标映射到最低的网格索引上，而不是最高的索引上。
        DomainSpec spec = DomainSpec.of(ParameterDomain.decimal("a", 0, 10, 1));

        assertThat(spec.projectIndex(1e20)).isEqualTo(10);
        assertThat(spec.projectIndex(-1e20)).isEqualTo(0);
        assertThat(spec.projectIndex(Double.NaN)).isEqualTo(0);
        assertThat(spec.projectIndex(5.4)).isEqualTo(5);
        assertThat(spec.projectIndex(5.6)).isEqualTo(6);
    }
}
