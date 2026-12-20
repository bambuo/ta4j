/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.portfolio;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.portfolio.PortfolioSnapshot.RebalanceStatus;

/**
 * 在 {@link PortfolioSeries} 时间跨度内，进行确定性的静态目标权重回测。
 *
 * <p>
 * 与 ta4j 的单序列 {@code BarSeriesManager} 类似，构造方法负责处理序列级别的配置（数据和交易成本），而每个
 * {@code run(...)} 调用则提供分配方案、初始资本以及再平衡的时间表，这使得并行比较变得自然：
 * </p>
 *
 * <pre>{@code
 * PortfolioSeriesManager manager = new PortfolioSeriesManager(new PortfolioSeries(spy, tlt),
 *         new LinearTransactionCostModel(0.001));
 * PortfolioExecutionResult buyAndHold = manager.run(new PortfolioAllocation(Map.of("SPY", 0.6, "TLT", 0.4)), 10_000);
 * PortfolioExecutionResult monthly = manager.run(new PortfolioAllocation(Map.of("SPY", 0.6, "TLT", 0.4)), 10_000,
 *         RebalancePolicy.firstBarOf(ChronoUnit.MONTHS, ZoneOffset.UTC));
 * }</pre>
 *
 * <p>
 * <b>会计模型.</b> 投资组合最初仅以初始资金开始，并且仅在 {@link RebalancePolicy} 选定的 K 线上进行交易。
 * 交易以一致的收盘价执行，采用仅限买入的单元，所有价格使用相同的报价货币。
 * 在再平衡过程中，管理者会计算出调整后的投资组合价值，这样每个资产都能达到其目标权重，而现金在支付交易成本后也能达到分配中的现金权重。
 * 现金永远不会变为负数：先出售那些能够释放现金的股票，其次出售那些成本消耗现金的股票，而购买则会在现金无法覆盖时逐渐减少。
 * 如果交易额小于投资组合价值的十亿分之一，则视为已达到目标，因此数值残差不会触发费用。 每个快照都会报告其再平衡的状态，即
 * {@link RebalanceStatus completed, was partial, or was skipped}。
 * </p>
 *
 * <p>
 * 交易成本是根据
 * {@link CostModel#calculate(Num, Num)}（价格和单位）计算每笔交易的成本。对于比例模型，后成本解法是精确的，并且能在几个固定点步骤内收敛；
 * 对于固定费用或最低费用，它会选择找到的最大后成本值，同时始终考虑不更改当前持仓的选项。将固定费用与
 * {@link RebalancePolicy#whenDriftExceeds(double)} 相结合，因此完全费用不会纠正这种微小的偏差。
 * </p>
 *
 * @since 0.25.1
 */
public final class PortfolioSeriesManager {

    private static final int MAX_SOLVER_ITERATIONS = 200;
    private static final int MAX_FIXED_POINT_ITERATIONS = 32;

    private final PortfolioSeries series;
    private final CostModel transactionCostModel;

    /**
     * 创建一个零交易成本的经理。
     *
     * @param series 对齐的投资组合系列
     * @since 0.25.1
     */
    public PortfolioSeriesManager(PortfolioSeries series) {
        this(series, new ZeroCostModel());
    }

    /**
     * 创建管理者。
     *
     * @param series               对齐的投资组合系列
     * @param transactionCostModel 将交易成本模型应用于每一笔交易。
     * @since 0.25.1
     */
    public PortfolioSeriesManager(PortfolioSeries series, CostModel transactionCostModel) {
        this.series = Objects.requireNonNull(series, "series");
        this.transactionCostModel = Objects.requireNonNull(transactionCostModel, "transactionCostModel");
    }

    /**
     * @return 管理型投资组合系列
     * @since 0.25.1
     */
    public PortfolioSeries getPortfolioSeries() {
        return series;
    }

    /**
     * @return 交易成本模型
     * @since 0.25.1
     */
    public CostModel getTransactionCostModel() {
        return transactionCostModel;
    }

    /**
     * 执行买入并持有的投资组合：在第一个符合要求的 K 线时进行投资，之后不再进行再平衡操作。
     *
     * @param allocation  目标分配
     * @param initialCash 正向起始资金
     * @return 执行结果
     * @since 0.25.1
     */
    public PortfolioExecutionResult run(PortfolioAllocation allocation, Num initialCash) {
        return run(allocation, initialCash, RebalancePolicy.atStart());
    }

