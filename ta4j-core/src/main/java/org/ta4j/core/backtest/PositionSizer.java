/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.Strategy;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 从当前执行上下文中获取新的回测条目。
 *
 * <p>
 * 实现功能会返回用于开新持仓的金额。平仓功能则会关闭当前已平仓头寸的金额，并且不会再次调用定位器。
 * </p>
 * <p>
 * 当与 {@link BacktestExecutor} 方法一起使用时，这些方法可以并行评估策略，实现可以并发调用，并且需要具备线程安全性。
 * </p>
 *
 * @since 0.22.9
 */
@FunctionalInterface
public interface PositionSizer {

    /**
     * 返回用于开新持仓的资金数额
     *
     * <p>
     * 返回一个非负、有限的数值，该数值来源于 {@link Context#numFactory()}；如果数值为零，则跳过该条目。
     * </p>
     *
     * @param context 开仓仓位计算上下文
     * @return 实际用于开仓的交易数量
     * @since 0.22.9
     */
    Num amount(Context context);

    /**
     * 将此缩放器的数值乘以提供的杠杆系数；在 {@link #balance(Number)} 的情况下，余额起到保证金的作用。
     *
     * @param leverage 正值，有限的数量乘数
     * @return 此调整器的杠杆版本
     * @throws NullPointerException     如果杠杆为 null
     * @throws IllegalArgumentException 如果杠杆不是正值且有限
     * @since 0.30.2
     */
    default PositionSizer leveraged(Number leverage) {
        Number fixedLeverage = snapshotNumber(leverage, "leverage");
        return context -> amount(context).multipliedBy(context.numOf(fixedLeverage));
    }

    /**
     * 将此设置器的数值调整为所提供数量步长的倍数。在应用此类装饰器（如
     * {@link #leveraged(Number)}）之后，最后再应用此设置器。如果数量工厂无法精确表示某个数值，则会产生 {@code NaN}。
     *
     * @param quantityStep 正数、有限数量的增加
     * @return 该定格器的量化步进版本
     * @throws NullPointerException     如果该步骤为空
     * @throws IllegalArgumentException 如果步长不是正值且有限
     * @since 0.30.2
     */
    default PositionSizer roundedDownTo(Number quantityStep) {
        Number fixedStep = snapshotNumber(quantityStep, "quantityStep");
        BigDecimal step = fixedStep instanceof BigDecimal decimal ? decimal : new BigDecimal(fixedStep.toString());
        BigDecimal maxDoubleBoundaryGap = step.movePointLeft(9);
        return context -> {
            Num rawAmount = amount(context);
            if (!Num.isFinite(rawAmount) || !rawAmount.isPositive()) {
                return rawAmount;
            }
            // 数字除法在舍入前可能会跨越数量边界。
            BigDecimal quantity = rawAmount.bigDecimalValue();
            BigDecimal remainder = quantity.remainder(step);
            if (remainder.signum() == 0) {
                return rawAmount;
            }
            BigDecimal rounded = quantity.subtract(remainder);
            if (rawAmount instanceof DoubleNum && step.subtract(remainder).compareTo(maxDoubleBoundaryGap) <= 0) {
                BigDecimal nextBoundary = rounded.add(step);
                // 数字没有小数点，因此直接比较相邻的两个数值。
                double value = rawAmount.doubleValue();
                double boundary = nextBoundary.doubleValue();
                if (Double.isFinite(boundary) && boundary > value && boundary <= Math.nextUp(Math.nextUp(value))) {
                    rounded = nextBoundary;
                }
            }
            Num result = context.numOf(rounded);
            BigDecimal represented = result.bigDecimalValue();
            if (represented.compareTo(rounded) != 0
                    || result instanceof DecimalNum && represented.compareTo(quantity) > 0) {
                return NaN.NaN;
            }
            return result;
        };
    }

    /**
     * 返回一个开启一个单位的仓位定格器。
     *
     * @return 固定单位持仓量
     * @since 0.22.9
     */
    static PositionSizer fixed() {
        return context -> context.numFactory().one();
    }

    /**
     * 返回一个持仓指标，该指标会打开固定数量的仓位。
     *
     * @param amount 固定金额
     * @return 固定数量持仓量
     * @since 0.22.9
     */
    static PositionSizer fixed(Number amount) {
        Number fixedAmount = snapshotNumber(amount, "amount");
        return context -> context.numOf(fixedAmount);
    }

    /**
     * 返回一个持仓指标，该指标会以固定的 {@link Num} 金额进行开仓。
     *
     * @param amount 固定金额
     * @return 固定数量持仓量
     * @since 0.22.9
     */
    static PositionSizer fixed(Num amount) {
        validatePositiveNum(amount, "amount");
        return context -> amount;
    }

    /**
     * 返回一个持仓指标，该指标从当前实现的余额中投入最大可承受的金额。
     *
     * @param principal 初始资金
     * @return 基于余额的持仓排序器
     * @since 0.22.9
     */
    static PositionSizer balance(Number principal) {
        return balance(principal, (context, balance) -> context.maxAffordableAmount(balance));
    }

