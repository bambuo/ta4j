/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.portfolio;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * 在某一 K 线结束时，不进行任何再平衡操作，保持不可变的投资组合状态。
 *
 * <p>
 * 返回和权重都是小数形式（{@code 0.05} 表示 5%）。持仓是以对齐的收盘价计算的单位，仅限做多。
 * </p>
 *
 * @since 0.25.1
 */
public final class PortfolioSnapshot {

    /**
     * 在某一合并的 K 线中，再平衡决策的结果。
     *
     * @since 0.25.1
     */
    public enum RebalanceStatus {

        /** 再平衡政策并未选择这一 K 线；因此没有进行任何交易。 */
        NOT_SCHEDULED,

        /**
         * 每项资产及其现金余额在成本后的投资组合价值目标权重时结束（在持仓量已确定的情况下，可能无需进行交易）。
         */
        COMPLETED,

        /**
         * 虽然交易已经完成，但由于交易成本或可用现金的限制，未能实现每个目标；实际达到的权重与目标值存在差异。
         */
        PARTIAL,

        /**
         * 在交易成本之后，目标未能实现，因此没有进行任何交易，持仓保持不变（例如，当固定费用超过再平衡所能带来的收益时）。
         */
        SKIPPED
    }

    private final int index;
    private final Instant endTime;
    private final Map<String, Num> prices;
    private final Map<String, Num> holdings;
    private final Num cash;
    private final Num portfolioValue;
    private final Num periodReturn;
    private final Num transactionCost;
    private final Num tradedNotional;
    private final Num turnover;
    private final RebalanceStatus rebalanceStatus;

    PortfolioSnapshot(int index, Instant endTime, Map<String, Num> prices, Map<String, Num> holdings, Num cash,
            Num portfolioValue, Num periodReturn, Num transactionCost, Num tradedNotional, Num turnover,
            RebalanceStatus rebalanceStatus) {
        this.index = index;
        this.endTime = Objects.requireNonNull(endTime, "endTime");
        this.prices = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(prices, "prices")));
        this.holdings = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(holdings, "holdings")));
        this.cash = Objects.requireNonNull(cash, "cash");
        this.portfolioValue = Objects.requireNonNull(portfolioValue, "portfolioValue");
        this.periodReturn = Objects.requireNonNull(periodReturn, "periodReturn");
        this.transactionCost = Objects.requireNonNull(transactionCost, "transactionCost");
        this.tradedNotional = Objects.requireNonNull(tradedNotional, "tradedNotional");
        this.turnover = Objects.requireNonNull(turnover, "turnover");
        this.rebalanceStatus = Objects.requireNonNull(rebalanceStatus, "rebalanceStatus");
    }

    /**
     * @return 投资组合序列对齐后的索引
     * @since 0.25.1
     */
    public int getIndex() {
        return index;
    }

    /**
     * @return 对齐的 K 线结束时间
     * @since 0.25.1
     */
    public Instant getEndTime() {
        return endTime;
    }

    /**
     * @return 用于交易和估值的收盘价，按投资组合顺序排列
     * @since 0.25.1
     */
    public Map<String, Num> getPrices() {
        return prices;
    }

    /**
     * @return 在任何再平衡后持有的资产单位，按投资组合顺序排列
     * @since 0.25.1
     */
    public Map<String, Num> getHoldings() {
        return holdings;
    }

    /**
     * @return 在任何再平衡和交易成本后的现金
     * @since 0.25.1
     */
    public Num getCash() {
        return cash;
    }

    /**
     * @return 以收盘价标记的现金与持仓。
     * @since 0.25.1
     */
    public Num getPortfolioValue() {
        return portfolioValue;
    }

    /**
     * @return 自上一个快照点以来的部分收益（或自第一个快照点的初始现金开始以来的收益），扣除交易成本
     * @since 0.25.1
     */
    public Num getPeriodReturn() {
        return periodReturn;
    }

    /**
     * @return 该 K 线中支付的交易成本
     * @since 0.25.1
     */
    public Num getTransactionCost() {
        return transactionCost;
    }

    /**
     * @return 当前 K 线内的名义成交总额（买卖金额相加，不含成本），以货币单位计
     * @since 0.25.1
     */
    public Num getTradedNotional() {
        return tradedNotional;
    }

    /**
     * 返回双向周转率：{@link #getTradedNotional()} 除以该交易时段前的投资组合价值。完全投入的资产配置的初始投资，其周转率为
     * {@code 1}。
     *
     * @return 交易额占交易前投资组合价值的比例
     * @since 0.25.1
     */
    public Num getTurnover() {
        return turnover;
    }

    /**
     * @return 当前 K 线的再平衡决策结果
     * @since 0.25.1
     */
    public RebalanceStatus getRebalanceStatus() {
        return rebalanceStatus;
    }

    /**
     * 返回一个资产的市价。
     *
     * @param asset 资产名称
     * @return 资产价值
     * @throws IllegalArgumentException 如果资产不在投资组合中
     * @since 0.25.1
     */
    public Num getAssetValue(String asset) {
        Objects.requireNonNull(asset, "asset");
        Num holding = holdings.get(asset);
        if (holding == null) {
            throw new IllegalArgumentException("asset is not in this portfolio: " + asset);
        }
        return prices.get(asset).multipliedBy(holding);
    }

    /**
     * 返回某一资产所达到的权重。
     *
     * @param asset 资产名称
     * @return 资产价值占投资组合价值的比例，当投资组合价值为零时，该值为零
     * @throws IllegalArgumentException 如果资产不在投资组合中
     * @since 0.25.1
     */
    public Num getAssetWeight(String asset) {
        Num assetValue = getAssetValue(asset);
        if (portfolioValue.isZero()) {
            return portfolioValue.getNumFactory().zero();
        }
        return assetValue.dividedBy(portfolioValue);
    }

    /**
     * @return 按投资组合顺序呈现的实现资产权重；与 {@link PortfolioAllocation#getTargetWeights()}
     *         进行比较。
     * @since 0.25.1
     */
    public Map<String, Num> getAssetWeights() {
        Map<String, Num> weights = new LinkedHashMap<>((int) Math.ceil(holdings.size() / 0.75f));
        if (portfolioValue.isZero()) {
            Num zero = portfolioValue.getNumFactory().zero();
            for (String asset : holdings.keySet()) {
                weights.put(asset, zero);
            }
        } else {
            for (Map.Entry<String, Num> entry : holdings.entrySet()) {
                String asset = entry.getKey();
                Num holding = entry.getValue();
                Num price = prices.get(asset);
                Num assetValue = price.multipliedBy(holding);
                weights.put(asset, assetValue.dividedBy(portfolioValue));
            }
        }
        return Collections.unmodifiableMap(weights);
    }

    /**
     * @return 资产占投资组合价值的百分比，当投资组合价值为零时，该值为零
     * @since 0.25.1
     */
    public Num getCashWeight() {
        if (portfolioValue.isZero()) {
            return portfolioValue.getNumFactory().zero();
        }
        return cash.dividedBy(portfolioValue);
    }

    /**
     * @return 此快照的简洁一行描述。
     */
    @Override
    public String toString() {
        return "PortfolioSnapshot{index=" + index + ", endTime=" + endTime + ", value=" + portfolioValue + ", cash="
                + cash + ", periodReturn=" + periodReturn + ", transactionCost=" + transactionCost + ", tradedNotional="
                + tradedNotional + ", rebalance=" + rebalanceStatus + '}';
    }
}
