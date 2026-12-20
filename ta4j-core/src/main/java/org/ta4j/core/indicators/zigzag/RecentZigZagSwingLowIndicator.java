/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.zigzag;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.AbstractRecentSwingIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 最近的 ZigZag 低点指标。
 * <p>
 * 返回每根 K 线中最近一次确认的 ZigZag 低点的价格值。当价格在下跌趋势中达到新低后，向上反转至少达到反转阈值时，即确认了低点的形成。
 * <p>
 * 该指标适用于：
 * <ul>
 * <li>追踪最近的最低价水平</li>
 * <li>识别潜在的支撑水平</li>
 * <li>计算当前价格与最后一个波段低点之间的距离</li>
 * <li>基于波段低点构建趋势跟随策略</li>
 * </ul>
 * <p>
 * 如果在给定的指数上尚未确认出现低点，该指标将返回 {@link NaN}。使用 {@link ZigZagPivotLowIndicator}
 * 来实时检测新的低点是否已被确认。
 * <p>
 * 该状态仅限构造方法使用状态的低价来源。当有意采用自定义波段定价时，可以提供明确的来源。
 *
 * @see ZigZagStateIndicator
 * @see ZigZagPivotLowIndicator
 * @see RecentZigZagSwingHighIndicator
 * @see <a href=
 *      "https://www.investopedia.com/terms/s/swinglow.asp">Investopedia: Swing
 *      Low</a>
 * @since 0.20
 */
public class RecentZigZagSwingLowIndicator extends AbstractRecentSwingIndicator {

    private final ZigZagStateIndicator stateIndicator;
    private final transient Indicator<Num> price;

    /**
     * 使用状态的低价格来源构建一个指标。
     *
     * @param stateIndicator ZigZag 状态提供波段指数和低价位
     * @since 0.22.9
     */
    public RecentZigZagSwingLowIndicator(ZigZagStateIndicator stateIndicator) {
        this(stateIndicator, Objects.requireNonNull(stateIndicator, "stateIndicator").lowPriceIndicator());
    }

    /**
     * 构建一个具有明确低点价格来源的指标。
     *
     * @param stateIndicator 追踪 ZigZag 模式状态的 ZigZagStateIndicator
     * @param price          用于检索波段低点的价格指标； 通常，与状态指标的低价成分相对应的
     *                       {@code LowPriceIndicator}
     */
    public RecentZigZagSwingLowIndicator(ZigZagStateIndicator stateIndicator, Indicator<Num> price) {
        this(validatedConfig(stateIndicator, price));
    }

    private RecentZigZagSwingLowIndicator(Config config) {
        super(config.price(), config.stateIndicator().getCountOfUnstableBars(), config.stateIndicator());
        this.stateIndicator = config.stateIndicator();
        this.price = config.price();
    }

    public RecentZigZagSwingLowIndicator(BarSeries series) {
        this(new ZigZagStateIndicator(new HighPriceIndicator(series), new LowPriceIndicator(series),
                new ATRIndicator(series, 14)), new LowPriceIndicator(series));
    }

    /**
     * 返回截至给定索引时，最近一次确认的下跌低点的索引。
     *
     * @param index 待评估的 K 线索引
     * @return 最近一次确认的波段低点的指数，如果没有确认波段低点，则使用 {@code -1}
     */
    public int getLatestSwingLowIndex(int index) {
        return getLatestSwingIndex(index);
    }

    @Override
    public Indicator<Num> getPriceIndicator() {
        return price;
    }

    @Override
    protected int detectLatestSwingIndex(int index) {
        if (index == getBarSeries().getBeginIndex()) {
            // 第一个保留指数状态下的状态为 beginIndex 基础
            // 情况 (lastLowIndex = -1)，因此不存在已确认的波段走势。
            // 跳过读取操作可以避免在每次头推进后重新构建被移除的边界带。
            return -1;
        }
        final ZigZagState state = stateIndicator.getValue(index);
        return state.getLastLowIndex();
    }

    private static Config validatedConfig(ZigZagStateIndicator stateIndicator, Indicator<Num> price) {
        ZigZagStateIndicator safeStateIndicator = Objects.requireNonNull(stateIndicator, "stateIndicator");
        Indicator<Num> safePrice = Objects.requireNonNull(price, "price");
        IndicatorUtils.requireSameSeries(safeStateIndicator, safePrice);
        return new Config(safeStateIndicator.copy(), safePrice);
    }

    private record Config(ZigZagStateIndicator stateIndicator, Indicator<Num> price) {
    }
}
