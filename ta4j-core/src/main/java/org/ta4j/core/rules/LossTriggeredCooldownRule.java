/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.Position;
import org.ta4j.core.Rule;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.num.Num;

/**
 * 在亏损持仓之后，为可配置数量的 K 线添加新条目。
 *
 * <p>
 * 该规则会检查最新的已平仓头寸，并可选地进行按买入侧过滤，然后在冷却期结束前返回 {@code false}。重置规则可能会提前结束冷却期。
 * </p>
 *
 * @since 0.22.7
 */
public class LossTriggeredCooldownRule extends AbstractRule {

    private final Indicator<Num> cooldownBarsIndicator;
    private final Rule resetRule;
    private final TradeType tradeType;

    /**
     * 创建一个适用于任何开仓的冷却规则。
     *
     * @param series       K 线序列
     * @param cooldownBars K 线中的冷却长度
     * @since 0.22.7
     */
    public LossTriggeredCooldownRule(BarSeries series, Number cooldownBars) {
        this(series, cooldownBars, null, null);
    }

    /**
     * 创建一个冷却规则，并带有可选的重置规则和侧边过滤器。
     *
     * @param series       K 线序列
     * @param cooldownBars K 线中的冷却长度
     * @param resetRule    可以提前清除冷却期的可选规则
     * @param tradeType    可选的开仓侧边过滤器
     * @since 0.22.7
     */
    public LossTriggeredCooldownRule(BarSeries series, Number cooldownBars, Rule resetRule, TradeType tradeType) {
        this(new ConstantIndicator<>(Objects.requireNonNull(series, "series"), series.numFactory().numOf(cooldownBars)),
                resetRule, tradeType);
    }

    /**
     * 从明确的冷却指标中创建冷却规则。
     *
     * @param cooldownBarsIndicator 提供最小冷却时间的指标。
     * @param resetRule             可以提前清除冷却期的可选规则
     * @param tradeType             可选的开仓侧边过滤器
     * @since 0.22.7
     */
    public LossTriggeredCooldownRule(Indicator<Num> cooldownBarsIndicator, Rule resetRule, TradeType tradeType) {
        this.cooldownBarsIndicator = Objects.requireNonNull(cooldownBarsIndicator, "cooldownBarsIndicator");
        this.resetRule = resetRule == null ? null : RuleCopies.copy(resetRule);
        this.tradeType = tradeType;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.7
     */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        if (tradingRecord == null) {
            traceIsSatisfied(index, true);
            return true;
        }
        Position lastClosedPosition = findLastRelevantClosedPosition(tradingRecord.getPositions());
        if (lastClosedPosition == null || !lastClosedPosition.hasLoss()) {
            traceIsSatisfied(index, true);
            return true;
        }
        if (resetRule != null && resetRule.isSatisfied(index, tradingRecord)) {
            traceIsSatisfied(index, true);
            return true;
        }
        Num cooldownBars = cooldownBarsIndicator.getValue(index);
        Trade exit = lastClosedPosition.getExit();
        if (Num.isNaNOrNull(cooldownBars) || exit == null || index < exit.getIndex()) {
            traceIsSatisfied(index, false);
            return false;
        }
        Num elapsedBars = cooldownBars.getNumFactory().numOf(index - exit.getIndex());
        boolean satisfied = elapsedBars.isGreaterThanOrEqual(cooldownBars);
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    /**
     * @return 冷却时间-K 线指标。
     * @since 0.22.7
     */
    public Indicator<Num> getCooldownBarsIndicator() {
        return cooldownBarsIndicator;
    }

    /**
     * @return 可选的重置规则
     * @since 0.22.7
     */
    public Rule getResetRule() {
        return resetRule == null ? null : RuleCopies.copy(resetRule);
    }

    /**
     * @return 可选的侧边过滤器
     * @since 0.22.7
     */
    public TradeType getTradeType() {
        return tradeType;
    }

    private Position findLastRelevantClosedPosition(List<Position> positions) {
        for (int i = positions.size() - 1; i >= 0; i--) {
            Position position = positions.get(i);
            if (!position.isClosed()) {
                continue;
            }
            Trade entry = position.getEntry();
            if (tradeType != null && (entry == null || entry.getType() != tradeType)) {
                continue;
            }
            return position;
        }
        return null;
    }
}
