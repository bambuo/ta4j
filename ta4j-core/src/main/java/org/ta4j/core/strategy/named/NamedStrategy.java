/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.strategy.named;

import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseStrategy;
import org.ta4j.core.Rule;
import org.ta4j.core.Strategy;
import org.ta4j.core.named.internal.NamedComponentRegistry;
import org.ta4j.core.serialization.ComponentDescriptor;

import java.util.*;
import java.util.function.BiConsumer;

/**
 * 用于从简洁的命名标记中重构策略的基础类。
 *
 * <h2>紧凑型名称格式</h2>
 * <p>
 * 简洁的标签名称必须遵循以下格式：
 * </p>
 *
 * <pre>{@code <SimpleName>_<param1>_<param2>_...}</pre>
 * <p>
 * 位置：
 * </p>
 * <ul>
 * <li><strong>SimpleName</strong>：策略实现的简单类名（不包括包名）</li>
 * <li><strong>参数</strong>：由下划线分隔的零个或多个参数值，每个参数都是构造方法参数的字符串表示形式。<strong>下划线被保留作为分隔符，不允许在参数值内使用。</strong></li>
 * </ul>
 * <p>
 * 示例：
 * </p>
 * <ul>
 * <li>{@code "MyStrategy"} - 无参数</li>
 * <li>{@code "MyStrategy_10"} - 单个整数参数</li>
 * <li>{@code "MyStrategy_10_0.5"} - 两个参数（整数和小数）</li>
 * <li>{@code "DayOfWeekStrategy_MONDAY_FRIDAY"} - 两个枚举参数</li>
 * </ul>
 * <p>
 * 在构建超类时使用
 * {@link #buildLabel(Class, String...)}，以确保标记格式的一致性。标签必须包含重建实例所需的全部信息，包括不稳定的 K
 * 线计数，如果它们有所不同，也必须包含。
 * </p>
 *
 * <h2>构造方法要求</h2>
 * <p>
 * <strong>每个 {@code NamedStrategy} 实现都必须提供一个构造方法，该构造方法接受紧凑名称格式：</strong>
 * </p>
 *
 * <pre>{@code
 * public YourStrategy(BarSeries series, String... parameters) {
 *     // 解析参数并委托给主构造方法
 *     this(series, parseParam1(parameters), parseParam2(parameters), ...);
 * }
 * }</pre>
 * <p>
 * 这个构造方法必须能够解析参数标记（通过拆分简单名称后后面的下划线来获得），并重构策略实例。序列化层在从 JSON
 * 或其他格式反序列化策略时会调用这个构造方法。
 * </p>
 * <p>
 * 最佳实践：在 varargs 构造方法内解析参数，并将其委托给一个具有强类型定义的构造方法，以避免重复的规则构建逻辑。
 * 快速验证输入参数，并对错误的参数发出包含有用信息的 {@link IllegalArgumentException} 通知。
 * </p>
 *
 * <h2>注册</h2>
 * <p>
 * 名为的策略在反序列化之前必须注册。有两种方法：
 * </p>
 *
 * <h3>手动注册（适用于自定义策略，推荐使用）</h3>
 * <p>
 * 在静态初始化器中注册每个策略类：
 * </p>
 *
 * <pre>{@code
 * public class MyStrategy extends NamedStrategy {
 *     static {
 *         registerImplementation(MyStrategy.class);
 *     }
 *     // ... 构造方法和实现
 * }
 * }</pre>
 *
 * <h3>自动包裹扫描</h3>
 * <p>
 * 对于具有多个命名策略的项目，可以在应用程序启动时扫描整个包的内容：
 * </p>
 *
 * <pre>{@code
 * // 仅扫描 ta4j 默认包
 * NamedStrategy.initializeRegistry();
 *
 * // 扫描默认包及自定义包
 * NamedStrategy.initializeRegistry("com.mycompany.strategies", "com.mycompany.trading");
 * }</pre>
 * <p>
 * 包扫描功能会自动发现并注册所有在指定包中扩展 {@code NamedStrategy} 的非抽象类。默认包
 * {@code "org.ta4j.core.strategy.named"} 在首次使用时也会自动进行扫描。
 * </p>
 * <p>
 * <strong>注意：</strong>包扫描适用于基于文件的加载和基于 JAR 的类加载，但要求类在运行时位于类路径上。
 * </p>
 *
 * <h2>序列化</h2>
 * <p>
 * 在通过 {@link #toDescriptor()} 序列化到 JSON 格式时，策略类型始终为
 * {@link #SERIALIZED_TYPE}，标签字段中包含简略名称。反序列化层使用 {@link #splitLabel(String)}
 * 来提取简单的类名和参数，然后查找已注册的类型并调用 varargs 构造方法。
 * </p>
 *
 * <h2>示例实现</h2>
 *
 * <pre>{@code
 * public class MovingAverageStrategy extends NamedStrategy {
 *     static {
 *         registerImplementation(MovingAverageStrategy.class);
 *     }
 *
 *     private final int shortPeriod;
 *     private final int longPeriod;
 *
 *     // 强类型构造方法
 *     public MovingAverageStrategy(BarSeries series, int shortPeriod, int longPeriod) {
 *         super(buildLabel(MovingAverageStrategy.class, String.valueOf(shortPeriod), String.valueOf(longPeriod)),
 *                 buildEntryRule(series, shortPeriod, longPeriod), buildExitRule(series, shortPeriod, longPeriod));
 *         this.shortPeriod = shortPeriod;
 *         this.longPeriod = longPeriod;
 *     }
 *
 *     // 用于反序列化的变长参数构造方法
 *     public MovingAverageStrategy(BarSeries series, String... parameters) {
 *         this(series, Integer.parseInt(parameters[0]), Integer.parseInt(parameters[1]));
 *     }
 *
 *     // ... 规则构建方法
 * }
 * }</pre>
 *
 * @since 0.19
 */
