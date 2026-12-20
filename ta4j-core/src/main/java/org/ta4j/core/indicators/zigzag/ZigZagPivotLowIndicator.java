/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.zigzag;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;

/**
 * ZigZag 支撑位低位指标。
 * <p>
 * 该指标在出现新的一波 ZigZag 低点的 K 线处返回
 * {@code true}。当价格在下跌趋势中达到新低后，至少向上反转到反转阈值以上时，即确认了一次低点。
 * <p>
 * 该指标适用于：
 * <ul>
 * <li>实时检测新的波段低点是否得到确认</li>
 * <li>创建在波段低点确认时触发的规则；</li>
 * <li>识别潜在的支撑水平</li>
 * </ul>
 * <p>
 * 该指标在除确认了下跌趋势低点所在的那根 K 线图之外，其他所有 K 线图中都会返回 {@code false}。使用
 * {@link RecentZigZagSwingLowIndicator} 可以获取任意 K 线图中最近一次下跌趋势低点的价格数值。
 *
 * @see ZigZagStateIndicator
 * @see ZigZagPivotHighIndicator
 * @see RecentZigZagSwingLowIndicator
 * @since 0.20
 */
public class ZigZagPivotLowIndicator extends CachedIndicator<Boolean> {

    private final ZigZagStateIndicator stateIndicator;

    /**
     * 用于构建 ZigZagPivotLowIndicator。
     *
     * @param stateIndicator 追踪 ZigZag 模式状态的 ZigZagStateIndicator
     */
    public ZigZagPivotLowIndicator(ZigZagStateIndicator stateIndicator) {
        this(validatedConfig(stateIndicator));
    }

    private ZigZagPivotLowIndicator(Config config) {
        super(config.stateIndicator());
        this.stateIndicator = config.stateIndicator();
    }

    @Override
    protected Boolean calculate(int index) {
        final BarSeries series = getBarSeries();
        final int beginIndex = series.getBeginIndex();
        if (index <= beginIndex) {
            return Boolean.FALSE;
        }

        ZigZagState prev = stateIndicator.getValue(index - 1);
        ZigZagState curr = stateIndicator.getValue(index);

        return curr.getLastLowIndex() != prev.getLastLowIndex();
    }

    /**
     * 返回截至给定索引时，最近一次确认的下跌低点的索引。
     *
     * @param index 待评估的 K 线索引
     * @return 最近一次确认的波段低点的指数，如果没有确认波段低点，则使用 {@code -1}
     */
    public int getLatestSwingLowIndex(int index) {
        return stateIndicator.getValue(index).getLastLowIndex();
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }

    private static Config validatedConfig(ZigZagStateIndicator stateIndicator) {
        return new Config(Objects.requireNonNull(stateIndicator, "stateIndicator").copy());
    }

    private record Config(ZigZagStateIndicator stateIndicator) {
    }
}
