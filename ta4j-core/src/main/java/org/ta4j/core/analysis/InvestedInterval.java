/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.util.Objects;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.CachedIndicator;

/**
 * 该字段表示每根 K 线区间是否属于某个持仓。
 *
 * <p>
 * 当 {@code i - 1} 与 {@code i} 之间的间隔属于所提供的交易记录中的持仓状态时，该指标将 {@code i} 标记为投资状态。
 *
 * @since 0.22.2
 */
public class InvestedInterval extends CachedIndicator<Boolean> {

    private final boolean[] investedIntervals;

    /**
     * 该序列从索引捕获时开始，此时区间数组已经具体化。 后续借入序列的上涨不应重新确定查找范围，或者将间隔重新分配到从未计算过的 K 线上。
     */
    private final int materializedBeginIndex;

    /**
     * 创建一种能够报告交易记录中投资时长的指标。
     *
     * @param series        支持该指标的 K 线序列
     * @param tradingRecord 用于检测投资时段的交易记录
     * @since 0.22.2
     */
    @SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Rejecting a window too large to "
            + "materialize is a fail-fast constructor contract; no partially initialized instance escapes")
    public InvestedInterval(BarSeries series, TradingRecord tradingRecord) {
        this(series, tradingRecord, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 创建一种能够报告交易记录中投资时长的指标。
     *
     * @param series               支持该指标的 K 线序列
     * @param tradingRecord        用于检测投资时段的交易记录
     * @param openPositionHandling 如何处理未平仓头寸
     * @since 0.22.2
     */
    @SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Rejecting a window too large to "
            + "materialize is a fail-fast constructor contract; no partially initialized instance escapes")
    public InvestedInterval(BarSeries series, TradingRecord tradingRecord, OpenPositionHandling openPositionHandling) {
        super(series);
        Objects.requireNonNull(series, "series cannot be null");
        Objects.requireNonNull(tradingRecord, "tradingRecord cannot be null");
        Objects.requireNonNull(openPositionHandling, "openPositionHandling cannot be null");
        // 在系列锁定之前，会读取记录的范围，并且只读取范围。
        // 从内部系列中获取；之后在无需保持系列锁定的情况下遍历该记录。
        Integer recordStartIndex = tradingRecord.getStartIndex();
        Integer recordEndIndex = tradingRecord.getEndIndex();
        AnalysisPositionSupport.Window window = series.withReadLock(() -> AnalysisPositionSupport.captureWindow(series,
                recordStartIndex, recordEndIndex, 0, 0, true, false, true));
        materializedBeginIndex = window.beginIndex();
        investedIntervals = buildInvestedIntervals(tradingRecord, openPositionHandling, window);
    }

    /**
     * 返回捕获的标记，而不重新映射通过实时系列缓存的修剪索引。
     *
     * @since 0.25.1
     */
    @Override
    public Boolean getValue(int index) {
        return calculate(index);
    }

    @Override
    protected Boolean calculate(int index) {
        long position = (long) index - materializedBeginIndex;
        if (position < 0 || position >= investedIntervals.length) {
            return Boolean.FALSE;
        }
        return investedIntervals[(int) position];
    }

    /**
     * @return 在捕获的已实现窗口上方进行投资，不依赖于后来对借入序列边界的更改。
     * @since 0.25.1
     */
    @Override
    public Stream<Boolean> stream() {
        return IntStream.range(0, investedIntervals.length).mapToObj(index -> investedIntervals[index]);
    }

    private boolean[] buildInvestedIntervals(TradingRecord tradingRecord, OpenPositionHandling openPositionHandling,
            AnalysisPositionSupport.Window window) {
        int beginIndex = window.beginIndex();
        if (beginIndex < 0 || window.isEmpty()) {
            return new boolean[0];
        }
        long span = (long) window.bufferEndIndex() - beginIndex + 1L;
        if (span >= Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invested interval range is too large to materialize: [" + beginIndex
                    + ", " + window.bufferEndIndex() + "]");
        }
        boolean[] invested = new boolean[(int) span];
        // 与曲线相同的持仓选择：限制于逻辑终点，将终点之后的出口视为开放状态，并将那些位于“IGNORE”类别下的持仓忽略。
        for (Position position : AnalysisPositionSupport.positionsForAnalysis(tradingRecord, window.finalIndex(),
                openPositionHandling, EquityCurveMode.MARK_TO_MARKET)) {
            markInvestedIntervals(position, invested, beginIndex, window.endIndex());
        }
        return invested;
    }

    private void markInvestedIntervals(Position position, boolean[] invested, int beginIndex, int endIndex) {
        long startIndex = Math.max((long) position.getEntry().getIndex() + 1, (long) beginIndex + 1);
        long lastIndex = position.isClosed() ? Math.min(position.getExit().getIndex(), endIndex) : endIndex;
        for (long i = startIndex; i <= lastIndex; i++) {
            invested[(int) (i - beginIndex)] = true;
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }

}
