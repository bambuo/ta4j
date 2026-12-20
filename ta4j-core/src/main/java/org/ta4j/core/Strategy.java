/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.named.NamedAssetRegistry;
import org.ta4j.core.serialization.ComponentDescriptor;
import org.ta4j.core.serialization.StrategySerialization;

/**
 * {@code Strategy}（交易策略）由两条相互配合的 {@link Rule 规则} 组成。开仓规则决定是否建议开仓，平仓规则决定是否建议平仓。
 *
 * <p>
 * ta4j 通过 {@code BarSeriesManager} 或 {@code BacktestExecutor} 在回测中逐根 K
 * 线评估策略，也支持实时评估。策略根据当前索引和交易记录，通过 {@code shouldEnter} 或 {@code shouldExit}
 * 给出开仓或平仓信号。可用 {@link #and(Strategy)}、{@link #or(Strategy)} 等逻辑运算组合策略。
 * </p>
 *
 * <p>
 * 实盘评估时，ta4j 使用调用方在 {@code index} 处提供的 K 线状态。若每收到一笔行情就替换最后一根 K 线，策略会依据仍在形成的实时 K
 * 线做出判断。若只在追加完整 K 线后评估，则依据已收盘的 K 线做出判断。
 * </p>
 */
public interface Strategy {

    /**
     * @return 策略名称
     */
    String getName();

    /**
     * @return 开仓规则
     */
    Rule getEntryRule();

    /**
     * 返回此策略的开仓交易类型。
     *
     * <p>
     * 默认为 {@link TradeType#BUY}（仅做多）。只做空的策略应重写此方法。
     * </p>
     *
     * @return 开仓交易类型
     * @since 0.22.2
     */
    default TradeType getStartingType() {
        return TradeType.BUY;
    }

    /**
     * @return 平仓规则
     */
    Rule getExitRule();

    /**
     * @param strategy 另一个策略
     * @return 两个 {@link Strategy 策略} 按逻辑与组合后的策略
     */
    Strategy and(Strategy strategy);

    /**
     * @param strategy 另一个策略
     * @return 两个 {@link Strategy 策略} 按逻辑或组合后的策略
     */
    Strategy or(Strategy strategy);

    /**
     * @param name         策略名称
     * @param strategy     另一个策略
     * @param unstableBars 策略从序列起始处忽略的 K 线数量
     * @return 两个 {@link Strategy 策略} 按逻辑与组合后的策略
     */
    Strategy and(String name, Strategy strategy, int unstableBars);

    /**
     * @param name         策略名称
     * @param strategy     另一个策略
     * @param unstableBars 策略从序列起始处忽略的 K 线数量
     * @return 两个 {@link Strategy 策略} 按逻辑或组合后的策略
     */
    Strategy or(String name, Strategy strategy, int unstableBars);

    /**
     * @return {@link Strategy strategy} 的相反情况
     */
    Strategy opposite();

    /**
     * @param unstableBars 策略从序列起始处忽略的 K 线数量
     */
    void setUnstableBars(int unstableBars);

    /**
     * @return unstableBars 该策略忽略的 K 线序列中第一根 K 线的数量
     */
    int getUnstableBars();

    /**
     * @param index K 线索引
     * @return 如果在该索引下该策略不稳定，则返回 true；否则返回 false（稳定）。
     */
    boolean isUnstableAt(int index);

    /**
     * @param index         K 线索引
     * @param tradingRecord 可能需要的交易历史记录
     * @return 真实推荐一种交易，虚假则不予推荐
     */
    default boolean shouldOperate(int index, TradingRecord tradingRecord) {
        Position position = tradingRecord.getCurrentPosition();
        if (position.isNew()) {
            return shouldEnter(index, tradingRecord);
        } else if (position.isOpened()) {
            return shouldExit(index, tradingRecord);
        }
        return false;
    }

    /**
     * <p>
     * <b>实施说明：</b> 这种重载方式忽略了交易状态。在实时执行中，建议使用
     * {@link #shouldEnter(int, TradingRecord)}，这样规则可以查看未平仓头寸，避免在持仓已打开时再次发出开仓信号。
     * </p>
     *
     * @param index K 线索引
     * @return true 表示推荐进入，false 则表示不推荐
     */
    default boolean shouldEnter(int index) {
        return shouldEnter(index, (TradingRecord) null);
    }

