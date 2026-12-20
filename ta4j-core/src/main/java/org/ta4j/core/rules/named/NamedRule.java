/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules.named;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.named.internal.NamedComponentRegistry;
import org.ta4j.core.rules.AbstractRule;

import java.util.List;
import java.util.Optional;

/**
 * 作为规则的基础类，可以从简洁的名称标记中重构出规则。
 *
 * <p>
 * 命名规则遵循与 {@code NamedStrategy}
 * 相同的简洁标签规范：标签以简单的类名开始，随后是下划线分隔的构造参数。该标签在规则生命周期内保持不变，并作为日志、JSON 和 CLI
 * 输入中的规范规则名称使用。
 * </p>
 *
 * <p>
 * 实现必须提供一个 {@code (BarSeries, String...)} 构造方法，该构造方法能够解析紧凑标签参数，并委托给一个强类型构造方法。
 * 强类型构造方法在计算传递给 {@link #NamedRule(Class, String...)}
 * 的参数时，会验证其参数是否正确。因此，在规则存在之前，无效输入会被拒绝。 实现方式还必须在静态初始化器中注册其具体类型，并附带
 * {@link #registerImplementation(Class)}。
 * </p>
 *
 * <p>
 * 与 {@code NamedStrategy}
 * 不同，命名规则在序列化时保持其具体规则类型的特性，同时保留简洁的标签作为规则名称。这样能够保持规则序列化格式与现有的规则描述格式的一致性。
 * </p>
 *
 * <p>
 * 注册簿记（包扫描、类加载、注册和标签处理）通过 {@link NamedComponentRegistry} 与命名策略共享。
 * </p>
 *
 * @since 0.29.1
 */
public abstract class NamedRule extends AbstractRule {

    private static final NamedComponentRegistry<NamedRule> REGISTRY = new NamedComponentRegistry<>(NamedRule.class,
            "rule", "NamedRule", NamedRule.class, "org.ta4j.core.rules.named");

    private final String label;

    /**
     * 创建一个以具体类型和参数命名的规则，例如 {@code RsiThresholdRule_BELOW_14_30}。
     *
     * <p>
     * 标签在超类构造方法运行之前就已经构建并验证完毕，因此无效的标签会在任何规则实例存在之前就被拒绝，并且不会留下部分初始化的规则。
     * </p>
     *
     * @param type       具体规则类；其简名前缀为标签，因此 {@link #lookup(String)} 重建的是相同类型
     * @param parameters 以标签标记形式编码的构造方法参数
     * @throws NullPointerException     如果 {@code type} 或某个参数为空
     * @throws IllegalArgumentException 如果 {@code type} 是匿名的，或者其简单名称或参数包含下划线作为标签分隔符
     * @since 0.29.1
     */
    protected NamedRule(Class<? extends NamedRule> type, String... parameters) {
        this.label = buildLabel(type, parameters);
        super();
    }

    /**
     * 确保核心数据包已扫描，并记录任何发现的命名规则。并发初始化调用在扫描进程完成之前会等待，直到扫描结束才会返回。
     *
     * @param basePackages 可选的额外扫描包
     * @since 0.29.1
     */
    public static void initializeRegistry(String... basePackages) {
        REGISTRY.initializeRegistry(basePackages);
    }

    /**
     * 注册一个命名的规则实现。
     *
     * @param type 命名规则子类型
     * @throws IllegalArgumentException 当类型名称无法形成有效的简略标签时
     * @since 0.29.1
     */
    public static void registerImplementation(Class<? extends NamedRule> type) {
        REGISTRY.registerImplementation(type);
    }

    /**
     * 取消注册名为的规则实现。这主要用于测试。
     *
     * @param type 命名规则子类型
     * @return {@code true} 当规则被移除时
     * @since 0.29.1
     */
    public static boolean unregisterImplementation(Class<? extends NamedRule> type) {
        return REGISTRY.unregisterImplementation(type);
    }

    /**
     * 解决一个已注册的名称规则类型，首先初始化默认注册表，以便通过默认包扫描注册的规则可以在简单查找中看到。
     *
     * @param simpleName 简单类别名称
     * @return 可选参数包含已注册的类型
     * @since 0.29.1
     */
    public static Optional<Class<? extends NamedRule>> lookup(String simpleName) {
        return REGISTRY.lookup(simpleName);
    }

