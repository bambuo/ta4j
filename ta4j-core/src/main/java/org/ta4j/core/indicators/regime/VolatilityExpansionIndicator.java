/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.regime;

import java.util.Objects;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 波动率扩展：短期窗口与长期窗口中实现的波动率的对数比率。
 *
 * <pre>
 * value[i] = ln(RV_short[i] / RV_long[i])
 * </pre>
 *
 * <p>
 * 零表示最近的 K 线与较长的基线一样具有波动率；正值表示波动率正在扩大，这通常标志着有序趋势的结束。默认设置为 10 条和 60 根 K
 * 线。两个窗口都在评估的 K 线上结束，因此该值具有因果关系。在升温期间（{@code longBarCount} 根 K
 * 线），以及当任一波动率为零或未定义时，该值为 {@code NaN}。 每根 K 线在连续读取时成本为O(1)。
 *
 * @see RealizedVolatilityIndicator
 * @see VolatilityOfVolatilityIndicator
 * @since 0.30.2
 */
@SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Fail-fast parameter validation is a documented constructor contract; subclassing remains supported.")
public class VolatilityExpansionIndicator extends CachedIndicator<Num> {

    /** 默认短单实现波动率窗口。 */
    public static final int DEFAULT_SHORT_BAR_COUNT = 10;

    /** 默认长期持仓，基于波动率窗口。 */
    public static final int DEFAULT_LONG_BAR_COUNT = 60;

    private final Indicator<Num> priceIndicator;
    private final int shortBarCount;
    private final int longBarCount;
    private final transient RealizedVolatilityIndicator shortVolatility;
    private final transient RealizedVolatilityIndicator longVolatility;

    /**
     * 使用 10 根和 60 根 K 线的窗口计算收盘价的波动率扩张。
     *
     * @param series K 线序列
     * @since 0.30.2
     */
    public VolatilityExpansionIndicator(BarSeries series) {
        this(new ClosePriceIndicator(series), DEFAULT_SHORT_BAR_COUNT, DEFAULT_LONG_BAR_COUNT);
    }

    /**
     * 创建价格指标的波动率扩展。
     *
     * @param priceIndicator 正向价格来源
     * @param shortBarCount  短期已实现波动率窗口（至少 1）
     * @param longBarCount   长期已实现波动率窗口（大于 {@code shortBarCount}）
     * @since 0.30.2
     */
    public VolatilityExpansionIndicator(Indicator<Num> priceIndicator, int shortBarCount, int longBarCount) {
        super(Objects.requireNonNull(priceIndicator, "priceIndicator must not be null"));
        if (shortBarCount < 1) {
            throw new IllegalArgumentException("shortBarCount must be >= 1");
        }
        if (longBarCount <= shortBarCount) {
            throw new IllegalArgumentException("longBarCount must be > shortBarCount");
        }
        this.priceIndicator = priceIndicator;
        this.shortBarCount = shortBarCount;
        this.longBarCount = longBarCount;
        this.shortVolatility = new RealizedVolatilityIndicator(priceIndicator, shortBarCount);
        this.longVolatility = new RealizedVolatilityIndicator(priceIndicator, longBarCount);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num shortValue = shortVolatility.getValue(index);
        Num longValue = longVolatility.getValue(index);
        if (!Num.isFinite(shortValue) || !Num.isFinite(longValue) || !shortValue.isPositive()
                || !longValue.isPositive()) {
            return NaN.NaN;
        }
        Num ratio = shortValue.dividedBy(longValue).log();
        return Num.isFinite(ratio) ? ratio : NaN.NaN;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.30.2
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(shortVolatility.getCountOfUnstableBars(), longVolatility.getCountOfUnstableBars());
    }

    /**
     * @return 价格来源
     * @since 0.30.2
     */
    public Indicator<Num> getPriceIndicator() {
        return priceIndicator;
    }

    /**
     * @return 短期实现波动窗口。
     * @since 0.30.2
     */
    public int getShortBarCount() {
        return shortBarCount;
    }

    /**
     * @return 长期实现的波动率窗口。
     * @since 0.30.2
     */
    public int getLongBarCount() {
        return longBarCount;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " shortBarCount: " + shortBarCount + " longBarCount: " + longBarCount;
    }
}
