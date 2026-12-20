/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import java.util.Objects;
import java.util.function.Consumer;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Strategy;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.cost.CostModel;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.acceleration.AccelerationRuntime;
import org.ta4j.core.backtest.TradeExecutionModel.ExecutionTarget;
import org.ta4j.core.num.Num;
import org.ta4j.core.reports.TradingStatementGenerator;
import org.ta4j.core.walkforward.AnchoredExpandingWalkForwardSplitter;
import org.ta4j.core.walkforward.WalkForwardConfig;

/**
 * 用于回测的 {@link BarSeries} 对象的管理器。允许在管理的 K 线序列上运行 {@link Strategy trading
 * strategy}。
 *
 * <p>
 * 管理者借出调用者的 {@link BarSeries}，但不复制它： 策略、指标、执行模型以及持仓规模都遵循相同的模式，因此信号和成交情况在 K
 * 线图表上呈现为相同的形态。管理者从不修改这些模式。
 * </p>
 *
 * <p>
 * 一个交易区间包括其开始时的边界，并且不会超出这些边界进行交易：执行模型和持仓规模仅显示到该交易区间的最后一个索引，因此，如果某个信号需要在之后的一根 K
 * 线上得到确认，则不会得到确认，而结束时仍然开放的持仓将根据相关分析指标被标记为已上市或忽略（参见
 * {@link org.ta4j.core.analysis.OpenPositionHandling}）；将执行模型用
 * {@link ExitOnRunEndModel} 封装，以便在最后一个交易日关闭。 滚动前推的方式总是以这种方式将折部分平展结束。 在窗口之后的 K
 * 线，无论是被保留在受限序列的逻辑末尾，还是被实时数据补充，都不会被使用。 在策略运行期间，管理员不会持有任何锁，因此一个活跃的
 * {@link org.ta4j.core.ConcurrentBarSeries} 会持续接收来自其他线程的读写操作，并且在运行范围内，被替换或移除的 K
 * 线会在其变化时被观察到。 当结果必须与一个不变的窗口相关联时，使用 {@link BacktestExecutor}：如果窗口发生变化，则会出现错误。
 * </p>
 *
 * <p>
 * 默认情况下，{@code run(...)} 重载会通过此管理器配置的 {@link TradingRecordFactory}
 * 创建一个新的交易记录。默认情况下，现有行为保持不变（{@link BaseTradingRecord}），而调用者可以注入自定义记录实现，以实现统一的回测/实时执行路径。
 * </p>
 *
 * <p>
 * 在评估一个策略在一个系列中的表现时，请将此类作为默认的回测入口。对于具有排名和运行时遥测的大型策略批量处理，请切换到
 * {@link BacktestExecutor}。
 * </p>
 */
public class BarSeriesManager {

    /** 记录器 */
    private static final Logger log = LoggerFactory.getLogger(BarSeriesManager.class);

    /** 默认的交易记录工厂 */
    private static final TradingRecordFactory DEFAULT_TRADING_RECORD_FACTORY = (tradeType, startIndex, endIndex,
            transactionCostModel, holdingCostModel) -> new BaseTradingRecord(tradeType, startIndex, endIndex,
                    transactionCostModel, holdingCostModel);

    /** 管理型 K 线序列 */
    private final BarSeries barSeries;

    /** 交易成本模型 */
    private final CostModel transactionCostModel;
    private final CostModel holdingCostModel;

    /** 要使用的成交模型 */
    private final TradeExecutionModel tradeExecutionModel;

    /** 默认使用的交易记录生成工具出现运行过载问题。 */
    private final TradingRecordFactory tradingRecordFactory;

    /**
     * 用于为回测运行创建交易记录的工厂
     *
     * <p>
     * 实现必须每次调用时返回一个新的可变的 {@link TradingRecord}。在多个运行过程中重复使用同一个实例会导致状态在多个执行过程中泄漏。
     * </p>
     *
     * @since 0.22.4
     */
    @FunctionalInterface
    public interface TradingRecordFactory {
        /**
         * 创建交易记录。
         *
         * @param tradeType            策略进入类型
         * @param startIndex           运行起始索引（已固定）
         * @param endIndex             运行结束索引（已锁定）
         * @param transactionCostModel 交易成本模型
         * @param holdingCostModel     持仓成本模型
         * @return 针对该运行的新交易记录实例。
         * @since 0.22.4
         */
        TradingRecord create(TradeType tradeType, int startIndex, int endIndex, CostModel transactionCostModel,
                CostModel holdingCostModel);
    }

