/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.PercentRankIndicator;
import org.ta4j.core.indicators.helpers.PercentageChangeIndicator;
import org.ta4j.core.indicators.helpers.StreakIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * Connors RSI 指标。
 *
 * <p>
 * 结合了短期 RSI、基于条数长度的 RSI，以及单根 K 线收益率的百分位数排名。按照 Connors Research
 * 的定义，每个价格变动都以之前价格的一个百分比来表示，而不是以价格单位来衡量。
 *
 * @see <a href=
 *      "https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-indicators/connorsrsi">
 *      StockCharts: ConnorsRSI</a>
 * @since 0.20
 */
public class ConnorsRSIIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int rsiPeriod;
    private final int streakRsiPeriod;
    private final int percentRankPeriod;
    private final transient RSIIndicator priceRsi;
    private final transient RSIIndicator streakRsi;
    private final transient PercentRankIndicator percentRankIndicator;

    /**
     * 构造方法使用原始的 Connors RSI
     * 默认值（{@code rsiPeriod}=3，{@code streakRsiPeriod}=2，{@code percentRankPeriod}=100）。
     *
     * @param indicator {@link Indicator} 提供价格序列
     * @since 0.20
     */
    public ConnorsRSIIndicator(Indicator<Num> indicator) {
        this(validatedConfig(indicator, 3, 2, 100));
    }

    /**
     * 构造方法。
     *
     * @param indicator         {@link Indicator} 提供价格序列
     * @param rsiPeriod         价格 RSI 的回溯周期
     * @param streakRsiPeriod   RSI 的回溯期。
     * @param percentRankPeriod 价格变化百分位排名的回溯期
     * @since 0.20
     */
    public ConnorsRSIIndicator(Indicator<Num> indicator, int rsiPeriod, int streakRsiPeriod, int percentRankPeriod) {
        this(validatedConfig(indicator, rsiPeriod, streakRsiPeriod, percentRankPeriod));
    }

    private ConnorsRSIIndicator(Config config) {
        super(config.priceRsi(), config.streakRsi(), config.percentRankIndicator());
        this.indicator = config.indicator();
        this.rsiPeriod = config.rsiPeriod();
        this.streakRsiPeriod = config.streakRsiPeriod();
        this.percentRankPeriod = config.percentRankPeriod();
        this.priceRsi = config.priceRsi();
        this.streakRsi = config.streakRsi();
        this.percentRankIndicator = config.percentRankIndicator();
    }

    private static Config validatedConfig(Indicator<Num> indicator, int rsiPeriod, int streakRsiPeriod,
            int percentRankPeriod) {
        if (rsiPeriod < 1 || streakRsiPeriod < 1 || percentRankPeriod < 1) {
            throw new IllegalArgumentException("Connors RSI periods must be positive integers");
        }

        PercentageChangeIndicator priceChangeIndicator = new PercentageChangeIndicator(indicator);
        RSIIndicator priceRsi = new RSIIndicator(indicator, rsiPeriod);
        RSIIndicator streakRsi = new RSIIndicator(new StreakIndicator(indicator), streakRsiPeriod);
        PercentRankIndicator percentRankIndicator = new PercentRankIndicator(priceChangeIndicator, percentRankPeriod);
        return new Config(indicator, rsiPeriod, streakRsiPeriod, percentRankPeriod, priceRsi, streakRsi,
                percentRankIndicator);
    }

    @Override
    protected Num calculate(int index) {
        Num priceRsiValue = priceRsi.getValue(index);
        Num streakRsiValue = streakRsi.getValue(index);
        // 在不稳定期间返回的 NaN
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        Num percentRankValue = percentRankIndicator.getValue(index);
        if (priceRsiValue.isNaN() || streakRsiValue.isNaN() || percentRankValue.isNaN()) {
            return NaN;
        }
        Num total = priceRsiValue.plus(streakRsiValue).plus(percentRankValue);
        return total.dividedBy(getBarSeries().numFactory().numOf(3));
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
        // 返回所有三个成分中最不稳定的一段时期
        return Math.max(Math.max(priceRsi.getCountOfUnstableBars(), streakRsi.getCountOfUnstableBars()),
                percentRankIndicator.getCountOfUnstableBars());
    }

    private record Config(Indicator<Num> indicator, int rsiPeriod, int streakRsiPeriod, int percentRankPeriod,
            RSIIndicator priceRsi, RSIIndicator streakRsi, PercentRankIndicator percentRankIndicator) {
    }
}