public abstract class NamedStrategy extends BaseStrategy {

    /**
     * JSON {@code type} 由 {@link #toDescriptor()} 编写。
     */
    public static final String SERIALIZED_TYPE = NamedStrategy.class.getSimpleName();

    private static final NamedComponentRegistry<NamedStrategy> REGISTRY = new NamedComponentRegistry<>(
            NamedStrategy.class, "strategy", "NamedStrategy", NamedStrategy.class, "org.ta4j.core.strategy.named");

    /**
     * 保护构造方法，允许子类提供完全格式化的标签（因此为 {@link Strategy#getName()}）。
     *
     * @param label        策略标签，也作为序列化值
     * @param entryRule    开仓规则
     * @param exitRule     平仓规则
     * @param unstableBars 不稳定期的 K 线数量
     */
    protected NamedStrategy(String label, Rule entryRule, Rule exitRule, int unstableBars) {
        super(label, entryRule, exitRule, unstableBars);
        registerImplementation(getClass());
    }

    /**
     * 一个受保护的构造方法，默认将 {@code unstableBars} 设置为 {@code 0}
     *
     * @param label     策略标签，也作为序列化值
     * @param entryRule 开仓规则
     * @param exitRule  平仓规则
     */
    protected NamedStrategy(String label, Rule entryRule, Rule exitRule) {
        super(label, entryRule, exitRule);
        registerImplementation(getClass());
    }

    /**
     * 确保核心包已扫描，并记录任何发现的已注册策略。
     */
    public static void initializeRegistry(String... basePackages) {
        REGISTRY.initializeRegistry(basePackages);
    }

    /**
     * 注册一个 {@link NamedStrategy}
     * 实现，以便仅通过其简洁的标签来重构。自定义策略应在应用程序启动期间调用此方法（通常从静态初始化器开始）。
     *
     * @param type 策略子类型。
     */
    public static void registerImplementation(Class<? extends NamedStrategy> type) {
        REGISTRY.registerImplementation(type);
    }

    /**
     * 取消注册之前已注册的 {@link NamedStrategy} 实现 此方法主要用于测试目的，以便清理通过静态初始化器注册策略的测试夹具。
     *
     * @param type 取消注册策略子类型
     * @return {@code true} 如果策略已注册并被移除，{@code false} 如果策略未注册
     */
    public static boolean unregisterImplementation(Class<? extends NamedStrategy> type) {
        return REGISTRY.unregisterImplementation(type);
    }

    /**
     * 解决一个已注册的名称策略类型，首先初始化默认注册表，以便通过默认包扫描注册的策略能够在简单查找中可见。
     *
     * @param simpleName 简单的类名（不包括包）
     * @return 可选参数包含已注册的类型
     */
    public static Optional<Class<? extends NamedStrategy>> lookup(String simpleName) {
        return REGISTRY.lookup(simpleName);
    }

    /**
     * 使用简单的类名和可选参数构建序列化标签。
     *
     * @param type       具体策略类型
     * @param parameters 构造方法参数以字符串形式编码。
     * @return 紧凑策略标签
     */
    public static String buildLabel(Class<? extends NamedStrategy> type, String... parameters) {
        return REGISTRY.buildLabel(type, parameters);
    }

