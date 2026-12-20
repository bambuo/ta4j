/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.util.ConcurrentModificationException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Objects;
import java.util.stream.Stream;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 可以跟踪通过一系列 K 线序列所涉及的资金现金流，这些 K 线序列可以是基于市场价格，也可以仅基于实现价值。
 */
public class CashFlow implements PerformanceIndicator {

    /**
     * K 线序列
     */
    private final BarSeries barSeries;

    /**
     * 现金流序列（不包括交易成本）。
     */
    private final OffsetNumBuffer values;

    /**
     * 记录现金流实际变现时的窗口。
     */
    private final AnalysisPositionSupport.Window window;

    /**
     * 权益曲线计算模式。
     */
    private final EquityCurveMode equityCurveMode;

    /**
     * 构造方法。
     *
     * @param barSeries            K 线序列
     * @param tradingRecord        交易记录
     * @param finalIndex           计算未平仓头寸现金流时采用的截止索引
     * @param equityCurveMode      计算模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public CashFlow(BarSeries barSeries, TradingRecord tradingRecord, int finalIndex, EquityCurveMode equityCurveMode,
            OpenPositionHandling openPositionHandling) {
        this(barSeries, tradingRecord, 0, finalIndex, equityCurveMode, openPositionHandling, false, false, true);
    }

    /**
     * Constructor 材料仅在原始序列上呈现有限的逻辑窗口。
     *
     * @param barSeries            K 线序列
     * @param tradingRecord        交易记录
     * @param startIndex           第一个实际出现的绝对 K 线索引
     * @param finalIndex           需要考虑最后出现的绝对 K 线的索引，以及用于持仓的订单。
     * @param equityCurveMode      计算模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.5
     */
    public CashFlow(BarSeries barSeries, TradingRecord tradingRecord, int startIndex, int finalIndex,
            EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling) {
        this(barSeries, tradingRecord, startIndex, finalIndex, equityCurveMode, openPositionHandling, false, false,
                false);
    }

    /**
     * 为已平仓头寸构建现金流。
     *
     * @param barSeries       K 线序列
     * @param position        单笔持仓
     * @param equityCurveMode 计算模式
     * @since 0.22.2
     */
    public CashFlow(BarSeries barSeries, Position position, EquityCurveMode equityCurveMode) {
        this(barSeries, new BaseTradingRecord(position), 0, 0, equityCurveMode, OpenPositionHandling.MARK_TO_MARKET,
                false, true, true);
    }

