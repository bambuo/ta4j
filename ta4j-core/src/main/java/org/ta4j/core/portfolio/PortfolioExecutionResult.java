/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.portfolio;

import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.portfolio.PortfolioSnapshot.RebalanceStatus;

/**
 * 静态目标权重投资组合运行的最终结果
 *
 * <p>
 * {@link #toString()} 提供了简洁的摘要（日期范围、价值、收益率、成本、再平衡结果）；通过 {@link #getSnapshots()}
 * 可以查看每单位成本的完整历史记录。收益率是以小数表示的，{@code 0.05} 表示 5%。
 * </p>
 *
 * @since 0.25.1
 */
public final class PortfolioExecutionResult {

    private static final MathContext SUMMARY_PRECISION = new MathContext(6);

    private final PortfolioSeries series;
    private final PortfolioAllocation allocation;
    private final Num initialCash;
    private final List<PortfolioSnapshot> snapshots;
    private final Num totalTransactionCost;
    private final Num totalTradedNotional;
    private final Num totalTurnover;
    private final Map<RebalanceStatus, Integer> rebalanceCounts;

    PortfolioExecutionResult(PortfolioSeries series, PortfolioAllocation allocation, Num initialCash,
            List<PortfolioSnapshot> snapshots) {
        this.series = Objects.requireNonNull(series, "series");
        this.allocation = Objects.requireNonNull(allocation, "allocation");
        this.initialCash = Objects.requireNonNull(initialCash, "initialCash");
        this.snapshots = List.copyOf(snapshots);
        if (this.snapshots.isEmpty()) {
            throw new IllegalArgumentException("snapshots must not be empty");
        }
        Num zero = initialCash.getNumFactory().zero();
        Num costs = zero;
        Num traded = zero;
        Num turnover = zero;
        Map<RebalanceStatus, Integer> counts = new EnumMap<>(RebalanceStatus.class);
        for (RebalanceStatus status : RebalanceStatus.values()) {
            counts.put(status, 0);
        }
        for (PortfolioSnapshot snapshot : this.snapshots) {
            costs = costs.plus(snapshot.getTransactionCost());
            traded = traded.plus(snapshot.getTradedNotional());
            turnover = turnover.plus(snapshot.getTurnover());
            counts.merge(snapshot.getRebalanceStatus(), 1, Integer::sum);
        }
        this.totalTransactionCost = costs;
        this.totalTradedNotional = traded;
        this.totalTurnover = turnover;
        this.rebalanceCounts = counts;
    }

    /**
     * @return 对齐的投资组合系列
     * @since 0.25.1
     */
    public PortfolioSeries getPortfolioSeries() {
        return series;
    }

    /**
     * @return 目标分配在运行期间进行交易
     * @since 0.25.1
     */
    public PortfolioAllocation getAllocation() {
        return allocation;
    }

    /**
     * @return 投资组合中的初始现金数值。
     * @since 0.25.1
     */
    public Num getInitialCash() {
        return initialCash;
    }

    /**
     * @return 每个对齐的 K 线对应一个不可更改的快照，按时间顺序排列
     * @since 0.25.1
     */
    public List<PortfolioSnapshot> getSnapshots() {
        return snapshots;
    }

    /**
     * 返回那些再平衡结束时为 {@code status} 的快照，例如
     * {@code getSnapshots(RebalanceStatus.PARTIAL)}，用于审计那些无法恢复目标的再平衡过程。
     *
     * @param status 再平衡状态用于选择
     * @return 按时间顺序匹配快照，
     * @since 0.25.1
     */
    public List<PortfolioSnapshot> getSnapshots(RebalanceStatus status) {
        Objects.requireNonNull(status, "status");
        return snapshots.stream().filter(snapshot -> snapshot.getRebalanceStatus() == status).toList();
    }

    /**
     * @return 最终投资组合快照
     * @since 0.25.1
     */
    public PortfolioSnapshot getFinalSnapshot() {
        return snapshots.getLast();
    }

    /**
     * @return 最终投资组合价值
     * @since 0.25.1
     */
    public Num getFinalValue() {
        return getFinalSnapshot().getPortfolioValue();
    }

    /**
     * @return 从初始现金到最终价值的收益比例，扣除所有交易成本，包括初始投资的费用
     * @since 0.25.1
     */
    public Num getTotalReturn() {
        return getFinalValue().minus(initialCash).dividedBy(initialCash);
    }

    /**
     * @return 累计交易成本
     * @since 0.25.1
     */
    public Num getTotalTransactionCost() {
        return totalTransactionCost;
    }

    /**
     * @return 累计总交易金额（买入加卖出，不包括成本），以货币单位表示
     * @since 0.25.1
     */
    public Num getTotalTradedNotional() {
        return totalTradedNotional;
    }