    /**
     * 返回一个根据当前已实现余额计算开仓数量的仓位计算器。
     *
     * @param principal 初始资金
     * @param rule      自定义余额调整规则
     * @return 基于余额的持仓排序器
     * @since 0.22.9
     */
    static PositionSizer balance(Number principal, BalanceRule rule) {
        Number fixedPrincipal = snapshotNumber(principal, "principal");
        Objects.requireNonNull(rule, "rule");
        return context -> {
            Num balance = context.currentBalance(fixedPrincipal);
            return rule.amount(context, balance);
        };
    }

    /**
     * 返回完整的 Kelly 持仓指标。
     *
     * @param principal      初始资金
     * @param winProbability 持仓盈利的概率，取值范围为 {@code (0, 1)}
     * @param payoffRatio    平均收益除以平均损失，结果必须为正数。
     * @return Kelly 持仓指标
     * @since 0.22.9
     */
    static PositionSizer kelly(Number principal, Number winProbability, Number payoffRatio) {
        return kelly(principal, winProbability, payoffRatio, 1);
    }

    /**
     * 返回一个具有明确系数的 Kelly 持仓排序器。
     *
     * <p>
     * 系数乘以 Kelly 分数，因此 {@code 0.5} 是 Kelly 分数的一半，而 {@code 1.2} 则是 120%的 Kelly 分数。
     * </p>
     *
     * @param principal      初始资金
     * @param winProbability 持仓盈利的概率，取值范围为 {@code (0, 1)}
     * @param payoffRatio    平均收益除以平均损失，结果必须为正数。
     * @param coefficient    应用于凯利比例的系数，必须为正
     * @return Kelly 持仓指标
     * @since 0.22.9
     */
    static PositionSizer kelly(Number principal, Number winProbability, Number payoffRatio, Number coefficient) {
        Number fixedPrincipal = snapshotNumber(principal, "principal");
        Number fixedWinProbability = snapshotNumber(winProbability, "winProbability");
        Number fixedPayoffRatio = snapshotNumber(payoffRatio, "payoffRatio");
        Number fixedCoefficient = snapshotNumber(coefficient, "coefficient");
        validateProbability(fixedWinProbability, "winProbability");
        validatePositiveNumber(fixedPayoffRatio, "payoffRatio");
        validatePositiveNumber(fixedCoefficient, "coefficient");
        validatePositiveKellyFraction(fixedWinProbability, fixedPayoffRatio, fixedCoefficient);
        return context -> {
            Num one = context.numFactory().one();
            Num probability = context.numOf(fixedWinProbability);
            Num lossProbability = one.minus(probability);
            Num ratio = context.numOf(fixedPayoffRatio);
            Num multiplier = context.numOf(fixedCoefficient);
            Num kellyFraction = probability.minus(lossProbability.dividedBy(ratio)).multipliedBy(multiplier);
            Num budget = context.currentBalance(fixedPrincipal).multipliedBy(kellyFraction);
            return context.maxAffordableAmount(budget);
        };
    }

    private static void validatePositiveNumber(Number value, String name) {
        Objects.requireNonNull(value, name);
        double doubleValue = value.doubleValue();
        if (!Double.isFinite(doubleValue) || doubleValue <= 0) {
            throw new IllegalArgumentException(name + " must be positive and finite");
        }
    }

    private static Number snapshotNumber(Number value, String name) {
        validatePositiveNumber(value, name);
        // 精确的 JDK 数值类是不可变的，并且会保留每一个数字。BigDecimal 和 BigInteger 不是 final
        // 的，因此子类可以更改其可观察的值：
        // 通过当前的十进制文本来呈现快照。其他数值类型也可能是可变的，因此也需要呈现其双精度值。
        Class<?> type = value.getClass();
        if (type == BigDecimal.class || type == BigInteger.class || type == Long.class || type == Integer.class
                || type == Short.class || type == Byte.class || type == Double.class || type == Float.class) {
            return value;
        }
        if (value instanceof BigDecimal || value instanceof BigInteger) {
            return new BigDecimal(value.toString());
        }
        return Double.valueOf(value.doubleValue());
    }

    private static void validateProbability(Number value, String name) {
        Objects.requireNonNull(value, name);
        double doubleValue = value.doubleValue();
        if (!Double.isFinite(doubleValue) || doubleValue <= 0 || doubleValue >= 1) {
            throw new IllegalArgumentException(name + " must be finite and in (0, 1)");
        }
    }

    private static void validatePositiveKellyFraction(Number winProbability, Number payoffRatio, Number coefficient) {
        double probability = winProbability.doubleValue();
        double ratio = payoffRatio.doubleValue();
        double multiplier = coefficient.doubleValue();
        double kellyFraction = (probability - ((1 - probability) / ratio)) * multiplier;
        if (kellyFraction <= 0) {
            throw new IllegalArgumentException("Kelly fraction must be positive");
        }
    }

    private static void validatePositiveNum(Num value, String name) {
        validateFiniteNum(value, name);
        if (!value.isPositive()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }

    private static void validateFiniteNum(Num value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isNaN() || !Double.isFinite(value.doubleValue())) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }

