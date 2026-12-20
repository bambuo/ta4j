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
import org.ta4j.core.indicators.statistics.StandardDeviationIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 波动率的波动率：短期窗口下实现的波动率在更长的后延窗口中的总体标准差。
 *
 * <pre>
 * value[i] = stdev(RV_volatility[i - barCount + 1 .. i])
 * </pre>
 *
 * <p>
 * 当波动率本身变得不稳定时，该指标会上升，这是 {@link VolatilityExpansionIndicator} 的伴随指标。默认情况下，使用 10
 * 根 K 线表示实现的波动率和 60 根 K 线表示标准差。在升温阶段（{@code volatilityBarCount + barCount - 1}
 * 根 K 线），以及窗口内波动率未定义时，这些数值为 {@code NaN}。每根 K 线在连续读取时成本为O(1)。
 *
 * @since 0.30.2
 */
@SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Fail-fast parameter validation is a documented constructor contract; subclassing remains supported.")
public class VolatilityOfVolatilityIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> priceIndicator;
    private final int volatilityBarCount;
    private final int barCount;
    private final transient RealizedVolatilityIndicator volatility;
    private final transient StandardDeviationIndicator volatilityDeviation;

    /**
     * 在 60 个收盘价中，产生 10 根 K 线实现波动率的数据。
     *
     * @param series K 线序列
     * @since 0.30.2
     */
    public VolatilityOfVolatilityIndicator(BarSeries series) {
        this(new ClosePriceIndicator(series), VolatilityExpansionIndicator.DEFAULT_SHORT_BAR_COUNT,
                VolatilityExpansionIndicator.DEFAULT_LONG_BAR_COUNT);
    }

    /**
     * 产生价格指标的波动率。
     *
     * @param priceIndicator     正向价格来源
     * @param volatilityBarCount 实现波动窗口（至少 1）
     * @param barCount           标准偏差窗口（至少 2）
     * @since 0.30.2
     */
    public VolatilityOfVolatilityIndicator(Indicator<Num> priceIndicator, int volatilityBarCount, int barCount) {
        super(Objects.requireNonNull(priceIndicator, "priceIndicator must not be null"));
        if (volatilityBarCount < 1) {
            throw new IllegalArgumentException("volatilityBarCount must be >= 1");
        }
        if (barCount < 2) {
            throw new IllegalArgumentException("barCount must be >= 2");
        }
        this.priceIndicator = priceIndicator;
        this.volatilityBarCount = volatilityBarCount;
        this.barCount = barCount;
        this.volatility = new RealizedVolatilityIndicator(priceIndicator, volatilityBarCount);
        this.volatilityDeviation = new StandardDeviationIndicator(volatility, barCount);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num value = volatilityDeviation.getValue(index);
        return Num.isFinite(value) ? value : NaN.NaN;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.30.2
     */
    @Override
    public int getCountOfUnstableBars() {
        return volatility.getCountOfUnstableBars() + barCount - 1;
    }

    /**
     * @return 价格来源
     * @since 0.30.2
     */
    public Indicator<Num> getPriceIndicator() {
        return priceIndicator;
    }

    /**
     * @return 实际波动率窗口
     * @since 0.30.2
     */
    public int getVolatilityBarCount() {
        return volatilityBarCount;
    }

    /**
     * @return 标准差窗口
     * @since 0.30.2
     */
    public int getBarCount() {
        return barCount;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " volatilityBarCount: " + volatilityBarCount + " barCount: " + barCount;
    }
}
