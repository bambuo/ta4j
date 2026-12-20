/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Objects;

import org.ta4j.core.Bar;
import org.ta4j.core.Trade;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.TradingRecord;

/**
 * 一条规则，在指定类型的交易之后，等待 {@link Bar bars} 个周期。
 *
 * <p>
 * 在自上一次交易以来经过固定数量的 K 线后感到满意。
 *
 * <p>
 * 此规则使用 {@code tradingRecord}。
 */
public class WaitForRule extends AbstractRule {

    /** 等待的交易类型。 */
    private final TradeType tradeType;

    /** 需要等待的 K 线数量 */
    private final int numberOfBars;

    /**
     * 构造方法。
     *
     * @param tradeType    等待的交易类型
     * @param numberOfBars 需要等待的 K 线数量
     */
    public WaitForRule(TradeType tradeType, int numberOfBars) {
        this(validatedConfig(tradeType, numberOfBars));
    }

    private WaitForRule(Config config) {
        this.tradeType = config.tradeType();
        this.numberOfBars = config.numberOfBars();
    }

    private static Config validatedConfig(TradeType tradeType, int numberOfBars) {
        if (numberOfBars < 0) {
            throw new IllegalArgumentException("numberOfBars must be >= 0");
        }
        return new Config(Objects.requireNonNull(tradeType, "tradeType"), numberOfBars);
    }

    /** 此规则使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        boolean satisfied = false;
        // 没有交易记录，无需等待
        if (tradingRecord != null) {
            Trade lastTrade = tradingRecord.getLastTrade(tradeType);
            if (lastTrade != null) {
                int currentNumberOfBars = index - lastTrade.getIndex();
                satisfied = currentNumberOfBars >= numberOfBars;
            }
        }
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    private record Config(TradeType tradeType, int numberOfBars) {
    }
}
