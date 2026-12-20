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
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 最近的 ZigZag 波段高点指标。
 * <p>
 * 返回每根 K 线中最近一次确认的 ZigZag 波段高点的价格值。当价格在上涨趋势中达到新高后，价格至少下降至反转阈值以下时，该波段高点被确认。
 * <p>
 * 该指标适用于：
 * <ul>
 * <li>追踪最新的最高价水平</li>
 * <li>识别潜在的阻力水平</li>
 * <li>计算当前价格与最近一次上涨高点之间的距离</li>
 * <li>基于波段高点构建趋势跟随策略</li>
 * </ul>
 * <p>
 * 如果在给定的指数上尚未确认出现新高，该指标将返回 {@link NaN}。使用 {@link ZigZagPivotHighIndicator}
 * 来实时检测何时确认出现新的新高。
 * <p>
 * 该状态仅限构造方法使用状态的高价来源。当有意使用自定义波段定价时，可以提供明确的来源。
 *
 * @see ZigZagStateIndicator
 * @see ZigZagPivotHighIndicator
 * @see RecentZigZagSwingLowIndicator
 * @see <a href=
 *      "https://www.investopedia.com/terms/s/swinghigh.asp">Investopedia: Swing
 *      High</a>
 * @since 0.20
 */
public class RecentZigZagSwingHighIndicator extends AbstractRecentSwingIndicator {

    private final ZigZagStateIndicator stateIndicator;
    private final transient Indicator<Num> price;

    /**
     * 使用状态的高价来源构建指标。
     *
     * @param stateIndicator ZigZag 状态提供波动指数和最高价。
     * @since 0.22.9
     */
    public RecentZigZagSwingHighIndicator(ZigZagStateIndicator stateIndicator) {
        this(stateIndicator, Objects.requireNonNull(stateIndicator, "stateIndicator").highPriceIndicator());
    }

    /**
     * 构建一个以明确的 Swing-High 价格来源为基准的指标。
     *
     * @param stateIndicator 追踪 ZigZag 模式状态的 ZigZagStateIndicator
     * @param price          用于获取波段高点的价格指标； 通常，与状态指标的“高价”成分相对应的
     *                       {@code HighPriceIndicator}
     */
    public RecentZigZagSwingHighIndicator(ZigZagStateIndicator stateIndicator, Indicator<Num> price) {
        this(validatedConfig(stateIndicator, price));
    }

    private RecentZigZagSwingHighIndicator(Config config) {
        super(config.price(), config.stateIndicator().getCountOfUnstableBars(), config.stateIndicator());
        this.stateIndicator = config.stateIndicator();
        this.price = config.price();
    }

    public RecentZigZagSwingHighIndicator(BarSeries series) {
        this(new ZigZagStateIndicator(new HighPriceIndicator(series), new LowPriceIndicator(series),
                new ATRIndicator(series, 14)), new HighPriceIndicator(series));
    }

    /**
     * 返回截至给定索引时，最近一次确认的上涨高点的索引。
     *
     * @param index 待评估的 K 线索引
     * @return 最近一次已确认的高点指数，如果没有确认过高点，则使用 {@code -1}
     */
    public int getLatestSwingHighIndex(int index) {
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
            // 情况 (lastHighIndex = -1)，因此不存在已确认的波段走势。
            // 跳过读取操作可以避免在每次头推进后重新构建被移除的边界带。
            return -1;
        }
        final ZigZagState state = stateIndicator.getValue(index);
        return state.getLastHighIndex();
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
