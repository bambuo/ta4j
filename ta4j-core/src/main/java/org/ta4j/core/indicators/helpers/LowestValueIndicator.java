/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 最低值指标
 *
 * <p>
 * 返回 K 线序列中最低的指标值，该值基于 K 线的数量计算。 连续请求会重用一个索引化的单调窗口；那些使其状态失效的更改或访问模式将通过重建窗口来处理。
 */
public class LowestValueIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;
    private final transient RollingExtrema rolling = new RollingExtrema(false);

    /**
     * 构造方法。
     *
     * @param indicator 输入指标 {@link Indicator}
     * @param barCount  计算周期
     */
    public LowestValueIndicator(Indicator<Num> indicator, int barCount) {
        super(indicator);
        this.indicator = indicator;
        this.barCount = barCount;
    }

    @Override
    public Num calculate(int index) {
        BarSeries series = indicator.getBarSeries();
        var snapshot = synchronizeCacheWithSeries(series);
        int beginIndex = Math.max(0, series.getBeginIndex());
        Num current = indicator.getValue(index);
        if (barCount <= 1) {
            return current;
        }
        int start = Math.max(beginIndex, index - barCount + 1);
        boolean terminal = index == snapshot.endIndex();
        if (terminal && index > beginIndex) {
            getValue(index - 1);
        }
        int checkpoint = rolling.index();
        long revision = rolling.revision();
        var changes = series.getBarSeriesChangeSnapshot(revision);
        Num previous = terminal && checkpoint == index - 2 ? indicator.getValue(index - 1) : null;
        Num result = rolling.advance(checkpoint, revision, changes, checkpoint >= 0 && isCached(checkpoint), index,
                start, current, previous, terminal);
        return result != null ? result
                : rolling.rebuild(indicator, start, index, current, snapshot.revision(), terminal);
    }

    /** @return {@link #barCount} */
    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + barCount - 1;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
