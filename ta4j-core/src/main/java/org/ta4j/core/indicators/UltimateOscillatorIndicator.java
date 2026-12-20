/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.RunningTotalIndicator;
import org.ta4j.core.indicators.helpers.TRIndicator;
import org.ta4j.core.num.Num;

/**
 * 终极振荡器指标。
 *
 * <p>
 * “终极振荡指标”结合了短期、中期和长期的买入压力平均值，以减少由于单一回顾周期导致的虚假背离现象。
 *
 * <pre>
 * BP = close(i) - min(low(i), close(i-1))
 * TR = max(high(i), close(i-1)) - min(low(i), close(i-1))
 *
 * avgShort  = SUM(BP, shortPeriod)  / SUM(TR, shortPeriod)
 * avgMiddle = SUM(BP, middlePeriod) / SUM(TR, middlePeriod)
 * avgLong   = SUM(BP, longPeriod)   / SUM(TR, longPeriod)
 *
 * UO = 100 * (4 * avgShort + 2 * avgMiddle + avgLong) / 7
 * </pre>
 *
 * @see <a href="https://en.wikipedia.org/wiki/Ultimate_oscillator">Wikipedia:
 *      终极振荡器</a>
 * @since 0.22.3
 */
public class UltimateOscillatorIndicator extends CachedIndicator<Num> {

    /** 默认短期 */
    public static final int DEFAULT_SHORT_PERIOD = 7;

    /** 默认中间周期。 */
    public static final int DEFAULT_MIDDLE_PERIOD = 14;

    /** 默认长期。 */
    public static final int DEFAULT_LONG_PERIOD = 28;

    private final int shortPeriod;
    private final int middlePeriod;
    private final int longPeriod;

    @SuppressWarnings("unused")
    private final Indicator<Num> highPriceIndicator;

    @SuppressWarnings("unused")
    private final Indicator<Num> lowPriceIndicator;

    @SuppressWarnings("unused")
    private final Indicator<Num> closePriceIndicator;

    private final transient RunningTotalIndicator shortBuyingPressureSumIndicator;
    private final transient RunningTotalIndicator middleBuyingPressureSumIndicator;
    private final transient RunningTotalIndicator longBuyingPressureSumIndicator;

    private final transient RunningTotalIndicator shortTrueRangeSumIndicator;
    private final transient RunningTotalIndicator middleTrueRangeSumIndicator;
    private final transient RunningTotalIndicator longTrueRangeSumIndicator;

    private final transient Num shortWeight;
    private final transient Num middleWeight;
    private final transient Num longWeight;
    private final transient Num totalWeight;
    private final transient Num hundred;

    /**
     * 使用标准周期（7、14、28）进行构建
     *
     * @param series K 线序列
     * @since 0.22.3
     */
    public UltimateOscillatorIndicator(BarSeries series) {
        this(validatedConfig(series, DEFAULT_SHORT_PERIOD, DEFAULT_MIDDLE_PERIOD, DEFAULT_LONG_PERIOD));
    }

    /**
     * 构造方法。
     *
     * @param series       K 线序列
     * @param shortPeriod  短期回顾周期
     * @param middlePeriod 中间回顾周期
     * @param longPeriod   长期回溯期
     * @since 0.22.3
     */
    public UltimateOscillatorIndicator(BarSeries series, int shortPeriod, int middlePeriod, int longPeriod) {
        this(validatedConfig(series, shortPeriod, middlePeriod, longPeriod));
    }

    /**
     * 使用标准周期（7、14、28）进行构建
     *
     * @param highPriceIndicator  高价指标
     * @param lowPriceIndicator   低价格指标
     * @param closePriceIndicator 关闭价格指标
     * @since 0.22.3
     */
    public UltimateOscillatorIndicator(Indicator<Num> highPriceIndicator, Indicator<Num> lowPriceIndicator,
            Indicator<Num> closePriceIndicator) {
        this(validatedConfig(highPriceIndicator, lowPriceIndicator, closePriceIndicator, DEFAULT_SHORT_PERIOD,
                DEFAULT_MIDDLE_PERIOD, DEFAULT_LONG_PERIOD));
    }

    /**
     * 构造方法。
     *
     * @param highPriceIndicator  高价指标
     * @param lowPriceIndicator   低价格指标
     * @param closePriceIndicator 关闭价格指标
     * @param shortPeriod         短期回溯期（必须大于 0）
     * @param middlePeriod        中间回溯期（必须大于 shortPeriod）
     * @param longPeriod          长期回溯期（必须大于 middlePeriod）
     * @since 0.22.3
     */
    public UltimateOscillatorIndicator(Indicator<Num> highPriceIndicator, Indicator<Num> lowPriceIndicator,
            Indicator<Num> closePriceIndicator, int shortPeriod, int middlePeriod, int longPeriod) {
        this(validatedConfig(highPriceIndicator, lowPriceIndicator, closePriceIndicator, shortPeriod, middlePeriod,
                longPeriod));
    }

