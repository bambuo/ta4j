/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.util.ConcurrentModificationException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.ta4j.core.*;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.FixedTransactionCostModel;
import org.ta4j.core.analysis.cost.LinearBorrowingCostModel;
import org.ta4j.core.analysis.cost.LinearTransactionCostModel;
import org.ta4j.core.analysis.cost.RecordedTradeCostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

final class AnalysisPositionSupport {

    private static final Set<Class<?>> BAR_FREE_COST_MODELS = Set.of(ZeroCostModel.class,
            FixedTransactionCostModel.class, LinearTransactionCostModel.class, LinearBorrowingCostModel.class,
            RecordedTradeCostModel.class);

    private AnalysisPositionSupport() {
    }

    /**
     * 已捕获一个曲线实现的边界和源数据。
     *
     * @param beginIndex           曲线的第一个索引
     * @param bufferEndIndex       曲线缓冲区覆盖的最后一个索引
     * @param endIndex             逻辑分析窗口的最后一个索引
     * @param finalIndex           索引持仓通过以下方式标记：
     * @param carryStartIndex      实现历史记录包含的第一个索引。
     * @param carriesPrunedHistory 无论历史记录因修剪而丢失的情况如何。
     * @param bars                 K 线 {@code [beginIndex, bufferEndIndex]}：该曲线是由哪些
     *                             K 线构成的
     * @param costBars             在 {@code beginIndex} 之前的保留 K
     *                             线，即价格型持仓最早开仓时的情况，这是持仓成本模型可能记录的数据；{@code null}
     *                             表示在窗口期间没有价格型持仓进入，或者其成本模型没有记录 K 线的情况。
     */
    record Window(int beginIndex, int bufferEndIndex, int endIndex, int finalIndex, int carryStartIndex,
            boolean carriesPrunedHistory, BarWindowSnapshot bars, BarWindowSnapshot costBars) {

        boolean isEmpty() {
            return bufferEndIndex < beginIndex;
        }

        boolean carriesBeforeWindow(Position position) {
            Trade exit = position.getExit();
            return carriesPrunedHistory && exit != null && exit.getIndex() < beginIndex
                    && exit.getIndex() >= carryStartIndex;
        }

        /** 捕获系列阅读范围下的所有 K 线。 */
        Window withBars(BarSeries series) {
            return new Window(beginIndex, bufferEndIndex, endIndex, finalIndex, carryStartIndex, carriesPrunedHistory,
                    BarWindowSnapshot.capture(series, beginIndex, bufferEndIndex), costBars);
        }

        Window withCostBars(BarWindowSnapshot capturedCostBars) {
            return new Window(beginIndex, bufferEndIndex, endIndex, finalIndex, carryStartIndex, carriesPrunedHistory,
                    bars, capturedCostBars);
        }

        /**
         * 检查每个被捕获的 K 线是否仍然保留其捕获的值。 必须运行在系列读取范围内
         */
        boolean isUnchangedIn(BarSeries series) {
            return bars.isUnchangedIn(series) && (costBars == null || costBars.isUnchangedIn(series));
        }
    }

    /** 捕获的窗口与其上实现的值相关联。 */
    record Curve(Window window, OffsetNumBuffer values) {
    }

