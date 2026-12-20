/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.zigzag;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;

/**
 * ZigZag 开盘价-最高价指标。
 * <p>
 * 该指标在确认新的 ZigZag 波段高点时返回
 * {@code true}。当价格在上涨趋势中达到新高后，价格至少下跌到反转阈值以下时，才认为达到了波段高点的确认。
 * <p>
 * 该指标适用于：
 * <ul>
 * <li>实时检测新的波段高点被确认的情况。</li>
 * <li>创建在波段高点确认时触发的规则</li>
 * <li>识别潜在的阻力水平</li>
 * </ul>
 * <p>
 * 该指标在除确认波段高点出现的那根 K 线之外的所有 K 线中返回 {@code false} 值。使用
 * {@link RecentZigZagSwingHighIndicator} 可以获取任何 K 线中最近一次波段高点的价格数值。
 *
 * @see ZigZagStateIndicator
 * @see ZigZagPivotLowIndicator
 * @see RecentZigZagSwingHighIndicator
 * @since 0.20
 */
public class ZigZagPivotHighIndicator extends CachedIndicator<Boolean> {

    private final ZigZagStateIndicator stateIndicator;

    /**
     * 用于构建 ZigZagPivotHighIndicator。
     *
     * @param stateIndicator 追踪 ZigZag 模式状态的 ZigZagStateIndicator
     */
    public ZigZagPivotHighIndicator(ZigZagStateIndicator stateIndicator) {
        this(validatedConfig(stateIndicator));
    }

    private ZigZagPivotHighIndicator(Config config) {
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

        // 如果 lastHighIndex 在这个交易日发生变动，那么新的波段高点将得到确认。
        return curr.getLastHighIndex() != prev.getLastHighIndex();
    }

    /**
     * 返回截至给定索引时，最近一次确认的上涨高点的索引。
     *
     * @param index 待评估的 K 线索引
     * @return 最近一次已确认的高点指数，如果没有确认过高点，则使用 {@code -1}
     */
    public int getLatestSwingHighIndex(int index) {
        return stateIndicator.getValue(index).getLastHighIndex();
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
