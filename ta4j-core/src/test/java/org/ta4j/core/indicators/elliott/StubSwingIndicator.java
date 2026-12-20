/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.List;

import org.ta4j.core.BarSeries;

/**
 * 提供预配置的波段序列，用于艾略特波浪测试的功能性工具。
 *
 * <p>
 * 这个模板允许测试提供以 K 线位置为索引的特定波段序列，从而避免了构建复杂价格序列的需求，而复杂价格序列自然会产生所需的波动模式。
 */
public class StubSwingIndicator extends ElliottSwingIndicator {

    private final List<List<ElliottSwing>> swingsByIndex;

    /**
     * 根据指定的波段序列创建一个简略的波段指标。
     *
     * @param series        支撑 K 线序列
     * @param swingsByIndex 波段列表，每根 K 线索引一个
     */
    public StubSwingIndicator(final BarSeries series, final List<List<ElliottSwing>> swingsByIndex) {
        this(series, swingsByIndex, ElliottDegree.MINOR);
    }

    /**
     * 使用指定的波段序列和程度，创建一个短阳指标。
     *
     * @param series        支撑 K 线序列
     * @param swingsByIndex 波段列表，每根 K 线索引一个
     * @param degree        元数据应用于波动
     */
    public StubSwingIndicator(final BarSeries series, final List<List<ElliottSwing>> swingsByIndex,
            final ElliottDegree degree) {
        super(series, 1, degree);
        this.swingsByIndex = swingsByIndex;
    }

    @Override
    protected List<ElliottSwing> calculate(final int index) {
        if (index < swingsByIndex.size()) {
            return swingsByIndex.get(index);
        }
        return swingsByIndex.isEmpty() ? List.of() : swingsByIndex.get(swingsByIndex.size() - 1);
    }

    @Override
    ElliottSwingIndicator copy() {
        return new StubSwingIndicator(getBarSeries(), List.copyOf(swingsByIndex), getDegree());
    }
}