    /**
     * 捕捉窗口所覆盖的曲线。必须运行在系列读取范围内，以便每个边界描述系列的一种状态。
     *
     * @param series         分析系列
     * @param recordStart    记录的逻辑起始点
     * @param recordEnd      记录的逻辑结束时间，未指定结束时间时为 {@code null}
     * @param startIndex     请求的第一个索引。
     * @param requestedFinal 除非要求结束记录或系列，否则使用最终的索引；
     * @param useRecordEnd   使用记录的逻辑终点，限制为序列的终点，作为最终索引
     * @param useSeriesEnd   以逻辑序列的末尾作为最终索引
     * @param padToSeriesEnd 即使在分析窗口结束之前，也能在系列结束时刻实现材料化
     */
    static Window captureWindow(BarSeries series, Integer recordStart, Integer recordEnd, int startIndex,
            int requestedFinal, boolean useRecordEnd, boolean useSeriesEnd, boolean padToSeriesEnd) {
        int seriesBegin = series.getBeginIndex();
        int seriesEndIndex = series.getEndIndex();
        int recordFinal = recordEnd == null ? seriesEndIndex : Math.min(recordEnd, seriesEndIndex);
        int finalIndex = useRecordEnd ? recordFinal : useSeriesEnd ? seriesEndIndex : requestedFinal;
        int beginIndex = Math.max(Math.max(Math.max(0, startIndex), seriesBegin),
                recordStart == null ? 0 : recordStart);
        int carryStartIndex = Math.max(Math.max(0, startIndex), recordStart == null ? 0 : recordStart);
        boolean carriesPrunedHistory = seriesBegin > 0 && series.getRemovedBarsCount() == seriesBegin;
        int requestedEnd = padToSeriesEnd ? Math.max(seriesEndIndex, finalIndex) : finalIndex;
        int bufferEndIndex = Math.min(requestedEnd, seriesEndIndex);
        if (bufferEndIndex < beginIndex) {
            return new Window(beginIndex, beginIndex - 1, beginIndex - 1, finalIndex, carryStartIndex,
                    carriesPrunedHistory, null, null);
        }
        return new Window(beginIndex, bufferEndIndex, Math.min(finalIndex, bufferEndIndex), finalIndex, carryStartIndex,
                carriesPrunedHistory, null, null);
    }

    /**
     * 在曲线放弃时，捕获那些不断尝试释放其窗口的尝试。
     */
    private static final int MAX_MATERIALIZE_ATTEMPTS = 8;

    /** 从 K 线、指标、索引和持仓中构建一条曲线，并预先计算持仓成本。 */
    @FunctionalInterface
    interface CurveBuilder<T> {

        /**
         * 运行在系列读取范围内，因此它只能读取 K 线和指标。
         *
         * @param window       捕获的窗口
         * @param positions    要分析的持仓
         * @param holdingCosts 持仓成本与持仓身份相关。
         * @return 构建的曲线
         */
        T build(Window window, List<Position> positions, Map<Position, PricedPosition> holdingCosts);
    }

    /**
     * 在系列读锁状态下，无需评估用户代码即可实现曲线化
     * 首先读取记录边界，不会持有锁；窗口在一个短读范围内被捕获；持仓成本模型可能在窗口被捕获之前读取数据；持仓成本在未解锁的情况下进行计算；曲线在最后一个短读范围内构建，同时每个捕获的
     * K 线值都经过验证。如果窗口发生更改或被移除，则会被重新捕获。
     *
     * @throws ConcurrentModificationException 如果在每次尝试过程中窗口被移除或更改
     */
    static <T> T materialize(PerformanceIndicator curve, BarSeries series, TradingRecord record, int startIndex,
            int requestedFinal, boolean useRecordEnd, boolean useSeriesEnd, boolean padToSeriesEnd,
            OpenPositionHandling handling, CurveBuilder<T> builder) {
        boolean carryPrunedHistory = curve instanceof CashFlow || curve instanceof CumulativePnL;
        for (int attempt = 0; attempt < MAX_MATERIALIZE_ATTEMPTS; attempt++) {
            Integer recordStartIndex = record.getStartIndex();
            Integer recordEndIndex = useRecordEnd ? record.getEndIndex() : null;
            Window bounds = series.withReadLock(() -> captureWindow(series, recordStartIndex, recordEndIndex,
                    startIndex, requestedFinal, useRecordEnd, useSeriesEnd, padToSeriesEnd).withBars(series));
            List<Position> positions = positionsForAnalysis(record, bounds.finalIndex(), handling,
                    curve.getEquityCurveMode());
            int costBegin = bounds.beginIndex();
            for (Position position : positions) {
                if (readsBars(position.getHoldingCostModel())
                        && pricedEndIndex(curve, position, bounds.finalIndex(), bounds, carryPrunedHistory) >= 0) {
                    costBegin = Math.min(costBegin, position.getEntry().getIndex());
                }
            }
            int preWindowBegin = costBegin;
            Window window = preWindowBegin < bounds.beginIndex()
                    ? bounds.withCostBars(series.withReadLock(() -> capturePreWindow(series, bounds, preWindowBegin)))
                    : bounds;
            Map<Position, PricedPosition> holdingCosts = new IdentityHashMap<>();
            for (Position position : positions) {
                int endIndex = pricedEndIndex(curve, position, window.finalIndex(), window, carryPrunedHistory);
                if (endIndex >= 0) {
                    holdingCosts.put(position, priceHoldingCosts(curve, position, endIndex, window, null));
                }
            }
            T built = series.withReadLock(() -> {
                if (!window.isUnchangedIn(series)) {
                    return null;
                }
                T candidate = builder.build(window, positions, holdingCosts);
                return window.isUnchangedIn(series) ? candidate : null;
            });
            if (built != null) {
                return built;
            }
        }
        throw new ConcurrentModificationException(
                "Bar series '" + series.getName() + "' evicted or changed the analysis window during each of "
                        + MAX_MATERIALIZE_ATTEMPTS + " attempts; retry once retention is stable");
    }