    /**
     * 构造方法，{@link #tradeExecutionModel} = {@link TradeOnNextOpenModel}。
     *
     * @param barSeries 需要管理的 K 线序列
     */
    public BarSeriesManager(BarSeries barSeries) {
        this(barSeries, new ZeroCostModel(), new ZeroCostModel(), new TradeOnNextOpenModel());
    }

    /**
     * 构造方法。
     *
     * @param barSeries           需要管理的 K 线序列
     * @param tradeExecutionModel 要使用的成交模型
     * @since 0.22.4
     */
    public BarSeriesManager(BarSeries barSeries, TradeExecutionModel tradeExecutionModel) {
        this(barSeries, new ZeroCostModel(), new ZeroCostModel(), tradeExecutionModel);
    }

    /**
     * 构造方法，{@link #tradeExecutionModel} = {@link TradeOnNextOpenModel}。
     *
     * @param barSeries            需要管理的 K 线序列
     * @param transactionCostModel 该资产交易的成本模型
     * @param holdingCostModel     持有资产的成本模型（例如） 借款)
     */
    public BarSeriesManager(BarSeries barSeries, CostModel transactionCostModel, CostModel holdingCostModel) {
        this(barSeries, transactionCostModel, holdingCostModel, new TradeOnNextOpenModel(),
                DEFAULT_TRADING_RECORD_FACTORY);
    }

    /**
     * 构造方法。
     *
     * @param barSeries            需要管理的 K 线序列
     * @param transactionCostModel 该资产交易的成本模型
     * @param holdingCostModel     持有资产的成本模型（例如，借款）
     * @param tradeExecutionModel  要使用的成交模型
     */
    public BarSeriesManager(BarSeries barSeries, CostModel transactionCostModel, CostModel holdingCostModel,
            TradeExecutionModel tradeExecutionModel) {
        this(barSeries, transactionCostModel, holdingCostModel, tradeExecutionModel, DEFAULT_TRADING_RECORD_FACTORY);
    }

    /**
     * 构造方法。
     *
     * @param barSeries            需要管理的 K 线序列
     * @param transactionCostModel 该资产交易的成本模型
     * @param holdingCostModel     持有资产的成本模型（例如，借款）
     * @param tradeExecutionModel  要使用的成交模型
     * @param tradingRecordFactory 默认运行过载的工厂设置
     * @since 0.22.4
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "The manager borrows the caller's live series so "
            + "strategies, indicators, execution models, and position sizing observe one coherent price revision; "
            + "copying desynchronized signal and fill pricing.")
    public BarSeriesManager(BarSeries barSeries, CostModel transactionCostModel, CostModel holdingCostModel,
            TradeExecutionModel tradeExecutionModel, TradingRecordFactory tradingRecordFactory) {
        Objects.requireNonNull(barSeries, "barSeries");
        Objects.requireNonNull(transactionCostModel, "transactionCostModel");
        Objects.requireNonNull(holdingCostModel, "holdingCostModel");
        Objects.requireNonNull(tradeExecutionModel, "tradeExecutionModel");
        Objects.requireNonNull(tradingRecordFactory, "tradingRecordFactory");
        this.barSeries = barSeries;
        this.transactionCostModel = transactionCostModel;
        this.holdingCostModel = holdingCostModel;
        this.tradeExecutionModel = tradeExecutionModel;
        this.tradingRecordFactory = tradingRecordFactory;
    }

    /**
     * 返回一个具有相同系列、成本模型和记录工厂的经理，其运行以平铺方式结束：除非它本身已经是平铺模式，否则其执行模型会被封装在
     * {@link ExitOnRunEndModel} 中。
     */
    BarSeriesManager exitingOnRunEnd() {
        if (tradeExecutionModel instanceof ExitOnRunEndModel) {
            return this;
        }
        return new BarSeriesManager(barSeries, transactionCostModel, holdingCostModel,
                new ExitOnRunEndModel(tradeExecutionModel), tradingRecordFactory);
    }

