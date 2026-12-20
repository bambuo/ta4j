/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 测量侧的相关性核权重指标。
 * <p>
 * 在每个索引中，该指标会返回核心权重。
 *
 * <pre>
 * c_y = exp(-e_y^2 / (2 * sigma^2))  with  e_y = (y_t - x*) / sqrt(R_t)
 * </pre>
 *
 * 在 {@link CorrentropyKalmanFilterIndicator} 的接受固定点候选 {@code x*}
 * 处进行评估。在第一个有效观测值时，权重为 1；在其他情况下，权重为 {@code [0, 1]}
 * 中的有限值，该值描述了该测量对稳健估计的贡献程度；零权重意味着该测量被当前积核拒绝。
 * <p>
 * 该视图将筛选器中的序列和不稳定 K
 * 线计数委托给筛选器，共享筛选器的私有递归状态，并且不会重新执行定点迭代。每当筛选器的当前索引不可用（无效的源/Q/R，非收敛或数值错误）时，该指标返回
 * {@link NaN NaN}。
 *
 * @see CorrentropyKalmanFilterIndicator
 * @since 0.24.2
 */
public class CorrentropyKalmanWeightIndicator extends CachedIndicator<Num> {

    private final CorrentropyKalmanFilterIndicator filter;

    /**
     * 构建由过滤器拥有的测量权重视图。
     *
     * @param filter 当前相关性卡尔曼滤波器，其共享私有状态被读取
     */
    CorrentropyKalmanWeightIndicator(CorrentropyKalmanFilterIndicator filter) {
        super(filter.getBarSeries());
        this.filter = filter;
    }

    /**
     * 计算给定索引时相关性卡尔曼滤波器的测量权重。
     *
     * @param index 用于计算测量权重的指数
     * @return 在给定索引处的测量权重，或者当过滤器的当前索引不可用时，为 {@link NaN NaN}
     */
    @Override
    protected Num calculate(int index) {
        return filter.measurementWeightAt(index);
    }

    /**
     * 将不稳定期的 K 线数量的计数委托给过滤器。
     *
     * @return 过滤器中不稳定 K 线的数量
     */
    @Override
    public int getCountOfUnstableBars() {
        return filter.getCountOfUnstableBars();
    }
}