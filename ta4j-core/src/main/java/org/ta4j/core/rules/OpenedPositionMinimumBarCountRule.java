/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;

/**
 * 一条规则，用于设定不应关闭的未平仓头寸的最小 K 线数量。
 *
 * <p>
 * 仅针对平仓规则时，使用此规则才有意义。对于开仓规则，{@link OpenedPositionMinimumBarCountRule#isSatisfied(int, TradingRecord)}
 * 始终返回 {@code false}。
 *
 * <p>
 * 此规则使用 {@code tradingRecord}。
 */
public class OpenedPositionMinimumBarCountRule extends AbstractRule {

    /**
     * 开仓后必须持有的最少 K 线根数，在此之前不得平仓。
     */
    private final int barCount;

    /**
     * 构造方法。
     *
     * @param barCount {@link #barCount}
     */
    public OpenedPositionMinimumBarCountRule(int barCount) {
        this(validatedConfig(barCount));
    }

    private OpenedPositionMinimumBarCountRule(Config config) {
        this.barCount = config.barCount();
    }

    private static Config validatedConfig(int barCount) {
        if (barCount < 1) {
            throw new IllegalArgumentException("Bar count must be positive");
        }
        return new Config(barCount);
    }

    /**
     * 此规则使用 {@code tradingRecord}。
     *
     * @param index         K 线索引
     * @param tradingRecord 所需的交易历史记录
     * @return 如果已打开的交易达到 {@link #barCount}，则返回 true，否则返回 false
     */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        boolean satisfied = false;
        if (tradingRecord != null) {
            Position currentPosition = tradingRecord.getCurrentPosition();
            if (currentPosition != null && currentPosition.isOpened() && currentPosition.getEntry() != null) {
                int entryIndex = currentPosition.getEntry().getIndex();
                int currentBarCount = index - entryIndex;
                satisfied = currentBarCount >= barCount;
            }
        }
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    /** @return {@link #barCount} */
    public int getBarCount() {
        return barCount;
    }

    private record Config(int barCount) {
    }
}
