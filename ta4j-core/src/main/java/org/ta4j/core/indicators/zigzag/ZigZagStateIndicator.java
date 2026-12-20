/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.zigzag;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.num.Num;

/**
 * ZigZag 状态指标。
 * <p>
 * ZigZag 指标会过滤掉低于特定阈值的价格波动，以识别重要的价格反转点和波段拐点。该指标会跟踪每根 K 线中的 ZigZag
 * 模式状态，包括确认的波段高点与低点、当前趋势方向，以及当前被追踪的极端点。
 * <p>
 * 该算法通过以下方式工作：
 * <ul>
 * <li>追踪当前趋势方向（上涨或下跌）。</li>
 * <li>保持当前的极端点（上升趋势中的最高点，下降趋势中的最低点）</li>
 * <li>当价格至少反转到反转阈值时，确认波段拐点</li>
 * <li>从反转点开始新的趋势走势</li>
 * </ul>
 * <p>
 * 与需要固定数量的周围 K 线柱的基于窗口的波段指标不同，ZigZag
 * 使用百分比或绝对价格阈值来确定重要的反转点。这使得它能够适应不同的市场条件和时间周期。
 * <p>
 * 反转阈值可以作为一个固定值，也可以作为一个动态指标（例如，基于 ATR 来设定自适应阈值）。
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/z/zigzagindicator.asp">Investopedia:
 *      ZigZag 指标</a>
 * @see ZigZagPivotHighIndicator
 * @see ZigZagPivotLowIndicator
 * @see RecentZigZagSwingHighIndicator
 * @see RecentZigZagSwingLowIndicator
 * @since 0.20
 */
public class ZigZagStateIndicator extends RecursiveCachedIndicator<ZigZagState> {

    private final Indicator<Num> highPrice;
    private final Indicator<Num> lowPrice;
    private final Indicator<Num> confirmationPrice;
    private final Indicator<Num> reversalAmount; // 价格单位中的阈值

    /**
     * 用于构建 ZigZagStateIndicator。
     *
     * @param price          要分析的价格指标（通常为
     *                       {@code HighPriceIndicator}、{@code LowPriceIndicator} 或
     *                       {@code ClosePriceIndicator}）
     * @param reversalAmount 反转阈值指标。当价格至少反转到这个数值时，确认出现 Swing 点。 可以是固定值（例如，使用
     *                       {@code ConstantIndicator}），也可以是动态值（例如，基于
     *                       ATR）。阈值与价格指标的计量单位相同。
     */
    public ZigZagStateIndicator(Indicator<Num> price, Indicator<Num> reversalAmount) {
        this(price, price, price, reversalAmount);
    }

    /**
     * 构建一种具有 OHLC 意识的 ZigZag 状态指标。
     *
     * @param highPrice      用于定位并扩展波段高点的来源；
     * @param lowPrice       源用于定位并扩展低点候选位置。
     * @param reversalAmount 价格单位中的正向反转阈值
     * @since 0.22.9
     */
    public ZigZagStateIndicator(Indicator<Num> highPrice, Indicator<Num> lowPrice, Indicator<Num> reversalAmount) {
        this(highPrice, lowPrice, defaultConfirmationPrice(highPrice), reversalAmount);
    }

    /**
     * 构建一个具有专用极端和确认源的 ZigZag。
     *
     * @param highPrice         用于定位波段高点的来源
     * @param lowPrice          用于定位支撑位
     * @param confirmationPrice 该指标用于确认市场是否正在远离某个极端位置，通常使用的是收盘价作为参考。
     * @param reversalAmount    价格单位中的正向反转阈值
     * @since 0.22.9
     */
    public ZigZagStateIndicator(Indicator<Num> highPrice, Indicator<Num> lowPrice, Indicator<Num> confirmationPrice,
            Indicator<Num> reversalAmount) {
        super(requireHighPrice(highPrice), lowPrice, confirmationPrice, reversalAmount);
        this.highPrice = highPrice;
        this.lowPrice = IndicatorUtils.requireIndicator(lowPrice, "lowPrice");
        IndicatorUtils.requireSameSeries(this.highPrice, this.lowPrice);
        this.confirmationPrice = IndicatorUtils.requireIndicator(confirmationPrice, "confirmationPrice");
        IndicatorUtils.requireSameSeries(this.highPrice, this.confirmationPrice);
        this.reversalAmount = IndicatorUtils.requireIndicator(reversalAmount, "reversalAmount");
        IndicatorUtils.requireSameSeries(this.highPrice, this.reversalAmount);
    }

    /**
     * 构建一个具有恒定反转阈值的 OHLC 感知 ZigZag。
     *
     * @param highPrice      用于定位波段高点的来源
     * @param lowPrice       用于定位支撑位
     * @param reversalAmount 价格单位中的正向反转阈值
     * @since 0.22.9
     */
    public ZigZagStateIndicator(Indicator<Num> highPrice, Indicator<Num> lowPrice, Number reversalAmount) {
        this(highPrice, lowPrice, constantReversal(highPrice, reversalAmount));
    }

