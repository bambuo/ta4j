/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Position;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.criteria.pnl.NetReturnCriterion;
import org.ta4j.core.num.Num;

/**
 * 开仓并持有分析指标
 *
 * <p>
 * 计算基于“开仓并持有”策略的 {@link AnalysisCriterion criterion}：
 *
 * <ul>
 * <li>对于 {@link #tradeType} 等于 {@link TradeType#BUY}
 * 的情况：以第一个柱子的收盘价买入，以最后一个柱子的收盘价卖出。
 * <li>对于 {@link #tradeType} = {@link TradeType#SELL}：以第一根 K 线的收盘价卖出，并以最后一根 K
 * 线的收盘价买入。
 * <li>如果 {@code barSeries} 为空，则返回 {@code 1}，因为投资没有变化，仍然为 100%。
 * </ul>
 *
 * @see <a href=
 *      "http://en.wikipedia.org/wiki/Buy_and_hold">http://en.wikipedia.org/wiki/Buy_and_hold</a>
 */
public class EnterAndHoldCriterion extends AbstractAnalysisCriterion {

    /**
     * 用于持有开仓持仓的资金数额。
     */
    private final BigDecimal amount;
    private final TradeType tradeType;
    private final AnalysisCriterion criterion;

    /**
     * {@link NetReturnCriterion}（以基数为基础）来自一种买入并持有的策略，其 {@link #amount} 为 {@code 1}。
     *
     * @return 开仓并持有策略的收益率分析指标
     */
    public static EnterAndHoldCriterion enterAndHoldReturnCriterion() {
        return new EnterAndHoldCriterion(TradeType.BUY, new NetReturnCriterion(ReturnRepresentation.MULTIPLICATIVE));
    }

    /**
     * 构造方法用于执行买入并持有策略，其中 {@link #amount} 为 {@code 1}。
     *
     * @param criterion {@link AnalysisCriterion criterion} 用于计算
     * @throws IllegalArgumentException 当 {@code criterion}
     *                                  本身就是开仓并持有策略的收益率分析指标或相对收益率分析指标时抛出
     */
    public EnterAndHoldCriterion(AnalysisCriterion criterion) {
        this(validatedConfig(TradeType.BUY, criterion, BigDecimal.ONE));
    }

    /**
     * 构造方法，其 {@link #amount} 为 {@code 1}。
     *
     * @param tradeType 第 {@link TradeType} 个用于开仓
     * @param criterion {@link AnalysisCriterion criterion} 用于计算
     * @throws IllegalArgumentException 当 {@code criterion}
     *                                  本身就是开仓并持有策略的收益率分析指标或相对收益率分析指标时抛出
     */
    public EnterAndHoldCriterion(TradeType tradeType, AnalysisCriterion criterion) {
        this(validatedConfig(tradeType, criterion, BigDecimal.ONE));
    }

    /**
     * 构造方法。
     *
     * @param tradeType 第 {@link TradeType} 个用于开仓
     * @param criterion {@link AnalysisCriterion criterion} 用于计算
     * @param amount    用于持有开仓持仓的资金数额。
     * @throws IllegalArgumentException 当 {@code criterion}
     *                                  本身就是开仓并持有策略的收益率分析指标或相对收益率分析指标时抛出
     * @throws NullPointerException     如果 {@code amount} 等于 {@code null}
     */
    public EnterAndHoldCriterion(TradeType tradeType, AnalysisCriterion criterion, BigDecimal amount) {
        this(validatedConfig(tradeType, criterion, amount));
    }

    private EnterAndHoldCriterion(Config config) {
        this.tradeType = config.tradeType();
        this.criterion = config.criterion();
        this.amount = config.amount();
    }

    private static Config validatedConfig(TradeType tradeType, AnalysisCriterion criterion, BigDecimal amount) {
        AnalysisCriterion validatedCriterion = Objects.requireNonNull(criterion, "criterion");
        if (criterion instanceof EnterAndHoldCriterion) {
            throw new IllegalArgumentException("Criterion cannot be an instance of EnterAndHoldCriterion.");
        }
        if (criterion instanceof ActiveReturnCriterion) {
            throw new IllegalArgumentException("Criterion cannot be an instance of ActiveReturnCriterion.");
        }
        if (criterion instanceof ActiveReturnVersusEnterAndHoldCriterion) {
            throw new IllegalArgumentException(
                    "Criterion cannot be an instance of ActiveReturnVersusEnterAndHoldCriterion.");
        }
        if (criterion instanceof VersusEnterAndHoldCriterion) {
            throw new IllegalArgumentException("Criterion cannot be an instance of VersusEnterAndHoldCriterion.");
        }
        return new Config(Objects.requireNonNull(tradeType, "tradeType"), validatedCriterion,
                Objects.requireNonNull(amount));
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        var beginIndex = position.getEntry().getIndex();
        var endIndex = series.getEndIndex();
        return criterion.calculate(series, createEnterAndHoldTrade(series, beginIndex, endIndex));
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        if (series.isEmpty()) {
            return series.numFactory().one();
        }
        return criterion.calculate(series, createEnterAndHoldTradingRecord(series, tradingRecord));
    }

    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterion.betterThan(criterionValue1, criterionValue2);
    }

    @Override
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        if (criterion instanceof AbstractAnalysisCriterion) {
            return ((AbstractAnalysisCriterion) criterion).getReturnRepresentation();
        }
        return Optional.empty();
    }

    AnalysisCriterion getCriterion() {
        return criterion;
    }

    private Position createEnterAndHoldTrade(BarSeries series, int beginIndex, int endIndex) {
        var position = new Position(tradeType);
        var entryAmount = series.numFactory().numOf(amount);
        position.operate(beginIndex, series.getBar(beginIndex).getClosePrice(), entryAmount);
        position.operate(endIndex, series.getBar(endIndex).getClosePrice(), entryAmount);
        return position;
    }

    private TradingRecord createEnterAndHoldTradingRecord(BarSeries series, TradingRecord source) {
        var txCostModel = Objects.requireNonNullElseGet(source.getTransactionCostModel(), ZeroCostModel::new);
        var holdingCostModel = Objects.requireNonNullElseGet(source.getHoldingCostModel(), ZeroCostModel::new);

        var record = new BaseTradingRecord(tradeType, txCostModel, holdingCostModel);
        var amountNum = series.numFactory().numOf(amount);
        var beginIndex = source.getStartIndex(series);
        var endIndex = source.getEndIndex(series);
        record.enter(beginIndex, series.getBar(beginIndex).getClosePrice(), amountNum);
        record.exit(endIndex, series.getBar(endIndex).getClosePrice(), amountNum);
        return record;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " of " + criterion.getClass().getSimpleName();
    }

    private record Config(TradeType tradeType, AnalysisCriterion criterion, BigDecimal amount) {
    }
}
