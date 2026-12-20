/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.analysis.AnalysisContext;
import org.ta4j.core.analysis.AnalysisWindow;
import org.ta4j.core.analysis.AnalysisContext.MissingHistoryPolicy;
import org.ta4j.core.analysis.AnalysisContext.PositionInclusionPolicy;
import org.ta4j.core.analysis.OpenPositionHandling;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.backtest.BarSeriesManager;
import org.ta4j.core.named.NamedAssetRegistry;
import org.ta4j.core.num.Num;
import org.ta4j.core.serialization.AnalysisCriterionSerialization;
import org.ta4j.core.serialization.ComponentDescriptor;

/**
 * 一个分析指标。它可以用于：
 *
 * <ul>
 * <li>分析 {@link Strategy 策略} 的表现
 * <li>将几个 {@link Strategy strategies} 进行比较
 * </ul>
 */
public interface AnalysisCriterion {

    /** 过滤以区分盈利或亏损持仓。 */
    enum PositionFilter {
        /** 仅考虑盈利持仓。 */
        PROFIT,
        /** 仅考虑已平仓头寸。 */
        LOSS;
    }

    /**
     * 将此分析指标序列化为规范的 JSON 描述符。
     *
     * @return JSON 表示形式
     * @throws IllegalArgumentException 如果这一分析指标具有无法安全表示的构造状态
     * @since 0.23.1
     */
    default String toJson() {
        return AnalysisCriterionSerialization.toJson(this);
    }

    /**
     * 将此分析指标转换为结构化描述符。
     *
     * @return 此分析指标的组成部分描述
     * @throws IllegalArgumentException 如果这一分析指标具有无法安全表示的构造状态
     * @since 0.23.1
     */
    default ComponentDescriptor toDescriptor() {
        return AnalysisCriterionSerialization.describe(this);
    }

    /**
     * 将这一分析指标用 Ta4j 默认的名称资产注册表格式，以简洁的简写形式表达出来。
     *
     * @return 简写表达式
     * @throws IllegalArgumentException 如果没有任何已注册的简写方式能够代表该分析指标，而不导致构造状态的变化
     * @since 0.23.1
     */
    default String toExpression() {
        return AnalysisCriterionSerialization.toExpression(this);
    }

    /**
     * 使用提供的命名资产注册表，将这一分析指标表示为一个简洁的简写表达式。
     *
     * @param registry 命名资产注册表
     * @return 简写表达式
     * @throws IllegalArgumentException 如果没有任何已注册的简写方式能够代表该分析指标，而不导致构造状态的变化
     * @since 0.23.1
     */
    default String toExpression(NamedAssetRegistry registry) {
        return AnalysisCriterionSerialization.toExpression(this, registry);
    }

    /**
     * 从规范描述 JSON 中重构分析指标。
     * <p>
     * JSON 被视为不可信任，因此只恢复了 {@code org.ta4j.core.criteria} 包树中的分析指标条件。来自可信数据的自定义条件使用
     * {@link AnalysisCriterionSerialization#fromTrustedJson(String)}。
     *
     * @param json JSON 负载
     * @return 重建的分析指标
     * @since 0.23.1
     */
    static AnalysisCriterion fromJson(String json) {
        return AnalysisCriterionSerialization.fromJson(json);
    }

    /**
     * 利用 ta4j 的默认命名资产注册表，从简洁的命名规范中重构出分析指标。
     *
     * @param expression 简写表达式
     * @return 重建的分析指标
     * @since 0.23.1
     */
    static AnalysisCriterion fromExpression(String expression) {
        return AnalysisCriterionSerialization.fromExpression(expression);
    }

    /**
     * 根据提供的命名资产注册表，从简洁的简写名称中重构出一个分析指标。
     *
     * @param expression 简写表达式
     * @param registry   命名资产注册表
     * @return 重建的分析指标
     * @since 0.23.1
     */
    static AnalysisCriterion fromExpression(String expression, NamedAssetRegistry registry) {
        return AnalysisCriterionSerialization.fromExpression(expression, registry);
    }