    /**
     * 是否可以使用持仓成本模型来读取 K 线。内置模型仅根据交易指数和数值进行定价；任何其他模型，包括内置模型的一个子类，都可以在整个持仓期间读取指标。
     */
    private static boolean readsBars(CostModel holdingCostModel) {
        return !BAR_FREE_COST_MODELS.contains(holdingCostModel.getClass());
    }

    /**
     * 捕获从 {@code costBegin} 定价得到的持仓成本所限定的
     * {@code [costBegin, window.beginIndex() - 1]} 中保留的 K 线，仅限于窗口中持有的 K
     * 线。必须运行在已读取的序列范围内。
     *
     * @return 如果没有任何被保留的 K 线，则快照为空。
     */
    private static BarWindowSnapshot capturePreWindow(BarSeries series, Window window, int costBegin) {
        int begin = Math.max(costBegin, series.getBeginIndex());
        int end = Math.min(Math.min(window.beginIndex() - 1, window.bufferEndIndex()), series.getEndIndex());
        return BarWindowSnapshot.capture(series, begin, end);
    }

    /**
     * 在短读范围内，对已经实化的曲线应用后期持仓，但仅当该曲线的 K 线在捕获时保持不变的情况下才适用。
     * 一条曲线包含了从某一时间段内计算出的数值；而根据被替换或移除的 K 线来定价新的持仓，则会将两个历史数据混合在一起。 更新是分阶段进行的，并且只有在更新后
     * K 线仍然没有发生变化时才会被发布。因为 K 线在变化被发布之前可能已经改变了其字段。
     *
     * @param series 分析系列
     * @param window 曲线的捕获窗口
     * @param priced 该持仓在读取窗口之前的 K 线持仓成本
     * @param values 曲线的值仅由经过验证的更新替代
     * @param update 仅进行 K 线更新，应用于分阶段的值
     * @throws ConcurrentModificationException 如果捕获的 K 线在曲线呈现后已被移除、替换或更新
     */
    static void updateCapturedCurve(BarSeries series, Window window, PricedPosition priced, OffsetNumBuffer values,
            Consumer<OffsetNumBuffer> update) {
        boolean applied = series.withReadLock(() -> {
            if (!priced.isUnchangedIn(series, window)) {
                return false;
            }
            OffsetNumBuffer staged = values.copy();
            update.accept(staged);
            if (!priced.isUnchangedIn(series, window)) {
                return false;
            }
            values.replaceWith(staged);
            return true;
        });
        if (!applied) {
            throw new ConcurrentModificationException("Bar series '" + series.getName()
                    + "' changed inside this curve's window since it was materialized; build a new curve to "
                    + "analyse the changed bars");
        }
    }