    /**
     * 执行买入并持有的投资组合：在第一个符合要求的 K 线时进行投资，之后不再进行再平衡操作。
     *
     * @param allocation  目标分配
     * @param initialCash 正向起始资金
     * @return 执行结果
     * @since 0.25.1
     */
    public PortfolioExecutionResult run(PortfolioAllocation allocation, Number initialCash) {
        return run(allocation, initialCash, RebalancePolicy.atStart());
    }

    /**
     * 运行一个投资组合，该投资组合在 {@code rebalancePolicy} 选定的 K 线上按照目标进行交易。该策略还安排了初始投资：
     * 投资组合仅持有现金，直到第一个选定的 K 线出现。
     *
     * @param allocation      目标分配
     * @param initialCash     正向起始资金
     * @param rebalancePolicy 再平衡计划
     * @return 执行结果
     * @since 0.25.1
     */
    public PortfolioExecutionResult run(PortfolioAllocation allocation, Number initialCash,
            RebalancePolicy rebalancePolicy) {
        Objects.requireNonNull(initialCash, "initialCash");
        return run(allocation, series.numFactory().numOf(initialCash), rebalancePolicy);
    }

    /**
     * 运行一个投资组合，该投资组合在 {@code rebalancePolicy} 选定的 K 线上按照目标进行交易。该策略还安排了初始投资：
     * 投资组合仅持有现金，直到第一个选定的 K 线出现。
     *
     * @param allocation      目标分配
     * @param initialCash     正向起始资金
     * @param rebalancePolicy 再平衡计划
     * @return 执行结果
     * @since 0.25.1
     */
    public PortfolioExecutionResult run(PortfolioAllocation allocation, Num initialCash,
            RebalancePolicy rebalancePolicy) {
        return new Execution(allocation, initialCash, rebalancePolicy).run();
    }

    /** 一次运行的可变状态；资产通过投资组合持仓来标识。 */
    private final class Execution {

        private final PortfolioAllocation allocation;
        private final Num initialCash;
        private final RebalancePolicy rebalancePolicy;
        private final NumFactory numFactory;
        private final List<String> assets;
        private final Num[] targetWeights;
        private final Num zero;

        private Execution(PortfolioAllocation allocation, Num initialCash, RebalancePolicy rebalancePolicy) {
            this.allocation = Objects.requireNonNull(allocation, "allocation");
            this.rebalancePolicy = Objects.requireNonNull(rebalancePolicy, "rebalancePolicy");
            this.numFactory = series.numFactory();
            this.assets = series.getAssets();
            this.zero = numFactory.zero();
            this.initialCash = series.toPortfolioNum(Objects.requireNonNull(initialCash, "initialCash"));
            if (!Num.isFinite(this.initialCash) || this.initialCash.isNegativeOrZero()) {
                throw new IllegalArgumentException("initialCash must be finite and > 0 but was " + initialCash);
            }
            Set<String> assetSet = new HashSet<>(assets);
            for (String asset : allocation.getTargetWeights().keySet()) {
                if (!assetSet.contains(asset)) {
                    throw new IllegalArgumentException(
                            "allocation asset is not in the portfolio series: " + asset + " (assets: " + assets + ")");
                }
            }
            this.targetWeights = new Num[assets.size()];
            for (int position = 0; position < assets.size(); position++) {
                targetWeights[position] = series.toPortfolioNum(allocation.getTargetWeight(assets.get(position)));
            }
        }

        private PortfolioExecutionResult run() {
            int assetCount = assets.size();
            Num[] units = new Num[assetCount];
            Arrays.fill(units, zero);
            Map<String, Num> holdings = toMap(units);
            Num cash = initialCash;
            Num previousValue = initialCash;
            List<PortfolioSnapshot> snapshots = new ArrayList<>(series.getBarCount());
            Num[] prices = new Num[assetCount];
            List<Instant> endTimes = series.getEndTimes();

            for (int index = 0; index < series.getBarCount(); index++) {
                pricesAt(index, prices);
                Num preTradeValue = portfolioValue(cash, units, prices);
                Num transactionCost = zero;
                Num tradedNotional = zero;
                RebalanceStatus status = RebalanceStatus.NOT_SCHEDULED;

                if (rebalancePolicy.shouldRebalance(
                        new RebalancePolicy.Context(series, index, units, cash, preTradeValue, targetWeights))) {
                    Rebalance rebalance = new Rebalance(prices, units, cash, preTradeValue);
                    rebalance.execute();
                    units = rebalance.units;
                    cash = rebalance.cash;
                    transactionCost = rebalance.transactionCost;
                    tradedNotional = rebalance.tradedNotional;
                    status = rebalance.status();
                    holdings = toMap(units);
                }

                Num portfolioValue = portfolioValue(cash, units, prices);
                Num periodReturn = previousValue.isZero() ? zero
                        : portfolioValue.minus(previousValue).dividedBy(previousValue);
                Num turnover = preTradeValue.isZero() ? zero : tradedNotional.dividedBy(preTradeValue);
                snapshots.add(new PortfolioSnapshot(index, endTimes.get(index), toMap(prices), holdings, cash,
                        portfolioValue, periodReturn, transactionCost, tradedNotional, turnover, status));
                previousValue = portfolioValue;
            }

            return new PortfolioExecutionResult(series, allocation, initialCash, snapshots);
        }