    /**
     * @return 管理型 K 线序列
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "Returns the borrowed caller series by contract; see "
            + "the class Javadoc ownership note.")
    public BarSeries getBarSeries() {
        return barSeries;
    }

    /**
     * @return 交易成本模型
     */
    public CostModel getTransactionCostModel() {
        return transactionCostModel;
    }

    /**
     * @return 持仓成本模型
     */
    public CostModel getHoldingCostModel() {
        return holdingCostModel;
    }

    /**
     * 在管理的序列上执行提供的策略。
     *
     * 使用策略 {@link TradeType starting type} 打开持仓
     *
     * @return 来自该运行过程的交易记录
     */
    public TradingRecord run(Strategy strategy) {
        return run(strategy, strategy.getStartingType());
    }

    /**
     * 在管理过的序列中运行所提供的策略（从 startIndex 到 finishIndex）。
     *
     * 使用策略 {@link TradeType starting type} 打开持仓
     *
     * @param strategy    要执行的交易策略（只读）
     * @param startIndex  该运行过程的起始索引（包括在内）
     * @param finishIndex 运行的完成索引（包括在内）
     * @return 一个新的交易记录，包含了该运行中的交易
     */
    public TradingRecord run(Strategy strategy, int startIndex, int finishIndex) {
        return run(strategy, strategy.getStartingType(), barSeries.numFactory().one(), startIndex, finishIndex);
    }

    /**
     * 在管理的序列上执行提供的策略。
     *
     * 以 {@link TradeType tradeType} 的订单打开持仓。
     *
     * @param strategy  要执行的交易策略（只读）
     * @param tradeType 第 {@link TradeType} 个用于开仓
     * @return 一个新的交易记录，包含了该运行中的交易
     */
    public TradingRecord run(Strategy strategy, TradeType tradeType) {
        return run(strategy, tradeType, barSeries.numFactory().one());
    }

    /**
     * 在管理过的序列中运行所提供的策略（从 startIndex 到 finishIndex）。
     *
     * 以 {@link TradeType tradeType} 的订单打开持仓。
     *
     * @param strategy    交易策略
     * @param tradeType   第 {@link TradeType} 个用于开仓
     * @param startIndex  该运行过程的起始索引（包括在内）
     * @param finishIndex 运行的完成索引（包括在内）
     * @return 来自该运行过程的交易记录
     */
    public TradingRecord run(Strategy strategy, TradeType tradeType, int startIndex, int finishIndex) {
        return run(strategy, tradeType, barSeries.numFactory().one(), startIndex, finishIndex);
    }

    /**
     * 在管理的序列上执行提供的策略。
     *
     * @param strategy  交易策略
     * @param tradeType 第 {@link TradeType} 个用于开仓
     * @param amount    用于开仓/平仓的金额
     * @return 来自该运行过程的交易记录
     */
    public TradingRecord run(Strategy strategy, TradeType tradeType, Num amount) {
        Bounds bounds = currentBounds();
        return run(strategy, tradeType, amount, bounds.begin(), bounds.end());
    }

    /**
     * 在管理过的序列中运行所提供的策略（从 startIndex 到 finishIndex）。
     *
     * @param strategy    交易策略
     * @param tradeType   使用 {@link TradeType} 来开启交易
     * @param amount      用于开仓/平仓的金额
     * @param startIndex  该运行过程的起始索引（包括在内）
     * @param finishIndex 运行的完成索引（包括在内）
     * @return 来自该运行过程的交易记录
     */
    public TradingRecord run(Strategy strategy, TradeType tradeType, Num amount, int startIndex, int finishIndex) {
        Bounds window = clampToCurrentBounds(startIndex, finishIndex);
        TradingRecord tradingRecord = createDefaultTradingRecord(tradeType, window);
        return run(strategy, tradingRecord, amount, window.begin(), window.end());
    }

    /**
     * 使用动态仓位计算器（用于开仓），在所管理的 K 线序列上运行指定策略。
     *
     * @param strategy      待执行的策略
     * @param tradeType     第 {@link TradeType} 个用于开仓
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @return 来自该运行过程的交易记录
     * @since 0.22.9
     */
    public TradingRecord run(Strategy strategy, TradeType tradeType, PositionSizer positionSizer) {
        Bounds bounds = currentBounds();
        return run(strategy, tradeType, positionSizer, bounds.begin(), bounds.end());
    }

