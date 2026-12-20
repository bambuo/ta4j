/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * {@link CorrentropyKalmanFilterIndicator} 的计量残差指标。
 * <p>
 * 在每个索引中，该指标会返回残差
 *
 * <pre>
 * e_t = y_t - x_t
 * </pre>
 *
 * 在源测量值与过滤器固定点更新所接受的稳健估计值之间。每当测量值或过滤器的当前估计值无法获得，或者它们之间的差异无法在序列
 * {@link org.ta4j.core.num.NumFactory} 中表示时，该指标将返回 {@link NaN NaN}。
 * <p>
 * 该视图将委托系列和不稳定 K 线的计数委托给过滤器，共享过滤器的私有递归状态，并且不会重新执行定点迭代。
 *
 * @see CorrentropyKalmanFilterIndicator
 * @since 0.24.2
 */
class CorrentropyKalmanResidualIndicator extends CachedIndicator<Num> {

    private final CorrentropyKalmanFilterIndicator filter;

    /**
     * 构建过滤器拥有的残差视图。
     *
     * @param filter 当前相关性卡尔曼滤波器，其共享私有状态被读取
     */
    CorrentropyKalmanResidualIndicator(CorrentropyKalmanFilterIndicator filter) {
        super(filter.getBarSeries());
        this.filter = filter;
    }

    /**
     * 计算给定索引处当前积差卡尔曼滤波器的测量残差。
     *
     * @param index 用于计算残差的索引
     * @return 在给定索引处的测量残差，当序列为空或索引位于不稳定区间时，该值为 {@link NaN NaN}
     */
    @Override
    protected Num calculate(int index) {
        if (getBarSeries().getBarCount() == 0) {
            return NaN.NaN;
        }
        int effectiveIndex = Math.max(index, getBarSeries().getBeginIndex());
        return filter.residualAt(effectiveIndex);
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