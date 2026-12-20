/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

/**
 * 最近的分形波段指标共享基础。
 * <p>
 * 这个基础部分通过
 * {@link FractalDetectionHelper#findLatestConfirmedFractalIndex(Indicator, org.ta4j.core.BarSeries, int, int, int, int, FractalDetectionHelper.Direction)}
 * 实现了最新趋势扫描功能，而子类则定义了方向及局部参数命名。 一个已配置的后续窗口必须包含一个主导的 K
 * 线，这样得出的转折点才能被确认，不能被下一个相同或更极端的 K 线所推翻。
 */
abstract class AbstractRecentFractalSwingIndicator extends AbstractRecentSwingIndicator {

    private final transient Indicator<Num> indicator;

    /**
     * 构造方法。
     *
     * @param indicator    源价格指标
     * @param unstableBars 根据本地窗口设置确定的不稳定 K 线数量
     */
    protected AbstractRecentFractalSwingIndicator(Indicator<Num> indicator, int unstableBars) {
        super(indicator, unstableBars);
        this.indicator = indicator;
    }

    /**
     * 验证窗口配置，并返回相应不稳定期的 K 线数量的计数。
     *
     * @param precedingBars             在候选指标之前需要具有主导地位的 K 线
     * @param followingBars             候选者之后需要被主导的 K 线数量
     * @param allowedEqualBars          高原区的最大额外 K 线
     * @param precedingBarsArgumentName 前置 K 线数量的参数名
     * @param followingBarsArgumentName 后置 K 线数量的参数名
     * @return 不稳定 K 线贡献
     * @throws IllegalArgumentException 如果窗口值无效
     */
    protected static int validateWindowConfiguration(int precedingBars, int followingBars, int allowedEqualBars,
            String precedingBarsArgumentName, String followingBarsArgumentName) {
        if (precedingBars < 1) {
            throw new IllegalArgumentException(precedingBarsArgumentName + " must be greater than 0");
        }
        if (followingBars < 0) {
            throw new IllegalArgumentException(followingBarsArgumentName + " must be 0 or greater");
        }
        if (allowedEqualBars < 0) {
            throw new IllegalArgumentException("allowedEqualBars must be 0 or greater");
        }
        return precedingBars + Math.max(1, followingBars);
    }

    @Override
    protected final int detectLatestSwingIndex(int index) {
        return FractalDetectionHelper.findLatestConfirmedFractalIndex(indicator, getBarSeries(), index, precedingBars(),
                Math.max(1, followingBars()), allowedEqualBars(), direction());
    }

    /**
     * @return 需要被主导的前置 K 线数量
     */
    protected abstract int precedingBars();

    /**
     * @return 需要连续出现的 K 线数量
     */
    protected abstract int followingBars();

    /**
     * @return 允许在平台中增加的 K 线的最大数量
     */
    protected abstract int allowedEqualBars();

    /**
     * @return 分形方向
     */
    protected abstract FractalDetectionHelper.Direction direction();
}
