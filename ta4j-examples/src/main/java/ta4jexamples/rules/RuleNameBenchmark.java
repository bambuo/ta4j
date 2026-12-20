/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.rules;

import java.text.NumberFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.rules.AbstractRule;
import org.ta4j.core.rules.AndRule;
import org.ta4j.core.rules.FixedRule;

/**
 * 用于比较“急切”与“迟缓”规则命名的基准。
 * <p>
 * 场景：
 * <ul>
 * <li>在构造方法中 eagerly 设置 AndRule 的名称，然后调用 getName()（当前默认做法）</li>
 * <li>在 getName()中懒洋洋地设置/获取 AndRule 的名称（即不在构造方法中设置名称）</li>
 * <li>在构造方法中急于设置名称（使用类名，而不是在子对象上调用 getName()），但从未调用 getName()——这表明当名称从未被访问时，JIT
 * 可能会优化掉字符串构造的开销，尽管无法完全消除 volatile 写操作本身的影响。</li>
 * </ul>
 *
 * @since 0.22.0
 */
public class RuleNameBenchmark {

    private static final Logger LOG = LogManager.getLogger(RuleNameBenchmark.class);

    private static final int DEFAULT_THREADS = Math.max(8, Runtime.getRuntime().availableProcessors());
    private static final int DEFAULT_RULES_PER_THREAD = 100_000;
    private static final int DEFAULT_BATCHES = 3;

    public static void main(String[] args) throws Exception {
        int threads = args.length > 0 ? Integer.parseInt(args[0]) : DEFAULT_THREADS;
        int batches = args.length > 1 ? Integer.parseInt(args[1]) : DEFAULT_BATCHES;
        int rulesPerThread = args.length > 2 ? Integer.parseInt(args[2]) : DEFAULT_RULES_PER_THREAD;

        new RuleNameBenchmark().run(threads, batches, rulesPerThread);
    }

    private void run(int threads, int batches, int rulesPerThread) throws Exception {
        String formattedRulesPerThread = NumberFormat.getIntegerInstance(Locale.US).format(rulesPerThread);
        LOG.info("Starting rule construction benchmark: threads={}, batches={}, rulesPerThread={}", threads, batches,
                formattedRulesPerThread);

        Map<String, ScenarioStats> statsByScenario = new HashMap<>();
        for (int batch = 1; batch <= batches; batch++) {
            runScenario("Eager setName() + getName()", threads, rulesPerThread, this::buildEagerRule, true, batch,
                    statsByScenario);
            runScenario("Lazy setName() + getName()", threads, rulesPerThread, this::buildLazyRule, true, batch,
                    statsByScenario);
            runScenario("Eager setName() + No getName()", threads, rulesPerThread, this::buildEagerRuleNoChildNames,
                    false, batch, statsByScenario);
        }

        LOG.info("=== Rule construction throughput summary (threads={}, batches={}, rulesPerThread={}) ===", threads,
                batches, formattedRulesPerThread);
        statsByScenario.forEach((label, s) -> {
            double avgThroughput = s.totalThroughput / s.runs;
            Duration avgDuration = Duration.ofNanos((long) (s.totalDurationNanos / s.runs));
            LOG.info(
                    "{}: runs={}, avgThroughput={} rules/s, minThroughput={}, maxThroughput={}, avgDuration={}, totalChecksum={}",
                    label, s.runs, NumberFormat.getIntegerInstance(Locale.US).format(avgThroughput),
                    NumberFormat.getIntegerInstance(Locale.US).format(s.minThroughput),
                    NumberFormat.getIntegerInstance(Locale.US).format(s.maxThroughput), avgDuration, s.totalChecksum);
        });
    }

    private void runScenario(String label, int threads, int rulesPerThread, Supplier<Rule> factory, boolean callName,
            int batch, Map<String, ScenarioStats> statsByScenario) throws Exception {
        long started = System.nanoTime();
        long checksum = exercise(threads, rulesPerThread, factory, callName);
        long elapsedNanos = System.nanoTime() - started;
        double elapsedSeconds = elapsedNanos / 1_000_000_000.0;
        double constructions = (double) threads * rulesPerThread;
        double throughput = constructions / elapsedSeconds;

        LOG.debug("Batch {} [{}]: duration={}, throughput={} rules/s, checksum={}", batch, label,
                Duration.ofNanos(elapsedNanos), NumberFormat.getIntegerInstance(Locale.US).format(throughput),
                checksum);

        ScenarioStats stats = statsByScenario.computeIfAbsent(label, k -> new ScenarioStats());
        stats.runs++;
        stats.totalDurationNanos += elapsedNanos;
        stats.totalThroughput += throughput;
        stats.totalChecksum += checksum;
        stats.minThroughput = Math.min(stats.minThroughput, throughput);
        stats.maxThroughput = Math.max(stats.maxThroughput, throughput);
    }

