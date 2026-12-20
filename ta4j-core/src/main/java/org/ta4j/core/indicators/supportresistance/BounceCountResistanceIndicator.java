/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.supportresistance;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 通过统计价格从同一区域反弹到更低点的频率，来识别阻力水平。
 *
 * <p>
 * 每当价格方向从上升转为下降时，记录一次反弹； 反弹被分为不同的价格区间，以容忍较小的价格差异。
 *
 * @since 0.22.3
 */
public class BounceCountResistanceIndicator extends AbstractBounceCountIndicator {

    /**
     * 构造方法使用 {@link ClosePriceIndicator} 和无限历史数据。
     *
     * @param series     支持 K 线序列
     * @param bucketSize 用于分组反弹价格的绝对桶大小
     * @since 0.22.3
     */
    public BounceCountResistanceIndicator(BarSeries series, Num bucketSize) {
        super(series, bucketSize);
    }

    /**
     * 构造方法使用自定义价格指标和无限历史数据。
     *
     * @param priceIndicator 要分析的价格指标
     * @param bucketSize     用于分组反弹价格的绝对桶大小
     * @since 0.22.3
     */
    public BounceCountResistanceIndicator(Indicator<Num> priceIndicator, Num bucketSize) {
        super(priceIndicator, bucketSize);
    }

    /**
     * 采用全配置构造方法
     *
     * @param priceIndicator 要分析的价格指标
     * @param lookbackCount  需要评估的 K 线数量（对于整个历史记录，该数值为非正数）
     * @param bucketSize     用于分组反弹价格的绝对桶大小
     * @since 0.22.3
     */
    public BounceCountResistanceIndicator(Indicator<Num> priceIndicator, int lookbackCount, Num bucketSize) {
        super(priceIndicator, lookbackCount, bucketSize);
    }

    /**
     * 实现者更倾向于在平局时选择较低的价格。
     */
    @Override
    protected boolean preferLowerPriceOnTie() {
        return false;
    }

    /**
     * 验证记录是否出现反弹
     */
    @Override
    protected boolean shouldRecordBounce(int previousDirection, int newDirection) {
        return previousDirection > 0 && newDirection < 0;
    }

    /**
     * 返回在数值变得可靠之前所需的不稳定 K 线的数量。
     */
    @Override
    public int getCountOfUnstableBars() {
        return super.getCountOfUnstableBars();
    }
}
