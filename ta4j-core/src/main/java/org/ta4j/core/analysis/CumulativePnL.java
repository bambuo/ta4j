/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.util.ConcurrentModificationException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Objects;
import java.util.stream.Stream;

import org.ta4j.core.*;
import org.ta4j.core.num.Num;

/**
 * 一种 {@link PerformanceIndicator} 实现，用于计算一个或多个交易持仓在给定 {@link BarSeries}
 * 时间范围内的累计盈亏（PnL）序列。
 * <p>
 * 累计数值 PnL 是从 {@code BarSeries}
 * 开始逐步计算得出的，其中考虑了已实现和未实现的盈亏、交易成本、持仓规模以及持仓方向（多头或空头）。系列中的每个索引代表截至该条数据的总
 * PnL。计算模式可以配置为标记未平仓头寸，或者仅在平仓时实现 PnL。
 * </p>
 *
 * @since 0.19
 */
public final class CumulativePnL implements PerformanceIndicator {

    private final BarSeries barSeries;
    private final EquityCurveMode equityCurveMode;
    /** 窗口捕捉到曲线实现时的情况。 */
    private final AnalysisPositionSupport.Window window;
    private final OffsetNumBuffer values;

    /**
     * 用于创建具有指定最终索引的交易记录。
     *
     * @param barSeries            K 线序列
     * @param tradingRecord        交易记录
     * @param finalIndex           需要计算的最终索引
     * @param equityCurveMode      计算模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public CumulativePnL(BarSeries barSeries, TradingRecord tradingRecord, int finalIndex,
            EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling) {
        this(barSeries, tradingRecord, finalIndex, equityCurveMode, openPositionHandling, false, false);
    }

    private CumulativePnL(BarSeries barSeries, TradingRecord tradingRecord, int requestedFinalIndex,
            EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling, boolean useRecordEnd,
            boolean useSeriesEnd) {
        this.barSeries = Objects.requireNonNull(barSeries, "barSeries");
        this.equityCurveMode = Objects.requireNonNull(equityCurveMode);
        TradingRecord record = Objects.requireNonNull(tradingRecord);
        OpenPositionHandling handling = Objects.requireNonNull(openPositionHandling);
        AnalysisPositionSupport.Curve curve = AnalysisPositionSupport.materialize(this, barSeries, record, 0,
                requestedFinalIndex, useRecordEnd, useSeriesEnd, true, handling, (captured, positions, costs) -> {
                    Num zero = this.barSeries.numFactory().zero();
                    OffsetNumBuffer buffer = AnalysisPositionSupport.buffer(captured, zero, zero);
                    for (Position position : positions) {
                        calculatePosition(position, captured.finalIndex(), captured, buffer, costs.get(position));
                    }
                    return new AnalysisPositionSupport.Curve(captured, buffer);
                });
        this.window = curve.window();
        this.values = curve.values();
    }

    /**
     * 用于单个已已平仓头寸的构造方法。
     *
     * @param barSeries       K 线序列
     * @param position        已平仓头寸
     * @param equityCurveMode 计算模式
     * @since 0.22.2
     */
    public CumulativePnL(BarSeries barSeries, Position position, EquityCurveMode equityCurveMode) {
        this(barSeries, new BaseTradingRecord(position), 0, equityCurveMode, OpenPositionHandling.MARK_TO_MARKET, false,
                true);
    }