    record PricedPosition(Num holdingCost, int firstIndex, Num[] indexedHoldingCosts, BarWindowSnapshot costBars) {

        Num holdingCostAt(int index) {
            return indexedHoldingCosts == null ? holdingCost : indexedHoldingCosts[index - firstIndex];
        }

        Num holdingCostPerAsset(Num amount) {
            return perAsset(holdingCost, amount);
        }

        Num holdingCostPerAssetAt(int index, Num amount) {
            return perAsset(holdingCostAt(index), amount);
        }

        private static Num perAsset(Num cost, Num amount) {
            if (amount.isZero()) {
                return amount.getNumFactory().zero();
            }
            try {
                return cost.dividedBy(amount);
            } catch (ArithmeticException e) {
                return NaN.NaN;
            }
        }

        boolean isUnchangedIn(BarSeries series, Window window) {
            return window.isUnchangedIn(series) && (costBars == null || costBars.isUnchangedIn(series));
        }
    }

    /**
     * 将持仓添加到已经实化的曲线中。持仓成本模型可能会记录持仓进入时所有的 K 线，包括窗口之前那些窗口自己的快照未能覆盖的 K
     * 线，因此在成本解锁并经过更新之前，这些 K 线也会被记录下来。
     *
     * @param curve              提供端索引约定的曲线
     * @param series             分析系列
     * @param position           持仓
     * @param finalIndex         索引持仓通过以下方式标记：
     * @param window             曲线的捕获窗口
     * @param carryPrunedHistory 无论是因修剪而损失的已实现持仓，都会被计入曲线中
     * @return 未达到窗口时，即 {@code null} 的定价持仓
     */
    static PricedPosition pricePosition(PerformanceIndicator curve, BarSeries series, Position position, int finalIndex,
            Window window, boolean carryPrunedHistory) {
        int endIndex = pricedEndIndex(curve, position, finalIndex, window, carryPrunedHistory);
        if (endIndex < 0) {
            return null;
        }
        int entryIndex = position.getEntry().getIndex();
        BarWindowSnapshot costBars = entryIndex < window.beginIndex() && readsBars(position.getHoldingCostModel())
                ? series.withReadLock(() -> capturePreWindow(series, window, entryIndex))
                : null;
        return priceHoldingCosts(curve, position, endIndex, window, costBars);
    }

    /** 运行在系列阅读锁之外。 */
    private static PricedPosition priceHoldingCosts(PerformanceIndicator curve, Position position, int endIndex,
            Window window, BarWindowSnapshot costBars) {
        if (curve.getEquityCurveMode() != EquityCurveMode.MARK_TO_MARKET || endIndex < window.beginIndex()
                || position.getHoldingCostModel().getClass() == ZeroCostModel.class) {
            return new PricedPosition(holdingCostThrough(position, endIndex), 0, null, costBars);
        }
        int entryIndex = position.getEntry().getIndex();
        long first = entryIndex < window.beginIndex() ? window.beginIndex() : (long) entryIndex + 1;
        if (first > endIndex) {
            return new PricedPosition(holdingCostThrough(position, endIndex), 0, null, costBars);
        }
        Num[] costs = position.getHoldingCostModel().calculate(position, (int) first, endIndex);
        return new PricedPosition(costs[costs.length - 1], (int) first, costs, costBars);
    }

    /**
     * 返回该持仓的定价索引，如果未到达捕获窗口，则返回 {@code -1}。
     */
    private static int pricedEndIndex(PerformanceIndicator curve, Position position, int finalIndex, Window window,
            boolean carryPrunedHistory) {
        Trade entry = position.getEntry();
        if (entry == null || entry.getIndex() > finalIndex || entry.getIndex() > window.bufferEndIndex()) {
            return -1;
        }
        int endIndex = curve.determineEndIndex(position, finalIndex, window.bufferEndIndex());
        if (endIndex < window.beginIndex() && !(carryPrunedHistory && window.carriesBeforeWindow(position))) {
            return -1;
        }
        return endIndex;
    }