    /**
     * 使用动态仓位计算器（用于开仓），在所管理的 K 线序列上运行指定策略。
     *
     * @param strategy      待执行的策略
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @return 来自该运行过程的交易记录
     * @since 0.22.9
     */
    public TradingRecord run(Strategy strategy, PositionSizer positionSizer) {
        Objects.requireNonNull(strategy, "strategy");
        return run(strategy, strategy.getStartingType(), positionSizer);
    }

    /**
     * 使用提供的策略类型以及动态入口持仓设定器，在管理的时间序列（从 startIndex 到 finishIndex）中执行该策略。
     *
     * @param strategy      待执行的策略
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param startIndex    该运行过程的起始索引（包括在内）
     * @param finishIndex   运行的完成索引（包括在内）
     * @return 来自该运行过程的交易记录
     * @since 0.22.9
     */
    public TradingRecord run(Strategy strategy, PositionSizer positionSizer, int startIndex, int finishIndex) {
        Objects.requireNonNull(strategy, "strategy");
        return run(strategy, strategy.getStartingType(), positionSizer, startIndex, finishIndex);
    }

    /**
     * 使用动态开仓持仓确定器，在管理的序列中（从 startIndex 到 finishIndex）执行提供的策略。
     *
     * @param strategy      待执行的策略
     * @param tradeType     第 {@link TradeType} 个用于开仓
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param startIndex    该运行过程的起始索引（包括在内）
     * @param finishIndex   运行的完成索引（包括在内）
     * @return 来自该运行过程的交易记录
     * @since 0.22.9
     */
    public TradingRecord run(Strategy strategy, TradeType tradeType, PositionSizer positionSizer, int startIndex,
            int finishIndex) {
        Bounds window = clampToCurrentBounds(startIndex, finishIndex);
        TradingRecord tradingRecord = createDefaultTradingRecord(tradeType, window);
        return run(strategy, tradingRecord, positionSizer, window.begin(), window.end());
    }

    /**
     * 使用提供的交易记录，在管理的序列上运行所提供的策略。
     *
     * <p>
     * 这允许调用者使用不同的 {@link TradingRecord} 实现方式进行回测（例如，具有批量感知功能的
     * {@code BaseTradingRecord}），同时复用 {@link BarSeriesManager} 的执行循环。
     * </p>
     *
     * @param strategy      交易策略
     * @param tradingRecord 需要修改的交易记录实例
     * @return 执行后的提供交易记录
     * @since 0.22.4
     */
    public TradingRecord run(Strategy strategy, TradingRecord tradingRecord) {
        return run(strategy, tradingRecord, barSeries.numFactory().one());
    }

    /**
     * 使用提供的交易记录，在管理的序列上运行所提供的策略。
     *
     * @param strategy      交易策略
     * @param tradingRecord 需要修改的交易记录实例
     * @param amount        用于开仓/平仓的金额
     * @return 执行后的提供交易记录
     * @since 0.22.4
     */
    public TradingRecord run(Strategy strategy, TradingRecord tradingRecord, Num amount) {
        Bounds bounds = currentBounds();
        return run(strategy, tradingRecord, amount, bounds.begin(), bounds.end());
    }

    /**
     * 使用提供的交易记录（从 startIndex 到 finishIndex），在管理的序列上执行所提供的策略。
     *
     * <p>
     * <strong>线程安全：</strong> 这个 {@code BarSeriesManager.run(...)} 重载会修改提供的
     * {@link TradingRecord}。调用者必须确保在该记录访问期间具有独占访问权限，或者在程序执行过程中进行外部同步。在程序执行过程中对同一个
     * {@link TradingRecord} 进行并发读写会导致未定义的行为。
     * </p>
     *
     * @param strategy      交易策略
     * @param tradingRecord 需要修改的交易记录实例
     * @param amount        用于开仓/平仓的金额
     * @param startIndex    该运行过程的起始索引（包括在内）
     * @param finishIndex   运行的完成索引（包括在内）
     * @return 执行后的提供交易记录
     * @since 0.22.4
     */
    public TradingRecord run(Strategy strategy, TradingRecord tradingRecord, Num amount, int startIndex,
            int finishIndex) {
        Objects.requireNonNull(amount, "amount");
        return run(strategy, tradingRecord, startIndex, finishIndex, (index, runSeries) -> amount, false);
    }