    private long exercise(int threads, int rulesPerThread, Supplier<Rule> factory, boolean callName) throws Exception {
        var pool = Executors.newFixedThreadPool(threads);
        try {
            List<CompletableFuture<Long>> futures = new ArrayList<>(threads);
            for (int t = 0; t < threads; t++) {
                futures.add(CompletableFuture.supplyAsync(() -> {
                    long localChecksum = 0;
                    for (int i = 0; i < rulesPerThread; i++) {
                        Rule r = factory.get();
                        if (callName) {
                            String name = r.getName();
                            localChecksum += name.hashCode();
                        } else {
                            // 选择“Touch”类型，以防止在消除死代码时调用 getName()函数。
                            localChecksum += r.getClass().hashCode();
                        }
                    }
                    return localChecksum;
                }, pool));
            }
            long total = 0;
            for (CompletableFuture<Long> future : futures) {
                total += future.get(5, TimeUnit.MINUTES);
            }
            return total;
        } finally {
            pool.shutdown();
            pool.awaitTermination(30, TimeUnit.SECONDS);
        }
    }

    private Rule buildEagerRule() {
        Rule left = new FixedRule(1);
        Rule right = new FixedRule(2);
        return new AndRule(left, right);
    }

    Rule buildLazyRule() {
        Rule left = new FixedRule(1);
        Rule right = new FixedRule(2);
        return new LazyAndRule(left, right);
    }

    Rule buildEagerRuleNoChildNames() {
        Rule left = new FixedRule(1);
        Rule right = new FixedRule(2);
        return new NoNameLeakAndRule(left, right);
    }

    /**
     * AndRule 的懒人版本，将名称构建工作推迟到 getName()阶段。
     */
    static final class LazyAndRule extends AbstractRule {

        private final Rule rule1;
        private final Rule rule2;

        LazyAndRule(Rule rule1, Rule rule2) {
            this.rule1 = rule1;
            this.rule2 = rule2;
        }

        @Override
        public boolean isSatisfied(int index, TradingRecord tradingRecord) {
            boolean satisfied = rule1.isSatisfied(index, tradingRecord) && rule2.isSatisfied(index, tradingRecord);
            traceIsSatisfied(index, satisfied);
            return satisfied;
        }

        @Override
        protected String createDefaultName() {
            setName(createCompositeName(getClass().getSimpleName(), rule1, rule2));
            return getName();
        }
    }

    /**
     * 一种 eager 变体，在构造方法中构建名称，但避免调用 getName() 来调用子节点（以防止触发它们的 lazy 名称解析）。 这表明，即使当
     * setName()被急切调用时，如果规则中从未调用 getName()，JIT 编译器仍可能优化掉部分字符串构造的开销，尽管无法完全消除 volatile
     * 写操作本身。
     * <p>
     * 注意：在 setName()中的易变写入是一个可观测的副作用，它会导致代码无法完全消除死代码，但字符串构造工作（StringBuilder
     * 操作）如果结果从未被读取，仍然可以进行优化。
     */
    static final class NoNameLeakAndRule extends AbstractRule {

        private final Rule rule1;
        private final Rule rule2;

        NoNameLeakAndRule(Rule rule1, Rule rule2) {
            this.rule1 = rule1;
            this.rule2 = rule2;
            // 立即构造并设置名称，但应使用类名称，而不是在子对象上调用 getName()，以避免触发它们的延迟名称解析。
            // 这使我们能够测试在名称从未被访问时，JIT 是否能够消除字符串构造的开销。
            setName(buildNameWithoutChildNames());
        }

        @Override
        public boolean isSatisfied(int index, TradingRecord tradingRecord) {
            boolean satisfied = rule1.isSatisfied(index, tradingRecord) && rule2.isSatisfied(index, tradingRecord);
            traceIsSatisfied(index, satisfied);
            return satisfied;
        }

        private String buildNameWithoutChildNames() {
            StringBuilder builder = new StringBuilder(getClass().getSimpleName());
            builder.append('(');
            builder.append(rule1 == null ? "null" : rule1.getClass().getSimpleName());
            builder.append(',');
            builder.append(rule2 == null ? "null" : rule2.getClass().getSimpleName());
            builder.append(')');
            return builder.toString();
        }
    }

    private static final class ScenarioStats {
        int runs;
        double totalDurationNanos;
        double totalThroughput;
        double minThroughput = Double.MAX_VALUE;
        double maxThroughput = Double.MIN_VALUE;
        long totalChecksum;
    }
}
