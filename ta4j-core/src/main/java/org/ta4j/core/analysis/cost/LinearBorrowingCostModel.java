/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.cost;

import java.util.Objects;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 此模型按开仓交易金额线性累计借贷成本，计算公式为 {@code entry.getValue() * indexDistance
 * * feePerPeriod}。一个计费周期对应一个索引步长。后续估值、时间戳、周末和节假日均不影响计算。调用方须提供每个索引步长的费率，模型不会自动换算年费率。
 *
 * <p>
 * 已平仓头寸采用实际平仓索引，未平仓头寸采用传入的观测索引，开仓前不产生费用。对于开仓前的时点或模型不适用的交易方向，使用已知的开仓价或数量构造数值零，不受已记录的交易手续费影响。
 * 仅接收价格和数量的重载无法确定持仓时长，因此返回零。如需按日历或估值价格计算借贷成本，须显式提供包含相关历史输入的成本模型。
 *
 * <p>
 * 为保持原有行为，默认仅对空头持仓计收借贷成本。使用
 * {@link #LinearBorrowingCostModel(double, Applicability)} 可将计费范围改为仅多头或多空双方。
 */
public class LinearBorrowingCostModel implements CostModel {

    /**
     * 定义哪些开仓方向会产生借贷成本。
     *
     * @since 0.23.1
     */
    public enum Applicability {

        /**
         * 仅对空头持仓计收借贷成本。
         *
         * @since 0.23.1
         */
        SHORT_ONLY,

        /**
         * 仅对多头持仓计收借贷成本。
         *
         * @since 0.23.1
         */
        LONG_ONLY,

        /**
         * 对多头和空头持仓均计收借贷成本。
         *
         * @since 0.23.1
         */
        BOTH
    }

    /** 线性模型的斜率（每周期的费用）。 */
    private final double feePerPeriod;

    /** 哪些持仓会产生借贷成本 */
    private final Applicability applicability;

    /**
     * 构造方法为 {@code feePerPeriod * nPeriod}。借贷成本仅适用于空头持仓。
     *
     * @param feePerPeriod 每周期费率（例如每周期 1 个基点对应 0.0001）
     * @throws IllegalArgumentException 当 {@code feePerPeriod} 不是有限数时抛出
     */
    public LinearBorrowingCostModel(double feePerPeriod) {
        this(feePerPeriod, Applicability.SHORT_ONLY);
    }

    /**
     * 使用 {@code feePerPeriod * nPeriod} 计算费率的构造方法。
     *
     * @param feePerPeriod  每周期费率（例如每周期 1 个基点对应 0.0001）
     * @param applicability 需要计收借贷成本的持仓方向
     * @throws IllegalArgumentException 当 {@code feePerPeriod} 不是有限数时抛出
     * @since 0.23.1
     */
    public LinearBorrowingCostModel(double feePerPeriod, Applicability applicability) {
        this(new Config(feePerPeriod, applicability));
    }

    private LinearBorrowingCostModel(Config config) {
        this.feePerPeriod = config.feePerPeriod();
        this.applicability = config.applicability();
    }

    private record Config(double feePerPeriod, Applicability applicability) {

        private Config {
            if (!Double.isFinite(feePerPeriod)) {
                throw new IllegalArgumentException("feePerPeriod must be finite");
            }
            Objects.requireNonNull(applicability, "applicability must not be null");
        }
    }

    /**
     * @return 始终返回 {@code 0}，因为借贷成本取决于借入时长
     */
    @Override
    public Num calculate(Num price, Num amount) {
        return price.getNumFactory().zero();
    }

    /**
     * @return 已平仓头寸 {@code position} 的借贷成本
     * @throws IllegalArgumentException 当 {@code position} 尚未平仓时抛出
     */
    @Override
    public Num calculate(Position position) {
        if (position.isOpened()) {
            throw new IllegalArgumentException(
                    "Position is not closed. Final index of observation needs to be provided.");
        }
        return position.isNew() ? NaN.NaN : calculate(position, position.getExit().getIndex());
    }

    /**
     * @return 持仓 {@code position} 的借贷成本
     */
    @Override
    public Num calculate(Position position, int currentIndex) {
        Trade entryTrade = position.getEntry();
        if (entryTrade == null) {
            return NaN.NaN;
        }
        Trade exitTrade = position.getExit();
        Num zeroSource = entryTrade.getPricePerAsset();
        if (Num.isNaNOrNull(zeroSource)) {
            zeroSource = entryTrade.getAmount();
        }
        Num borrowingCost = Num.isNaNOrNull(zeroSource) ? NaN.NaN : zeroSource.getNumFactory().zero();

        if (entryTrade.getAmount() != null && appliesTo(entryTrade.getType())) {
            int tradingPeriods = 0;
            if (position.isClosed()) {
                tradingPeriods = exitTrade.getIndex() - entryTrade.getIndex();
            } else if (position.isOpened()) {
                if (currentIndex < entryTrade.getIndex()) {
                    return borrowingCost;
                }
                tradingPeriods = currentIndex - entryTrade.getIndex();
            }
            borrowingCost = getHoldingCostForPeriods(tradingPeriods, position.getEntry().getValue());
        }
        return borrowingCost;
    }

    private boolean appliesTo(TradeType tradeType) {
        return switch (applicability) {
        case BOTH -> true;
        case LONG_ONLY -> tradeType == TradeType.BUY;
        case SHORT_ONLY -> tradeType == TradeType.SELL;
        };
    }

    /**
     * @param tradingPeriods 周期数
     * @param tradedValue    开仓交易金额
     * @return 借贷成本的绝对值
     */
    private Num getHoldingCostForPeriods(int tradingPeriods, Num tradedValue) {
        return tradedValue.multipliedBy(tradedValue.getNumFactory()
                .numOf(tradingPeriods)
                .multipliedBy(tradedValue.getNumFactory().numOf(feePerPeriod)));
    }

    @Override
    public boolean equals(CostModel otherModel) {
        boolean equality = false;
        if (this.getClass().equals(otherModel.getClass())) {
            LinearBorrowingCostModel other = (LinearBorrowingCostModel) otherModel;
            equality = other.feePerPeriod == this.feePerPeriod && other.applicability == this.applicability;
        }
        return equality;
    }
}