    /**
     * 返回通过 {@code endIndex} 累计的持仓成本。在 {@code endIndex} 之后平仓的持仓，其价格将被视为仍然处于开放状态。 像
     * {@link org.ta4j.core.analysis.cost.LinearBorrowingCostModel}
     * 这样的成本模型会为持仓的全部持有时间收取费用，这可能会导致分析窗口结束后，资金从 K 线中流失。
     *
     * @param position 一个开仓持仓
     * @param endIndex 最后一个索引，其进位已充电
     * @return {@code endIndex} 期间的持仓成本
     */
    static Num holdingCostThrough(Position position, int endIndex) {
        Trade exit = position.getExit();
        if (exit == null || exit.getIndex() <= endIndex) {
            return position.getHoldingCost(endIndex);
        }
        Position openAtEnd = new Position(position.getEntry(), position.getTransactionCostModel(),
                position.getHoldingCostModel());
        return openAtEnd.getHoldingCost(endIndex);
    }

    /**
     * 为捕获窗口分配值缓冲区。
     */
    static OffsetNumBuffer buffer(Window window, Num initialValue, Num neutral) {
        return window.isEmpty() ? OffsetNumBuffer.empty(neutral)
                : new OffsetNumBuffer(window.beginIndex(), window.bufferEndIndex(), initialValue, neutral);
    }

    /** 接收一个持仓的市值价格。 */
    @FunctionalInterface
    interface MarkConsumer {

        /**
         * @param index         标记后的 K 线索引
         * @param netPrice      从 K 线收盘价中扣除开仓以来累计持仓成本后的净价
         * @param previousPrice 上一次盯市价格，首次盯市时使用持仓的估值基准
         */
        void accept(int index, Num netPrice, Num previousPrice);
    }

    /** 一个持仓的平仓标记以及其之前的标记。 */
    record ExitMark(Num netPrice, Num previousPrice) {
    }

    /**
     * 返回根据市价曲线衡量一个持仓的收益。
     * 其净开仓价格，或者，对于在窗口期之前进入的投资者，则是其在窗口期首次收盘时的价值，加上当时已累积的持仓成本。按照周期收益率的惯例，窗口期仅计入其从初始市场价值开始的价值变化，而不包括之前获得的收益；实现的曲线将开仓价格视为成本基础。
     *
     * @param curve            提供成本约定的曲线
     * @param series           分析系列
     * @param position         持仓，带有开仓点
     * @param priced           该持仓的预计算总持仓成本
     * @param windowStartIndex 窗口的第一个索引
     * @return 估值基础
     */
    static Num valuationBasis(PerformanceIndicator curve, BarSeries series, Position position, PricedPosition priced,
            int windowStartIndex) {
        Trade entry = position.getEntry();
        if (entry.getIndex() >= windowStartIndex) {
            return entry.getNetPrice();
        }
        return curve.addCost(series.getBar(windowStartIndex).getClosePrice(),
                priced.holdingCostPerAssetAt(windowStartIndex, entry.getAmount()), entry.isBuy());
    }

