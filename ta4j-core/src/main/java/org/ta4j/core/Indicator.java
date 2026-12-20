/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import org.ta4j.core.num.Num;
import org.ta4j.core.named.NamedAssetRegistry;
import org.ta4j.core.serialization.ComponentDescriptor;
import org.ta4j.core.serialization.IndicatorSerialization;
import org.ta4j.core.serialization.IndicatorSerializationException;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/**
 * 基于 {@link BarSeries K 线序列} 计算的指标。
 *
 * <p>
 * 为 K 线序列中的每个索引返回一个 <b>T</b> 类型的值。
 *
 * <p>
 * 指标将价格、成交量或其他指标转换为新的数据序列，例如移动平均线和相对强弱指数（RSI）。指标可以按需计算，也可以提前计算，是构建 {@link Rule
 * 规则}的基础。通过 {@link #getValue(int)} 按索引读取指标值。
 *
 * @param <T> 返回值类型，例如 Double 或 Boolean
 */
public interface Indicator<T> {

    /**
     * 返回指定 K 线绝对索引处的值。
     *
     * <p>
     * 若指标在同一索引处组合多个序列，调用方须确保各序列均可访问该索引，且该索引指向相互对应的观测值。仅凭索引范围相同无法保证数据对齐。若非负索引指向已移除的
     * K 线，{@link BaseBarSeries} 会返回仍保留的第一根 K 线，可能引入未来数据。
     *
     * @param index K 线索引
     * @return 指标值
     */
    T getValue(int index);

    /**
     * 当 {@code this} 指标已有足够的 K 线来准确计算指标值时，返回 {@code true}。否则返回
     * {@code false}，表示数据不足，指标值不可靠。稳定性按下式判断：
     *
     * <pre>
     * isStable = {@link BarSeries#getBarCount()} >= {@link #getCountOfUnstableBars()}
     * </pre>
     *
     * @return 指标值计算正确时返回 true
     */
    default boolean isStable() {
        return getBarSeries().getBarCount() >= getCountOfUnstableBars();
    }

    /**
     * 返回 {@code this} 指标在计算结果尚不可靠的初始阶段所涵盖的 K 线数量。
     *
     * @return 不稳定期的 K 线数量
     */
    int getCountOfUnstableBars();

    /**
     * @return 关联的 K 线序列
     */
    BarSeries getBarSeries();

    /**
     * @return 以 Stream 形式返回 {@code this} 指标在 {@link #getBarSeries()} 上的全部值
     */
    default Stream<T> stream() {
        int beginIndex = getBarSeries().getBeginIndex();
        int endIndex = getBarSeries().getEndIndex();
        if (beginIndex < 0 || endIndex < beginIndex) {
            return Stream.empty();
        }
        return LongStream.range((long) beginIndex, (long) endIndex + 1L).mapToObj(index -> getValue((int) index));
    }

    /**
     * 以 Double 数组形式返回 {@link Indicator} 在指定 {@code index} 和 {@code barCount}
     * 确定的范围内的所有值。若 {@link Indicator} 基于 {@link Num Num}，转换为 double 时精度可能略有损失。
     *
     * @param ref      指标
     * @param index    索引
     * @param barCount K 线数量
     * @return 由 {@code index} 和 {@code barCount} 确定的范围内的 Double 数组
     */
    static Double[] toDouble(Indicator<Num> ref, int index, int barCount) {
        int startIndex = Math.max(0, index - barCount + 1);
        return IntStream.range(startIndex, startIndex + barCount)
                .mapToObj(ref::getValue)
                .map(Num::doubleValue)
                .toArray(Double[]::new);
    }

    /**
     * 将 {@code this} 指标序列化为 JSON 格式，包含其类型、数值参数以及子指标信息。
     *
     * <p>
     * 序列化过程通过反射技术来解析指标的结构，提取数字构造参数，并递归地序列化子指标。生成的 JSON 可用于使用
     * {@link #fromJson(BarSeries, String)} 重构一个等效的指标实例。
     *
     * <p>
     * JSON 格式包含以下内容：
     * <ul>
     * <li>指标的简单类名（类型）</li>
     * <li>从构造方法实参中提取的数值参数</li>
     * <li>以嵌套组件描述符表示的子指标</li>
     * </ul>
     *
     * @return 指标的 JSON 描述
     * @throws IndicatorSerializationException 当反射、类加载或 JSON 生成出错导致序列化失败时抛出。
     *                                         此异常会封装所有底层序列化失败，为错误处理提供统一的异常类型。
     * @since 0.19
     */
    default String toJson() {
        return IndicatorSerialization.toJson(this);
    }

    /**
     * 将 {@code this} 指标转换为一个结构化的描述符，可以嵌入到其他组件元数据内部。
     *
     * <p>
     * 该方法创建了一个 {@link ComponentDescriptor}
     * 对象，用于表示指标的结构，包括其类型、数值参数以及子指标。该描述符可用于序列化、比较或嵌入到更大的组件层次结构中（如规则或策略）。
     *
     * <p>
     * 描述符提取过程：
     * <ul>
     * <li>通过反射技术来 introspect 指标的各个字段。</li>
     * <li>提取数字构造参数</li>
     * <li>递归处理子指标，处理循环引用</li>
     * <li>构建表示指标构成的树状结构</li>
     * </ul>
     *
     * @return 指标的组件描述符
     * @throws IndicatorSerializationException 如果由于反射错误、类加载问题或处理循环引用的问题导致描述符创建失败，则会发生此异常。此异常封装了所有底层失败情况，为错误处理提供了统一的异常类型。
     * @since 0.19
     */
    default ComponentDescriptor toDescriptor() {
        return IndicatorSerialization.describe(this);
    }