    /**
     * @param series   K 线序列，不为空
     * @param position 持仓，不得为 null
     * @return 该持仓的分析指标值
     */
    Num calculate(BarSeries series, Position position);

    /**
     * @param series        K 线序列，不为空
     * @param tradingRecord 交易记录，非空
     * @return 各持仓的分析指标值
     */
    Num calculate(BarSeries series, TradingRecord tradingRecord);

    /**
     * 使用 {@link AnalysisContext#defaults() default context
     * options}在特定的分析窗口内计算这一分析指标。
     *
     * <p>
     * 示例：
     * </p>
     * <ul>
     * <li>过去 7 天：
     * {@code criterion.calculate(series, record, AnalysisWindow.lookbackDuration(Duration.ofDays(7)))}</li>
     * <li>过去 30 天：
     * {@code criterion.calculate(series, record, AnalysisWindow.lookbackDuration(Duration.ofDays(30)))}</li>
     * <li>明确的日期范围：
     * {@code criterion.calculate(series, record, AnalysisWindow.timeRange(Instant.parse("2026-02-10T00:00:00Z"), Instant.parse("2026-02-14T00:00:00Z")))}</li>
     * </ul>
     *
     * @param series        K 线序列，不为空
     * @param tradingRecord 交易记录，非空
     * @param window        请求的分析窗口，而非空
     * @return 窗口的指标值
     * @since 0.22.4
     */
    default Num calculate(BarSeries series, TradingRecord tradingRecord, AnalysisWindow window) {
        return calculate(series, tradingRecord, window, AnalysisContext.defaults());
    }

    /**
     * 在特定的分析窗口内计算这一分析指标。
     *
     * <p>
     * 窗口边界如下：
     * </p>
     * <ul>
     * <li>K 线索引：包含起始点，也包含结束点。</li>
     * <li>时间窗口：包括开始时间，不包括结束时间（K 线的会员资格基于 K 线的结束时间）</li>
     * </ul>
     *
     * <p>
     * 在受限或移动序列中（例如当 {@link BarSeries#setMaximumBarCount(int)} 移除了历史 K
     * 线时），缺失的历史数据将按照 {@link AnalysisContext#missingHistoryPolicy()} 进行处理：
     * </p>
     * <ul>
     * <li>{@link AnalysisContext.MissingHistoryPolicy#STRICT}：当请求的历史数据不可用时，此操作将失败。</li>
     * <li>{@link AnalysisContext.MissingHistoryPolicy#CLAMP}: 将请求范围与可用的逻辑索引相交</li>
     * </ul>
     *
     * @param series        K 线序列，不为空
     * @param tradingRecord 交易记录，非空
     * @param window        请求的分析窗口，而非空
     * @param context       窗口分辨率和投影选项，非空
     * @return 窗口的指标值
     * @since 0.22.4
     */
    default Num calculate(BarSeries series, TradingRecord tradingRecord, AnalysisWindow window,
            AnalysisContext context) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(tradingRecord, "tradingRecord");
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(context, "context");

        if (series.isEmpty()) {
            return calculate(series, tradingRecord);
        }

