/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;

/**
 * 完整的 K 线表示从实时序列窗口中捕获的数据，用于验证在用户代码运行后，即使没有序列锁定，窗口中的数值仍然保持不变。
 *
 * <p>
 * 仅进行修订检查是不够的：自定义系列可能会报告修订 {@code -1}，自定义 K 线可能不会发布变更，而 {@code BaseBar}
 * 可能在变更发布之前就改变了字段。值比较涵盖了这些情况；修订还能够检测到已改变后又恢复的值。
 * </p>
 */
final class BarWindowSnapshot {

    private final int beginIndex;
    private final int endIndex;
    private final long revision;
    private final BarState[] barStates;

    private BarWindowSnapshot(int beginIndex, int endIndex, long revision, BarState[] barStates) {
        this.beginIndex = beginIndex;
        this.endIndex = endIndex;
        this.revision = revision;
        this.barStates = barStates;
    }

    /**
     * 捕获 {@code [beginIndex, endIndex]} 的完整状态。必须在序列读取范围内运行。
     *
     * @param series     被分析的数据序列，保留全部范围
     * @param beginIndex 首次捕获的索引
     * @param endIndex   最后一次捕获的索引；如果 {@code beginIndex} 以下，则表示快照为空。
     * @return 快照图像
     */
    static BarWindowSnapshot capture(BarSeries series, int beginIndex, int endIndex) {
        int size = endIndex < beginIndex ? 0 : endIndex - beginIndex + 1;
        BarState[] barStates = new BarState[size];
        for (int offset = 0; offset < size; offset++) {
            barStates[offset] = BarState.capture(series.getBar(beginIndex + offset));
        }
        return new BarWindowSnapshot(beginIndex, endIndex, series.getBarHistoryRevision(), barStates);
    }

    private record BarState(Num openPrice, Num highPrice, Num lowPrice, Num closePrice, Num volume, Num amount,
            long trades, Duration timePeriod, Instant beginTime, Instant endTime) {

        private static BarState capture(Bar bar) {
            return new BarState(bar.getOpenPrice(), bar.getHighPrice(), bar.getLowPrice(), bar.getClosePrice(),
                    bar.getVolume(), bar.getAmount(), bar.getTrades(), bar.getTimePeriod(), bar.getBeginTime(),
                    bar.getEndTime());
        }

        private boolean matches(Bar bar) {
            return Objects.equals(openPrice, bar.getOpenPrice()) && Objects.equals(highPrice, bar.getHighPrice())
                    && Objects.equals(lowPrice, bar.getLowPrice()) && Objects.equals(closePrice, bar.getClosePrice())
                    && Objects.equals(volume, bar.getVolume()) && Objects.equals(amount, bar.getAmount())
                    && trades == bar.getTrades() && Objects.equals(timePeriod, bar.getTimePeriod())
                    && Objects.equals(beginTime, bar.getBeginTime()) && Objects.equals(endTime, bar.getEndTime());
        }
    }

    /**
     * @return {@code [firstIndex, lastIndex]} 是否位于快照内
     */
    boolean covers(int firstIndex, int lastIndex) {
        return firstIndex > lastIndex || (firstIndex >= beginIndex && lastIndex <= endIndex);
    }

    /**
     * @param index 快照中的索引
     * @return 快照之外的 {@code index} 或 {@code null} 时间点的 K 线结束时间
     */
    Instant endTime(int index) {
        long offset = (long) index - beginIndex;
        return offset < 0 || offset >= barStates.length ? null : barStates[(int) offset].endTime();
    }

    /**
     * 检查该序列是否仍然保留着快照中的 K 线，以及捕获到的数值。在快照之后添加的 K 线也是有效的。必须在该序列的读取范围内运行。
     *
     * @param series 快照所来自的序列
     * @return {@code true} 如果未驱逐、替换或更新任何捕获的 K 线，则保持原样
     */
    boolean isUnchangedIn(BarSeries series) {
        if (barStates.length == 0) {
            return true;
        }
        if (series.getBeginIndex() > beginIndex || series.getEndIndex() < endIndex) {
            return false;
        }
        long currentRevision = series.getBarHistoryRevision();
        if (revision >= 0L && currentRevision >= 0L && currentRevision != revision) {
            int changedIndex = series.getBarSeriesChangeSnapshot(revision).earliestChangedIndex();
            if (changedIndex >= 0 && changedIndex <= endIndex) {
                return false;
            }
        }
        for (int offset = 0; offset < barStates.length; offset++) {
            if (!barStates[offset].matches(series.getBar(beginIndex + offset))) {
                return false;
            }
        }
        return true;
    }
}