    private UltimateOscillatorIndicator(Config config) {
        super(config.shortBuyingPressureSumIndicator(), config.middleBuyingPressureSumIndicator(),
                config.longBuyingPressureSumIndicator(), config.shortTrueRangeSumIndicator(),
                config.middleTrueRangeSumIndicator(), config.longTrueRangeSumIndicator());
        this.highPriceIndicator = config.highPriceIndicator();
        this.lowPriceIndicator = config.lowPriceIndicator();
        this.closePriceIndicator = config.closePriceIndicator();
        this.shortPeriod = config.shortPeriod();
        this.middlePeriod = config.middlePeriod();
        this.longPeriod = config.longPeriod();
        this.shortBuyingPressureSumIndicator = config.shortBuyingPressureSumIndicator();
        this.middleBuyingPressureSumIndicator = config.middleBuyingPressureSumIndicator();
        this.longBuyingPressureSumIndicator = config.longBuyingPressureSumIndicator();
        this.shortTrueRangeSumIndicator = config.shortTrueRangeSumIndicator();
        this.middleTrueRangeSumIndicator = config.middleTrueRangeSumIndicator();
        this.longTrueRangeSumIndicator = config.longTrueRangeSumIndicator();
        this.shortWeight = config.shortWeight();
        this.middleWeight = config.middleWeight();
        this.longWeight = config.longWeight();
        this.totalWeight = config.totalWeight();
        this.hundred = config.hundred();
    }

    private static Config validatedConfig(BarSeries series, int shortPeriod, int middlePeriod, int longPeriod) {
        return validatedConfig(new HighPriceIndicator(series), new LowPriceIndicator(series),
                new ClosePriceIndicator(series), shortPeriod, middlePeriod, longPeriod);
    }

    private static Config validatedConfig(Indicator<Num> highPriceIndicator, Indicator<Num> lowPriceIndicator,
            Indicator<Num> closePriceIndicator, int shortPeriod, int middlePeriod, int longPeriod) {
        BarSeries series = IndicatorUtils.requireSameSeries(highPriceIndicator, lowPriceIndicator, closePriceIndicator);
        validatePeriods(shortPeriod, middlePeriod, longPeriod);

        BuyingPressureIndicator buyingPressureIndicator = new BuyingPressureIndicator(lowPriceIndicator,
                closePriceIndicator);
        TRIndicator trueRangeIndicator = new TRIndicator(highPriceIndicator, lowPriceIndicator, closePriceIndicator);

        RunningTotalIndicator shortBuyingPressureSumIndicator = new RunningTotalIndicator(buyingPressureIndicator,
                shortPeriod);
        RunningTotalIndicator middleBuyingPressureSumIndicator = new RunningTotalIndicator(buyingPressureIndicator,
                middlePeriod);
        RunningTotalIndicator longBuyingPressureSumIndicator = new RunningTotalIndicator(buyingPressureIndicator,
                longPeriod);

        RunningTotalIndicator shortTrueRangeSumIndicator = new RunningTotalIndicator(trueRangeIndicator, shortPeriod);
        RunningTotalIndicator middleTrueRangeSumIndicator = new RunningTotalIndicator(trueRangeIndicator, middlePeriod);
        RunningTotalIndicator longTrueRangeSumIndicator = new RunningTotalIndicator(trueRangeIndicator, longPeriod);

        Num shortWeight = series.numFactory().numOf(4);
        Num middleWeight = series.numFactory().numOf(2);
        Num longWeight = series.numFactory().one();
        Num totalWeight = shortWeight.plus(middleWeight).plus(longWeight);
        Num hundred = series.numFactory().hundred();
        return new Config(series, highPriceIndicator, lowPriceIndicator, closePriceIndicator, shortPeriod, middlePeriod,
                longPeriod, shortBuyingPressureSumIndicator, middleBuyingPressureSumIndicator,
                longBuyingPressureSumIndicator, shortTrueRangeSumIndicator, middleTrueRangeSumIndicator,
                longTrueRangeSumIndicator, shortWeight, middleWeight, longWeight, totalWeight, hundred);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        Num shortAverage = calculateAverage(index, shortBuyingPressureSumIndicator, shortTrueRangeSumIndicator);
        Num middleAverage = calculateAverage(index, middleBuyingPressureSumIndicator, middleTrueRangeSumIndicator);
        Num longAverage = calculateAverage(index, longBuyingPressureSumIndicator, longTrueRangeSumIndicator);

        if (!Num.isFinite(shortAverage) || !Num.isFinite(middleAverage) || !Num.isFinite(longAverage)) {
            return NaN;
        }

        Num weightedAverage = shortAverage.multipliedBy(shortWeight)
                .plus(middleAverage.multipliedBy(middleWeight))
                .plus(longAverage.multipliedBy(longWeight))
                .dividedBy(totalWeight);
        return weightedAverage.multipliedBy(hundred);
    }

