/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 最近的分形 Swing High 指标。
 * <p>
 * 该工具用于识别最近一次确认的高点价格，即其高点高于周围 K
 * 线的高点，这一判断基于提供的回溯窗口和展望窗口。该定义与技术分析文献中对高点的常见描述一致，采用了类似于 Bill Williams 的 Fractal
 * 指标的基于分形窗口检测的方法。
 *
 * @see RecentSwingIndicator
 * @see <a href=
 *      "https://www.investopedia.com/terms/s/swinghigh.asp">Investopedia: Swing
 *      High</a>
 * @since 0.20
 */
public class RecentFractalSwingHighIndicator extends AbstractRecentFractalSwingIndicator {

    private final int precedingLowerBars;
    private final int followingLowerBars;
    private final int allowedEqualBars;

    /**
     * 用于构建 RecentFractalSwingHighIndicator。
     *
     * @param indicator          提供用于检测波动高峰值的指标
     * @param precedingLowerBars 必须严格低于候选波段高点的、紧邻之前的 K 线数量
     * @param followingLowerBars 必须严格低于候选波段高点的、紧接其后的若干根 K 线的数量
     * @param allowedEqualBars   在平稳上涨的高位平台中，最大可增加的 K 线数量
     * @throws IllegalArgumentException 如果 {@code precedingLowerBars} 小于 {@code 1}
     * @throws IllegalArgumentException 如果 {@code followingLowerBars} 是负数
     * @throws IllegalArgumentException 如果 {@code allowedEqualBars} 是负数
     */
    public RecentFractalSwingHighIndicator(Indicator<Num> indicator, int precedingLowerBars, int followingLowerBars,
            int allowedEqualBars) {
        super(indicator, validateWindowConfiguration(precedingLowerBars, followingLowerBars, allowedEqualBars,
                "precedingLowerBars", "followingLowerBars"));
        this.precedingLowerBars = precedingLowerBars;
        this.followingLowerBars = followingLowerBars;
        this.allowedEqualBars = allowedEqualBars;
    }

    /**
     * 构建一个 RecentFractalSwingHighIndicator，它利用每根 K 线的最高价以及候选波段高点两侧的对称窗口。
     *
     * @param series               要分析的 {@link BarSeries}
     * @param surroundingLowerBars 必须保持低于候选波段高点的每一侧的 K 线数量。
     */
    public RecentFractalSwingHighIndicator(BarSeries series, int surroundingLowerBars) {
        this(new HighPriceIndicator(series), surroundingLowerBars, surroundingLowerBars, 0);
    }

    /**
     * 构造一个 RecentFractalSwingHighIndicator 结构，该结构采用 3 根 K 线对称窗口，并且不允许多个高点出现。
     *
     * @param series 要分析的 {@link BarSeries}
     */
    public RecentFractalSwingHighIndicator(BarSeries series) {
        this(series, 3);
    }

    @Override
    protected int precedingBars() {
        return precedingLowerBars;
    }

    @Override
    protected int followingBars() {
        return followingLowerBars;
    }

    @Override
    protected int allowedEqualBars() {
        return allowedEqualBars;
    }

    @Override
    protected FractalDetectionHelper.Direction direction() {
        return FractalDetectionHelper.Direction.HIGH;
    }

    @Override
    protected boolean purgeOnNegativeDetection() {
        return true;
    }
}