    /**
     * @return 每个快照的 {@link PortfolioSnapshot#getTurnover() turnover ratio} 之和
     * @since 0.25.1
     */
    public Num getTotalTurnover() {
        return totalTurnover;
    }

    /**
     * @param status 再平衡状态计数
     * @return 以 {@code status} 结尾的 K 线数量
     * @since 0.25.1
     */
    public int getRebalanceCount(RebalanceStatus status) {
        return rebalanceCounts.get(Objects.requireNonNull(status, "status"));
    }

    /**
     * @return 在最终 K 线中呈现的实现资产权重，按投资组合顺序排列。
     * @since 0.25.1
     */
    public Map<String, Num> getFinalWeights() {
        return getFinalSnapshot().getAssetWeights();
    }

    /**
     * 将运行结果转换为现有 ta4j 指标和分析指标的投资组合价值（权益）序列，例如
     * {@code new EnterAndHoldCriterion(new NetReturnCriterion())} 或
     * {@code new EnterAndHoldCriterion(new MaximumDrawdownCriterion())}。
     *
     * <p>
     * 该序列比 {@link #getSnapshots()} 多一根 K 线：K 线 {@code 0} 是初始资本观察结果，结束于第一个对齐 K
     * 线的开始时间，因此初始投资的交易成本在回撤分析中可见。K 线 {@code i + 1} 包含了快照 {@code i}。
     * 所有历史价格记录（OHLC）均等于投资组合价值，且成交量为零。
     * </p>
     *
     * @param name 系列名称
     * @return 投资组合价值系列
     * @since 0.25.1
     */
    public BarSeries toPortfolioValueSeries(String name) {
        BarSeries valueSeries = new BaseBarSeriesBuilder().withName(name)
                .withNumFactory(initialCash.getNumFactory())
                .build();
        Duration firstPeriod = series.timePeriod(0);
        addValueBar(valueSeries, firstPeriod, series.getEndTimes().getFirst().minus(firstPeriod), initialCash);
        for (PortfolioSnapshot snapshot : snapshots) {
            addValueBar(valueSeries, series.timePeriod(snapshot.getIndex()), snapshot.getEndTime(),
                    snapshot.getPortfolioValue());
        }
        return valueSeries;
    }

    /**
     * 与 {@link #toPortfolioValueSeries(String)} 相同，但名称为 {@code "Portfolio value"}。
     *
     * @return 投资组合价值系列
     * @since 0.25.1
     */
    public BarSeries toPortfolioValueSeries() {
        return toPortfolioValueSeries("Portfolio value");
    }

    /**
     * @return 简洁摘要：对齐的日期范围、初始值和最终值、总收益率、成本、交易名义金额、再平衡的结果以及最终权重
     */
    @Override
    public String toString() {
        StringBuilder weights = new StringBuilder("{");
        for (Map.Entry<String, Num> entry : getFinalWeights().entrySet()) {
            weights.append(entry.getKey()).append('=').append(brief(entry.getValue())).append(", ");
        }
        weights.append("cash=").append(brief(getFinalSnapshot().getCashWeight())).append('}');
        Num totalReturn = getTotalReturn();
        return "PortfolioExecutionResult{bars=" + snapshots.size() + ", from=" + series.getEndTimes().getFirst()
                + ", to=" + series.getEndTimes().getLast() + ", initialCash=" + brief(initialCash) + ", finalValue="
                + brief(getFinalValue()) + ", totalReturn=" + brief(totalReturn) + " ("
                + brief(totalReturn.multipliedBy(totalReturn.getNumFactory().hundred())) + "%), transactionCost="
                + brief(totalTransactionCost) + ", tradedNotional=" + brief(totalTradedNotional) + ", rebalances="
                + rebalanceSummary() + ", finalWeights=" + weights + '}';
    }

    private String rebalanceSummary() {
        return "{completed=" + rebalanceCounts.get(RebalanceStatus.COMPLETED) + ", partial="
                + rebalanceCounts.get(RebalanceStatus.PARTIAL) + ", skipped="
                + rebalanceCounts.get(RebalanceStatus.SKIPPED) + '}';
    }

    private static String brief(Num value) {
        if (!Num.isFinite(value)) {
            return value.toString();
        }
        return value.bigDecimalValue().round(SUMMARY_PRECISION).stripTrailingZeros().toPlainString();
    }

    private static void addValueBar(BarSeries valueSeries, Duration timePeriod, Instant endTime, Num value) {
        valueSeries.barBuilder()
                .timePeriod(timePeriod)
                .endTime(endTime)
                .openPrice(value)
                .highPrice(value)
                .lowPrice(value)
                .closePrice(value)
                .volume(valueSeries.numFactory().zero())
                .add();
    }
}