    /**
     * 将序列化的标签分解为简单的类名和参数标记。
     *
     * @param label 序列化标签
     * @return 不可变标记列表，其中索引 {@code 0} 为简单类名
     * @throws IllegalArgumentException 如果标签为空或为空
     */
    public static List<String> splitLabel(String label) {
        return REGISTRY.splitLabel(label);
    }

    /**
     * 为每一个给定的参数组合构建策略。
     *
     * @param series                支撑 K 线序列
     * @param parameterPermutations 构造方法参数的有序排列
     * @param factory               负责实例化该策略的工厂。
     * @param <T>                   具体命名的策略类型
     * @return 已实例化的策略列表
     */
    public static <T extends NamedStrategy> List<Strategy> buildAllStrategyPermutations(BarSeries series,
            Iterable<String[]> parameterPermutations, Factory<T> factory) {
        return buildAllStrategyPermutations(series, parameterPermutations, factory, null);
    }

    /**
     * 为每一个给定的参数组合构建策略。
     *
     * @param series                支撑 K 线序列
     * @param parameterPermutations 构造方法参数的有序排列
     * @param factory               负责实例化该策略的工厂。
     * @param failureHandler        一个可选的处理器，负责接收由工厂抛出的
     *                              {@link IllegalArgumentException} 参数以及 snapshot。当
     *                              {@code null} 抛出异常时，该异常会被重新抛出。
     * @param <T>                   具体命名的策略类型
     * @return 已实例化的策略列表
     */
    public static <T extends NamedStrategy> List<Strategy> buildAllStrategyPermutations(BarSeries series,
            Iterable<String[]> parameterPermutations, Factory<T> factory,
            BiConsumer<String[], IllegalArgumentException> failureHandler) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(parameterPermutations, "parameterPermutations");
        Objects.requireNonNull(factory, "factory");

        List<Strategy> strategies = new ArrayList<>();
        for (String[] parameters : parameterPermutations) {
            if (parameters == null) {
                throw new IllegalArgumentException("Parameter entry cannot be null");
            }
            String[] args = Arrays.copyOf(parameters, parameters.length);
            try {
                strategies.add(factory.create(series, args));
            } catch (IllegalArgumentException ex) {
                if (failureHandler == null) {
                    throw ex;
                }
                failureHandler.accept(Arrays.copyOf(args, args.length), ex);
            }
        }
        return strategies;
    }

    /**
     * 根据其简洁的标签重建一个名为该策略的实例，该实例与 {@link #getName()} 相反。
     *
     * <pre>{@code
     * Strategy strategy = NamedStrategy.fromLabel(series, "MyStrategy_14_30");
     * }</pre>
     *
     * <p>
     * 策略类型必须已注册（参见 {@link #registerImplementation(Class)} 和
     * {@link #initializeRegistry(String...)}）；标签参数被传递给其
     * {@code (BarSeries, String...)} 构造方法。
     * </p>
     *
     * @param series 该策略运行的 K 线序列
     * @param label  紧凑策略标签
     * @return 重新构建的策略
     * @throws NullPointerException     如果 {@code series} 或 {@code label} 为空
     * @throws IllegalArgumentException 如果标签为空，或未注册策略，或策略拒绝的参数，则跳过。
     * @throws IllegalStateException    如果策略类型没有可访问的 {@code (BarSeries, String...)}
     *                                  构造方法
     * @since 0.29.1
     */
    public static NamedStrategy fromLabel(BarSeries series, String label) {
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
     * 序列化层使用的辅助工具，用于确保策略已注册。
     *
     * @param simpleName 命名策略简单类别名称
     * @return 注册类型
     */
    public static Class<? extends NamedStrategy> requireRegistered(String simpleName) {
        return REGISTRY.requireRegistered(simpleName);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ComponentDescriptor toDescriptor() {
        return ComponentDescriptor.builder().withType(SERIALIZED_TYPE).withLabel(getName()).build();
    }

    @Override
    public String toString() {
        return getName();
    }

    /**
     * {@link #buildAllStrategyPermutations(BarSeries, Iterable, Factory)} 使用的工厂接口。
     *
     * @param <T> 具体命名的策略类型
     */
    @FunctionalInterface
    public interface Factory<T extends NamedStrategy> {
        T create(BarSeries series, String... parameters);
    }
}