        int[] resolvedWindow = resolveWindow(series, window, context);
        int windowStartIndex = resolvedWindow[0];
        int windowEndIndex = resolvedWindow[1];
        boolean hasBars = resolvedWindow[2] == 1;
        TradingRecord projectedRecord = projectTradingRecord(series, tradingRecord, windowStartIndex, windowEndIndex,
                hasBars, context);
        return calculate(series, projectedRecord);
    }

    private static int[] resolveWindow(BarSeries series, AnalysisWindow window, AnalysisContext context) {
        int availableStart = series.getBeginIndex();
        int availableEnd = series.getEndIndex();

        int requestedStart;
        int requestedEnd;
        boolean requestedEmpty;
        boolean lowerBoundBeforeAvailable;
        boolean upperBoundAfterAvailable;

        switch (window) {
        case AnalysisWindow.BarRange barRange:
            requestedStart = barRange.startIndexInclusive();
            requestedEnd = barRange.endIndexInclusive();
            requestedEmpty = false;
            lowerBoundBeforeAvailable = requestedStart < availableStart;
            upperBoundAfterAvailable = requestedEnd > availableEnd;
            break;
        case AnalysisWindow.LookbackBars lookbackBars:
            Instant lookbackBarsAsOf = context.asOf();
            Instant availableStartTimeForBars = series.getBar(availableStart).getEndTime();
            Instant availableEndExclusiveForBars = series.getBar(availableEnd).getEndTime().plusNanos(1);
            lowerBoundBeforeAvailable = lookbackBarsAsOf != null
                    && lookbackBarsAsOf.isBefore(availableStartTimeForBars);
            upperBoundAfterAvailable = lookbackBarsAsOf != null
                    && lookbackBarsAsOf.isAfter(availableEndExclusiveForBars);

            int lookbackBarsAnchor = lookbackBarsAsOf == null ? availableEnd
                    : findLastIndexAtOrBefore(series, lookbackBarsAsOf, availableStart, availableEnd);
            if (lookbackBarsAnchor < 0) {
                requestedStart = availableStart;
                requestedEnd = availableStart - 1;
                requestedEmpty = true;
                lowerBoundBeforeAvailable = true;
                break;
            }

            requestedStart = lookbackBarsAnchor - lookbackBars.barCount() + 1;
            requestedEnd = lookbackBarsAnchor;
            requestedEmpty = false;
            lowerBoundBeforeAvailable = lowerBoundBeforeAvailable || requestedStart < availableStart;
            upperBoundAfterAvailable = upperBoundAfterAvailable || requestedEnd > availableEnd;
            break;
        case AnalysisWindow.TimeRange timeRange:
            requestedStart = findFirstIndexAtOrAfter(series, timeRange.startInclusive(), availableStart, availableEnd);
            requestedEnd = findLastIndexBefore(series, timeRange.endExclusive(), availableStart, availableEnd);
            requestedEmpty = requestedStart < 0 || requestedEnd < 0 || requestedStart > requestedEnd;
            lowerBoundBeforeAvailable = timeRange.startInclusive().isBefore(series.getBar(availableStart).getEndTime());
            upperBoundAfterAvailable = timeRange.endExclusive()
                    .isAfter(series.getBar(availableEnd).getEndTime().plusNanos(1));
            if (requestedEmpty) {
                requestedStart = availableStart;
                requestedEnd = availableStart - 1;
            }
            break;
        case AnalysisWindow.LookbackDuration lookbackDuration:
            Instant endExclusive = context.asOf() != null ? context.asOf()
                    : series.getBar(availableEnd).getEndTime().plusNanos(1);
            Instant startInclusive = endExclusive.minus(lookbackDuration.duration());
            requestedStart = findFirstIndexAtOrAfter(series, startInclusive, availableStart, availableEnd);
            requestedEnd = findLastIndexBefore(series, endExclusive, availableStart, availableEnd);
            requestedEmpty = requestedStart < 0 || requestedEnd < 0 || requestedStart > requestedEnd;
            lowerBoundBeforeAvailable = startInclusive.isBefore(series.getBar(availableStart).getEndTime());
            upperBoundAfterAvailable = endExclusive.isAfter(series.getBar(availableEnd).getEndTime().plusNanos(1));
            if (requestedEmpty) {
                requestedStart = availableStart;
                requestedEnd = availableStart - 1;
            }
            break;
        }

        if (context.missingHistoryPolicy() == MissingHistoryPolicy.STRICT
                && (lowerBoundBeforeAvailable || upperBoundAfterAvailable)) {
            throw unavailableHistoryException(requestedStart, requestedEnd, availableStart, availableEnd);
        }

        int resolvedStart = requestedStart;
        int resolvedEnd = requestedEnd;
        if (context.missingHistoryPolicy() == MissingHistoryPolicy.CLAMP) {
            resolvedStart = Math.max(resolvedStart, availableStart);
            resolvedEnd = Math.min(resolvedEnd, availableEnd);
        }

        if (context.missingHistoryPolicy() == MissingHistoryPolicy.STRICT
                && (resolvedStart < availableStart || resolvedEnd > availableEnd)) {
            throw unavailableHistoryException(requestedStart, requestedEnd, availableStart, availableEnd);
        }

        if (requestedEmpty || resolvedStart > resolvedEnd) {
            int anchor = Math.min(Math.max(resolvedStart, availableStart), availableEnd);
            return new int[] { anchor, anchor, 0 };
        }
        return new int[] { resolvedStart, resolvedEnd, 1 };
    }

    private static IllegalArgumentException unavailableHistoryException(int requestedStart, int requestedEnd,
            int availableStart, int availableEnd) {
        String message = String.format("Requested window [%d, %d] is outside available series range [%d, %d]",
                requestedStart, requestedEnd, availableStart, availableEnd);
        return new IllegalArgumentException(message);
    }

    private static int findLastIndexAtOrBefore(BarSeries series, Instant asOf, int availableStart, int availableEnd) {
        for (int i = availableEnd; i >= availableStart; i--) {
            if (!series.getBar(i).getEndTime().isAfter(asOf)) {
                return i;
            }
        }
        return -1;
    }

    private static int findFirstIndexAtOrAfter(BarSeries series, Instant startInclusive, int availableStart,
            int availableEnd) {
        for (int i = availableStart; i <= availableEnd; i++) {
            if (!series.getBar(i).getEndTime().isBefore(startInclusive)) {
                return i;
            }
        }
        return -1;
    }

    private static int findLastIndexBefore(BarSeries series, Instant endExclusive, int availableStart,
            int availableEnd) {
        for (int i = availableEnd; i >= availableStart; i--) {
            if (series.getBar(i).getEndTime().isBefore(endExclusive)) {
                return i;
            }
        }
        return -1;
    }

    private static TradingRecord projectTradingRecord(BarSeries series, TradingRecord source, int start, int end,
            boolean hasBars, AnalysisContext context) {
        CostModel transactionCostModel = Objects.requireNonNullElseGet(source.getTransactionCostModel(),
                ZeroCostModel::new);
        CostModel holdingCostModel = Objects.requireNonNullElseGet(source.getHoldingCostModel(), ZeroCostModel::new);
        BaseTradingRecord projectedRecord = new WindowProjectedTradingRecord(source.getStartingType(), start, end,
                transactionCostModel, holdingCostModel);
        if (!hasBars) {
            return projectedRecord;
        }

        PositionInclusionPolicy inclusionPolicy = context.positionInclusionPolicy();
        List<Position> includedPositions = new ArrayList<>();
        for (Position position : source.getPositions()) {
            if (includeClosedPosition(position, start, end, inclusionPolicy)) {
                includedPositions.add(position);
            }
        }

        if (context.openPositionHandling() == OpenPositionHandling.MARK_TO_MARKET) {
            List<Position> openPositions = openPositionsForMarkToMarket(source, end);
            for (Position openPosition : openPositions) {
                Position syntheticPosition = createMarkToMarketPosition(series, openPosition, end);
                if (syntheticPosition != null
                        && includeClosedPosition(syntheticPosition, start, end, inclusionPolicy)) {
                    includedPositions.add(syntheticPosition);
                }
            }
        }

        includedPositions.sort(Comparator.comparingInt(position -> position.getExit().getIndex()));
        for (Position position : includedPositions) {
            projectedRecord.recordProjectedPosition(position, end);
        }
        return projectedRecord;
    }

    private static Position createMarkToMarketPosition(BarSeries series, Position currentPosition, int windowEndIndex) {
        if (!isOpenAtWindowEnd(currentPosition, windowEndIndex)) {
            return null;
        }

        Trade entryTrade = currentPosition.getEntry();
        Num amount = entryTrade.getAmount();
        Num closePrice = series.getBar(windowEndIndex).getClosePrice();
        CostModel transactionCostModel = entryTrade.getCostModel();
        Trade syntheticExit = entryTrade.isBuy()
                ? Trade.sellAt(windowEndIndex, closePrice, amount, transactionCostModel)
                : Trade.buyAt(windowEndIndex, closePrice, amount, transactionCostModel);
        return new Position(entryTrade, syntheticExit, transactionCostModel, currentPosition.getHoldingCostModel());
    }

    private static List<Position> openPositionsForMarkToMarket(TradingRecord source, int windowEndIndex) {
        List<Position> positions = new ArrayList<>();
        List<Position> openPositions = source.getOpenPositions();
        if (!openPositions.isEmpty()) {
            for (Position position : openPositions) {
                if (isOpenAtWindowEnd(position, windowEndIndex)) {
                    positions.add(position);
                }
            }
        } else {
            Position currentPosition = source.getCurrentPosition();
            if (currentPosition != null && currentPosition.isOpened()
                    && isOpenAtWindowEnd(currentPosition, windowEndIndex)) {
                positions.add(currentPosition);
            }
        }
        for (Position position : source.getPositions()) {
            if (position != null && position.isClosed() && isOpenAtWindowEnd(position, windowEndIndex)) {
                positions.add(position);
            }
        }
        return positions;
    }

    private static boolean isOpenAtWindowEnd(Position position, int windowEndIndex) {
        if (position == null || position.getEntry() == null || position.getEntry().getIndex() > windowEndIndex) {
            return false;
        }
        return !position.isClosed() || position.getExit().getIndex() > windowEndIndex;
    }

    private static boolean includeClosedPosition(Position position, int start, int end,
            PositionInclusionPolicy positionInclusionPolicy) {
        if (position == null || !position.isClosed()) {
            return false;
        }
        int entry = position.getEntry().getIndex();
        int exit = position.getExit().getIndex();
        return switch (positionInclusionPolicy) {
        case EXIT_IN_WINDOW -> exit >= start && exit <= end;
        case FULLY_CONTAINED -> entry >= start && exit <= end;
        };
    }

    /**
     * @param manager    具有买入类型的 K 线序列管理器；
     * @param strategies 一系列策略列表
     * @return 根据分析指标，最佳策略（在提供的策略中）
     */
    default Strategy chooseBest(BarSeriesManager manager, List<Strategy> strategies) {
        return chooseBest(manager, TradeType.BUY, strategies);
    }

    /**
     * @param manager    K 线序列管理器
     * @param tradeType  交易时段中第一笔交易的买入或卖出类型
     * @param strategies 一系列策略列表
     * @return 根据分析指标，最佳策略（在提供的策略中）
     */
    default Strategy chooseBest(BarSeriesManager manager, TradeType tradeType, List<Strategy> strategies) {
        Strategy bestStrategy = strategies.getFirst();
        Num bestCriterionValue = calculate(manager.getBarSeries(), manager.run(bestStrategy));

        for (int i = 1; i < strategies.size(); i++) {
            Strategy currentStrategy = strategies.get(i);
            Num currentCriterionValue = calculate(manager.getBarSeries(), manager.run(currentStrategy, tradeType));

            if (betterThan(currentCriterionValue, bestCriterionValue)) {
                bestStrategy = currentStrategy;
                bestCriterionValue = currentCriterionValue;
            }
        }

        return bestStrategy;
    }

    /**
     * @param criterionValue1 第一个值
     * @param criterionValue2 第二个数值
     * @return 如果第一个值比第二个值更优（根据所述分析指标），则返回 true；否则返回 false。
     */
    boolean betterThan(Num criterionValue1, Num criterionValue2);
}