    /**
     * 使用动态开仓持仓确定器和提供的交易记录，在管理的序列上执行所提供的策略。
     *
     * @param strategy      待执行的策略
     * @param tradingRecord 需要修改的交易记录实例
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @return 执行后的提供交易记录
     * @since 0.22.9
     */
    public TradingRecord run(Strategy strategy, TradingRecord tradingRecord, PositionSizer positionSizer) {
        Bounds bounds = currentBounds();
        return run(strategy, tradingRecord, positionSizer, bounds.begin(), bounds.end());
    }

    /**
     * 使用提供的交易记录以及动态开仓持仓指标，在管理的序列中（从 startIndex 到 finishIndex）执行所提供的策略。
     *
     * @param strategy      待执行的策略
     * @param tradingRecord 需要修改的交易记录实例
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param startIndex    该运行过程的起始索引（包括在内）
     * @param finishIndex   运行的完成索引（包括在内）
     * @return 执行后的提供交易记录
     * @since 0.22.9
     */
    public TradingRecord run(Strategy strategy, TradingRecord tradingRecord, PositionSizer positionSizer,
            int startIndex, int finishIndex) {
        return runWithPositionSizer(strategy, tradingRecord, positionSizer, startIndex, finishIndex);
    }

    /**
     * 在一个读取范围内读取逻辑边界，以防止并发的驱逐或追加操作将开始索引与不同修订版本的结束索引配对。
     */
    private Bounds currentBounds() {
        return barSeries.withReadLock(() -> new Bounds(barSeries.getBeginIndex(), barSeries.getEndIndex()));
    }

    private record Bounds(int begin, int end) {
    }

    /**
     * 将请求的运行窗口限制在当前序列的边界内。默认的运行时，会创建记录并在这个窗口内迭代，因此，在创建记录时，被添加或移除的 K
     * 线可能会导致记录和运行出现不同的窗口。
     */
    private Bounds clampToCurrentBounds(int startIndex, int finishIndex) {
        Bounds bounds = currentBounds();
        return new Bounds(Math.max(startIndex, bounds.begin()), Math.min(finishIndex, bounds.end()));
    }

    private TradingRecord createDefaultTradingRecord(TradeType tradeType, Bounds window) {
        TradingRecord tradingRecord = tradingRecordFactory.create(tradeType, window.begin(), window.end(),
                transactionCostModel, holdingCostModel);
        if (tradingRecord == null) {
            throw new IllegalStateException("tradingRecordFactory returned null");
        }
        return tradingRecord;
    }

    /**
     * 执行针对一种策略的滚动前推测试，使用该策略的起始交易类型和单位金额。
     *
     * @param strategy 待执行的策略
     * @param config   滚动前推配置
     * @return 滚动前推执行结果
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult runWalkForward(Strategy strategy, WalkForwardConfig config) {
        Objects.requireNonNull(strategy, "strategy");
        Num unitAmount = barSeries.numFactory().one();
        return runWalkForward(strategy, strategy.getStartingType(), unitAmount, config, null);
    }

    /**
     * 使用提供的开仓交易类型和单位金额，对一个策略执行滚动前推的测试。
     *
     * @param strategy  待执行的策略
     * @param tradeType 开仓交易类型
     * @param config    滚动前推配置
     * @return 滚动前推执行结果
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult runWalkForward(Strategy strategy, TradeType tradeType,
            WalkForwardConfig config) {
        Num unitAmount = barSeries.numFactory().one();
        return runWalkForward(strategy, tradeType, unitAmount, config, null);
    }

    /**
     * 执行带明确金额的滚动前推测试。
     *
     * @param strategy  待执行的策略
     * @param tradeType 开仓交易类型
     * @param amount    用于开仓/平仓的金额
     * @param config    滚动前推配置
     * @return 滚动前推执行结果
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult runWalkForward(Strategy strategy, TradeType tradeType, Num amount,
            WalkForwardConfig config) {
        return runWalkForward(strategy, tradeType, amount, config, null);
    }

    /**
     * 使用提供的开仓交易类型和动态未平仓头寸规划器，对一个策略执行滚动前推的测试。
     *
     * @param strategy      待执行的策略
     * @param tradeType     开仓交易类型
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param config        滚动前推配置
     * @return 滚动前推执行结果
     * @since 0.22.9
     */
    public StrategyWalkForwardExecutionResult runWalkForward(Strategy strategy, TradeType tradeType,
            PositionSizer positionSizer, WalkForwardConfig config) {
        return runWalkForward(strategy, tradeType, positionSizer, config, null);
    }

