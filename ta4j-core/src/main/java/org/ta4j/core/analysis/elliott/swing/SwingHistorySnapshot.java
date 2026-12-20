/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott.swing;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;

/**
 * 由检测器所有者共同拥有的不可更改的仅 K
 * 线历史观测数据。捕获和验证在系列读取范围内进行；此辅助工具从不评估指标或控制检测器的图表。支持的修订版本仅保留固定大小的元数据，而无修订版本的系列则保留已使用的H/L/C
 * 值。
 */
record SwingHistorySnapshot(long revision, int beginIndex, int endIndex, Bar firstBar, Bar lastBar,
        List<BarState> bars) {

    SwingHistorySnapshot {
        bars = List.copyOf(bars);
    }

    /**
     * 在检测器评估之前，Detection 尝试进行查询，而该系列的历史记录不断变化。如果数据来源不断改变该系列，那么查询将不断重试。
     */
    static final int MAX_DETECTION_ATTEMPTS = 8;

    /**
     * 在最后一次允许的尝试中，查询的历史记录发生了变化，导致查询失败。
     *
     * @param attempt 基于一个的尝试，仅观察到历史变化
     * @param cause   在那次尝试中出现的评估失败，或 {@code null}
     * @throws ConcurrentModificationException 当 {@code attempt} 达到
     *                                         {@link #MAX_DETECTION_ATTEMPTS} 时
     */
    static void requireAnotherAttempt(final int attempt, final RuntimeException cause) {
        if (attempt >= MAX_DETECTION_ATTEMPTS) {
            throw new ConcurrentModificationException("Series history changed during each of " + MAX_DETECTION_ATTEMPTS
                    + " swing detection attempts; retry once the series is stable", cause);
        }
    }

    static SwingHistorySnapshot capture(final BarSeries series) {
        final int begin = series.getBeginIndex();
        final int end = series.isEmpty() ? begin - 1 : series.getEndIndex();
        final long revision = series.getBarHistoryRevision();
        if (end < begin) {
            return new SwingHistorySnapshot(revision, begin, end, null, null, List.of());
        }
        final Bar first = series.getBar(begin);
        final Bar last = series.getBar(end);
        if (revision >= 0L) {
            // 没有保留窗口扫描或保留值快照分配。
            return new SwingHistorySnapshot(revision, begin, end, first, last, List.of());
        }
        final List<BarState> bars = new ArrayList<>(end - begin + 1);
        for (long index = begin; index <= end; index++) {
            final Bar bar = series.getBar((int) index);
            bars.add(new BarState(bar, bar.getHighPrice(), bar.getLowPrice(), bar.getClosePrice()));
        }
        return new SwingHistorySnapshot(revision, begin, end, first, last, bars);
    }

    boolean hasChangedIn(final BarSeries series, final boolean afterEvaluation) {
        final int currentBegin = series.getBeginIndex();
        final int currentEnd = series.getEndIndex();
        final long currentRevision = series.getBarHistoryRevision();
        if (currentEnd < endIndex || currentBegin < beginIndex || afterEvaluation && currentBegin != beginIndex
                || currentRevision >= 0L && revision >= 0L && currentRevision != revision
                || (currentRevision < 0L) != (revision < 0L)) {
            return true;
        }
        if (endIndex < beginIndex) {
            return false;
        }
        if (currentBegin <= beginIndex && series.getBar(beginIndex) != firstBar
                || currentEnd == endIndex && series.getBar(currentEnd) != lastBar) {
            return true;
        }
        if (currentRevision < 0L) {
            if (currentBegin != beginIndex) {
                return true;
            }
            // 同时检查追加操作后的前缀：身份无法检测到对已被保留且已消耗的 K 线的就地编辑。
            for (int offset = 0; offset < bars.size(); offset++) {
                if (!bars.get(offset).matches(series.getBar(beginIndex + offset))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 价格极值和平均交易频率消耗资金；数值是不可改变的。 */
    private record BarState(Bar identity, Num high, Num low, Num close) {

        private boolean matches(final Bar bar) {
            return identity == bar && Objects.equals(high, bar.getHighPrice()) && Objects.equals(low, bar.getLowPrice())
                    && Objects.equals(close, bar.getClosePrice());
        }
    }
}
