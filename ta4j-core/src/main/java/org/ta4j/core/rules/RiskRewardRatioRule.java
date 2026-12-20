/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 有一条规则用于检查价格/止损/目标配置是否满足最小的风险收益比。
 *
 * <p>
 * 此规则未使用 {@code tradingRecord}。
 *
 * @since 0.22.2
 */
public class RiskRewardRatioRule extends AbstractRule {

    private final Indicator<Num> priceIndicator;
    private final Indicator<Num> stopIndicator;
    private final Indicator<Num> targetIndicator;
    private final boolean bullish;
    private final Num minRiskReward;

    /**
     * 构造方法。
     *
     * @param priceIndicator  参考价指标
     * @param stopIndicator   停止价格指标
     * @param targetIndicator 目标价格指标
     * @param bullish         {@code true} 表示按看涨方向评估，{@code false} 表示按看跌方向评估
     * @param minRiskReward   可接受的最低风险收益比
     */
    public RiskRewardRatioRule(final Indicator<Num> priceIndicator, final Indicator<Num> stopIndicator,
            final Indicator<Num> targetIndicator, final boolean bullish, final Number minRiskReward) {
        this(priceIndicator, stopIndicator, targetIndicator, bullish,
                priceIndicator.getBarSeries().numFactory().numOf(minRiskReward));
    }

    /**
     * 构造方法。
     *
     * @param priceIndicator  参考价指标
     * @param stopIndicator   停止价格指标
     * @param targetIndicator 目标价格指标
     * @param bullish         {@code true} 表示按看涨方向评估，{@code false} 表示按看跌方向评估
     * @param minRiskReward   可接受的最低风险收益比
     */
    public RiskRewardRatioRule(final Indicator<Num> priceIndicator, final Indicator<Num> stopIndicator,
            final Indicator<Num> targetIndicator, final boolean bullish, final Num minRiskReward) {
        this.priceIndicator = Objects.requireNonNull(priceIndicator, "priceIndicator");
        this.stopIndicator = Objects.requireNonNull(stopIndicator, "stopIndicator");
        this.targetIndicator = Objects.requireNonNull(targetIndicator, "targetIndicator");
        this.minRiskReward = Objects.requireNonNull(minRiskReward, "minRiskReward");
        this.bullish = bullish;
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(final int index, final TradingRecord tradingRecord) {
        Num price = priceIndicator.getValue(index);
        Num stop = stopIndicator.getValue(index);
        Num target = targetIndicator.getValue(index);
        if (Num.isNaNOrNull(price) || Num.isNaNOrNull(stop) || Num.isNaNOrNull(target)) {
            traceDecision(index, false, price, stop, target, null, null, null, "nanInput");
            return false;
        }

        Num risk;
        Num reward;
        if (bullish) {
            if (!price.isGreaterThan(stop) || !target.isGreaterThan(price)) {
                String reason = !price.isGreaterThan(stop) ? "priceAtOrBelowStop" : "targetAtOrBelowPrice";
                traceDecision(index, false, price, stop, target, null, null, null, reason);
                return false;
            }
            risk = price.minus(stop);
            reward = target.minus(price);
        } else {
            if (!stop.isGreaterThan(price) || !price.isGreaterThan(target)) {
                String reason = !stop.isGreaterThan(price) ? "stopAtOrBelowPrice" : "targetAtOrAbovePrice";
                traceDecision(index, false, price, stop, target, null, null, null, reason);
                return false;
            }
            risk = stop.minus(price);
            reward = price.minus(target);
        }

        if (risk.isLessThanOrEqual(price.getNumFactory().zero())) {
            traceDecision(index, false, price, stop, target, risk, reward, null, "nonPositiveRisk");
            return false;
        }

        Num rr = reward.dividedBy(risk);
        boolean satisfied = rr.isGreaterThanOrEqual(minRiskReward);
        traceDecision(index, satisfied, price, stop, target, risk, reward, rr,
                satisfied ? "riskRewardMet" : "riskRewardBelowMinimum");
        return satisfied;
    }

    private void traceDecision(int index, boolean satisfied, Num price, Num stop, Num target, Num risk, Num reward,
            Num riskReward, String reason) {
        if (isTraceEnabled()) {
            traceIsSatisfied(index, satisfied,
                    traceContext("currentPrice", price, "stopPrice", stop, "targetPrice", target, "side", side(),
                            "risk", risk, "reward", reward, "riskReward", riskReward, "minRiskReward", minRiskReward,
                            "reason", reason));
        }
    }

    private String side() {
        return bullish ? "BUY" : "SELL";
    }
}
