/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 比尔·威廉姆斯分形高点确认指标。
 * <p>
 * 当候选 K 线的高点严格大于配置中的回溯窗口和展望窗口中的高点时，即可确认出现一个分形高点。
 * <p>
 * 为了避免预测偏差，该指标在确认栏（当前索引）上显示 {@code true}，而不是在候选枢轴栏上。相应的枢轴指数可以通过
 * {@link #getConfirmedFractalIndex(int)} 获取。
 * <p>
 * 默认设置是 {@code 2} 表示 K 线之前的形态，而 {@code 2} 表示 K 线之后的形态，这与 Bill Williams
 * 在《交易混沌》中提出的经典分形定义相吻合。
 * <p>
 * 互动说明：许多 Bill Williams 系统将分形突破与 {@link AlligatorIndicator}
 * 联系起来，并且仅在确认的分形突破位于鳄鱼牙齿以上时才会考虑做多。
 *
 * @see FractalLowIndicator
 * @see AlligatorIndicator
 * @see <a href=
 *      "https://www.investopedia.com/terms/f/fractal.asp">Investopedia: Fractal
 *      Indicator</a>
 * @since 0.22.3
 */
public class FractalHighIndicator extends AbstractFractalConfirmationIndicator {

    /** 比尔·威廉姆斯经典定义中使用的前置 K 线数量。 */
    public static final int DEFAULT_PRECEDING_BARS = 2;

    /** 经典的比尔·威廉姆斯后续 K 线计数。 */
    public static final int DEFAULT_FOLLOWING_BARS = 2;

    /**
     * 构造方法。
     *
     * @param indicator     源指标，通常为 {@link HighPriceIndicator}
     * @param precedingBars 在转折点之前，K 线必须严格保持较低的状态
     * @param followingBars 在枢轴点之后必须严格低于的 K 线
     * @throws IllegalArgumentException 如果 {@code indicator} 等于
     *                                  {@code null}、{@code precedingBars < 1} 或
     *                                  {@code followingBars < 1}，
     * @since 0.22.3
     */
    public FractalHighIndicator(Indicator<Num> indicator, int precedingBars, int followingBars) {
        super(indicator, precedingBars, followingBars);
    }

    /**
     * 采用经典的 Bill Williams 参数设置：
     * <ul>
     * <li>{@code precedingBars} = 2</li>
     * <li>{@code followingBars} = 2</li>
     * </ul>
     *
     * @param indicator 源指标，通常为 {@link HighPriceIndicator}
     * @since 0.22.3
     */
    public FractalHighIndicator(Indicator<Num> indicator) {
        this(indicator, DEFAULT_PRECEDING_BARS, DEFAULT_FOLLOWING_BARS);
    }

    /**
     * 构造方法使用序列高点，并采用可配置的窗口。
     *
     * @param series        序列
     * @param precedingBars 在转折点之前，K 线必须严格保持较低的状态
     * @param followingBars 在枢轴点之后必须严格低于的 K 线
     * @since 0.22.3
     */
    public FractalHighIndicator(BarSeries series, int precedingBars, int followingBars) {
        this(new HighPriceIndicator(series), precedingBars, followingBars);
    }

    /**
     * Constructor 使用系列高点以及经典的 Bill Williams 分析方法。
     *
     * @param series 序列
     * @since 0.22.3
     */
    public FractalHighIndicator(BarSeries series) {
        this(series, DEFAULT_PRECEDING_BARS, DEFAULT_FOLLOWING_BARS);
    }

    /**
     * 返回在 {@code index} 处确认的枢轴索引。
     *
     * @param index 当前 K 线索引
     * @return 确认的分裂点枢轴点指数，或在 {@code index} 处没有确认出现时，称为 {@code -1}
     * @since 0.22.3
     */
    @Override
    public int getConfirmedFractalIndex(int index) {
        return super.getConfirmedFractalIndex(index);
    }

    /**
     * @return 用于高对比度的源指标。
     * @since 0.22.3
     */
    @Override
    public Indicator<Num> getPriceIndicator() {
        return super.getPriceIndicator();
    }

    @Override
    protected FractalDetectionHelper.Direction direction() {
        return FractalDetectionHelper.Direction.HIGH;
    }
}
