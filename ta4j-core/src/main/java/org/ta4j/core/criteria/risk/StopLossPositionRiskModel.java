/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.risk;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.StopLossPriceModel;
import org.ta4j.core.rules.StopLossRule;

/**
 * 使用止损价模型计算每笔交易的风险。
 *
 * <p>
 * 风险金额是根据提供的 {@link StopLossPriceModel}（例如 {@link StopLossRule} 或
 * {@code FixedAmountStopLossRule}）计算出的止损价，再乘以持仓规模，以得出相应的货币敞口。
 *
 * <p>
 * 请参阅<a href=
 * "https://www.investopedia.com/terms/s/stop-lossorder.asp">止损订单和</a>以了解止损概念的背景信息。
 *
 * @since 0.22.3
 */
public final class StopLossPositionRiskModel implements PositionRiskModel {

    private final StopLossPriceModel stopLossModel;

    /**
     * 构造方法。
     *
     * @param lossPercentage 从开仓价格开始的止损百分比（例如，{@code 5} 表示 5%）
     */
    public StopLossPositionRiskModel(Number lossPercentage) {
        this(fixedPercentageModel(lossPercentage));
    }

    /**
     * 构造方法。
     *
     * @param stopLossModel 用于风险计算的止损价模型
     * @since 0.22.3
     */
    public StopLossPositionRiskModel(StopLossPriceModel stopLossModel) {
        if (stopLossModel == null) {
            throw new IllegalArgumentException("stopLossModel must not be null");
        }
        this.stopLossModel = stopLossModel;
    }

    /**
     * 计算一个持仓的货币风险，即绝对价格距离到止损时间与持仓金额的比值。
     *
     * <p>
     * 当持仓上下文缺失或无法使用（缺少输入数据、NaN 值、金额为零或无法使用的止价）时，该方法返回零。
     *
     * @param series   K 线序列，不得为 {@code null}
     * @param position 需要评估的持仓
     * @return 该持仓的货币风险金额
     * @since 0.22.3
     */
    @Override
    public Num risk(BarSeries series, Position position) {
        if (series == null) {
            throw new IllegalArgumentException("series must not be null");
        }
        if (position == null || position.getEntry() == null) {
            return series.numFactory().zero();
        }
        Num entryPrice = position.getEntry().getNetPrice();
        Num amount = position.getEntry().getAmount();
        if (Num.isNaNOrNull(entryPrice) || Num.isNaNOrNull(amount) || amount.isZero()) {
            return series.numFactory().zero();
        }

        Num stopPrice = stopLossModel.stopPrice(series, position);
        if (Num.isNaNOrNull(stopPrice)) {
            return series.numFactory().zero();
        }
        Num perUnitRisk = entryPrice.minus(stopPrice).abs();
        return perUnitRisk.multipliedBy(amount.abs());
    }

    /**
     * 根据指定的百分比创建止损模型。
     *
     * @param lossPercentage 固定止损百分比
     * @return 基于提供的百分比的止损模型
     */
    private static StopLossPriceModel fixedPercentageModel(Number lossPercentage) {
        if (lossPercentage == null) {
            throw new IllegalArgumentException("lossPercentage must not be null");
        }
        if (Double.isNaN(lossPercentage.doubleValue()) || lossPercentage.doubleValue() <= 0) {
            throw new IllegalArgumentException("lossPercentage must be positive");
        }
        return (series, position) -> {
            if (series == null || position == null || position.getEntry() == null) {
                return null;
            }
            Num entryPrice = position.getEntry().getNetPrice();
            if (Num.isNaNOrNull(entryPrice)) {
                return null;
            }
            Num lossPercent = series.numFactory().numOf(lossPercentage);
            return StopLossRule.stopLossPrice(entryPrice, lossPercent, position.getEntry().isBuy());
        };
    }
}