    /**
     * <p>
     * <b>实施说明：</b> 适用于实时系统，因此进入决策应包含当前持仓状态。在经纪商确认成交后，保持 {@code tradingRecord}
     * 与已执行的交易同步。
     * </p>
     *
     * @param index         K 线索引
     * @param tradingRecord 可能需要的交易历史记录
     * @return true 表示推荐进入，false 则表示不推荐
     */
    default boolean shouldEnter(int index, TradingRecord tradingRecord) {
        return !isUnstableAt(index) && getEntryRule().isSatisfied(index, tradingRecord);
    }

    /**
     * 根据提供的跟踪细节，对开仓规则进行一次评估。不支持范围跟踪的实现方式可能会忽略 {@code traceMode}，并将任务委托给
     * {@link #shouldEnter(int, TradingRecord)} 来处理。
     *
     * @param index     K 线索引
     * @param traceMode 仅此评估的跟踪详情；{@code null} 使用 {@link Rule.TraceMode#VERBOSE}
     * @return true 表示推荐进入，false 则表示不推荐
     * @since 0.22.7
     */
    default boolean shouldEnterWithTraceMode(int index, Rule.TraceMode traceMode) {
        return shouldEnterWithTraceMode(index, null, traceMode);
    }

    /**
     * 根据提供的跟踪细节，对开仓规则进行一次评估。不支持范围跟踪的实现方式可能会忽略 {@code traceMode}，并将任务委托给
     * {@link #shouldEnter(int, TradingRecord)} 来处理。
     *
     * @param index         K 线索引
     * @param tradingRecord 可能需要的交易历史记录
     * @param traceMode     仅此评估的跟踪详情；{@code null} 使用 {@link Rule.TraceMode#VERBOSE}
     * @return true 表示推荐进入，false 则表示不推荐
     * @since 0.22.7
     */
    default boolean shouldEnterWithTraceMode(int index, TradingRecord tradingRecord, Rule.TraceMode traceMode) {
        return shouldEnter(index, tradingRecord);
    }

    /**
     * @param index K 线索引
     * @return 为推荐平仓，则返回 true，否则返回 false
     */
    default boolean shouldExit(int index) {
        return shouldExit(index, (TradingRecord) null);
    }

    /**
     * @param index         K 线索引
     * @param tradingRecord 可能需要的交易历史记录
     * @return 为推荐平仓，则返回 true，否则返回 false
     */
    default boolean shouldExit(int index, TradingRecord tradingRecord) {
        return !isUnstableAt(index) && getExitRule().isSatisfied(index, tradingRecord);
    }

    /**
     * 根据提供的跟踪细节，对平仓规则进行一次评估。不支持范围跟踪的实现方式可能会忽略 {@code traceMode}，并将任务委托给
     * {@link #shouldExit(int, TradingRecord)} 来处理。
     *
     * @param index     K 线索引
     * @param traceMode 仅此评估的跟踪详情；{@code null} 使用 {@link Rule.TraceMode#VERBOSE}
     * @return 为推荐平仓，则返回 true，否则返回 false
     * @since 0.22.7
     */
    default boolean shouldExitWithTraceMode(int index, Rule.TraceMode traceMode) {
        return shouldExitWithTraceMode(index, null, traceMode);
    }

    /**
     * 根据提供的跟踪细节，对平仓规则进行一次评估。不支持范围跟踪的实现方式可能会忽略 {@code traceMode}，并将任务委托给
     * {@link #shouldExit(int, TradingRecord)} 来处理。
     *
     * @param index         K 线索引
     * @param tradingRecord 可能需要的交易历史记录
     * @param traceMode     仅此评估的跟踪详情；{@code null} 使用 {@link Rule.TraceMode#VERBOSE}
     * @return 为推荐平仓，则返回 true，否则返回 false
     * @since 0.22.7
     */
    default boolean shouldExitWithTraceMode(int index, TradingRecord tradingRecord, Rule.TraceMode traceMode) {
        return shouldExit(index, tradingRecord);
    }

    /**
     * 将 {@code this} 策略序列化为 JSON 格式，包含其元数据和规则描述。
     *
     * @return 策略的 JSON 描述
     * @throws NullPointerException  如果该策略或其任何组成部分处于 {@code null} 状态
     * @throws IllegalStateException 如果由于 JSON 生成过程中的内部错误导致序列化失败
     * @throws RuntimeException      如果因I/O 错误或运行时异常在 JSON 处理过程中序列化失败，请继续。
     * @since 0.19
     */
    default String toJson() {
        return StrategySerialization.toJson(this);
    }

