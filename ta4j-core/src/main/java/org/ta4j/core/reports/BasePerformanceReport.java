/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.reports;

import java.util.Objects;

import org.ta4j.core.num.Num;

/**
 * {@link PerformanceReport} 的基本实现包含利润/损失统计信息。
 *
 * @since 0.19
 */
public class BasePerformanceReport implements PerformanceReport {

    /** 总 PnL。 */
    public final Num totalProfitLoss;

    /** 总 PnL 的百分比。 */
    public final Num totalProfitLossPercentage;

    /** 总利润。 */
    public final Num totalProfit;

    /** 总损失。 */
    public final Num totalLoss;

    /**
     * 使用指定的损益指标构建新的业绩报告。
     *
     * @param totalProfitLoss           总利润/总亏损
     * @param totalProfitLossPercentage 总利润/总损失百分比
     * @param totalProfit               总收益
     * @param totalLoss                 总损失。
     */
    public BasePerformanceReport(Num totalProfitLoss, Num totalProfitLossPercentage, Num totalProfit, Num totalLoss) {
        this.totalProfitLoss = totalProfitLoss;
        this.totalProfitLossPercentage = totalProfitLossPercentage;
        this.totalProfit = totalProfit;
        this.totalLoss = totalLoss;
    }

    /** @return {@link #totalProfitLoss} */
    @Deprecated
    public Num getTotalProfitLoss() {
        return totalProfitLoss;
    }

    /** @return {@link #totalProfitLossPercentage} */
    @Deprecated
    public Num getTotalProfitLossPercentage() {
        return totalProfitLossPercentage;
    }

    /** @return {@link #totalProfit} */
    @Deprecated
    public Num getTotalProfit() {
        return totalProfit;
    }

    /** @return {@link #totalLoss} */
    @Deprecated
    public Num getTotalLoss() {
        return totalLoss;
    }

    @Override
    public Num getPerformanceMetric() {
        return totalProfitLoss;
    }

    /**
     * 首先根据总盈亏来比较这份报告与另一份报告，然后在其他盈亏指标方面进行比较，以作为确定性的区分标准。
     *
     * @param o 用于比较的其他业绩报告
     * @return 一个负整数、零或一个正整数，因为本报告的盈亏总额小于或等于该数值时，该数值即为持仓量
     * @throws ClassCastException 如果另一份报告不是 {@code BasePerformanceReport} 格式
     */
    @Override
    public int compareTo(PerformanceReport o) {
        if (o instanceof BasePerformanceReport bo) {
            int result = this.totalProfitLoss.compareTo(bo.totalProfitLoss);
            if (result != 0) {
                return result;
            }
            result = this.totalProfitLossPercentage.compareTo(bo.totalProfitLossPercentage);
            if (result != 0) {
                return result;
            }
            result = this.totalProfit.compareTo(bo.totalProfit);
            if (result != 0) {
                return result;
            }
            return this.totalLoss.compareTo(bo.totalLoss);
        }
        throw new ClassCastException(this.getClass().getSimpleName() + " instance cannot be compared to object of type "
                + o.getClass().getSimpleName());
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof BasePerformanceReport other)) {
            return false;
        }
        return Objects.equals(totalProfitLoss, other.totalProfitLoss)
                && Objects.equals(totalProfitLossPercentage, other.totalProfitLossPercentage)
                && Objects.equals(totalProfit, other.totalProfit) && Objects.equals(totalLoss, other.totalLoss);
    }

    @Override
    public int hashCode() {
        return Objects.hash(totalProfitLoss, totalProfitLossPercentage, totalProfit, totalLoss);
    }
}