    public ZigZagStateIndicator(Indicator<Num> price, Number reversalAmount) {
        this(price, new ConstantIndicator<Num>(price.getBarSeries(),
                price.getBarSeries().numFactory().numOf(reversalAmount)));
    }

    public ZigZagStateIndicator(BarSeries series) {
        this(new HighPriceIndicator(series), new LowPriceIndicator(series), new ClosePriceIndicator(series),
                new ATRIndicator(series, 14));
    }

    ZigZagStateIndicator copy() {
        return new ZigZagStateIndicator(highPrice, lowPrice, confirmationPrice, reversalAmount);
    }

    Indicator<Num> highPriceIndicator() {
        return highPrice;
    }

    Indicator<Num> lowPriceIndicator() {
        return lowPrice;
    }

    private static Indicator<Num> requireHighPrice(final Indicator<Num> highPrice) {
        return IndicatorUtils.requireIndicator(highPrice, "highPrice");
    }

    private static Indicator<Num> defaultConfirmationPrice(final Indicator<Num> highPrice) {
        return new ClosePriceIndicator(requireHighPrice(highPrice).getBarSeries());
    }

    private static Indicator<Num> constantReversal(final Indicator<Num> highPrice, final Number reversalAmount) {
        final Indicator<Num> validatedHighPrice = requireHighPrice(highPrice);
        return new ConstantIndicator<Num>(validatedHighPrice.getBarSeries(),
                validatedHighPrice.getBarSeries().numFactory().numOf(reversalAmount));
    }