    /**
     * 对一个策略执行滚动前推的测试，该策略采用动态未平仓头寸器。
     *
     * @param strategy      待执行的策略
     * @param positionSizer 动态仓位计算器（用于开仓）
     * @param config        滚动前推配置
     * @return 滚动前推执行结果
     * @since 0.22.9
     */
    public StrategyWalkForwardExecutionResult runWalkForward(Strategy strategy, PositionSizer positionSizer,
            WalkForwardConfig config) {
        Objects.requireNonNull(strategy, "strategy");
        return runWalkForward(strategy, strategy.getStartingType(), positionSizer, config, null);
    }

    /**
     * 执行一种策略的滚动前推测试，可选择性地提供每个折阶段的进展更新。
     *
     * @param strategy         待执行的策略
     * @param tradeType        开仓交易类型
     * @param amount           用于开仓/平仓的金额
     * @param config           滚动前推配置
     * @param progressCallback 可选的回调函数，接收已完成的折数
     * @return 滚动前推执行结果
     * @since 0.22.4
     */
    public StrategyWalkForwardExecutionResult runWalkForward(Strategy strategy, TradeType tradeType, Num amount,
            WalkForwardConfig config, Consumer<Integer> progressCallback) {
        StrategyWalkForwardExecutor executor = new StrategyWalkForwardExecutor(this, new TradingStatementGenerator(),
                new AnchoredExpandingWalkForwardSplitter());
        return executor.execute(strategy, tradeType, amount, config, progressCallback);
    }

    /**
     * 执行针对一种策略的滚动前推测试，该策略使用动态开仓量提供程序，并且可以选择每轮进展更新。
     *
     * @param strategy         待执行的策略
     * @param tradeType        开仓交易类型
     * @param positionSizer    动态仓位计算器（用于开仓）
     * @param config           滚动前推配置
     * @param progressCallback 可选的回调函数，接收已完成的折数
     * @return 滚动前推执行结果
     * @since 0.22.9
     */
    public StrategyWalkForwardExecutionResult runWalkForward(Strategy strategy, TradeType tradeType,
            PositionSizer positionSizer, WalkForwardConfig config, Consumer<Integer> progressCallback) {
        StrategyWalkForwardExecutor executor = new StrategyWalkForwardExecutor(this, new TradingStatementGenerator(),
                new AnchoredExpandingWalkForwardSplitter());
        return executor.execute(strategy, tradeType, positionSizer, config, progressCallback);
    }

    private TradingRecord runWithPositionSizer(Strategy strategy, TradingRecord tradingRecord,
            PositionSizer positionSizer, int startIndex, int finishIndex) {
        Objects.requireNonNull(tradingRecord, "tradingRecord");
        Objects.requireNonNull(positionSizer, "positionSizer");
        TradeType runTradeType = tradingRecord.getStartingType();
        return run(strategy, tradingRecord, startIndex, finishIndex,
                (index, runSeries) -> amountForNextOperation(positionSizer, index, strategy, tradingRecord,
                        runTradeType, runSeries),
                true);
    }