    /**
     * 构造方法。
     *
     * @param barSeries       K 线序列
     * @param tradingRecord   交易记录
     * @param finalIndex      计算未平仓头寸现金流时采用的截止索引
     * @param equityCurveMode 计算模式
     * @since 0.22.2
     */
    public CashFlow(BarSeries barSeries, TradingRecord tradingRecord, int finalIndex, EquityCurveMode equityCurveMode) {
        this(barSeries, tradingRecord, finalIndex, equityCurveMode, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 为已平仓头寸构建现金流。
     *
     * @param barSeries K 线序列
     * @param position  单笔持仓
     */
    public CashFlow(BarSeries barSeries, Position position) {
        this(barSeries, position, EquityCurveMode.MARK_TO_MARKET);
    }

    /**
     * 用于记录交易记录中已平仓头寸的现金流的构建器。
     *
     * @param barSeries     K 线序列
     * @param tradingRecord 交易记录
     */
    public CashFlow(BarSeries barSeries, TradingRecord tradingRecord) {
        this(barSeries, tradingRecord, 0, 0, EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET, true,
                false, true);
    }

    /**
     * 构造方法。
     *
     * @param barSeries       K 线序列
     * @param tradingRecord   交易记录
     * @param equityCurveMode 计算模式
     * @since 0.22.2
     */
    public CashFlow(BarSeries barSeries, TradingRecord tradingRecord, EquityCurveMode equityCurveMode) {
        this(barSeries, tradingRecord, 0, 0, equityCurveMode, OpenPositionHandling.MARK_TO_MARKET, true, false, true);
    }

    /**
     * 构造方法。
     *
     * @param barSeries            K 线序列
     * @param tradingRecord        交易记录
     * @param equityCurveMode      计算模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public CashFlow(BarSeries barSeries, TradingRecord tradingRecord, EquityCurveMode equityCurveMode,
            OpenPositionHandling openPositionHandling) {
        this(barSeries, tradingRecord, 0, 0, equityCurveMode, openPositionHandling, true, false, true);
    }

    /**
     * 构造方法。
     *
     * @param barSeries     K 线序列
     * @param tradingRecord 交易记录
     * @param finalIndex    计算未平仓头寸现金流时采用的截止索引
     */
    public CashFlow(BarSeries barSeries, TradingRecord tradingRecord, int finalIndex) {
        this(barSeries, tradingRecord, finalIndex, EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 构造方法。
     *
     * @param barSeries            K 线序列
     * @param tradingRecord        交易记录
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public CashFlow(BarSeries barSeries, TradingRecord tradingRecord, OpenPositionHandling openPositionHandling) {
        this(barSeries, tradingRecord, 0, 0, EquityCurveMode.MARK_TO_MARKET, openPositionHandling, true, false, true);
    }

    private CashFlow(BarSeries barSeries, TradingRecord tradingRecord, int startIndex, int requestedFinalIndex,
            EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling, boolean useRecordEnd,
            boolean useSeriesEnd, boolean padToSeriesEnd) {
        this.barSeries = Objects.requireNonNull(barSeries, "barSeries");
        this.equityCurveMode = Objects.requireNonNull(equityCurveMode);
        TradingRecord record = Objects.requireNonNull(tradingRecord);
        OpenPositionHandling handling = Objects.requireNonNull(openPositionHandling);
        AnalysisPositionSupport.Curve curve = AnalysisPositionSupport.materialize(this, barSeries, record, startIndex,
                requestedFinalIndex, useRecordEnd, useSeriesEnd, padToSeriesEnd, handling,
                (captured, positions, costs) -> {
                    Num one = this.barSeries.numFactory().one();
                    OffsetNumBuffer buffer = AnalysisPositionSupport.buffer(captured, one, one);
                    for (Position position : positions) {
                        calculatePosition(position, captured.finalIndex(), captured, buffer, costs.get(position));
                    }
                    return new AnalysisPositionSupport.Curve(captured, buffer);
                });
        this.window = curve.window();
        this.values = curve.values();
    }

    /**
     * 计算单个持仓的现金流（包括未平仓头寸应计到的现金流）。
     *
     * @param position   单笔持仓
     * @param finalIndex 在未平仓头寸的现金流出现之前，指数会被持续计算。
     * @throws ConcurrentModificationException 若生成曲线时使用的 K 线此后被移除、替换或更新，则抛出此异常
     * @since 0.22.2
     */
    @Override
    public void calculatePosition(Position position, int finalIndex) {
        AnalysisPositionSupport.PricedPosition priced = AnalysisPositionSupport.pricePosition(this, barSeries, position,
                finalIndex, window, true);
        if (priced != null) {
            AnalysisPositionSupport.updateCapturedCurve(barSeries, window, priced, values,
                    staged -> calculatePosition(position, finalIndex, window, staged, priced));
        }
    }

    private void calculatePosition(Position position, int finalIndex, AnalysisPositionSupport.Window captured,
            OffsetNumBuffer buffer, AnalysisPositionSupport.PricedPosition priced) {
        Trade entry = position.getEntry();
        if (entry == null) {
            return;
        }
        int windowStartIndex = captured.beginIndex();
        int windowEndIndex = captured.bufferEndIndex();
        int entryIndex = entry.getIndex();
        if (entryIndex > finalIndex || entryIndex > windowEndIndex) {
            return;
        }
        int endIndex = determineEndIndex(position, finalIndex, windowEndIndex);
        if (windowStartIndex > windowEndIndex) {
            return;
        }
        boolean isLongTrade = entry.isBuy();
        Num netEntryPrice = entry.getNetPrice();
        if (endIndex < windowStartIndex) {
            if (!captured.carriesBeforeWindow(position)) {
                return;
            }
            Num entryEquity = buffer.get(windowStartIndex);
            if (!entryEquity.isGreaterThan(barSeries.numFactory().zero())) {
                return;
            }
            Trade exit = position.getExit();
            Num netExitPrice = addCost(exit.getNetPrice(), priced.holdingCostPerAsset(entry.getAmount()), isLongTrade);
            Num ratio = getIntermediateRatio(isLongTrade, netEntryPrice, netExitPrice);
            buffer.multiplyRange(windowStartIndex, windowEndIndex, ratio);
            buffer.multiplyBaseline(ratio);
            return;
        }

        Num entryEquity = buffer.get(Math.max(entryIndex, windowStartIndex));
        if (!entryEquity.isGreaterThan(barSeries.numFactory().zero())) {
            return;
        }
        int ratioIndex = endIndex;
        // 同一 K 线的比例只有在逻辑分析范围内才会移动到下一根 K 线。
        // 窗口；填充的缓冲区可以延伸到其外部。
        if (ratioIndex == entryIndex && entryIndex < captured.endIndex()) {
            ratioIndex = entryIndex + 1;
        }
        if (equityCurveMode == EquityCurveMode.MARK_TO_MARKET) {
            Num basis = AnalysisPositionSupport.valuationBasis(this, barSeries, position, priced, windowStartIndex);
            Num netExitPrice = AnalysisPositionSupport.markToMarket(this, barSeries, position, priced, endIndex,
                    windowStartIndex, windowEndIndex, (index, netPrice, previousPrice) -> buffer.multiply(index,
                            getIntermediateRatio(isLongTrade, basis, netPrice)))
                    .netPrice();
            Num ratio = getIntermediateRatio(isLongTrade, basis, netExitPrice);
            if (ratioIndex <= windowEndIndex) {
                buffer.multiply(ratioIndex, ratio);
            }
            if (ratioIndex < windowEndIndex) {
                // ratioIndex + 1 必须保持可表示性：跳过空的后续范围，而不是让增量溢出。
                buffer.multiplyRange(ratioIndex + 1, windowEndIndex, ratio);
            }
            return;
        }

        Trade exit = position.getExit();
        if (exit != null && endIndex >= exit.getIndex()) {
            Num netExitPrice = addCost(exit.getNetPrice(), priced.holdingCostPerAsset(entry.getAmount()), isLongTrade);
            Num ratio = getIntermediateRatio(isLongTrade, netEntryPrice, netExitPrice);
            buffer.multiplyRange(Math.max(ratioIndex, windowStartIndex), windowEndIndex, ratio);
        }
    }

    /**
     * @param index K 线索引
     * @return 在索引位置处的现金流值，或者对于不在实现窗口内的索引，则为中立值
     */
    @Override
    public Num getValue(int index) {
        return values.get(index);
    }

    /**
     * @return 在捕获的实体窗口期间的值，不受借入序列边界后续更改的影响
     * @since 0.25.1
     */
    @Override
    public Stream<Num> stream() {
        return values.stream();
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }

    @Override
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "Returns the borrowed caller series by contract.")
    public BarSeries getBarSeries() {
        return barSeries;
    }

    /**
     * 返回捕获曲线的第一个绝对索引，不受后续对借用序列的修改影响。
     *
     * @return 捕获的开始索引
     * @since 0.25.1
     */
    @Override
    public int getBeginIndex() {
        return window.beginIndex();
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.25.1
     */
    @Override
    public int getEndIndex() {
        return window.endIndex();
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.25.1
     */
    @Override
    public Num getBaselineValue() {
        return values.baseline();
    }

    /**
     * @return 在已实化的窗口中捕获的值数量，不受后续对借用序列的更改影响。
     */
    public int getSize() {
        return values.size();
    }

    /**
     * @return 用于此现金流的权益曲线模式。
     * @since 0.22.2
     */
    @Override
    public EquityCurveMode getEquityCurveMode() {
        return equityCurveMode;
    }

    private static Num getIntermediateRatio(boolean isLongTrade, Num entryPrice, Num exitPrice) {
        if (isLongTrade) {
            return exitPrice.dividedBy(entryPrice);
        }
        return entryPrice.getNumFactory().numOf(2).minus(exitPrice.dividedBy(entryPrice));
    }
}
