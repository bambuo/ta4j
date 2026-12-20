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
 * 涡旋指标
 *
 * <p>
 * 这个实现涵盖了 Vortex 系列的所有三个版本：
 * <ul>
 * <li>{@code +VI} 至 {@link #getPositiveValue(int)}</li>
 * <li>{@code -VI} 至 {@link #getNegativeValue(int)}</li>
 * <li>Vortex 振荡器（{@code +VI - -VI}）至 {@link #getValue(int)}。</li>
 * </ul>
 *
 * <p>
 * 公式：
 *
 * <pre>
 * VM+ = |high(i) - low(i-1)|
 * VM- = |low(i) - high(i-1)|
 * TR  = max(high(i), close(i-1)) - min(low(i), close(i-1))
 *
 * +VI = SUM(VM+, N) / SUM(TR, N)
 * -VI = SUM(VM-, N) / SUM(TR, N)
 * OSC = +VI - -VI
 * </pre>
 *
 * @see <a href="https://en.wikipedia.org/wiki/Vortex_indicator">Wikipedia:
 *      漩涡指标</a>
 * @since 0.22.3
 */
public class VortexIndicator extends CachedIndicator<Num> {

    /** 默认回顾周期。 */
    public static final int DEFAULT_BAR_COUNT = 14;

    private final int barCount;

    @SuppressWarnings("unused")
    private final Indicator<Num> highPriceIndicator;

    @SuppressWarnings("unused")
    private final Indicator<Num> lowPriceIndicator;

    @SuppressWarnings("unused")
    private final Indicator<Num> closePriceIndicator;

    private final transient RunningTotalIndicator positiveMovementSumIndicator;
    private final transient RunningTotalIndicator negativeMovementSumIndicator;
    private final transient RunningTotalIndicator trueRangeSumIndicator;

    /**
     * 构造方法采用常见的 14 周期历史数据作为回溯期。
     *
     * @param series K 线序列
     * @since 0.22.3
     */
    public VortexIndicator(BarSeries series) {
        this(validatedConfig(series, DEFAULT_BAR_COUNT));
    }

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 回溯期（必须大于 1）
     * @since 0.22.3
     */
    public VortexIndicator(BarSeries series, int barCount) {
        this(validatedConfig(series, barCount));
    }

    /**
     * 构造方法。
     *
     * @param highPriceIndicator  高价指标
     * @param lowPriceIndicator   低价格指标
     * @param closePriceIndicator 关闭价格指标
     * @param barCount            回溯期（必须大于 1）
     * @since 0.22.3
     */
    public VortexIndicator(Indicator<Num> highPriceIndicator, Indicator<Num> lowPriceIndicator,
            Indicator<Num> closePriceIndicator, int barCount) {
        this(validatedConfig(highPriceIndicator, lowPriceIndicator, closePriceIndicator, barCount));
    }

    private VortexIndicator(Config config) {
        super(config.highPriceIndicator(), config.lowPriceIndicator(), config.closePriceIndicator());
        this.highPriceIndicator = config.highPriceIndicator();
        this.lowPriceIndicator = config.lowPriceIndicator();
        this.closePriceIndicator = config.closePriceIndicator();
        this.barCount = config.barCount();
        this.positiveMovementSumIndicator = config.positiveMovementSumIndicator();
        this.negativeMovementSumIndicator = config.negativeMovementSumIndicator();
        this.trueRangeSumIndicator = config.trueRangeSumIndicator();
    }

    private static Config validatedConfig(BarSeries series, int barCount) {
        return validatedConfig(new HighPriceIndicator(series), new LowPriceIndicator(series),
                new ClosePriceIndicator(series), barCount);
    }

    private static Config validatedConfig(Indicator<Num> highPriceIndicator, Indicator<Num> lowPriceIndicator,
            Indicator<Num> closePriceIndicator, int barCount) {
        BarSeries series = IndicatorUtils.requireSameSeries(highPriceIndicator, lowPriceIndicator, closePriceIndicator);
        validateBarCount(barCount);

        VortexMovementIndicator positiveMovementIndicator = new VortexMovementIndicator(highPriceIndicator,
                lowPriceIndicator);
        VortexMovementIndicator negativeMovementIndicator = new VortexMovementIndicator(lowPriceIndicator,
                highPriceIndicator);
        TRIndicator trueRangeIndicator = new TRIndicator(highPriceIndicator, lowPriceIndicator, closePriceIndicator);

        RunningTotalIndicator positiveMovementSumIndicator = new RunningTotalIndicator(positiveMovementIndicator,
                barCount);
        RunningTotalIndicator negativeMovementSumIndicator = new RunningTotalIndicator(negativeMovementIndicator,
                barCount);
        RunningTotalIndicator trueRangeSumIndicator = new RunningTotalIndicator(trueRangeIndicator, barCount);
        return new Config(series, highPriceIndicator, lowPriceIndicator, closePriceIndicator,
                positiveMovementSumIndicator, negativeMovementSumIndicator, trueRangeSumIndicator, barCount);
    }

    /**
     * 返回请求索引处的 {@code +VI} 值。
     *
     * @param index K 线索引
     * @return 正向漩涡线（{@code +VI}）
     * @since 0.22.3
     */
    public Num getPositiveValue(int index) {
        return calculateLineValue(index, positiveMovementSumIndicator);
    }

    /**
     * 返回请求索引处的 {@code -VI} 值。
     *
     * @param index K 线索引
     * @return 负涡线（{@code -VI}）
     * @since 0.22.3
     */
    public Num getNegativeValue(int index) {
        return calculateLineValue(index, negativeMovementSumIndicator);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        Num positive = getPositiveValue(index);
        Num negative = getNegativeValue(index);
        if (!Num.isFinite(positive) || !Num.isFinite(negative)) {
            return NaN;
        }
        return positive.minus(negative);
    }

    private Num calculateLineValue(int index, RunningTotalIndicator movementSumIndicator) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        Num totalTrueRange = trueRangeSumIndicator.getValue(index);
        if (!Num.isFinite(totalTrueRange) || totalTrueRange.isZero()) {
            return NaN;
        }

        Num totalMovement = movementSumIndicator.getValue(index);
        if (!Num.isFinite(totalMovement)) {
            return NaN;
        }

        return totalMovement.dividedBy(totalTrueRange);
    }

    @Override
    public int getCountOfUnstableBars() {
        int movementUnstableBars = Math.max(positiveMovementSumIndicator.getCountOfUnstableBars(),
                negativeMovementSumIndicator.getCountOfUnstableBars());
        return Math.max(movementUnstableBars, trueRangeSumIndicator.getCountOfUnstableBars());
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

    private static void validateBarCount(int barCount) {
        if (barCount <= 1) {
            throw new IllegalArgumentException("Vortex look-back length must be greater than 1");
        }
    }

    private static final class VortexMovementIndicator extends CachedIndicator<Num> {

        private final Indicator<Num> currentIndicator;
        private final Indicator<Num> previousIndicator;
        private final int unstableBars;

        private VortexMovementIndicator(Indicator<Num> currentIndicator, Indicator<Num> previousIndicator) {
            super(currentIndicator, previousIndicator);
            this.currentIndicator = currentIndicator;
            this.previousIndicator = previousIndicator;
            this.unstableBars = Math.max(currentIndicator.getCountOfUnstableBars(),
                    previousIndicator.getCountOfUnstableBars()) + 1;
        }

        @Override
        protected Num calculate(int index) {
            int beginIndex = getBarSeries().getBeginIndex();
            if (index <= beginIndex) {
                return NaN;
            }

            Num current = currentIndicator.getValue(index);
            Num previous = previousIndicator.getValue(index - 1);
            if (!Num.isFinite(current) || !Num.isFinite(previous)) {
                return NaN;
            }

            return current.minus(previous).abs();
        }

        @Override
        public int getCountOfUnstableBars() {
            return unstableBars;
        }
    }

    private record Config(BarSeries series, Indicator<Num> highPriceIndicator, Indicator<Num> lowPriceIndicator,
            Indicator<Num> closePriceIndicator, RunningTotalIndicator positiveMovementSumIndicator,
            RunningTotalIndicator negativeMovementSumIndicator, RunningTotalIndicator trueRangeSumIndicator,
            int barCount) {
    }
}
