/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.Serial;
import java.time.Instant;
import java.util.Objects;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.RecordedTradeCostModel;
import org.ta4j.core.num.Num;
import org.ta4j.core.utils.DeprecationNotifier;

/**
 * 已弃用的实时交易兼容性记录。
 *
 * <p>
 * 使用 {@link BaseTrade} 和 {@link TradeFill} 作为新代码。
 * </p>
 *
 * @param index         交易索引
 * @param time          执行时间戳（UTC）
 * @param price         每资产执行价格
 * @param amount        执行金额
 * @param fee           执行费用（可选，默认为零）
 * @param side          执行类型（买入/卖出）
 * @param orderId       可选订单标识符
 * @param correlationId 可选的相关标识符
 * @since 0.22.2
 */
@Deprecated(since = "0.22.4")
public record LiveTrade(int index, Instant time, Num price, Num amount, Num fee, ExecutionSide side, String orderId,
        String correlationId) implements Trade, ExecutionFill {

    @Serial
    private static final long serialVersionUID = 3196554864123769210L;

    private static final Gson GSON = new Gson();
    private static final CostModel RECORDED_COST_MODEL = RecordedTradeCostModel.INSTANCE;

    public LiveTrade {
        DeprecationNotifier.warnOnce(LiveTrade.class, "org.ta4j.core.BaseTrade");
        if (index < 0) {
            throw new IllegalArgumentException("index must be >= 0");
        }
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(side, "side");
        if (fee == null) {
            fee = price.getNumFactory().zero();
        }
    }

    @Override
    public Trade.TradeType getType() {
        return side.toTradeType();
    }

    @Override
    public int getIndex() {
        return index;
    }

    @Override
    public Num getPricePerAsset() {
        return price;
    }

    @Override
    public Num getNetPrice() {
        if (amount.isZero()) {
            return price;
        }
        Num costPerAsset = fee.dividedBy(amount);
        if (side == ExecutionSide.BUY) {
            return price.plus(costPerAsset);
        }
        return price.minus(costPerAsset);
    }

    @Override
    public Num getAmount() {
        return amount;
    }

    @Override
    public Num getCost() {
        return fee;
    }

    @Override
    public CostModel getCostModel() {
        return RECORDED_COST_MODEL;
    }

    @Override
    public Instant getTime() {
        return time;
    }

    @Override
    public String getOrderId() {
        return orderId;
    }

    @Override
    public String getCorrelationId() {
        return correlationId;
    }

    /**
     * 返回此交易的副本，并赋予新的索引
     *
     * @param index 交易指数
     * @return 与所提供的索引相关的交易
     * @since 0.22.2
     */
    public LiveTrade withIndex(int index) {
        return new LiveTrade(index, time, price, amount, fee, side, orderId, correlationId);
    }

    @Override
    public String toString() {
        JsonObject json = new JsonObject();
        json.addProperty("index", index);
        json.addProperty("time", time == null ? null : time.toString());
        json.addProperty("price", price == null ? null : price.toString());
        json.addProperty("amount", amount == null ? null : amount.toString());
        json.addProperty("fee", fee == null ? null : fee.toString());
        json.addProperty("side", side == null ? null : side.name());
        json.addProperty("orderId", orderId);
        json.addProperty("correlationId", correlationId);
        return GSON.toJson(json);
    }
}
