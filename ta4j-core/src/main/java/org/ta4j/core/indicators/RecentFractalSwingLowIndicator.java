/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 最近的分形低点指标
 * <p>
 * 该工具用于识别最近一次确认的波段低点，即其低点低于周围 K
 * 线的波段低点。该工具的行为与技术分析文献中常用的波段低点定义一致，采用基于分形的窗口检测方法，类似于比尔·威廉姆斯的分形指标。
 *
 * @see RecentSwingIndicator
 * @see <a href=
 *      "https://www.investopedia.com/terms/s/swinglow.asp">Investopedia: Swing
 *      Low</a>
 * @since 0.20
 */
public class RecentFractalSwingLowIndicator extends AbstractRecentFractalSwingIndicator {

    private final int precedingHigherBars;
    private final int followingHigherBars;
    private final int allowedEqualBars;

    /**
     * 用于构建 RecentFractalSwingLowIndicator。
     *
     * @param indicator           提供用于检查 Swing 低点的指标。
     * @param precedingHigherBars 候选波段低点之前连续多少根 K 线的值必须严格高于该候选值
     * @param followingHigherBars 必须严格高于候选波段低点的、紧接其后的几根 K 线的数值。
     * @param allowedEqualBars    低平区中可增加的 K 线数量上限
     * @throws IllegalArgumentException 如果 {@code precedingHigherBars} 小于 {@code 1}
     * @throws IllegalArgumentException 如果 {@code followingHigherBars} 是负数
     * @throws IllegalArgumentException 如果 {@code allowedEqualBars} 是负数
     */
    public RecentFractalSwingLowIndicator(Indicator<Num> indicator, int precedingHigherBars, int followingHigherBars,
            int allowedEqualBars) {
        super(indicator, validateWindowConfiguration(precedingHigherBars, followingHigherBars, allowedEqualBars,
                "precedingHigherBars", "followingHigherBars"));
        this.precedingHigherBars = precedingHigherBars;
        this.followingHigherBars = followingHigherBars;
        this.allowedEqualBars = allowedEqualBars;
    }

    /**
     * 构建一个 RecentFractalSwingLowIndicator，它利用每根 K 线的低价格，并在候选支撑位低点的两侧对称地设置窗口。
     *
     * @param series                要分析的 {@link BarSeries}
     * @param surroundingHigherBars 必须保持高于候选波段低点的每一侧的 K 线数量
     */
    public RecentFractalSwingLowIndicator(BarSeries series, int surroundingHigherBars) {
        this(new LowPriceIndicator(series), surroundingHigherBars, surroundingHigherBars, 0);
    }

    /**
     * 构建一个 RecentFractalSwingLowIndicator，该窗口为 3 根 K 线对称窗口，并且对相等的最低点不采取容忍措施。
     *
     * @param series 要分析的 {@link BarSeries}
     */
    public RecentFractalSwingLowIndicator(BarSeries series) {
        this(series, 3);
    }

    @Override
    protected int precedingBars() {
        return precedingHigherBars;
    }

    @Override
    protected int followingBars() {
        return followingHigherBars;
    }

    @Override
    protected int allowedEqualBars() {
        return allowedEqualBars;
    }

    @Override
    protected FractalDetectionHelper.Direction direction() {
        return FractalDetectionHelper.Direction.LOW;
    }

    @Override
    protected boolean purgeOnNegativeDetection() {
        return true;
    }
}
