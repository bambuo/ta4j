/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.util.ConcurrentModificationException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.ReturnRepresentationPolicy;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 计算价格时间序列的收益率。
 * <p>
 * 收益率的计算与输出格式由 {@link ReturnRepresentation} 决定。使用
 * {@link ReturnRepresentation#LOG} 计算对数收益率，或使用
 * {@link ReturnRepresentation#DECIMAL}、{@link ReturnRepresentation#MULTIPLICATIVE}、{@link ReturnRepresentation#PERCENTAGE}
 * 分别以小数、增长因子和百分数表示算术收益率。
 * <p>
 * 未显式指定时，采用 {@link ReturnRepresentationPolicy#getDefaultRepresentation()}
 * 返回的默认表示方式。
 * <p>
 * 按索引计算并保存收益率，范围从获取序列时的起始索引到当时的逻辑结束索引。估值不会使用该范围之后的价格。若持仓在结束索引处仍未平仓，则按该处的收盘价估值，即使后来已平仓也不使用后续平仓价。若索引超出上述范围，{@link #getValue(int)}
 * 返回 {@link NaN#NaN}。
 *
 * @see ReturnRepresentation
 * @see ReturnRepresentationPolicy
 */
public class Returns implements PerformanceIndicator {

    private final ReturnRepresentation representation;
    private final EquityCurveMode equityCurveMode;

    /** K 线序列 */
    private final BarSeries barSeries;

    /**
     * 格式化前的原始收益率。
     * <p>
     * 当 {@code representation == LOG} 时存储对数收益率，否则以 DECIMAL 格式存储算术收益率（以 0 为基准，例如
     * 0.12 表示上涨 12%）。{@link #getRawValues()} 提供这些原始值，用于统计计算。
     */
    private final List<Num> rawValues;

    /**
     * 按配置的表示方式格式化后的收益率。
     * <p>
     * 计算过程中，算术收益率通过
     * {@link ReturnRepresentation#toRepresentationFromRateOfReturn(Num)}
     * 转换，对数收益率则直接返回。
     */
    private final List<Num> values;

    private final OffsetNumBuffer returnFactors;

    /**
     * 若持仓在保留窗口之前开仓，且首个保留位置以开仓价为基准计算收益率，则此标志为真。此时即使窗口内没有前一根 K 线的收盘价，首个位置的收益率仍有定义。
     */
    private boolean firstRetainedSlotSeeded;

    /**
     * 生成收益率缓冲区时记录的窗口。即使所引用的序列随后滚动前移，查找时也必须沿用原索引基准，否则旧收益率会被错误地分配给从未参与计算的 K 线。
     */
    private final AnalysisPositionSupport.Window window;

    /**
     * 构造方法。
     *
     * @param barSeries            K 线序列
     * @param tradingRecord        交易记录
     * @param finalIndex           计算未平仓头寸收益率时采用的截止索引
     * @param representation       收益率的表示方式，同时决定计算方法和输出格式
     * @param equityCurveMode      计算模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public Returns(BarSeries barSeries, TradingRecord tradingRecord, int finalIndex,
            ReturnRepresentation representation, EquityCurveMode equityCurveMode,
            OpenPositionHandling openPositionHandling) {
        this(barSeries, tradingRecord, finalIndex, representation, equityCurveMode, openPositionHandling, false);
    }

    private Returns(BarSeries barSeries, TradingRecord tradingRecord, int finalIndex,
            ReturnRepresentation representation, EquityCurveMode equityCurveMode,
            OpenPositionHandling openPositionHandling, boolean useRecordEnd) {
        this.barSeries = Objects.requireNonNull(barSeries, "barSeries");
        this.representation = Objects.requireNonNull(representation);
        this.equityCurveMode = Objects.requireNonNull(equityCurveMode);
        TradingRecord record = Objects.requireNonNull(tradingRecord);
        OpenPositionHandling handling = Objects.requireNonNull(openPositionHandling);
        Materialized materialized = AnalysisPositionSupport.materialize(this, barSeries, record, 0, finalIndex,
                useRecordEnd, false, true, handling, (captured, positions, costs) -> {
                    Num initial = this.representation == ReturnRepresentation.LOG ? this.barSeries.numFactory().zero()
                            : this.barSeries.numFactory().one();
                    OffsetNumBuffer factors = AnalysisPositionSupport.buffer(captured, initial, NaN.NaN);
                    boolean seeded = false;
                    for (Position position : positions) {
                        seeded |= calculatePosition(position, captured.finalIndex(), captured, factors,
                                costs.get(position));
                    }
                    return new Materialized(captured, factors, seeded);
                });
        this.window = materialized.window();
        this.returnFactors = materialized.factors();
        this.firstRetainedSlotSeeded = materialized.firstRetainedSlotSeeded();
        this.rawValues = new ArrayList<>(returnFactors.size());
        this.values = new ArrayList<>(returnFactors.size());
        buildReturns();
    }

    /**
     * 单次计算得到的增长因子及首项初始化标志。两者一同保存，确保放弃本次计算时不会残留已设置的标志。
     */
    private record Materialized(AnalysisPositionSupport.Window window, OffsetNumBuffer factors,
            boolean firstRetainedSlotSeeded) {
    }

    /**
     * 使用 {@link ReturnRepresentationPolicy#getDefaultRepresentation()}
     * 提供的默认收益率表示方式。
     *
     * @param barSeries K 线序列
     * @param position  单笔持仓
     */
    public Returns(BarSeries barSeries, Position position) {
        this(barSeries, position, ReturnRepresentationPolicy.getDefaultRepresentation(),
                EquityCurveMode.MARK_TO_MARKET);
    }

    /**
     * 使用 {@link ReturnRepresentationPolicy#getDefaultRepresentation()}
     * 提供的默认收益率表示方式。
     *
     * @param barSeries       K 线序列
     * @param position        单笔持仓
     * @param equityCurveMode 计算模式
     * @since 0.22.2
     */
    public Returns(BarSeries barSeries, Position position, EquityCurveMode equityCurveMode) {
        this(barSeries, position, ReturnRepresentationPolicy.getDefaultRepresentation(), equityCurveMode);
    }

    /**
     * 构造方法。
     *
     * @param barSeries      K 线序列
     * @param position       单笔持仓
     * @param representation 收益率的表示方式，同时决定计算方法和输出格式
     */
    public Returns(BarSeries barSeries, Position position, ReturnRepresentation representation) {
        this(barSeries, position, representation, EquityCurveMode.MARK_TO_MARKET);
    }

    /**
     * 构造方法。
     *
     * @param barSeries       K 线序列
     * @param position        单笔持仓
     * @param representation  收益率的表示方式，同时决定计算方法和输出格式
     * @param equityCurveMode 计算模式
     * @since 0.22.2
     */
    public Returns(BarSeries barSeries, Position position, ReturnRepresentation representation,
            EquityCurveMode equityCurveMode) {
        this(barSeries, new BaseTradingRecord(position), representation, equityCurveMode);
    }

    /**
     * 构造方法。
     *
     * @param barSeries       K 线序列
     * @param tradingRecord   交易记录
     * @param representation  收益率的表示方式，同时决定计算方法和输出格式
     * @param equityCurveMode 计算模式
     * @since 0.22.2
     */
    public Returns(BarSeries barSeries, TradingRecord tradingRecord, ReturnRepresentation representation,
            EquityCurveMode equityCurveMode) {
        this(barSeries, tradingRecord, 0, representation, equityCurveMode, OpenPositionHandling.MARK_TO_MARKET, true);
    }

    /**
     * 使用 {@link ReturnRepresentationPolicy#getDefaultRepresentation()}
     * 提供的默认收益率表示方式。
     *
     * @param barSeries     K 线序列
     * @param tradingRecord 交易记录
     */
    public Returns(BarSeries barSeries, TradingRecord tradingRecord) {
        this(barSeries, tradingRecord, ReturnRepresentationPolicy.getDefaultRepresentation(),
                EquityCurveMode.MARK_TO_MARKET);
    }

    /**
     * 使用 {@link ReturnRepresentationPolicy#getDefaultRepresentation()}
     * 提供的默认收益率表示方式。
     *
     * @param barSeries       K 线序列
     * @param tradingRecord   交易记录
     * @param equityCurveMode 计算模式
     * @since 0.22.2
     */
    public Returns(BarSeries barSeries, TradingRecord tradingRecord, EquityCurveMode equityCurveMode) {
        this(barSeries, tradingRecord, ReturnRepresentationPolicy.getDefaultRepresentation(), equityCurveMode);
    }

    /**
     * 构造方法。
     *
     * @param barSeries      K 线序列
     * @param tradingRecord  交易记录
     * @param representation 收益率的表示方式，同时决定计算方法和输出格式
     */
    public Returns(BarSeries barSeries, TradingRecord tradingRecord, ReturnRepresentation representation) {
        this(barSeries, tradingRecord, representation, EquityCurveMode.MARK_TO_MARKET);
    }

    /**
     * 构造方法。
     *
     * @param barSeries            K 线序列
     * @param tradingRecord        交易记录
     * @param representation       收益率的表示方式，同时决定计算方法和输出格式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public Returns(BarSeries barSeries, TradingRecord tradingRecord, ReturnRepresentation representation,
            OpenPositionHandling openPositionHandling) {
        this(barSeries, tradingRecord, 0, representation, EquityCurveMode.MARK_TO_MARKET, openPositionHandling, true);
    }

    /**
     * 构造方法。
     *
     * @param barSeries            K 线序列
     * @param tradingRecord        交易记录
     * @param representation       收益率的表示方式，同时决定计算方法和输出格式
     * @param equityCurveMode      计算模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public Returns(BarSeries barSeries, TradingRecord tradingRecord, ReturnRepresentation representation,
            EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling) {
        this(barSeries, tradingRecord, 0, representation, equityCurveMode, openPositionHandling, true);
    }

    /**
     * @return 按配置的表示方式输出的收益率
     */
    public List<Num> getValues() {
        return List.copyOf(values);
    }

    /**
     * @param index K 线索引
     * @return 指定索引处按配置格式表示的收益率。若超出本实例已计算并保存的范围，则返回 {@link NaN#NaN}
     */
    @Override
    public Num getValue(int index) {
        long position = (long) index - window.beginIndex();
        if (position < 0 || position >= values.size()) {
            return NaN.NaN;
        }
        return values.get((int) position);
    }

    /**
     * @return 已保存窗口内格式化后的收益率，不受原序列后续边界变化的影响
     * @since 0.25.1
     */
    @Override
    public Stream<Num> stream() {
        return values.stream();
    }

    /**
     * @return 格式化前的原始收益率
     */
    public List<Num> getRawValues() {
        return List.copyOf(rawValues);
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
     * @return 已计算并保存的收益率数量。仅当首项因缺少前收盘价而用作占位符、没有实际收益率时，才将其排除
     */
    public int getSize() {
        if (returnFactors.isEmpty()) {
            return 0;
        }
        return returnFactors.size() - (firstRetainedSlotSeeded ? 0 : 1);
    }

    /**
     * 计算单笔持仓的收益率。
     *
     * @param position   单笔持仓
     * @param finalIndex 计算未平仓头寸收益率时采用的截止索引
     * @throws ConcurrentModificationException 若生成曲线时使用的 K 线此后被移除、替换或更新，则抛出此异常
     * @since 0.22.2
     */
    @Override
    public void calculatePosition(Position position, int finalIndex) {
        AnalysisPositionSupport.PricedPosition priced = AnalysisPositionSupport.pricePosition(this, barSeries, position,
                finalIndex, window, false);
        if (priced == null) {
            return;
        }
        boolean[] seeded = new boolean[1];
        AnalysisPositionSupport.updateCapturedCurve(barSeries, window, priced, returnFactors,
                staged -> seeded[0] = calculatePosition(position, finalIndex, window, staged, priced));
        // 仅在暂存的增长因子已校验并发布后执行。
        firstRetainedSlotSeeded |= seeded[0];
        rawValues.clear();
        values.clear();
        buildReturns();
    }

    /**
     * 将一笔持仓的收益率合并到 {@code factors} 中。
     *
     * @return 是否已将收益率写入第一个保留的槽位
     */
    private boolean calculatePosition(Position position, int finalIndex, AnalysisPositionSupport.Window captured,
            OffsetNumBuffer factors, AnalysisPositionSupport.PricedPosition priced) {
        Trade entry = position.getEntry();
        if (entry == null) {
            return false;
        }
        // 即便对有界曲线请求更晚的截止索引，估值也只计算到已捕获的最后一根 K 线。
        int lastCapturedIndex = captured.bufferEndIndex();
        int entryIndex = entry.getIndex();
        if (entryIndex > finalIndex || entryIndex > lastCapturedIndex) {
            return false;
        }
        int endIndex = determineEndIndex(position, finalIndex, lastCapturedIndex);
        int seriesBegin = captured.beginIndex();
        if (endIndex < seriesBegin) {
            return false;
        }

        boolean isLongTrade = entry.isBuy();
        if (equityCurveMode == EquityCurveMode.MARK_TO_MARKET) {
            boolean[] seeded = new boolean[1];
            AnalysisPositionSupport.ExitMark exit = AnalysisPositionSupport.markToMarket(this, barSeries, position,
                    priced, endIndex, seriesBegin, endIndex - 1,
                    (index, netPrice, previousPrice) -> seeded[0] |= combineReturnAtIndex(index,
                            strategyReturn(calculateReturn(netPrice, previousPrice), isLongTrade), captured, factors));
            return combineReturnAtIndex(endIndex,
                    strategyReturn(calculateReturn(exit.netPrice(), exit.previousPrice()), isLongTrade), captured,
                    factors) | seeded[0];
        }

        Trade exit = position.getExit();
        if (exit != null && endIndex >= exit.getIndex()) {
            Num netExit = addCost(exit.getNetPrice(), priced.holdingCostPerAsset(entry.getAmount()), isLongTrade);
            return combineReturnAtIndex(exit.getIndex(),
                    strategyReturn(calculateReturn(netExit, entry.getNetPrice()), isLongTrade), captured, factors);
        }
        return false;
    }

    /**
     * @return 此收益率序列使用的权益曲线模式
     * @since 0.22.2
     */
    @Override
    public EquityCurveMode getEquityCurveMode() {
        return equityCurveMode;
    }

    /**
     * 计算两个价格之间的原始收益率。
     *
     * @param xNew 新价格
     * @param xOld 旧价格
     * @return 原始收益率，表示方式为 LOG 时是对数收益率，其他情况下是算术收益率
     */
    private Num calculateReturn(Num xNew, Num xOld) {
        if (representation == ReturnRepresentation.LOG) {
            // r_i = ln(P_i/P_(i-1))
            return (xNew.dividedBy(xOld)).log();
        }
        // r_i = P_i/P_(i-1) - 1（算术收益率，采用十进制格式）
        Num one = barSeries.numFactory().one();
        return xNew.dividedBy(xOld).minus(one);
    }

    private Num toFactor(Num strategyReturn) {
        Num one = barSeries.numFactory().one();
        return strategyReturn.plus(one);
    }

    /** 根据持仓方向确定价格收益率的正负号，价格下跌时空头持仓获利。 */
    private Num strategyReturn(Num rawReturn, boolean isLongTrade) {
        return isLongTrade ? rawReturn : rawReturn.multipliedBy(barSeries.numFactory().minusOne());
    }

    /**
     * 将一个收益率合并到 {@code factors} 中。
     *
     * @return 是否已将实际收益率写入首个保留位置。若持仓在第一根保留的 K 线上平仓，则可能在同一根 K 线上开仓，也可能在窗口之前开仓并按该 K
     *         线收盘价估值
     */
    private boolean combineReturnAtIndex(int index, Num strategyReturn, AnalysisPositionSupport.Window captured,
            OffsetNumBuffer factors) {
        if (!factors.contains(index)) {
            return false;
        }
        if (representation == ReturnRepresentation.LOG) {
            factors.add(index, strategyReturn);
        } else {
            factors.multiply(index, toFactor(strategyReturn));
        }
        return index == captured.beginIndex();
    }

    private void buildReturns() {
        Num one = barSeries.numFactory().one();
        for (int i = 0; i < returnFactors.size(); i++) {
            if (i == 0 && !firstRetainedSlotSeeded) {
                // 窗口内第一根保留的 K 线没有前收盘价。
                // 窗口开始前已开仓的持仓以该 K 线的收盘价为估值基准。
                rawValues.add(NaN.NaN);
                values.add(NaN.NaN);
            } else if (representation == ReturnRepresentation.LOG) {
                Num logReturn = returnFactors.at(i);
                rawValues.add(logReturn);
                values.add(logReturn);
            } else {
                Num rawReturn = returnFactors.at(i).minus(one);
                rawValues.add(rawReturn);
                values.add(representation.toRepresentationFromRateOfReturn(rawReturn));
            }
        }
    }

}
