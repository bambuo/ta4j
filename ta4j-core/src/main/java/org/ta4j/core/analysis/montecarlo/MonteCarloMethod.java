/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.montecarlo;

import java.util.List;

import org.ta4j.core.num.Num;

/**
 * 可交换的蒙特卡洛技术为一次预测生成终端累积对数收益率样本。
 *
 * <p>
 * 实现部分仅负责样本生成。稳定性门控、历史窗口组装、确定性播种、终端值映射以及预测分位数组装等功能仍由调用模拟引擎负责，因此所有方法都具有相同的可观察语义。
 *
 * <p>
 * 合约：
 *
 * <ul>
 * <li>仅从上下文的随机生成器中抽取恰好 {@link MonteCarloContext#iterationCount()} 个样本。</li>
 * <li>每个样本必须是 {@link MonteCarloContext#horizon()} 个时间周期内的有限累计对数收益率。</li>
 * <li>当无法产生稳定的结果时，返回 {@code null}；引擎将这一情况映射为不稳定的预测。</li>
 * </ul>
 *
 * <p>
 * 这些技术运用流畅，与 {@link org.ta4j.core.Rule#and(org.ta4j.core.Rule)
 * Rule.and}的风格一致：每个装饰器都返回一个新的方法，遵循相同的契约；传播不稳定的内部结果；当内部技术违反契约时，声明预测结果不稳定。例如：
 *
 * <pre>{@code
 * MonteCarloMethod method = new ShockPathMonteCarloMethod(ShockModel.HISTORICAL_BOOTSTRAP, VolatilityUpdateMode.EWMA,
 *         0.94).pooledWith(NormalInverseGammaForecastMethod.withEmpiricalPriors().overSmoothedResiduals())
 *         .widenedByRecentVolatility()
 *         .withStudentTScaleMixing();
 * }</pre>
 *
 * @see ShockPathMonteCarloMethod
 * @see NormalInverseGammaForecastMethod
 * @since 0.24.2
 */
@FunctionalInterface
public interface MonteCarloMethod {

    /**
     * 为一个决策索引生成期末累计对数收益率样本。
     *
     * @param context 已验证的模拟输入，包括种子随机生成器
     * @return 当恰好有 {@code context.iterationCount()} 个有限的累积对数收益率样本时，或者当无法产生稳定的结果时，即
     *         {@code null}。
     * @since 0.24.2
     */
    List<Num> terminalReturns(MonteCarloContext context);

    /**
     * 返回的数据是此技术与 {@code other} 的 50/50 混合体。
     *
     * <p>
     * 该技术将领先的 {@code iterationCount / 2} 样本提取出来，而将其余部分作为
     * {@code other}；然后按此顺序将提取出的样本进行合并。 每个组件都运行在其独立的生成器中，该生成器基于上下文生成器的两个连续的
     * {@code nextLong()}
     * 抽取结果进行初始化，因此各个组件的抽取结果不会交错在一起，每个组件都会以缩小的数量再现其独立的抽取结果。当迭代次数少于 2 次时，会得到不稳定的结果。
     *
     * @param other 技术方法与这一方法相结合。
     * @return 合并技术
     * @since 0.26.1
     */
    default MonteCarloMethod pooledWith(MonteCarloMethod other) {
        return new EnsembleMonteCarloMethod(this, other);
    }

    /**
     * 当最近实现的波动率超过当前状态的波动率时，该技术会得到扩展，使用 10 根 K 线作为最近窗口，并且扩展因子上限为 4。
     *
     * @return 扩展技术
     * @see #widenedByRecentVolatility(int, double)
     * @since 0.26.1
     */
    default MonteCarloMethod widenedByRecentVolatility() {
        return new RecentVolatilityWideningMonteCarloMethod(this);
    }

    /**
     * 当最近实现的波动率超过状态波动率时，这种技术的应用范围会扩大。
     *
     * <p>
     * 样本会围绕其自身的平均值进行重新缩放：
     *
     * <pre>
     * factor = min(maxWiden, max(1, recentRealizedVol / stateVol))
     * path   = mean(samples) + factor * (sample - mean(samples))
     * </pre>
     *
     * 其中，{@code recentRealizedVol} 是后验的 {@code recentBarCount}
     * 历史对数收益率的均方根（在较短的回溯窗口中即为整个回溯窗口）。只有离散度发生变化，而位置始终不变，且平静状态（{@code factor = 1}）保持不变。这种
     * widening 在窗口内是确定性的，并不具有随机性。
     *
     * @param recentBarCount 时间窗口长度以 K 线为单位，必须至少为 2。
     * @param maxWiden       widen 因子的上限，必须是一个有限值 &gt;= 1
     * @return 扩展技术
     * @since 0.26.1
     */
    default MonteCarloMethod widenedByRecentVolatility(int recentBarCount, double maxWiden) {
        return new RecentVolatilityWideningMonteCarloMethod(this, recentBarCount, maxWiden);
    }

    /**
     * 采用学生t 分布，自由度为 5，返回此技术。
     *
     * @return 混合尾部技术
     * @see #withStudentTScaleMixing(int)
     * @since 0.26.1
     */
    default MonteCarloMethod withStudentTScaleMixing() {
        return new StudentTScaleMixingMonteCarloMethod(this);
    }

    /**
     * 通过比例混合，使用学生t 尾分布返回此技术。
     *
     * <p>
     * 每个样本都通过一个独立的均值为一的因素
     * {@code f = sqrt(df / chiSq(df)) / E[sqrt(df / chiSq(df))]}，围绕漂移路径进行重新缩放。
     *
     * <pre>
     * path = h * drift + f * (sample - h * drift)
     * </pre>
     *
     * 高斯内部技术在给定自由度下变为学生t
     * 技术，直到均值归一化。较低的自由度会产生更重的尾部；大值会接近未改变的内部技术。在内部技术完成之后，从上下文生成器中为每个样本抽取一个卡方值。
     *
     * @param degreesOfFreedom 混合的自由度，必须为&gt;=2
     * @return 混合尾部技术
     * @since 0.26.1
     */
    default MonteCarloMethod withStudentTScaleMixing(int degreesOfFreedom) {
        return new StudentTScaleMixingMonteCarloMethod(this, degreesOfFreedom);
    }
}