    /**
     * 将 {@code this} 指标以简洁的命名形式呈现，使用 ta4j 的默认命名资产注册表。
     *
     * @return 简写表达式
     * @throws IllegalArgumentException 如果无法用已注册的简写形式表示该指标，则无需使用这些参数。
     * @since 0.23.1
     */
    default String toExpression() {
        return IndicatorSerialization.toExpression(this);
    }

    /**
     * 使用提供的命名资源注册表，将 {@code this} 指标以简洁的命名形式呈现。
     *
     * @param registry 命名资产注册表
     * @return 简写表达式
     * @throws IllegalArgumentException 如果无法用已注册的简写形式表示该指标，则无需使用这些参数。
     * @since 0.23.1
     */
    default String toExpression(NamedAssetRegistry registry) {
        return IndicatorSerialization.toExpression(this, registry);
    }

    /**
     * 该指标直接读取的源头指标，按评估顺序排列。
     *
     * <p>
     * 非缓存的包装器指标（例如 {@code UnaryOperationIndicator}）会覆盖此方法，以暴露它们委托给的源代码。
     * {@link org.ta4j.core.indicators.CachedIndicator}
     * 遍历此图表，从重新定位源开始，通过中间层，将有界序列窗口起点前移的无效化过程传播到复合指标的每个组成部分，而不是在第一个非缓存层时停止。
     *
     * <p>
     * 对于由另一系列数据支持的依赖关系，{@link org.ta4j.core.indicators.CachedIndicator}
     * 在消费者的索引空间中直接使用源变化索引。因此，相同索引的构成需要为读写和无效化操作分别提供相应的绝对索引；该图表并未声明索引映射。
     *
     * <p>
     * 该图是一个构造顺序的有向无环图：包装器只能在构造时声明其接收到的源，因此遍历过程总是会终止。
     *
     * @return 直接来源指标，当此指标仅读取 K 线数据时为空。
     * @since 0.24.2
     */
    default List<Indicator<?>> getDependencies() {
        return List.of();
    }

    /**
     * 从序列化的表示中重构一个指标实例。
     *
     * <p>
     * 该方法解析一个 JSON 负载（通常由 {@link #toJson()} 生成），并重构一个等效的指标实例。反序列化过程：
     * <ul>
     * <li>将 JSON 解析为组件描述结构</li>
     * <li>通过类路径中的简单名称来解析指标类型。</li>
     * <li>将构造方法参数与描述符值匹配</li>
     * <li>递归实例化子指标</li>
     * <li>通过基于反射的构造方法匹配来构建指标</li>
     * </ul>
     *
     * <p>
     * <strong>重要：</strong> 指标类型必须从类路径中解析出来。自定义指标类必须位于
     * {@code org.ta4j.core.indicators} 包中，或者正确注册以便成功反序列化。
     *
     * @param series 将系列数据附加到重建的指标上
     * @param json   由 {@link #toJson()} 生成的序列化指标载荷
     * @return 指标实例
     * @throws IndicatorSerializationException 如果因以下原因导致反序列化失败：
     *                                         <ul>
     *                                         <li>无效的或格式错误的 JSON 语法</li>
     *                                         <li>未知的指标类型（类别未找到或不在预期的包中）</li>
     *                                         <li>缺少或不兼容的构造方法参数</li>
     *                                         <li>构造方法实例化失败</li>
     *                                         <li>类加载或反射错误</li>
     *                                         </ul>
     *                                         此异常会捕获所有底层序列化解析失败的情况，为错误处理提供统一的异常类型。原始原因被保留，并可通过
     *                                         {@link Throwable#getCause()} 访问。
     * @since 0.19
     */
    static Indicator<?> fromJson(BarSeries series, String json) {
        return IndicatorSerialization.fromJson(series, json);
    }

    /**
     * 使用 ta4j 的默认命名资产注册表，从简洁的命名简写表达式中重构一个指标。
     *
     * @param series     将系列数据附加到重建的指标上
     * @param expression 简写表达式
     * @return 指标实例
     * @since 0.23.1
     */
    static Indicator<?> fromExpression(BarSeries series, String expression) {
        return IndicatorSerialization.fromExpression(series, expression);
    }

    /**
     * 使用提供的命名资产注册表，从简洁的命名简写表达式重构一个指标。
     *
     * @param series     将系列数据附加到重建的指标上
     * @param expression 简写表达式
     * @param registry   命名资产注册表
     * @return 指标实例
     * @since 0.23.1
     */
    static Indicator<?> fromExpression(BarSeries series, String expression, NamedAssetRegistry registry) {
        return IndicatorSerialization.fromExpression(series, expression, registry);
    }
}
