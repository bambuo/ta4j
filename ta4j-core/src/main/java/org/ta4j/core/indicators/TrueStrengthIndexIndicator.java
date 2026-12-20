/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.helpers.DifferenceIndicator;
import org.ta4j.core.indicators.numeric.UnaryOperationIndicator;
import org.ta4j.core.num.Num;

/**
 * 真实强度指数（TSI）指标
 *
 * <p>
 * 这个振荡器能够平滑价格变化，以量化趋势方向和动量。
 *
 * @see <a href=
 *      "https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-indicators/true-strength-index">
 *      StockCharts：真实强度指数（TSI）</a>
 * @since 0.20
 */
public class TrueStrengthIndexIndicator extends CachedIndicator<Num> {

    @SuppressWarnings("unused")
    private final Indicator<Num> priceIndicator;
    private final transient EMAIndicator firstSmoothedChange;
    private final transient EMAIndicator firstSmoothedAbsoluteChange;
    private final transient EMAIndicator doubleSmoothedChange;
    private final transient EMAIndicator doubleSmoothedAbsoluteChange;
    private final int firstSmoothingPeriod;
    private final int secondSmoothingPeriod;

    /**
     * 构造方法使用常见的(25, 13)平滑周期。
     *
     * @param indicator 包含价格序列的 {@link Indicator}
     * @since 0.20
     */
    public TrueStrengthIndexIndicator(Indicator<Num> indicator) {
        this(validatedConfig(indicator, 25, 13));
    }

    /**
     * 构造方法。
     *
     * @param indicator             包含价格序列的 {@link Indicator}
     * @param firstSmoothingPeriod  长期回顾周期（通常为 25）
     * @param secondSmoothingPeriod 较短的回顾周期（通常为 13 天）。
     * @since 0.20
     */
    public TrueStrengthIndexIndicator(Indicator<Num> indicator, int firstSmoothingPeriod, int secondSmoothingPeriod) {
        this(validatedConfig(indicator, firstSmoothingPeriod, secondSmoothingPeriod));
    }

    private TrueStrengthIndexIndicator(Config config) {
        super(config.firstSmoothedChange(), config.firstSmoothedAbsoluteChange(), config.doubleSmoothedChange(),
                config.doubleSmoothedAbsoluteChange());
        this.firstSmoothingPeriod = config.firstSmoothingPeriod();
        this.secondSmoothingPeriod = config.secondSmoothingPeriod();
        this.priceIndicator = config.priceIndicator();
        this.firstSmoothedChange = config.firstSmoothedChange();
        this.firstSmoothedAbsoluteChange = config.firstSmoothedAbsoluteChange();
        this.doubleSmoothedChange = config.doubleSmoothedChange();
        this.doubleSmoothedAbsoluteChange = config.doubleSmoothedAbsoluteChange();
    }

    private static Config validatedConfig(Indicator<Num> indicator, int firstSmoothingPeriod,
            int secondSmoothingPeriod) {
        if (firstSmoothingPeriod < 1) {
            throw new IllegalArgumentException("First smoothing period must be a positive integer");
        }
        if (secondSmoothingPeriod < 1) {
            throw new IllegalArgumentException("Second smoothing period must be a positive integer");
        }

        DifferenceIndicator priceChangeIndicator = new DifferenceIndicator(indicator);
        EMAIndicator firstSmoothingChange = new EMAIndicator(priceChangeIndicator, firstSmoothingPeriod);
        EMAIndicator doubleSmoothedChange = new EMAIndicator(firstSmoothingChange, secondSmoothingPeriod);

        UnaryOperationIndicator absolutePriceChange = UnaryOperationIndicator.abs(priceChangeIndicator);
        EMAIndicator firstSmoothingAbsoluteChange = new EMAIndicator(absolutePriceChange, firstSmoothingPeriod);
        EMAIndicator doubleSmoothedAbsoluteChange = new EMAIndicator(firstSmoothingAbsoluteChange,
                secondSmoothingPeriod);
        return new Config(indicator, firstSmoothingChange, firstSmoothingAbsoluteChange, doubleSmoothedChange,
                doubleSmoothedAbsoluteChange, firstSmoothingPeriod, secondSmoothingPeriod);
    }

    @Override
    protected Num calculate(int index) {
        firstSmoothedChange.getValue(index);
        firstSmoothedAbsoluteChange.getValue(index);
        Num numerator = doubleSmoothedChange.getValue(index);
        Num denominator = doubleSmoothedAbsoluteChange.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        if (Num.isNaNOrNull(numerator) || Num.isNaNOrNull(denominator) || denominator.isZero()) {
            return NaN;
        }
        return numerator.dividedBy(denominator).multipliedBy(getBarSeries().numFactory().hundred());
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.27.1
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    @Override
    public int getCountOfUnstableBars() {
        // 不稳定期是两个平滑期的总和
        return firstSmoothingPeriod + secondSmoothingPeriod;
    }

    private record Config(Indicator<Num> priceIndicator, EMAIndicator firstSmoothedChange,
            EMAIndicator firstSmoothedAbsoluteChange, EMAIndicator doubleSmoothedChange,
            EMAIndicator doubleSmoothedAbsoluteChange, int firstSmoothingPeriod, int secondSmoothingPeriod) {
    }
}