    @Override
    protected ZigZagState calculate(int index) {
        final BarSeries series = getBarSeries();
        final int beginIndex = series.getBeginIndex();
        final Num high = highPrice.getValue(index);
        final Num low = lowPrice.getValue(index);
        final Num confirmation = confirmationPrice.getValue(index);

        if (index == beginIndex) {
            final Num initialPrice = Num.isFinite(high) ? high : low;
            final Num initialReversalAmount = finitePositiveReversalAmount(index);
            return new ZigZagState(-1, null, // lastHighIndex, lastHighPrice
                    -1, null, // lastLowIndex, lastLowPrice
                    ZigZagTrend.UNDEFINED, index, initialPrice, index, high, index, low, initialReversalAmount,
                    initialReversalAmount, initialReversalAmount);
        }

        final ZigZagState prev = getValue(index - 1);

        int lastHighIndex = prev.getLastHighIndex();
        Num lastHighPrice = prev.getLastHighPrice();

        int lastLowIndex = prev.getLastLowIndex();
        Num lastLowPrice = prev.getLastLowPrice();

        ZigZagTrend trend = prev.getTrend();
        int extremeIndex = prev.getLastExtremeIndex();
        Num extremePrice = prev.getLastExtremePrice();
        Num extremeReversalAmount = prev.getLastExtremeReversalAmount();

        if (!Num.isFinite(high) || !Num.isFinite(low) || !Num.isFinite(confirmation)) {
            return prev;
        }

        switch (trend) {
        case UNDEFINED:
            int initialHighIndex = prev.getInitialHighIndex();
            Num initialHighPrice = prev.getInitialHighPrice();
            Num initialHighReversalAmount = prev.getInitialHighReversalAmount();
            int initialLowIndex = prev.getInitialLowIndex();
            Num initialLowPrice = prev.getInitialLowPrice();
            Num initialLowReversalAmount = prev.getInitialLowReversalAmount();
            final boolean missingInitialHigh = !Num.isFinite(initialHighPrice);
            final boolean missingInitialLow = !Num.isFinite(initialLowPrice);
            if (missingInitialHigh) {
                initialHighIndex = index;
                initialHighPrice = high;
            }
            if (missingInitialLow) {
                initialLowIndex = index;
                initialLowPrice = low;
            }
            final boolean extendsHigh = high.isGreaterThan(initialHighPrice);
            final boolean extendsLow = low.isLessThan(initialLowPrice);
            final boolean needsCurrentReversalAmount = missingInitialHigh || missingInitialLow || extendsHigh
                    || extendsLow || !isFinitePositive(initialHighReversalAmount)
                    || !isFinitePositive(initialLowReversalAmount);
            final Num currentReversalAmount = needsCurrentReversalAmount ? finitePositiveReversalAmount(index) : null;
            if (missingInitialHigh) {
                initialHighReversalAmount = currentReversalAmount;
            }
            if (missingInitialLow) {
                initialLowReversalAmount = currentReversalAmount;
            }
            if (extendsHigh) {
                initialHighIndex = index;
                initialHighPrice = high;
                initialHighReversalAmount = currentReversalAmount;
            }
            if (extendsLow) {
                initialLowIndex = index;
                initialLowPrice = low;
                initialLowReversalAmount = currentReversalAmount;
            }
            if (!isFinitePositive(initialHighReversalAmount)) {
                initialHighReversalAmount = currentReversalAmount;
            }
            if (!isFinitePositive(initialLowReversalAmount)) {
                initialLowReversalAmount = currentReversalAmount;
            }
            if (extendsHigh && !extendsLow) {
                extremeIndex = initialHighIndex;
                extremePrice = initialHighPrice;
                extremeReversalAmount = initialHighReversalAmount;
            } else if (extendsLow && !extendsHigh) {
                extremeIndex = initialLowIndex;
                extremePrice = initialLowPrice;
                extremeReversalAmount = initialLowReversalAmount;
            }
            final boolean confirmsUp = !extendsLow && isFinitePositive(initialLowReversalAmount)
                    && confirmation.minus(initialLowPrice).isGreaterThanOrEqual(initialLowReversalAmount);
            final boolean confirmsDown = !extendsHigh && isFinitePositive(initialHighReversalAmount)
                    && initialHighPrice.minus(confirmation).isGreaterThanOrEqual(initialHighReversalAmount);
            // 同时确认两个方向的 K 线则没有可观察到的 K 线内部排序。
            // 等待一个明确的确认，而不是编造一个方向。
            if (confirmsUp && !confirmsDown) {
                lastLowIndex = initialLowIndex;
                lastLowPrice = initialLowPrice;
                trend = ZigZagTrend.UP;
                extremeIndex = initialHighIndex;
                extremePrice = initialHighPrice;
                extremeReversalAmount = initialHighReversalAmount;
            } else if (confirmsDown && !confirmsUp) {
                lastHighIndex = initialHighIndex;
                lastHighPrice = initialHighPrice;
                trend = ZigZagTrend.DOWN;
                extremeIndex = initialLowIndex;
                extremePrice = initialLowPrice;
                extremeReversalAmount = initialLowReversalAmount;
            }
            return new ZigZagState(lastHighIndex, lastHighPrice, lastLowIndex, lastLowPrice, trend, extremeIndex,
                    extremePrice, initialHighIndex, initialHighPrice, initialLowIndex, initialLowPrice,
                    extremeReversalAmount, initialHighReversalAmount, initialLowReversalAmount);

        case UP:
            if (high.isGreaterThan(extremePrice)) {
                extremeIndex = index;
                extremePrice = high;
                extremeReversalAmount = finitePositiveReversalAmount(index);
            }
            if (!isFinitePositive(extremeReversalAmount)) {
                extremeReversalAmount = resolveReversalAmount(extremeIndex, index);
            }
            if (isFinitePositive(extremeReversalAmount)
                    && extremePrice.minus(confirmation).isGreaterThanOrEqual(extremeReversalAmount)) {
                lastHighIndex = extremeIndex;
                lastHighPrice = extremePrice;
                trend = ZigZagTrend.DOWN;
                extremeIndex = index;
                extremePrice = low;
                extremeReversalAmount = null;
            }
            break;

        case DOWN:
            if (low.isLessThan(extremePrice)) {
                extremeIndex = index;
                extremePrice = low;
                extremeReversalAmount = finitePositiveReversalAmount(index);
            }
            if (!isFinitePositive(extremeReversalAmount)) {
                extremeReversalAmount = resolveReversalAmount(extremeIndex, index);
            }
            if (isFinitePositive(extremeReversalAmount)
                    && confirmation.minus(extremePrice).isGreaterThanOrEqual(extremeReversalAmount)) {
                lastLowIndex = extremeIndex;
                lastLowPrice = extremePrice;
                trend = ZigZagTrend.UP;
                extremeIndex = index;
                extremePrice = high;
                extremeReversalAmount = null;
            }
            break;
        }

        return new ZigZagState(lastHighIndex, lastHighPrice, lastLowIndex, lastLowPrice, trend, extremeIndex,
                extremePrice, prev.getInitialHighIndex(), prev.getInitialHighPrice(), prev.getInitialLowIndex(),
                prev.getInitialLowPrice(), extremeReversalAmount, prev.getInitialHighReversalAmount(),
                prev.getInitialLowReversalAmount());
    }

    private Num finitePositiveReversalAmount(final int index) {
        final Num candidate = reversalAmount.getValue(index);
        return isFinitePositive(candidate) ? candidate : null;
    }

    private Num resolveReversalAmount(final int extremeIndex, final int currentIndex) {
        final Num anchored = finitePositiveReversalAmount(extremeIndex);
        return anchored != null || extremeIndex == currentIndex ? anchored : finitePositiveReversalAmount(currentIndex);
    }

    private static boolean isFinitePositive(final Num value) {
        return Num.isFinite(value) && value.isPositive();
    }

    /**
     * 返回不稳定 K 线的数量。
     * <p>
     * ZigZag 指标没有固定的预览窗口，因为反转确认可能需要任意长的时间。每个值仅使用截至当前索引的数据。不稳定的 K
     * 线计数是由基础数据中的高、低、确认和反转源所要求的最大数量。
     *
     * @return 高点、低点、确认点和反转点所需的最大升温
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(Math.max(reversalAmount.getCountOfUnstableBars(), confirmationPrice.getCountOfUnstableBars()),
                Math.max(highPrice.getCountOfUnstableBars(), lowPrice.getCountOfUnstableBars()));
    }

}
