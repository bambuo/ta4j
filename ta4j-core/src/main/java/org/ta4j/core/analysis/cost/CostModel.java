/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.cost;

import java.util.Arrays;
import java.util.Objects;

import org.ta4j.core.Position;
import org.ta4j.core.num.Num;

/**
 * 通过 {@code CostModel}，我们可以包括在开仓或平仓时可能产生的交易成本。
 */
public interface CostModel {

    /**
     * @param position   持仓
     * @param finalIndex 考虑未平仓头寸的索引上限
     * @return 单个 {@code position} 的交易成本
     */
    Num calculate(Position position, int finalIndex);

    /**
     * 计算包含范围内每个索引的累计成本；进入前的成本为零。
     *
     * @param position   需要评估的持仓
     * @param firstIndex 第一个索引，包括在内
     * @param finalIndex 则显示最后一个索引，包括在内
     * @return 累计成本；元素 0 位于 {@code firstIndex} 处
     * @throws IllegalArgumentException 如果波动范围为负值、反向或过长
     * @since 0.30.2
     */
    default Num[] calculate(Position position, int firstIndex, int finalIndex) {
        Objects.requireNonNull(position, "position");
        long length = (long) finalIndex - firstIndex + 1;
        if (firstIndex < 0 || finalIndex < firstIndex || length > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid index range");
        }
        Num[] costs = new Num[(int) length];
        if (position.getEntry() == null) {
            Arrays.fill(costs, calculate(position, firstIndex));
            return costs;
        }
        int entryIndex = position.getEntry().getIndex();
        Position openPosition = position;
        if (position.isClosed() && firstIndex < position.getExit().getIndex()) {
            openPosition = new Position(position.getEntry(), position.getTransactionCostModel(),
                    position.getHoldingCostModel());
        }
        Num zero = position.getEntry().getAmount().getNumFactory().zero();
        for (int offset = 0; offset < costs.length; offset++) {
            int index = firstIndex + offset;
            if (index < entryIndex) {
                costs[offset] = zero;
            } else {
                Position observed = position.isClosed() && index >= position.getExit().getIndex() ? position
                        : openPosition;
                costs[offset] = calculate(observed, index);
            }
        }
        return costs;
    }

    /**
     * @param position 持仓
     * @return 单个 {@code position} 的交易成本
     */
    Num calculate(Position position);

    /**
     * @param price  每单位资产的成交价
     * @param amount 交易数量（即交易资产的数量）
     * @return 已成交的 {@code amount} 的交易成本
     */
    Num calculate(Num price, Num amount);

    /**
     * 判断两个模型是否相等。
     *
     * @param otherModel
     * @return 如果 {@code this} 和 {@code otherModel} 相等，则结果为 true
     */
    boolean equals(CostModel otherModel);
}