        private void pricesAt(int index, Num[] prices) {
            for (int position = 0; position < prices.length; position++) {
                Num price = series.closePrice(position, index);
                if (!Num.isFinite(price) || price.isNegativeOrZero()) {
                    throw new IllegalArgumentException("close price for " + assets.get(position) + " at "
                            + series.getEndTimes().get(index) + " must be finite and > 0 but was " + price);
                }
                prices[position] = price;
            }
        }

        private Num portfolioValue(Num cash, Num[] units, Num[] prices) {
            Num value = cash;
            for (int position = 0; position < units.length; position++) {
                value = value.plus(prices[position].multipliedBy(units[position]));
            }
            return value;
        }

        private Map<String, Num> toMap(Num[] values) {
            Map<String, Num> map = new LinkedHashMap<>();
            for (int position = 0; position < values.length; position++) {
                map.put(assets.get(position), values[position]);
            }
            return map;
        }

        /**
         * {@code gross} 虚拟交易的成本；属于不交易区间的交易是免费的，因为它们从未实际执行。
         */
        private Num tradeCost(Num price, Num gross, Num noTradeBand) {
            if (gross.isLessThanOrEqual(noTradeBand)) {
                return zero;
            }
            Num cost = transactionCostModel.calculate(price, gross.dividedBy(price));
            cost = series.toPortfolioNum(Objects.requireNonNull(cost, "transaction cost"));
            if (!Num.isFinite(cost) || cost.isNegative()) {
                throw new IllegalArgumentException("transaction cost must be finite and >= 0 but was " + cost);
            }
            return cost;
        }

        /**
         * 二分中点，或者 {@code null}，当区间低于容差或数值精度无法再对其进行分割时。
         */
        private Num midpoint(Num low, Num high, Num tolerance) {
            if (high.minus(low).isLessThanOrEqual(tolerance)) {
                return null;
            }
            Num mid = low.plus(high).dividedBy(numFactory.two());
            return mid.isEqual(low) || mid.isEqual(high) ? null : mid;
        }

        /** 交易使一个对齐的 K 线向目标权重方向移动。 */
        private final class Rebalance {

            private final Num[] prices;
            private final Num[] startUnits;
            private final Num preTradeValue;
            private final Num noTradeBand;
            private final Num solverTolerance;
            private final Num[] units;
            private Num cash;
            private Num transactionCost = zero;
            private Num tradedNotional = zero;

            private Rebalance(Num[] prices, Num[] units, Num cash, Num preTradeValue) {
                this.prices = prices;
                this.startUnits = units;
                this.units = units.clone();
                this.cash = cash;
                this.preTradeValue = preTradeValue;
                // 具有可伸缩性的容差：相对于投资组合价值而言，而非绝对数值。
                this.solverTolerance = preTradeValue.multipliedBy(numFactory.epsilon());
                this.noTradeBand = solverTolerance.multipliedBy(numFactory.thousand());
            }

