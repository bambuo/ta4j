/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import org.ta4j.core.rules.AndRule;
import org.ta4j.core.rules.NotRule;
import org.ta4j.core.rules.OrRule;
import org.ta4j.core.rules.XorRule;
import org.ta4j.core.named.NamedAssetRegistry;
import org.ta4j.core.serialization.ComponentDescriptor;
import org.ta4j.core.serialization.ComponentSerialization;
import org.ta4j.core.serialization.RuleSerialization;

/**
 * 用于构建 {@link Strategy 交易策略} 的交易规则。一条规则可由其他规则组合而成。
 *
 * <p>
 * 规则封装交易决策逻辑，例如指标交叉、止损阈值或布尔条件。通过 {@link #isSatisfied(int, TradingRecord)} 按 K
 * 线索引评估规则。使用 {@link #and(Rule)}、{@link #or(Rule)} 或 {@link #negation()}
 * 等逻辑运算组合基本规则，即可表达复杂的决策逻辑。
 * </p>
 */
public interface Rule {

    /**
     * 控制规则评估过程中的日志记录行为。
     *
     * <p>
     * SLF4J TRACE 日志记录是关闭功能。此选项仅改变评估过程中所输出的详细信息量，此时相关的日志记录功能已启用 TRACE 模式。
     *
     * @since 0.22.7
     */
    enum TraceMode {
        /**
         * 在相同的范围评估中，为已评估的规则发出一个追踪事件，同时抑制子规则的追踪事件。
         */
        SUMMARY,
        /** 为这条规则及其在评估范围内的所有子规则生成跟踪日志。 */
        VERBOSE
    }

    /**
     * 将这条规则序列化为 JSON 格式。
     *
     * @return JSON 表示形式
     * @since 0.22
     */
    default String toJson() {
        ComponentDescriptor descriptor = RuleSerialization.describe(this);
        return ComponentSerialization.toJson(descriptor);
    }

    /**
     * 将这一规则转换为结构化描述符。
     *
     * @return 规则的组件描述
     * @since 0.23.1
     */
    default ComponentDescriptor toDescriptor() {
        return RuleSerialization.describe(this);
    }

    /**
     * 使用 ta4j 的默认命名资产注册表，将这一规则表示为一个简洁的简写表达式。
     *
     * @return 简写表达式
     * @throws IllegalArgumentException 如果没有可以表示该规则的注册简写
     * @since 0.23.1
     */
    default String toExpression() {
        return RuleSerialization.toExpression(this);
    }

    /**
     * 将这条规则用提供的命名资产注册表转换为简洁的简写表达式。
     *
     * @param registry 命名资产注册表
     * @return 简写表达式
     * @throws IllegalArgumentException 如果没有可以表示该规则的注册简写
     * @since 0.23.1
     */
    default String toExpression(NamedAssetRegistry registry) {
        return RuleSerialization.toExpression(this, registry);
    }

    /**
     * 从 JSON 中构建规则。
     *
     * @param series K 线序列上下文
     * @param json   载荷
     * @return 重构规则
     * @since 0.22
     */
    static Rule fromJson(BarSeries series, String json) {
        ComponentDescriptor descriptor = ComponentSerialization.parse(json);
        return RuleSerialization.fromDescriptor(series, descriptor);
    }

    /**
     * 使用 ta4j 的默认命名资产注册表，从简洁的简写表达式中构建规则。
     *
     * @param series     K 线序列上下文
     * @param expression 简写表达式
     * @return 重构规则
     * @since 0.23.1
     */
    static Rule fromExpression(BarSeries series, String expression) {
        return RuleSerialization.fromExpression(series, expression);
    }

    /**
     * 使用提供的命名资产注册表，从简洁的命名简写表达式中构建规则。
     *
     * @param series     K 线序列上下文
     * @param expression 简写表达式
     * @param registry   命名资产注册表
     * @return 重构规则
     * @since 0.23.1
     */
    static Rule fromExpression(BarSeries series, String expression, NamedAssetRegistry registry) {
        return RuleSerialization.fromExpression(series, expression, registry);
    }

    /**
     * @param rule 另一条交易规则
     * @return 这个规则是此规则与所提供的规则的 AND 组合
     */
    default Rule and(Rule rule) {
        return new AndRule(this, rule);
    }

    /**
     * @param rule 另一条交易规则
     * @return 一条规则，是这条规则与所提供的规则的或组合。
     */
    default Rule or(Rule rule) {
        return new OrRule(this, rule);
    }

    /**
     * @param rule 另一条交易规则
     * @return 这个规则是此规则与所提供的规则的 XOR 组合
     */
    default Rule xor(Rule rule) {
        return new XorRule(this, rule);
    }

    /**
     * @return 一条与该规则逻辑相反的规则。
     */
    default Rule negation() {
        return new NotRule(this);
    }

    /**
     * @param index K 线索引
     * @return 如果提供的索引满足此规则，则返回 true；否则返回 false。
     */
    default boolean isSatisfied(int index) {
        return isSatisfied(index, (TradingRecord) null);
    }

    /**
     * @param index         K 线索引
     * @param tradingRecord 可能需要的交易历史记录
     * @return 如果提供的索引满足此规则，则返回 true；否则返回 false。
     */
    boolean isSatisfied(int index, TradingRecord tradingRecord);

    /**
     * 根据提供的跟踪细节，对这条规则进行一次性评估。不支持范围跟踪的实现方式可能会忽略 {@code traceMode}，并将任务委托给
     * {@link #isSatisfied(int, TradingRecord)} 来处理。
     *
     * @param index     K 线索引
     * @param traceMode 仅此评估的跟踪详情；{@code null} 使用 {@link TraceMode#VERBOSE}
     * @return 如果提供的索引满足此规则，则返回 true；否则返回 false。
     * @since 0.22.7
     */
    default boolean isSatisfiedWithTraceMode(int index, TraceMode traceMode) {
        return isSatisfiedWithTraceMode(index, null, traceMode);
    }

    /**
     * 根据提供的跟踪细节，对这条规则进行一次性评估。不支持范围跟踪的实现方式可能会忽略 {@code traceMode}，并将任务委托给
     * {@link #isSatisfied(int, TradingRecord)} 来处理。
     *
     * @param index         K 线索引
     * @param tradingRecord 可能需要的交易历史记录
     * @param traceMode     仅此评估的跟踪详情；{@code null} 使用 {@link TraceMode#VERBOSE}
     * @return 如果提供的索引满足此规则，则返回 true；否则返回 false。
     * @since 0.22.7
     */
    default boolean isSatisfiedWithTraceMode(int index, TradingRecord tradingRecord, TraceMode traceMode) {
        return isSatisfied(index, tradingRecord);
    }

    /**
     * 为这条规则设置一个易于理解的名称。支持名称设置的实现应覆盖此方法。
     *
     * <p>
     * 默认实现是一个无操作函数，不存储名称。
     *
     * @param name 期望的名称；如果 {@code null} 为空，则应将规则名称重置为实施特定的默认设置。
     * @since 0.19
     */
    default void setName(String name) {
        // 默认设置为 no-op，以保留那些尚未支持命名规则的自定义规则实现的向后兼容性
    }

    /**
     * 返回该规则配置的名称。
     *
     * @return 一个描述性的名称或轻量级的默认名称
     * @since 0.19
     */
    default String getName() {
        return toString();
    }
}