    /**
     * 在窗口内的每个收盘时刻都记录持仓情况，并评估其平仓时机。 每个标记表示从开仓点开始累计的持仓成本的最终结果；在 {@code endIndex}
     * 持仓的平仓操作将使用平仓价（或未平仓头寸的收盘价）以及累计的全部成本。 第一个标记是相对于 {@link #valuationBasis
     * valuation basis}来衡量的：在窗口开始之前进入的订单，其价值以窗口开始时的价格为准，因此其第一个标记是窗口开始后的 K
     * 线；而在窗口开始时平仓的订单，其价格仅以其平仓时的价格为准。
     *
     * @param curve            提供成本约定的曲线
     * @param series           分析系列
     * @param position         持仓，带有开仓点
     * @param priced           该持仓的预计算总持仓成本
     * @param endIndex         平仓或最终标记索引
     * @param windowStartIndex 窗口的第一个索引
     * @param lastMarkIndex    在平仓前可能被标记的最后索引。
     * @param marks            按照索引顺序接收每个中间标记
     * @return 平仓标记
     */
    static ExitMark markToMarket(PerformanceIndicator curve, BarSeries series, Position position, PricedPosition priced,
            int endIndex, int windowStartIndex, int lastMarkIndex, MarkConsumer marks) {
        Trade entry = position.getEntry();
        boolean isLong = entry.isBuy();
        int entryIndex = entry.getIndex();
        Num previousPrice = valuationBasis(curve, series, position, priced, windowStartIndex);
        long firstMarkIndex = (long) Math.max(entryIndex, windowStartIndex) + 1L;
        for (long index = firstMarkIndex; index < endIndex && index <= lastMarkIndex; index++) {
            Num netPrice = curve.addCost(series.getBar((int) index).getClosePrice(),
                    priced.holdingCostPerAssetAt((int) index, entry.getAmount()), isLong);
            marks.accept((int) index, netPrice, previousPrice);
            previousPrice = netPrice;
        }
        Num netExitPrice = curve.addCost(curve.resolveExitPrice(position, endIndex, series),
                priced.holdingCostPerAsset(entry.getAmount()), isLong);
        return new ExitMark(netExitPrice, previousPrice);
    }

    static List<Position> positionsForAnalysis(TradingRecord record, int finalIndex,
            OpenPositionHandling openPositionHandling, EquityCurveMode equityCurveMode) {
        Objects.requireNonNull(record, "record");
        Objects.requireNonNull(openPositionHandling, "openPositionHandling");
        Objects.requireNonNull(equityCurveMode, "equityCurveMode");
        List<Position> positions = new ArrayList<>();
        for (Position position : record.getPositions()) {
            if (shouldIncludePosition(position, finalIndex, openPositionHandling, equityCurveMode)) {
                positions.add(position);
            }
        }
        if (shouldIncludeOpenPositions(openPositionHandling, equityCurveMode)) {
            positions.addAll(openPositions(record, finalIndex));
        }
        return positions;
    }

    static boolean shouldIncludePosition(Position position, int finalIndex, OpenPositionHandling openPositionHandling,
            EquityCurveMode equityCurveMode) {
        if (position == null || position.getEntry() == null) {
            return false;
        }
        int entryIndex = position.getEntry().getIndex();
        if (entryIndex > finalIndex) {
            return false;
        }
        if (!shouldIncludeOpenPositions(openPositionHandling, equityCurveMode)) {
            Trade exit = position.getExit();
            boolean isOpenAtFinalIndex = exit == null || exit.getIndex() > finalIndex;
            return !isOpenAtFinalIndex;
        }
        return true;
    }

    static boolean shouldIncludeOpenPositions(OpenPositionHandling openPositionHandling,
            EquityCurveMode equityCurveMode) {
        return equityCurveMode != EquityCurveMode.REALIZED
                && openPositionHandling == OpenPositionHandling.MARK_TO_MARKET;
    }

    static List<Position> openPositions(TradingRecord record, int finalIndex) {
        List<Position> openPositions = record.getOpenPositions();
        if (!openPositions.isEmpty()) {
            return openPositionsWithinRange(openPositions, finalIndex);
        }
        List<Position> positions = new ArrayList<>();
        Position current = record.getCurrentPosition();
        if (current != null && current.isOpened() && current.getEntry() != null
                && current.getEntry().getIndex() <= finalIndex) {
            positions.add(current);
        }
        return positions;
    }

    private static List<Position> openPositionsWithinRange(List<Position> openPositions, int finalIndex) {
        List<Position> positions = new ArrayList<>();
        for (Position openPosition : openPositions) {
            if (openPosition == null || !openPosition.isOpened()) {
                continue;
            }
            if (openPosition.getEntry().getIndex() > finalIndex) {
                continue;
            }
            positions.add(openPosition);
        }
        return positions;
    }
}