            private void execute() {
                if (preTradeValue.isZero()) {
                    return;
                }
                Num targetValue = postCostTargetValue();
                if (targetValue == null) {
                    return;
                }
                Num[] deltas = new Num[units.length];
                List<Integer> sells = new ArrayList<>();
                List<Integer> buys = new ArrayList<>();
                for (int position = 0; position < units.length; position++) {
                    deltas[position] = targetWeights[position].multipliedBy(targetValue).minus(notional(position));
                    if (deltas[position].abs().isGreaterThan(noTradeBand)) {
                        (deltas[position].isNegative() ? sells : buys).add(position);
                    }
                }

                // 出售那些释放现金的行为是必不可少的，并且能够资助其他所有事务，所以他们
                // 先发制人；以费用为主导的销售在现金需求上升时才会跟进。关系排序依据资产名称，而非展示顺序。
                List<Integer> cashConsumingSells = new ArrayList<>();
                for (int position : sells) {
                    Num gross = deltas[position].abs();
                    if (gross.isGreaterThanOrEqual(tradeCost(prices[position], gross, noTradeBand))) {
                        trade(position, gross.negate(), true);
                    } else {
                        cashConsumingSells.add(position);
                    }
                }
                cashConsumingSells.sort(Comparator.comparing((Integer position) -> {
                    Num gross = deltas[position].abs();
                    return tradeCost(prices[position], gross, noTradeBand).minus(gross);
                }).thenComparing(assets::get));
                for (int position : cashConsumingSells) {
                    sell(position, deltas[position].abs());
                }

                buy(buys, deltas);
                if (cash.isNegative()) {
                    // 可负担性检查允许将舍入误差控制在求解器的容忍范围内，因此现金金额只能略低于零。
                    if (cash.abs().isGreaterThan(solverTolerance)) {
                        throw new IllegalStateException("rebalance produced negative cash: " + cash);
                    }
                    cash = zero;
                }
            }

            /** 将实际结果与目标权重后的交易价值进行比较 */
            private RebalanceStatus status() {
                Num value = portfolioValue(cash, units, prices);
                for (int position = 0; position < units.length; position++) {
                    Num achieved = prices[position].multipliedBy(units[position]);
                    if (achieved.minus(targetWeights[position].multipliedBy(value)).abs().isGreaterThan(noTradeBand)) {
                        return tradedNotional.isZero() ? RebalanceStatus.SKIPPED : RebalanceStatus.PARTIAL;
                    }
                }
                return RebalanceStatus.COMPLETED;
            }

            /**
             * 最大的持仓成本投资组合价值 {@code T}，与 {@code T + cost(T) <= preTradeValue} 相比，其中
             * {@code cost(T)} 是每项资产交易的成本，至 {@code weight * T}；而 {@code null}
             * 则在没有可行正值时出现，因此成本将消耗整个投资组合。
             */
            private Num postCostTargetValue() {
                if (rebalanceCost(preTradeValue).isZero()) {
                    return preTradeValue;
                }
                Num low = fixedPointTargetValue();
                if (low == null) {
                    low = bisectTargetValue();
                }
                // 让持仓保持不变是一个可行的选择，但当固定费用导致可行性不连续时，求解器可能会忽略这个选项。
                Num holdValue = holdValue();
                if (holdValue != null && holdValue.isGreaterThan(low)) {
                    return holdValue;
                }
                return low.isZero() ? null : low;
            }

            /**
             * 迭代
             * {@code T = preTradeValue - cost(T)}。比例成本使得这一过程属于收缩法（因子=费用率），因此只需几次迭代即可完成，而非完全的二分法；当无法找到可行解时，返回
             * {@code null}，由一般的二分法方法来决定后续步骤。
             */
            private Num fixedPointTargetValue() {
                Num value = preTradeValue;
                for (int iteration = 0; iteration < MAX_FIXED_POINT_ITERATIONS; iteration++) {
                    Num next = preTradeValue.minus(rebalanceCost(value));
                    if (next.isNegativeOrZero()) {
                        return null;
                    }
                    if (next.minus(value).abs().isLessThanOrEqual(solverTolerance)) {
                        // 在根节点处交替进行迭代；较小的那个节点为可行的选择。
                        Num candidate = next.min(value);
                        return isFeasible(candidate) ? candidate : null;
                    }
                    value = next;
                }
                return null;
            }

            private Num bisectTargetValue() {
                Num low = zero;
                Num high = preTradeValue;
                for (int iteration = 0; iteration < MAX_SOLVER_ITERATIONS; iteration++) {
                    Num mid = midpoint(low, high, solverTolerance);
                    if (mid == null) {
                        break;
                    }
                    if (isFeasible(mid)) {
                        low = mid;
                    } else {
                        high = mid;
                    }
                }
                return low;
            }

            private boolean isFeasible(Num targetValue) {
                return targetValue.plus(rebalanceCost(targetValue)).isLessThanOrEqual(preTradeValue);
            }

