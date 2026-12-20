/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import java.util.Objects;

import org.apache.commons.math3.stat.regression.SimpleRegression;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 利用对数变距模型回归，估计数值指标的滚动赫斯特指数。
 *
 * <p>
 * 对于每个滞后期，该指标会计算在配置的滚动窗口内的平均平方差异，然后将该变异图的对数与该滞后的对数进行回归分析。拟合得到的斜率的一半被返回，并且被限制在区间
 * {@code [0, 1]} 内。
 *
 * <p>
 * 默认的最大延迟为十，在较短的时间窗口中也可表示为 {@code barCount - 1}。
 * 当需要不同的滞后范围时，请使用显式的最大滞后构造方法。在完整窗口稳定之前，结果无法获得，且任何非有限源值都会导致受影响的窗口无法使用。
 *
 * <p>
 * 滚动差异和变异图仍然保留在源 {@link Num} 类型中。 转换为 {@code double} 仅限于由 Commons Math
 * 所要求的对数回归边界内。
 *
 * @since 0.23.1
 */
public final class HurstExponentIndicator extends CachedIndicator<Num> {

    private static final int DEFAULT_MAXIMUM_LAG = 10;
    private static final double VARIOGRAM_FLOOR = 1e-12d;

    private final Indicator<Num> indicator;
    private final int barCount;
    private final int maximumLag;

    /**
     * 使用默认的最大延迟时间，创建一个收盘价赫斯特指数指标。
     *
     * @param series   K 线序列
     * @param barCount 滚动观察次数，至少三次
     * @since 0.23.1
     */
    public HurstExponentIndicator(BarSeries series, int barCount) {
        this(new ClosePriceIndicator(Objects.requireNonNull(series, "series must not be null")), barCount);
    }

    /**
     * 创建一个收盘价赫斯特指数指标。
     *
     * @param series     K 线序列
     * @param barCount   滚动观察次数，至少三次
     * @param maximumLag 最大回归滞后，从 2 开始到 {@code barCount - 1} 为止
     * @since 0.23.1
     */
    public HurstExponentIndicator(BarSeries series, int barCount, int maximumLag) {
        this(new ClosePriceIndicator(Objects.requireNonNull(series, "series must not be null")), barCount, maximumLag);
    }

    /**
     * 使用默认的最大延迟时间，创建一个 Hurst 指数指标。
     *
     * @param indicator 数字来源
     * @param barCount  滚动观察次数，至少三次
     * @since 0.23.1
     */
    public HurstExponentIndicator(Indicator<Num> indicator, int barCount) {
        this(indicator, barCount, Math.min(DEFAULT_MAXIMUM_LAG, barCount - 1));
    }

    /**
     * 创建 Hurst 指数指标。
     *
     * @param indicator  数字来源
     * @param barCount   滚动观察次数，至少三次
     * @param maximumLag 最大回归滞后，从 2 开始到 {@code barCount - 1} 为止
     * @since 0.23.1
     */
    public HurstExponentIndicator(Indicator<Num> indicator, int barCount, int maximumLag) {
        super(validatedIndicator(indicator, barCount, maximumLag));
        this.indicator = indicator;
        this.barCount = barCount;
        this.maximumLag = maximumLag;
    }

    @Override
    protected Num calculate(int index) {
        int firstIndex = index - barCount + 1;
        if (index < getCountOfUnstableBars() || firstIndex < getBarSeries().getBeginIndex()) {
            return NaN.NaN;
        }

        NumFactory numFactory = getBarSeries().numFactory();
        Num variogramFloor = numFactory.numOf(VARIOGRAM_FLOOR);
        SimpleRegression regression = new SimpleRegression(true);
        try {
            for (int lag = 1; lag <= maximumLag; lag++) {
                Num squaredDifferenceTotal = numFactory.zero();
                int pairCount = 0;
                for (int currentIndex = firstIndex + lag; currentIndex <= index; currentIndex++) {
                    Num current = indicator.getValue(currentIndex);
                    Num previous = indicator.getValue(currentIndex - lag);
                    if (!Num.isFinite(current) || !Num.isFinite(previous)) {
                        return NaN.NaN;
                    }
                    Num difference = current.minus(previous);
                    squaredDifferenceTotal = squaredDifferenceTotal.plus(difference.multipliedBy(difference));
                    if (!Num.isFinite(squaredDifferenceTotal)) {
                        return NaN.NaN;
                    }
                    pairCount++;
                }

                Num variogram = squaredDifferenceTotal.dividedBy(numFactory.numOf(pairCount));
                if (!Num.isFinite(variogram) || variogram.isNegative()) {
                    return NaN.NaN;
                }
                Num flooredVariogram = variogram.isLessThan(variogramFloor) ? variogramFloor : variogram;
                double primitiveVariogram = flooredVariogram.doubleValue();
                if (!Double.isFinite(primitiveVariogram) || primitiveVariogram <= 0d) {
                    return NaN.NaN;
                }
                regression.addData(Math.log(lag), Math.log(primitiveVariogram));
            }
        } catch (ArithmeticException exception) {
            return NaN.NaN;
        }

        double slope = regression.getSlope();
        if (!Double.isFinite(slope)) {
            return NaN.NaN;
        }
        double hurst = Math.max(0d, Math.min(1d, slope * 0.5d));
        Num result = numFactory.numOf(hurst);
        return Num.isFinite(result) ? result : NaN.NaN;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.23.1
     */
    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + barCount - 1;
    }

    private static Indicator<Num> validatedIndicator(Indicator<Num> indicator, int barCount, int maximumLag) {
        Indicator<Num> validated = Objects.requireNonNull(indicator, "indicator must not be null");
        if (barCount < 3) {
            throw new IllegalArgumentException("barCount must be >= 3");
        }
        if (maximumLag < 2 || maximumLag >= barCount) {
            throw new IllegalArgumentException("maximumLag must be in [2, barCount - 1]");
        }
        return validated;
    }
}
