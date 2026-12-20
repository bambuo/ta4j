/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.ExclusionStrategy;
import com.google.gson.FieldAttributes;
import org.ta4j.core.Strategy;
import org.ta4j.core.serialization.DurationTypeAdapter;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * 捕获在执行策略时收集的运行时统计信息，{@link BacktestExecutor} 表示特定条件。
 *
 * @since 0.19
 */
public record BacktestRuntimeReport(Duration overallRuntime, Duration minStrategyRuntime, Duration maxStrategyRuntime,
        Duration averageStrategyRuntime, Duration medianStrategyRuntime, List<StrategyRuntime> strategyRuntimes) {

    /**
     * 用于 JSON 序列化的排除策略，该策略会排除 strategyRuntimes 字段。
     */
    private static final ExclusionStrategy STRATEGY_RUNTIMES_EXCLUSION = new ExclusionStrategy() {
        @Override
        public boolean shouldSkipField(FieldAttributes f) {
            return f.getName().equals("strategyRuntimes");
        }

        @Override
        public boolean shouldSkipClass(Class<?> clazz) {
            return false;
        }
    };

    /**
     * 确保 {@link #strategyRuntimes} 不为空的构造方法。
     *
     * @param overallRuntime         执行所有策略所需的总时间
     * @param minStrategyRuntime     单个策略的最小运行时间
     * @param maxStrategyRuntime     单个策略的最大运行时间
     * @param averageStrategyRuntime 执行策略的平均运行时间
     * @param medianStrategyRuntime  执行策略的平均运行时间
     * @param strategyRuntimes       每个评估策略下的单独运行时间。
     */
    public BacktestRuntimeReport {
        strategyRuntimes = List.copyOf(Objects.requireNonNull(strategyRuntimes, "strategyRuntimes must not be null"));
    }

    /**
     * 创建空的运行时报告。
     *
     * @return 带有已清零统计数据的运行报告
     * @since 0.19
     */
    public static BacktestRuntimeReport empty() {
        return new BacktestRuntimeReport(Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO,
                List.of());
    }

    /**
     * 提供了被评估的策略数量。
     *
     * @return 策略运行次数
     * @since 0.19
     */
    public int strategyCount() {
        return strategyRuntimes.size();
    }

    /**
     * 返回此 {@code BacktestRuntimeReport} 实例的 JSON 字符串表示形式。JSON
     * 格式包含运行时的统计信息，但不包括详细的策略运行时间列表。
     *
     * @return 一个 JSON 字符串，代表此报告的当前状态。
     */
    @Override
    public String toString() {
        Gson gson = new GsonBuilder().registerTypeAdapter(Duration.class, new DurationTypeAdapter())
                .setExclusionStrategies(STRATEGY_RUNTIMES_EXCLUSION)
                .create();
        return gson.toJson(this);
    }

    /**
     * 记录单个策略评估的运行时间。
     *
     * @param strategy 被评估的策略实例
     * @param runtime  评估的经过时间
     * @since 0.19
     */
    public record StrategyRuntime(Strategy strategy, Duration runtime) {

        /**
         * 创建策略运行快照。
         *
         * @since 0.19
         */
        public StrategyRuntime {
            strategy = StrategySnapshots.copy(strategy);
            runtime = Objects.requireNonNull(runtime, "runtime");
        }

        @Override
        public Strategy strategy() {
            return StrategySnapshots.copy(strategy);
        }
    }
}
