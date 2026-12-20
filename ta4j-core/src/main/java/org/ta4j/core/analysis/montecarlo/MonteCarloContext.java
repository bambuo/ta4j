/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.montecarlo;

import java.util.List;
import java.util.Objects;
import java.util.function.IntFunction;
import java.util.random.RandomGenerator;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.ta4j.core.indicators.forecast.state.ReturnMoments;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 为某个决策指标准备输入数据给 {@link MonteCarloMethod}
 *
 * <p>
 * 模拟引擎会验证稳定性，整理历史对数收益率窗口，并在调用方法之前确定性地初始化随机生成器。 实现方式必须完全从 {@link #random()}
 * 中获取所有随机性——或者，在 {@link #perPathRandoms()} 存在的情况下，从 {@link #randomForPath(int)}
 * 中通过模拟路径获取随机性——这样，相同的种子就能产生相同的预测结果，而无需考虑路径执行顺序。
 *
 * @param index                预测的决策 K 线索引
 * @param horizon              在 K 线中的正面预测范围
 * @param iterationCount       该方法必须返回的终端样本的确切数量
 * @param historicalLogReturns 有限的对数收益率窗口以 {@code index} 结束； 大小等于配置的回顾周期条数
 * @param moments              在 {@code index} 处的稳定规范对数收益率统计矩
 * @param random               确定性种子随机生成器
 * @param numFactory           底层 K 线序列的数值工厂
 * @param perPathRandoms       可选的引擎提供的、用于独立路径流的工厂；{@code null} 选择
 *                             {@code random} 中的共享顺序流
 * @since 0.24.2
 */
public record MonteCarloContext(int index, int horizon, int iterationCount, List<Num> historicalLogReturns,
        ReturnMoments moments, RandomGenerator random, NumFactory numFactory,
        IntFunction<RandomGenerator> perPathRandoms) {

    /**
     * 验证上下文。携带 {@code perPathRandoms} 的八组件形式在 0.27.1 版本中属于规范形式。
     *
     * @since 0.27.1
     */
    public MonteCarloContext {
        if (index < 0) {
            throw new IllegalArgumentException("index must be >= 0");
        }
        if (horizon < 1 || iterationCount < 1) {
            throw new IllegalArgumentException("horizon and iterationCount must be >= 1");
        }
        historicalLogReturns = Objects.requireNonNull(historicalLogReturns, "historicalLogReturns must not be null");
        moments = Objects.requireNonNull(moments, "moments must not be null");
        random = Objects.requireNonNull(random, "random must not be null");
        numFactory = Objects.requireNonNull(numFactory, "numFactory must not be null");
    }

    /**
     * 创建一个不依赖于每条路径流的上下文：该方法从 {@code random} 依次抽取所有随机性。
     *
     * @param index                预测的决策 K 线索引
     * @param horizon              在 K 线中的正面预测范围
     * @param iterationCount       该方法必须返回的终端样本的确切数量
     * @param historicalLogReturns 以 {@code index} 结束的有限对数收益率窗口。
     * @param moments              在 {@code index} 处的稳定规范对数收益率统计矩
     * @param random               确定性种子随机生成器
     * @param numFactory           底层 K 线序列的数值工厂
     * @since 0.24.2
     */
    public MonteCarloContext(int index, int horizon, int iterationCount, List<Num> historicalLogReturns,
            ReturnMoments moments, RandomGenerator random, NumFactory numFactory) {
        this(index, horizon, iterationCount, historicalLogReturns, moments, random, numFactory, null);
    }

    /**
     * 返回引擎提供的、独立的每条路径随机流生成器。
     *
     * @return 路径流工厂，或 {@code null}，当方法使用共享的序列流时。
     * @since 0.27.1
     */
    public IntFunction<RandomGenerator> perPathRandoms() {
        return perPathRandoms;
    }

    /**
     * 返回模拟路径时，随机生成器a
     * 方法必须使用的对象：{@code pathIndex}。如果存在每条路径的流，则使用独立的种子流；如果不存在，则使用共享的连续流。通过此访问器单独获取每条路径的随机性，可以确保在任何路径执行顺序下，预测结果都具有可重复性。
     *
     * @param pathIndex 模拟路径的零基索引。
     * @return 该路径的确定性随机生成器
     * @since 0.27.1
     */
    public RandomGenerator randomForPath(int pathIndex) {
        return perPathRandoms != null ? perPathRandoms.apply(pathIndex) : random;
    }

    /**
     * 返回本次调用时引擎传给该方法的对数收益率回溯窗口。
     *
     * @return 引擎持有的历史对数收益率窗口，调用方只能读取
     * @since 0.24.2
     */
    @Override
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "The window is engine-owned per invocation and "
            + "handed to the method read-only; copying it per bar would defeat the allocation budget of hot "
            + "forecast paths.")
    public List<Num> historicalLogReturns() {
        return historicalLogReturns;
    }
}
