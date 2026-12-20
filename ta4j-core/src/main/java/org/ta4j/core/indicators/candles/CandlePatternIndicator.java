/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;

/**
 * 缓存基础数据，用于 K 线图模式指标，其评估仅在之前的基线窗口可访问时才能确定。
 *
 * <p>
 * 模式指标将阈值评估的委托任务分配给 {@link CandleThresholdSupport}，这要求 {@code index} 之前的
 * {@code averagePeriod}K 线图必须可用。 有界序列移除头部 K 线后，{@link CachedIndicator}
 * 仍按索引保留结果。因此，在 {@code index} 的窗口尚完整时计算的 {@code true}
 * 可能在窗口滑过后仍被保留。该索引仍可访问，但此时基准窗口已不完整，重新计算会得到 {@code false}。
 * 如果可寻址索引的读取未能通过支持的验证门限，则会在不查询缓存的情况下返回 {@code false}。 在保留的区间内之外的读数，保持继承的缓存指标行为。
 *
 * @since 0.24.2
 */
abstract class CandlePatternIndicator extends CachedIndicator<Boolean> {

    /** 与前一个窗口相比的共享因果阈值评估。 */
    protected final transient CandleThresholdSupport thresholds;

    /**
     * 构造方法。
     *
     * @param series     K 线序列
     * @param thresholds 与同一系列和时期的其他模式指标所共享的阈值支持
     */
    CandlePatternIndicator(final BarSeries series, final CandleThresholdSupport thresholds) {
        super(series);
        this.thresholds = thresholds;
    }

    @Override
    public Boolean getValue(final int index) {
        final BarSeries series = getBarSeries();
        if (series != null && index >= series.getBeginIndex() && index <= series.getEndIndex()
                && !thresholds.isValid(latestBaselineIndex(index))) {
            return false;
        }
        return super.getValue(index);
    }

    /**
     * 最近的一根 K 线，其之前的所有基线窗口必须完整，才能评估以 {@code index} 结束的模式。单 K 线模式需要 {@code index}
     * 本身；双 K 线模式则将此时间延至 {@code index - 1}，因为其较早的那根 K 线也必须包含完整的基线。
     *
     * @param index 模式索引
     * @return 那个阈值的有效性能够识别出 {@code index} 模式
     */
    int latestBaselineIndex(final int index) {
        return index;
    }
}