    /**
     * 使用简单的类名和可选参数构建紧凑的标签。
     *
     * @param type       具体命名规则类型
     * @param parameters 构造方法参数以字符串形式编码。
     * @return 简洁规则标签
     * @throws IllegalArgumentException 当规则类型为匿名或具有空白的简单名称时，或者当规则类型或参数包含下划线作为标签分隔符时
     * @since 0.29.1
     */
    public static String buildLabel(Class<? extends NamedRule> type, String... parameters) {
        return REGISTRY.buildLabel(type, parameters);
    }

    /**
     * 将紧凑的标签拆分为简单的类名和参数标记。
     *
     * @param label 序列化标签
     * @return 不可变标记列表
     * @since 0.29.1
     */
    public static List<String> splitLabel(String label) {
        return REGISTRY.splitLabel(label);
    }

    /**
     * 解决已注册的命名规则类型或抛出描述性错误。
     *
     * @param simpleName 命名的规则，简单的类名
     * @return 注册类型
     * @since 0.29.1
     */
    public static Class<? extends NamedRule> requireRegistered(String simpleName) {
        return REGISTRY.requireRegistered(simpleName);
    }

    /**
     * 根据其简洁的标签重建一个命名规则，这是 {@link #getName()} 的逆过程。
     *
     * <pre>{@code
     * Rule rule = NamedRule.fromLabel(series, "RsiThresholdRule_BELOW_14_30");
     * }</pre>
     *
     * <p>
     * 规则类型必须已注册（参见 {@link #registerImplementation(Class)} 和
     * {@link #initializeRegistry(String...)}）；标签参数将传递给其
     * {@code (BarSeries, String...)} 构造方法。
     * </p>
     *
     * @param series K 线序列的规则正在评估中
     * @param label  简洁规则标签
     * @return 重新构建的规则
     * @throws NullPointerException     如果 {@code series} 或 {@code label} 为空
     * @throws IllegalArgumentException 如果标签为空，则命名未注册的规则，或者携带参数，该规则会拒绝
     * @throws IllegalStateException    如果规则类型没有可访问的 {@code (BarSeries, String...)}
     *                                  构造方法
     * @since 0.29.1
     */
    public static NamedRule fromLabel(BarSeries series, String label) {
        return REGISTRY.fromLabel(series, label);
    }

    /**
     * 恢复测试的默认扫描基线：清除已扫描的包集和已初始化的标志，以便下一次 {@link #initializeRegistry(String...)}
     * 或默认查找重新扫描。已注册的实现不会被移除。
     */
    static void resetRegistryStateForTests() {
        REGISTRY.resetScanState();
    }

    /**
     * 拒绝者会重新命名，因为标签是 {@link #fromLabel(BarSeries, String)}
     * 从旧规则中重建的依据。再次设置当前的标签是允许的，因此能够恢复规则名称的描述符仍然有效。
     *
     * @param name 规则的当前标签
     * @throws UnsupportedOperationException 如果 {@code name} 与标签不同
     * @since 0.29.1
     */
    @Override
    public final void setName(String name) {
        if (!label.equals(name)) {
            throw new UnsupportedOperationException(
                    "Named rule labels are fixed: cannot rename '" + label + "' to '" + name + "'");
        }
    }

    /**
     * 返回简洁的重建标签。
     *
     * @return 简洁规则标签
     * @since 0.29.1
     */
    @Override
    public final String getName() {
        return label;
    }

    /**
     * 表示名为的规则始终以自定义名称来显示其简略标签。
     *
     * @return 总是 {@code true}
     * @since 0.29.1
     */
    @Override
    public boolean hasCustomName() {
        return true;
    }

    /**
     * 返回压缩重建标签作为默认名称。
     *
     * @return 简洁规则标签
     * @since 0.29.1
     */
    @Override
    protected final String createDefaultName() {
        return label;
    }

    /**
     * 返回紧凑重建标签作为轨迹显示名称，因此规则评估会按照其标签进行记录，而不是按照具体的实现类进行记录。
     *
     * @return 在交易日志中使用的简洁规则标签
     * @since 0.29.1
     */
    @Override
    protected final String getTraceDisplayName() {
        return label;
    }

    /**
     * 将委托规则作为追踪子项，并在紧凑标签下追踪外部命名规则结果。
     *
     * @param delegateRule  执行实际条件检查的委托规则。
     * @param index         K 线索引
     * @param tradingRecord 交易历史
     * @return 如果满足委托规则，则返回 true
     * @since 0.29.1
     */
    protected final boolean evaluateDelegate(Rule delegateRule, int index, TradingRecord tradingRecord) {
        boolean satisfied = evaluateChildRule(delegateRule, "delegate", index, tradingRecord);
        traceIsSatisfied(index, satisfied);
        return satisfied;
    }
}