    /**
     * 计算一个经过验证的指数的一个购买压力/真实波幅平均值。
     *
     * <p>
     * 在调用此方法之前，需要强制遵守不稳定 K 线的边界条件。
     * </p>
     */
    private Num calculateAverage(int index, RunningTotalIndicator buyingPressureSumIndicator,
            RunningTotalIndicator trueRangeSumIndicator) {
        Num totalTrueRange = trueRangeSumIndicator.getValue(index);
        if (!Num.isFinite(totalTrueRange) || totalTrueRange.isZero()) {
            return NaN;
        }

        Num totalBuyingPressure = buyingPressureSumIndicator.getValue(index);
        if (!Num.isFinite(totalBuyingPressure)) {
            return NaN;
        }

        return totalBuyingPressure.dividedBy(totalTrueRange);
    }

    @Override
    public int getCountOfUnstableBars() {
        int shortUnstableBars = Math.max(shortBuyingPressureSumIndicator.getCountOfUnstableBars(),
                shortTrueRangeSumIndicator.getCountOfUnstableBars());
        int middleUnstableBars = Math.max(middleBuyingPressureSumIndicator.getCountOfUnstableBars(),
                middleTrueRangeSumIndicator.getCountOfUnstableBars());
        int longUnstableBars = Math.max(longBuyingPressureSumIndicator.getCountOfUnstableBars(),
                longTrueRangeSumIndicator.getCountOfUnstableBars());
        return Math.max(shortUnstableBars, Math.max(middleUnstableBars, longUnstableBars));
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " shortPeriod: " + shortPeriod + " middlePeriod: " + middlePeriod
                + " longPeriod: " + longPeriod;
    }

    private static void validatePeriods(int shortPeriod, int middlePeriod, int longPeriod) {
        if (shortPeriod <= 0) {
            throw new IllegalArgumentException("Short period must be greater than 0");
        }
        if (middlePeriod <= shortPeriod) {
            throw new IllegalArgumentException("Middle period must be greater than short period");
        }
        if (longPeriod <= middlePeriod) {
            throw new IllegalArgumentException("Long period must be greater than middle period");
        }
    }

    private static final class BuyingPressureIndicator extends CachedIndicator<Num> {

        private final Indicator<Num> lowPriceIndicator;
        private final Indicator<Num> closePriceIndicator;
        private final int unstableBars;

        private BuyingPressureIndicator(Indicator<Num> lowPriceIndicator, Indicator<Num> closePriceIndicator) {
            super(lowPriceIndicator, closePriceIndicator);
            this.lowPriceIndicator = lowPriceIndicator;
            this.closePriceIndicator = closePriceIndicator;
            this.unstableBars = Math.max(lowPriceIndicator.getCountOfUnstableBars(),
                    closePriceIndicator.getCountOfUnstableBars()) + 1;
        }

        @Override
        protected Num calculate(int index) {
            int beginIndex = getBarSeries().getBeginIndex();
            if (index <= beginIndex) {
                return NaN;
            }

            Num close = closePriceIndicator.getValue(index);
            Num low = lowPriceIndicator.getValue(index);
            Num previousClose = closePriceIndicator.getValue(index - 1);
            if (!Num.isFinite(close) || !Num.isFinite(low) || !Num.isFinite(previousClose)) {
                return NaN;
            }

            Num minimum = low.min(previousClose);
            return close.minus(minimum);
        }

        @Override
        public int getCountOfUnstableBars() {
            return unstableBars;
        }
    }

    private record Config(BarSeries series, Indicator<Num> highPriceIndicator, Indicator<Num> lowPriceIndicator,
            Indicator<Num> closePriceIndicator, int shortPeriod, int middlePeriod, int longPeriod,
            RunningTotalIndicator shortBuyingPressureSumIndicator,
            RunningTotalIndicator middleBuyingPressureSumIndicator,
            RunningTotalIndicator longBuyingPressureSumIndicator, RunningTotalIndicator shortTrueRangeSumIndicator,
            RunningTotalIndicator middleTrueRangeSumIndicator, RunningTotalIndicator longTrueRangeSumIndicator,
            Num shortWeight, Num middleWeight, Num longWeight, Num totalWeight, Num hundred) {
    }
}
