/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.indicators;

import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.PercentRankIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.num.Num;

/**
 * JMH 微基准测试，涉及 {@code CachedIndicator}/{@code RecursiveCachedIndicator} 读取路径。
 *
 * <p>
 * 每项操作都会遍历 {@value #DEFAULT_BAR_COUNT}-K 线序列中的每个索引一次，这是一次回测的访问模式。评分是按每根 K
 * 线来报告的。
 * <ul>
 * <li>{@code emaFill} - 一个新的 {@link EMAIndicator}：每 K 线出现一次缓存未命中，其
 * {@code calculate()} 在保持写锁的同时读取缓存的前一个值。</li>
 * <li>{@code chainFill} - 在 EMA/SMA {@link NumericIndicator} 链上的一个新的
 * {@link PercentRankIndicator}：混合了未命中与嵌套命中。</li>
 * <li>{@code emaHits} - 经过优化的 EMA：仅适用于递归缓存命中情况。</li>
 * <li>{@code percentRankHits} - 一个经过优化的非递归缓存指标：简单的 {@code getOrCompute}
 * 命中率（控制项）。</li>
 * <li>{@code sharedEmaHits} - 所有基准测试线程都读取了一个加温的 EMA（在共享指标上通常会导致争用）。</li>
 * </ul>
 *
 * <p>
 * {@code Scope.Thread} 状态为每个基准线程提供独立的系列和指标，就像每个线程进行一次回测一样。例如，从仓库根目录运行单线程模式，使用
 * {@code -t <cores>}。
 *
 * <pre>
 * mvn -pl ta4j-core,ta4j-examples -am install -DskipTests
 * mvn -q -pl ta4j-examples dependency:build-classpath -Dmdep.outputFile=target/cp.txt -Dmdep.includeScope=test
 * java -cp ta4j-core/target/classes:ta4j-examples/target/test-classes:ta4j-examples/target/classes:$(cat ta4j-examples/target/cp.txt) \
 *     org.openjdk.jmh.Main CachedIndicatorJmhBenchmark -t 1
 * </pre>
 *
 * <p>
 * {@code ta4j-core/target/classes} 首先出现，因此基准测试测量的是已检查的核心，而不是本地仓库中的较旧的
 * {@code ta4j-core} SNAPSHOT；在切换分支后重新构建它（{@code mvn -pl ta4j-core compile}）。
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 4, time = 1)
@Measurement(iterations = 6, time = 1)
@Fork(2)
public class CachedIndicatorJmhBenchmark {

    static final int DEFAULT_BAR_COUNT = 5_000;

    /** 每个线程系列，就像一次回测中的每个线程一样。 */
    @State(Scope.Thread)
    public static class ThreadSeries {

        final int barCount = DEFAULT_BAR_COUNT;

        BarSeries series;
        ClosePriceIndicator close;
        EMAIndicator warmEma;
        PercentRankIndicator warmPercentRank;

        @Setup(Level.Trial)
        public void setUp() {
            series = CachedIndicatorBenchmark.buildSeries(barCount);
            close = new ClosePriceIndicator(series);
            warmEma = new EMAIndicator(close, 20);
            warmPercentRank = new PercentRankIndicator(close, 50);
            for (int i = 0; i < barCount; i++) {
                warmEma.getValue(i);
                warmPercentRank.getValue(i);
            }
        }
    }

    /** 每个基准测试线程都共享的一个 warmed 指标 */
    @State(Scope.Benchmark)
    public static class SharedSeries {

        final int barCount = DEFAULT_BAR_COUNT;
        EMAIndicator ema;

        @Setup(Level.Trial)
        public void setUp() {
            BarSeries series = CachedIndicatorBenchmark.buildSeries(barCount);
            ema = new EMAIndicator(new ClosePriceIndicator(series), 20);
            for (int i = 0; i < barCount; i++) {
                ema.getValue(i);
            }
        }
    }

    @Benchmark
    @OperationsPerInvocation(DEFAULT_BAR_COUNT)
    public void emaFill(ThreadSeries state, Blackhole blackhole) {
        readAll(new EMAIndicator(state.close, 20), state.barCount, blackhole);
    }

    @Benchmark
    @OperationsPerInvocation(DEFAULT_BAR_COUNT)
    public void chainFill(ThreadSeries state, Blackhole blackhole) {
        NumericIndicator spread = NumericIndicator.of(new EMAIndicator(state.close, 12))
                .minus(new EMAIndicator(state.close, 26))
                .dividedBy(new SMAIndicator(state.close, 20));
        readAll(new PercentRankIndicator(spread, 100), state.barCount, blackhole);
    }

    @Benchmark
    @OperationsPerInvocation(DEFAULT_BAR_COUNT)
    public void emaHits(ThreadSeries state, Blackhole blackhole) {
        readAll(state.warmEma, state.barCount, blackhole);
    }

    @Benchmark
    @OperationsPerInvocation(DEFAULT_BAR_COUNT)
    public void percentRankHits(ThreadSeries state, Blackhole blackhole) {
        readAll(state.warmPercentRank, state.barCount, blackhole);
    }

    @Benchmark
    @OperationsPerInvocation(DEFAULT_BAR_COUNT)
    public void sharedEmaHits(SharedSeries state, Blackhole blackhole) {
        readAll(state.ema, state.barCount, blackhole);
    }

    private static void readAll(Indicator<Num> indicator, int barCount, Blackhole blackhole) {
        for (int i = 0; i < barCount; i++) {
            blackhole.consume(indicator.getValue(i));
        }
    }
}