    /**
     * 用于创建具有指定最终索引的交易记录。
     *
     * @param barSeries       K 线序列
     * @param tradingRecord   交易记录
     * @param finalIndex      需要计算的最终索引
     * @param equityCurveMode 计算模式
     * @since 0.22.2
     */
    public CumulativePnL(BarSeries barSeries, TradingRecord tradingRecord, int finalIndex,
            EquityCurveMode equityCurveMode) {
        this(barSeries, tradingRecord, finalIndex, equityCurveMode, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 用于单个已已平仓头寸的构造方法。
     *
     * @param barSeries K 线序列
     * @param position  已平仓头寸
     * @since 0.19
     */
    public CumulativePnL(BarSeries barSeries, Position position) {
        this(barSeries, position, EquityCurveMode.MARK_TO_MARKET);
    }

    /**
     * 用于交易记录的构造方法。
     *
     * @param barSeries     K 线序列
     * @param tradingRecord 交易记录
     * @since 0.19
     */
    public CumulativePnL(BarSeries barSeries, TradingRecord tradingRecord) {
        this(barSeries, tradingRecord, 0, EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET, true,
                false);
    }

    /**
     * 用于交易记录的构造方法。
     *
     * @param barSeries       K 线序列
     * @param tradingRecord   交易记录
     * @param equityCurveMode 计算模式
     * @since 0.22.2
     */
    public CumulativePnL(BarSeries barSeries, TradingRecord tradingRecord, EquityCurveMode equityCurveMode) {
        this(barSeries, tradingRecord, 0, equityCurveMode, OpenPositionHandling.MARK_TO_MARKET, true, false);
    }

    /**
     * 用于交易记录的构造方法。
     *
     * @param barSeries            K 线序列
     * @param tradingRecord        交易记录
     * @param equityCurveMode      计算模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public CumulativePnL(BarSeries barSeries, TradingRecord tradingRecord, EquityCurveMode equityCurveMode,
            OpenPositionHandling openPositionHandling) {
        this(barSeries, tradingRecord, 0, equityCurveMode, openPositionHandling, true, false);
    }

    /**
     * 用于交易记录的构造方法。
     *
     * @param barSeries     K 线序列
     * @param tradingRecord 交易记录
     * @param finalIndex    需要计算的最终索引
     * @since 0.19
     */
    public CumulativePnL(BarSeries barSeries, TradingRecord tradingRecord, int finalIndex) {
        this(barSeries, tradingRecord, finalIndex, EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 用于交易记录的构造方法。
     *
     * @param barSeries            K 线序列
     * @param tradingRecord        交易记录
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public CumulativePnL(BarSeries barSeries, TradingRecord tradingRecord, OpenPositionHandling openPositionHandling) {
        this(barSeries, tradingRecord, 0, EquityCurveMode.MARK_TO_MARKET, openPositionHandling, true, false);
    }

    /**
     * 计算单个持仓的累积 PnL。
     *
     * @param position   持仓
     * @param finalIndex 需要计算的最终索引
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
        int lastCapturedIndex = captured.bufferEndIndex();
        int entryIndex = entry.getIndex();
        if (entryIndex > finalIndex || entryIndex > lastCapturedIndex) {
            return;
        }
        int endIndex = determineEndIndex(position, finalIndex, lastCapturedIndex);
        int seriesBegin = captured.beginIndex();
        boolean isLong = entry.isBuy();
        Trade exit = position.getExit();
        Num amount = entry.getAmount();
        Num zero = amount.getNumFactory().zero();
        if (endIndex < seriesBegin) {
            if (exit == null || !captured.carriesBeforeWindow(position)) {
                return;
            }
            Num costs = entry.getCost().plus(exit.getCost()).plus(priced.holdingCost());
            Num deltaExit = positionPnl(exit.getPricePerAsset(), exit.getAmount(), entry.getValue(), costs, isLong);
            buffer.addRange(seriesBegin, lastCapturedIndex, deltaExit);
            buffer.addBaseline(deltaExit);
            return;
        }

        if (equityCurveMode == EquityCurveMode.MARK_TO_MARKET) {
            boolean entryInWindow = entryIndex >= seriesBegin;
            Num basisPrice = entryInWindow ? entry.getPricePerAsset() : barSeries.getBar(seriesBegin).getClosePrice();
            Num basisValue = basisPrice.multipliedBy(amount);
            Num basisCost = entryInWindow ? zero : priced.holdingCostAt(seriesBegin);
            Num entryCost = entryInWindow ? entry.getCost() : zero;
            long firstMarkIndex = (long) Math.max(entryIndex, seriesBegin) + 1L;
            for (long index = firstMarkIndex; index < endIndex; index++) {
                Num price = barSeries.getBar((int) index).getClosePrice();
                Num costs = entryCost.plus(priced.holdingCostAt((int) index).minus(basisCost));
                buffer.add((int) index, positionPnl(price, amount, basisValue, costs, isLong));
            }
            boolean exited = exit != null && exit.getIndex() <= endIndex;
            Num exitPrice = exited ? exit.getPricePerAsset() : barSeries.getBar(endIndex).getClosePrice();
            Num exitAmount = exited ? exit.getAmount() : amount;
            Num exitCost = exited ? exit.getCost() : zero;
            Num costs = entryCost.plus(exitCost).plus(priced.holdingCost().minus(basisCost));
            Num deltaExit = positionPnl(exitPrice, exitAmount, basisValue, costs, isLong);
            buffer.addRange(endIndex, captured.bufferEndIndex(), deltaExit);
            return;
        }

        if (exit != null && endIndex >= exit.getIndex()) {
            Num costs = entry.getCost().plus(exit.getCost()).plus(priced.holdingCost());
            Num deltaExit = positionPnl(exit.getPricePerAsset(), exit.getAmount(), entry.getValue(), costs, isLong);
            buffer.addRange(exit.getIndex(), captured.bufferEndIndex(), deltaExit);
        }
    }

    private static Num positionPnl(Num price, Num amount, Num basisValue, Num costs, boolean isLong) {
        Num markValue = price.multipliedBy(amount);
        Num priceChange = isLong ? markValue.minus(basisValue) : basisValue.minus(markValue);
        return priceChange.minus(costs);
    }

    /**
     * {@inheritDoc}
     * <p>
     * 返回给定绝对 K 线索引处的累计 PnL 值。超出基础资产系列所呈现窗口范围的索引将转换为零值。
     *
     * @since 0.19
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

    /**
     * {@inheritDoc}
     *
     * @since 0.19
     */
    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.19
     */
    @Override
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "Returns the borrowed caller series by contract.")
    public BarSeries getBarSeries() {
        return barSeries;
    }

    /**
     * {@inheritDoc}
     *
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
     * 返回在实体化窗口中捕获的值的数量，不受后续对借用序列的更改影响。
     *
     * @return 已变现的价值计数
     * @since 0.19
     */
    public int getSize() {
        return values.size();
    }

    /**
     * @return 用于此累积数据的 PnL 模式
     * @since 0.22.2
     */
    @Override
    public EquityCurveMode getEquityCurveMode() {
        return equityCurveMode;
    }

}