    /**
     * 将 {@code this} 策略序列化为紧凑的 opt-in 策略 JSON v2 格式，使用 ta4j 的默认命名资产注册表进行编写。
     *
     * @return 紧凑型 JSON v2 负载
     * @since 0.23.1
     */
    default String toCompactJson() {
        return StrategySerialization.toCompactJson(this);
    }

    /**
     * 将 {@code this} 策略序列化为紧凑的选入式策略 JSON v2 编写格式，使用提供的命名资产注册表。
     *
     * @param registry 命名资产注册表
     * @return 紧凑型 JSON v2 负载
     * @since 0.23.1
     */
    default String toCompactJson(NamedAssetRegistry registry) {
        return StrategySerialization.toCompactJson(this, registry);
    }

    /**
     * 使用 ta4j 的默认命名资产注册表，将 {@code this} 策略表示为一个简洁的命名简写表达式。
     *
     * @return 紧凑策略的简写表达
     * @throws IllegalArgumentException 如果无法用已注册的简写方式表示该策略
     * @since 0.23.1
     */
    default String toExpression() {
        return StrategySerialization.toExpression(this);
    }

    /**
     * 将 Renders {@code this} 策略以简洁的命名方式呈现，使用提供的命名资产注册表。
     *
     * @param registry 命名资产注册表
     * @return 紧凑策略的简写表达
     * @throws IllegalArgumentException 如果无法用已注册的简写方式表示该策略
     * @since 0.23.1
     */
    default String toExpression(NamedAssetRegistry registry) {
        return StrategySerialization.toExpression(this, registry);
    }

    /**
     * 将 {@code this} 策略转换为一个结构化的描述符，可以嵌入到其他组件元数据内部。
     *
     * @return 策略的组件描述
     * @throws NullPointerException     如果该策略或其任何规则为 {@code null}
     * @throws IllegalArgumentException 如果规则序列化因不支持的构造方法签名或无效的规则配置而失败
     * @since 0.19
     */
    default ComponentDescriptor toDescriptor() {
        return StrategySerialization.describe(this);
    }

    /**
     * 从序列化的表示形式重构策略实例。
     *
     * @param series 将支持序列附加到重建的策略中；不得为 {@code null}
     * @param json   由 {@link #toJson()} 或选择性的 {@code version: 2} 创作工具生成的序列化策略负载；不能是
     *               {@code null}，并且必须是有效的策略 JSON 格式。
     * @return 从规范描述形式中恢复出具有进入和平仓规则的重建策略实例
     * @throws NullPointerException     如果 {@code series} 或 {@code json} 等于
     *                                  {@code null}
     * @throws IllegalArgumentException 如果 JSON
     *                                  负载格式错误、缺少必需的组件描述符（进入/平仓规则）、包含不兼容的组件类型，或者在反序列化过程中验证失败
     * @throws IllegalStateException    如果由于缺少构造方法、实例化错误或未解决的组件依赖关系而导致策略构建失败
     * @since 0.19
     */
    static Strategy fromJson(BarSeries series, String json) {
        return StrategySerialization.fromJson(series, json);
    }

    /**
     * 根据提供的命名资产注册表，从规范 JSON 或可选的策略 JSON v2 创作表单中重构策略。
     *
     * @param series   支持系列，用于附加到重建的策略中
     * @param json     规范或v2 JSON 有效载荷
     * @param registry 命名资产注册表
     * @return 重建策略
     * @since 0.23.1
     */
    static Strategy fromJson(BarSeries series, String json, NamedAssetRegistry registry) {
        return StrategySerialization.fromJson(series, json, registry);
    }

    /**
     * 该工具使用 ta4j 的默认命名资产注册表，从简洁的命名策略表达式中重构策略。
     *
     * @param series     支持系列，用于附加到重建的策略中
     * @param expression 简写表达式
     * @return 重建策略
     * @since 0.23.1
     */
    static Strategy fromExpression(BarSeries series, String expression) {
        return StrategySerialization.fromExpression(series, expression);
    }

    /**
     * 根据提供的命名策略表达式，从压缩的命名策略表达式中重构策略。
     *
     * @param series     支持系列，用于附加到重建的策略中
     * @param expression 简写表达式
     * @param registry   命名资产注册表
     * @return 重建策略
     * @since 0.23.1
     */
    static Strategy fromExpression(BarSeries series, String expression, NamedAssetRegistry registry) {
        return StrategySerialization.fromExpression(series, expression, registry);
    }
}
