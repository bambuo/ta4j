/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.Serial;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.num.Num;
import org.ta4j.core.utils.DeprecationNotifier;

/**
 * 已弃用的模拟交易兼容性接口。
 *
 * <p>
 * 使用 {@link BaseTrade} 或在 {@link Trade} 上使用静态工厂方法来处理新代码。这种类型在 0.22.x
 * 版本中仍然可用，因此现有的回测集成可以迁移，而无需进行重大的补丁更新。
 * </p>
 *
 * @since 0.22.2
 */
@Deprecated(since = "0.22.4")
public class SimulatedTrade extends BaseTrade {

    @Serial
    private static final long serialVersionUID = -905474949010114150L;

    /**
     * 构造方法。
     *
     * @param index  执行交易时的 K 线索引
     * @param series K 线序列
     * @param type   交易类型
     * @since 0.22.2
     */
    protected SimulatedTrade(int index, BarSeries series, Trade.TradeType type) {
        this(index, series, type, series.numFactory().one());
    }

    /**
     * 构造方法。
     *
     * @param index  执行交易时的 K 线索引
     * @param series K 线序列
     * @param type   交易类型
     * @param amount 交易数量
     * @since 0.22.2
     */
    protected SimulatedTrade(int index, BarSeries series, Trade.TradeType type, Num amount) {
        this(index, series, type, amount, new ZeroCostModel());
    }

    /**
     * 构造方法。
     *
     * @param index                执行交易时的 K 线索引
     * @param series               K 线序列
     * @param type                 交易类型
     * @param amount               交易数量
     * @param transactionCostModel 交易执行的成本模型
     * @since 0.22.2
     */
    protected SimulatedTrade(int index, BarSeries series, Trade.TradeType type, Num amount,
            CostModel transactionCostModel) {
        super(index, series, type, amount, transactionCostModel);
        warnDeprecated();
    }

    /**
     * 构造方法。
     *
     * @param index         执行交易时的 K 线索引
     * @param type          交易类型
     * @param pricePerAsset 每单位资产的成交价
     * @since 0.22.2
     */
    protected SimulatedTrade(int index, Trade.TradeType type, Num pricePerAsset) {
        this(index, type, pricePerAsset, pricePerAsset.getNumFactory().one());
    }

    /**
     * 构造方法。
     *
     * @param index         执行交易时的 K 线索引
     * @param type          交易类型
     * @param pricePerAsset 每单位资产的成交价
     * @param amount        交易数量
     * @since 0.22.2
     */
    protected SimulatedTrade(int index, Trade.TradeType type, Num pricePerAsset, Num amount) {
        this(index, type, pricePerAsset, amount, new ZeroCostModel());
    }

    /**
     * 构造方法。
     *
     * @param index                执行交易时的 K 线索引
     * @param type                 交易类型
     * @param pricePerAsset        每单位资产的成交价
     * @param amount               交易数量
     * @param transactionCostModel 交易执行的成本模型
     * @since 0.22.2
     */
    protected SimulatedTrade(int index, Trade.TradeType type, Num pricePerAsset, Num amount,
            CostModel transactionCostModel) {
        super(index, type, pricePerAsset, amount, transactionCostModel);
        warnDeprecated();
    }

    /**
     * @param index  执行交易时的 K 线索引
     * @param series K 线序列
     * @return 买入交易
     * @since 0.22.2
     */
    public static SimulatedTrade buyAt(int index, BarSeries series) {
        return new SimulatedTrade(index, series, Trade.TradeType.BUY);
    }

    /**
     * @param index                执行交易时的 K 线索引
     * @param price                每单位资产的成交价
     * @param amount               交易数量
     * @param transactionCostModel 交易执行的成本模型
     * @return 买入交易
     * @since 0.22.2
     */
    public static SimulatedTrade buyAt(int index, Num price, Num amount, CostModel transactionCostModel) {
        return new SimulatedTrade(index, Trade.TradeType.BUY, price, amount, transactionCostModel);
    }

    /**
     * @param index  执行交易时的 K 线索引
     * @param price  每单位资产的成交价
     * @param amount 交易数量
     * @return 买入交易
     * @since 0.22.2
     */
    public static SimulatedTrade buyAt(int index, Num price, Num amount) {
        return new SimulatedTrade(index, Trade.TradeType.BUY, price, amount);
    }

    /**
     * @param index  执行交易时的 K 线索引
     * @param series K 线序列
     * @param amount 交易数量
     * @return 买入交易
     * @since 0.22.2
     */
    public static SimulatedTrade buyAt(int index, BarSeries series, Num amount) {
        return new SimulatedTrade(index, series, Trade.TradeType.BUY, amount);
    }

    /**
     * @param index                执行交易时的 K 线索引
     * @param series               K 线序列
     * @param amount               交易数量
     * @param transactionCostModel 交易执行的成本模型
     * @return 买入交易
     * @since 0.22.2
     */
    public static SimulatedTrade buyAt(int index, BarSeries series, Num amount, CostModel transactionCostModel) {
        return new SimulatedTrade(index, series, Trade.TradeType.BUY, amount, transactionCostModel);
    }

    /**
     * @param index  执行交易时的 K 线索引
     * @param series K 线序列
     * @return a SELL 交易
     * @since 0.22.2
     */
    public static SimulatedTrade sellAt(int index, BarSeries series) {
        return new SimulatedTrade(index, series, Trade.TradeType.SELL);
    }

    /**
     * @param index  执行交易时的 K 线索引
     * @param price  每单位资产的成交价
     * @param amount 交易数量
     * @return a SELL 交易
     * @since 0.22.2
     */
    public static SimulatedTrade sellAt(int index, Num price, Num amount) {
        return new SimulatedTrade(index, Trade.TradeType.SELL, price, amount);
    }

    /**
     * @param index                执行交易时的 K 线索引
     * @param price                每单位资产的成交价
     * @param amount               交易数量
     * @param transactionCostModel 交易执行的成本模型
     * @return a SELL 交易
     * @since 0.22.2
     */
    public static SimulatedTrade sellAt(int index, Num price, Num amount, CostModel transactionCostModel) {
        return new SimulatedTrade(index, Trade.TradeType.SELL, price, amount, transactionCostModel);
    }

    /**
     * @param index  执行交易时的 K 线索引
     * @param series K 线序列
     * @param amount 交易数量
     * @return a SELL 交易
     * @since 0.22.2
     */
    public static SimulatedTrade sellAt(int index, BarSeries series, Num amount) {
        return new SimulatedTrade(index, series, Trade.TradeType.SELL, amount);
    }

    /**
     * @param index                执行交易时的 K 线索引
     * @param series               K 线序列
     * @param amount               交易数量
     * @param transactionCostModel 交易执行的成本模型
     * @return a SELL 交易
     * @since 0.22.2
     */
    public static SimulatedTrade sellAt(int index, BarSeries series, Num amount, CostModel transactionCostModel) {
        return new SimulatedTrade(index, series, Trade.TradeType.SELL, amount, transactionCostModel);
    }

    private static void warnDeprecated() {
        DeprecationNotifier.warnOnce(SimulatedTrade.class, "org.ta4j.core.BaseTrade");
    }
}