    /**
     * 在 {@code [startIndex, finishIndex]}
     * 期间运行策略，在运行开始时限制策略在序列边界内执行。执行模型和规模仅在那个窗口期间对序列可见，因此在窗口结束后的任何时间都不会进行任何交易：在窗口结束处仍然开放的持仓将根据其未平仓头寸政策继续保留，而不是以窗口从未见过的价格关闭。
     */
    private TradingRecord run(Strategy strategy, TradingRecord tradingRecord, int startIndex, int finishIndex,
            AmountResolver amountResolver, boolean skipZeroEntries) {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(tradingRecord, "tradingRecord");
        Objects.requireNonNull(amountResolver, "amountResolver");
        // 两个边界都来自同一个读取范围，因此它们之间的移除操作无法将一个过期的开始值与一个更新的结束值配对。
        Bounds bounds = currentBounds();
        int runBeginIndex = Math.max(startIndex, bounds.begin());
        int runEndIndex = Math.min(finishIndex, bounds.end());
        RunWindowBarSeries runSeries = new RunWindowBarSeries(barSeries, runEndIndex);

        if (log.isTraceEnabled()) {
            log.trace("Running strategy (indexes: {} -> {}): {} (starting with {})", runBeginIndex, runEndIndex,
                    strategy, tradingRecord.getStartingType());
        }

        try (AccelerationRuntime.Scope ignored = AccelerationRuntime.open(barSeries, runBeginIndex, runEndIndex)) {
            int lastProcessedIndex = runEndIndex;
            if (runBeginIndex <= runEndIndex) {
                for (int i = runBeginIndex;; i++) {
                    lastProcessedIndex = i;
                    runSeries.markBarProcessed();
                    tradeExecutionModel.onBar(i, tradingRecord, runSeries);
                    // 在这两个索引之间的每个时间段……
                    if (strategy.shouldOperate(i, tradingRecord)) {
                        Num amount = amountResolver.amount(i, runSeries);
                        if (skipZeroEntries && tradingRecord.isClosed() && amount.isZero()) {
                            log.debug("Skipping entry at index {} because the position sizer returned zero", i);
                        } else {
                            tradeExecutionModel.execute(i, tradingRecord, runSeries, amount);
                        }
                    }
                    if (i == runEndIndex) {
                        break;
                    }
                }
            }

            tradeExecutionModel.onRunEnd(lastProcessedIndex, tradingRecord, runSeries);
            return tradingRecord;
        }
    }

    /** 解决了在运行窗口的索引下操作的金额问题。 */
    @FunctionalInterface
    private interface AmountResolver {
        Num amount(int index, BarSeries runSeries);
    }

    private Num amountForIndex(PositionSizer positionSizer, int index, Strategy strategy, TradingRecord tradingRecord,
            TradeType tradeType, BarSeries runSeries) {
        Num amount = positionSizer.amount(positionSizerContext(index, strategy, tradingRecord, tradeType, runSeries));
        if (amount != null && amount.isZero()) {
            return amount;
        }
        validateAmount(amount);
        return amount;
    }

    private static void validateAmount(Num amount) {
        if (amount == null || amount.isNaN()) {
            throw new IllegalArgumentException("Amount must be positive and finite");
        }

        if (amount.isNegativeOrZero() || !Double.isFinite(amount.doubleValue())) {
            throw new IllegalArgumentException("Amount must be positive and finite");
        }
    }

    private Num amountForNextOperation(PositionSizer positionSizer, int index, Strategy strategy,
            TradingRecord tradingRecord, TradeType tradeType, BarSeries runSeries) {
        if (tradingRecord.isClosed()) {
            return amountForIndex(positionSizer, index, strategy, tradingRecord, tradeType, runSeries);
        }
        return tradingRecord.getCurrentPosition().amount();
    }

    private PositionSizer.Context positionSizerContext(int index, Strategy strategy, TradingRecord tradingRecord,
            TradeType tradeType, BarSeries runSeries) {
        ExecutionTarget target = tradeExecutionModel.estimateEntryTarget(index, runSeries, tradeType);
        if (target == null) {
            target = fallbackSizingTarget(index, runSeries);
        }
        return new PositionSizer.Context(index, target.index(), target.price(), strategy, runSeries, tradeType,
                tradingRecord, transactionCostModel, holdingCostModel);
    }

    private static ExecutionTarget fallbackSizingTarget(int index, BarSeries barSeries) {
        int fallbackIndex = index;
        if (barSeries.isEmpty()) {
            return new ExecutionTarget(index, barSeries.numFactory().one());
        }
        int safeBegin = barSeries.getBeginIndex();
        int safeEnd = barSeries.getEndIndex();
        if (fallbackIndex < safeBegin) {
            fallbackIndex = safeBegin;
        } else if (fallbackIndex > safeEnd) {
            fallbackIndex = safeEnd;
        }
        return new ExecutionTarget(fallbackIndex, barSeries.getBar(fallbackIndex).getClosePrice());
    }

}