            private Num rebalanceCost(Num targetValue) {
                Num totalCost = zero;
                for (int position = 0; position < units.length; position++) {
                    Num gross = targetWeights[position].multipliedBy(targetValue).minus(notional(position)).abs();
                    totalCost = totalCost.plus(tradeCost(prices[position], gross, noTradeBand));
                }
                return totalCost;
            }

            /**
             * 当前持仓已经达到目标值的成本值，或者当持仓不是一个稳定的选项时，{@code null}。
             */
            private Num holdValue() {
                Num investedValue = zero;
                Num totalWeight = zero;
                for (int position = 0; position < units.length; position++) {
                    investedValue = investedValue.plus(notional(position));
                    totalWeight = totalWeight.plus(targetWeights[position]);
                }
                if (totalWeight.isZero()) {
                    return null;
                }
                Num holdValue = investedValue.dividedBy(totalWeight);
                if (holdValue.isGreaterThan(preTradeValue)) {
                    return null;
                }
                for (int position = 0; position < units.length; position++) {
                    Num gross = targetWeights[position].multipliedBy(holdValue).minus(notional(position)).abs();
                    if (gross.isGreaterThan(noTradeBand)) {
                        return null;
                    }
                }
                return holdValue;
            }

            private void sell(int position, Num desiredGross) {
                Num price = prices[position];
                if (isSellAffordable(price, desiredGross)) {
                    trade(position, desiredGross.negate(), true);
                    return;
                }
                Num low = zero;
                Num high = desiredGross;
                for (int iteration = 0; iteration < MAX_SOLVER_ITERATIONS; iteration++) {
                    Num mid = midpoint(low, high, solverTolerance);
                    if (mid == null) {
                        break;
                    }
                    if (isSellAffordable(price, mid)) {
                        low = mid;
                    } else {
                        high = mid;
                    }
                }
                if (low.isGreaterThan(noTradeBand)) {
                    trade(position, low.negate(), false);
                }
            }

            /** 在最终现金限制范围内，投资成本可接受，即使存在舍入误差。 */
            private boolean isSellAffordable(Num price, Num gross) {
                return cash.plus(gross)
                        .minus(tradeCost(price, gross, noTradeBand))
                        .isGreaterThanOrEqual(solverTolerance.negate());
            }

            /**
             * 购买所有超卖资产，将所有购买的资产增加相同的因子，当现金无法覆盖这些资产时，没有任何资产因其持仓情况而受到优待。
             */
            private void buy(List<Integer> buys, Num[] deltas) {
                if (buys.isEmpty()) {
                    return;
                }
                Num one = numFactory.one();
                Num scale = one;
                Num availableCash = cash.plus(solverTolerance);
                if (buyCashNeed(buys, deltas, one).isGreaterThan(availableCash)) {
                    Num low = zero;
                    Num high = one;
                    for (int iteration = 0; iteration < MAX_SOLVER_ITERATIONS; iteration++) {
                        Num mid = midpoint(low, high, numFactory.epsilon());
                        if (mid == null) {
                            break;
                        }
                        if (buyCashNeed(buys, deltas, mid).isLessThanOrEqual(availableCash)) {
                            low = mid;
                        } else {
                            high = mid;
                        }
                    }
                    scale = low;
                }
                for (int position : buys) {
                    Num gross = deltas[position].multipliedBy(scale);
                    if (gross.isGreaterThan(noTradeBand)) {
                        trade(position, gross, false);
                    }
                }
            }

            private Num buyCashNeed(List<Integer> buys, Num[] deltas, Num scale) {
                Num need = zero;
                for (int position : buys) {
                    Num gross = deltas[position].multipliedBy(scale);
                    need = need.plus(gross).plus(tradeCost(prices[position], gross, noTradeBand));
                }
                return need;
            }

            /**
             * 执行一个带符号的虚拟交易；零目标资产的完全出售将直接以零单位结算，而不是四舍五入后的余数。
             */
            private void trade(int position, Num signedGross, boolean fullSale) {
                Num price = prices[position];
                Num gross = signedGross.abs();
                Num cost = tradeCost(price, gross, noTradeBand);
                Num targetUnits = startUnits[position].plus(signedGross.dividedBy(price));
                units[position] = fullSale && targetWeights[position].isZero() ? zero : targetUnits;
                cash = cash.minus(signedGross).minus(cost);
                transactionCost = transactionCost.plus(cost);
                tradedNotional = tradedNotional.plus(gross);
            }

            private Num notional(int position) {
                return prices[position].multipliedBy(startUnits[position]);
            }
        }
    }
}