    /**
     * 根据当前已实现余额计算开仓数量。
     *
     * @since 0.22.9
     */
    @FunctionalInterface
    public interface BalanceRule {
        /**
         * 返回给定余额对应的开仓数量。
         *
         * @param context 当前规模上下文
         * @param balance 当前实现余额
         * @return 实际用于开仓的交易数量
         * @since 0.22.9
         */
        Num amount(Context context, Num balance);
    }

    /**
     * 在调整新开仓时机时需要考虑上下文信息。
     *
     * @param signalIndex          策略发出交易信号时的 K 线索引
     * @param entryIndex           预计执行 K 线索引
     * @param entryPrice           估计的开仓价格
     * @param strategy             正在评估的策略
     * @param barSeries            回测后的 K 线序列；在 {@link BarSeriesManager}
     *                             运行期间，对调用者的序列进行只读查看，该序列保留其索引，并结束于运行的最后一个索引位置
     * @param tradeType            开仓交易类型
     * @param tradingRecord        当前运行中的交易记录
     * @param transactionCostModel 交易成本模型
     * @param holdingCostModel     持仓成本模型
     * @since 0.22.9
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "The context borrows the run's series view, "
            + "strategy, trading record and cost models so sizing observes the same bars the strategy rules and "
            + "execution models see; accessors expose them by contract.")
    public record Context(int signalIndex, int entryIndex, Num entryPrice, Strategy strategy, BarSeries barSeries,
            TradeType tradeType, TradingRecord tradingRecord, CostModel transactionCostModel,
            CostModel holdingCostModel) {

        private static final int MAX_AFFORDABLE_SEARCH_ITERATIONS = 80;

        /**
         * 创建开仓规模上下文。
         *
         * @since 0.22.9
         */
        public Context {
            Objects.requireNonNull(entryPrice, "entryPrice");
            strategy = StrategySnapshots.copy(strategy);
            barSeries = Objects.requireNonNull(barSeries, "barSeries");
            Objects.requireNonNull(tradeType, "tradeType");
            Objects.requireNonNull(tradingRecord, "tradingRecord");
            Objects.requireNonNull(transactionCostModel, "transactionCostModel");
            Objects.requireNonNull(holdingCostModel, "holdingCostModel");
        }

        @Override
        public Strategy strategy() {
            return StrategySnapshots.copy(strategy);
        }

        /**
         * @return 支持该系列的配套工具类
         * @since 0.22.9
         */
        public NumFactory numFactory() {
            return barSeries.numFactory();
        }

        /**
         * 使用系列数值工厂将 {@link Number} 转换为指定格式。
         *
         * @param number 要转换的数字
         * @return 转换后的数字
         * @since 0.22.9
         */
        public Num numOf(Number number) {
            return numFactory().numOf(number);
        }

        /**
         * 返回从起始本金中实现的余额。
         *
         * @param principal 起始本金
         * @return 当前实现余额
         * @since 0.22.9
         */
        public Num currentBalance(Number principal) {
            return currentBalance(numOf(principal));
        }

        /**
         * 返回从起始本金中实现的余额。
         *
         * @param principal 起始本金
         * @return 当前实现余额
         * @since 0.22.9
         */
        public Num currentBalance(Num principal) {
            validatePositiveNum(principal, "principal");
            Num balance = principal;
            for (Position position : tradingRecord.getPositions()) {
                balance = balance.plus(position.getProfit());
            }
            return balance;
        }

        /**
         * 估算按指定数量开仓所需的现金，包括开仓交易成本。
         *
         * @param amount 候选入金额度
         * @return 预估开仓成本
         * @since 0.22.9
         */
        public Num entryCost(Num amount) {
            validateFiniteNum(amount, "amount");
            if (amount.isNegative()) {
                throw new IllegalArgumentException("amount must not be negative");
            }
            return entryPrice.multipliedBy(amount).plus(transactionCostModel.calculate(entryPrice, amount));
        }

        /**
         * 返回在给定预算范围内可承受的最大金额。
         *
         * @param budget 可用于开仓价格的现金以及交易成本
         * @return 预算所能承受的最大金额，如果没有任何金额可负担，则为零
         * @since 0.22.9
         */
        public Num maxAffordableAmount(Num budget) {
            validateFiniteNum(budget, "budget");
            validatePositiveNum(entryPrice, "entryPrice");
            Num zero = numFactory().zero();
            if (!budget.isPositive()) {
                return zero;
            }

            Num high = budget.dividedBy(entryPrice);
            if (!high.isPositive()) {
                return zero;
            }
            if (entryCost(high).isLessThanOrEqual(budget)) {
                return high;
            }

            Num low = zero;
            Num two = numFactory().two();
            for (int i = 0; i < MAX_AFFORDABLE_SEARCH_ITERATIONS; i++) {
                Num mid = low.plus(high).dividedBy(two);
                if (mid.isZero() || mid.isEqual(low) || mid.isEqual(high)) {
                    break;
                }
                if (entryCost(mid).isLessThanOrEqual(budget)) {
                    low = mid;
                } else {
                    high = mid;
                }
            }
            return low;
        }

    }
}
