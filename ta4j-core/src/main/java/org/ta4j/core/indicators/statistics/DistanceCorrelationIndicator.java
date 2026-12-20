/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 滚动距离相关性指标。
 *
 * <p>
 * 距离相关性通过比较两个滚动窗口的居中配对距离矩阵，来衡量线性和非线性依赖性。与皮尔逊相关性不同，它可以检测到那些通过直线无法很好表示的关系。
 * </p>
 *
 * <p>
 * 此实现针对每个计算出的索引都是 {@code O(barCount^2)}，因为它在滚动窗口内构建成对距离矩阵。 对于大型回测，更倾向于使用较小的窗口。
 * </p>
 *
 * @since 0.22.7
 */
public class DistanceCorrelationIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> first;
    private final Indicator<Num> second;
    private final int barCount;

    /**
     * 构造方法。
     *
     * @param first    第一个数字指标
     * @param second   第二个数字指标
     * @param barCount 滚动窗口长度必须至少为 2
     * @throws IllegalArgumentException 如果 {@code barCount < 2} 或指标使用不同的序列
     * @throws NullPointerException     如果指标为 null
     * @since 0.22.7
     */
    public DistanceCorrelationIndicator(Indicator<Num> first, Indicator<Num> second, int barCount) {
        super(first, second);
        IndicatorUtils.requireSameSeries(first, second);
        this.first = first;
        this.second = second;
        this.barCount = CorrelationWindowSupport.validateBarCount(barCount);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        CorrelationWindowSupport.NumericWindow window = CorrelationWindowSupport.pairedWindow(first, second, index,
                barCount);
        if (window == null) {
            return NaN.NaN;
        }

        NumFactory numFactory = getBarSeries().numFactory();
        CenteringStats firstStats = centeringStats(numFactory, window.firstValues(), window.sampleCount());
        CenteringStats secondStats = centeringStats(numFactory, window.secondValues(), window.sampleCount());
        Num totalsDivisor = numFactory.numOf(window.sampleCount()).multipliedBy(numFactory.numOf(window.sampleCount()));
        Num distanceCovariance = numFactory.zero();
        Num firstDistanceVariance = numFactory.zero();
        Num secondDistanceVariance = numFactory.zero();
        for (int row = 0; row < window.sampleCount(); row++) {
            for (int column = 0; column < window.sampleCount(); column++) {
                Num firstCentered = centeredDistance(window.firstValues(), firstStats, row, column);
                Num secondCentered = centeredDistance(window.secondValues(), secondStats, row, column);
                distanceCovariance = distanceCovariance.plus(firstCentered.multipliedBy(secondCentered));
                firstDistanceVariance = firstDistanceVariance.plus(firstCentered.multipliedBy(firstCentered));
                secondDistanceVariance = secondDistanceVariance.plus(secondCentered.multipliedBy(secondCentered));
            }
        }
        distanceCovariance = distanceCovariance.dividedBy(totalsDivisor);
        firstDistanceVariance = firstDistanceVariance.dividedBy(totalsDivisor);
        secondDistanceVariance = secondDistanceVariance.dividedBy(totalsDivisor);

        Num denominatorSquared = firstDistanceVariance.multipliedBy(secondDistanceVariance);
        if (!Num.isFinite(denominatorSquared) || !denominatorSquared.isPositive()) {
            return NaN.NaN;
        }
        Num denominator = denominatorSquared.sqrt();
        if (!Num.isFinite(denominator) || denominator.isZero()) {
            return NaN.NaN;
        }
        Num squaredCorrelation = distanceCovariance.dividedBy(denominator);
        if (!Num.isFinite(squaredCorrelation)) {
            return NaN.NaN;
        }
        if (squaredCorrelation.isNegative()) {
            squaredCorrelation = numFactory.zero();
        }
        return squaredCorrelation.sqrt();
    }

    @Override
    public int getCountOfUnstableBars() {
        return CorrelationWindowSupport.unstableBars(barCount, first, second);
    }

    private static CenteringStats centeringStats(NumFactory numFactory, Num[] values, int size) {
        Num[] rowMeans = new Num[size];
        Num grandTotal = numFactory.zero();
        Num sampleCount = numFactory.numOf(size);
        for (int row = 0; row < size; row++) {
            Num rowTotal = numFactory.zero();
            for (int column = 0; column < size; column++) {
                rowTotal = rowTotal.plus(values[row].minus(values[column]).abs());
            }
            rowMeans[row] = rowTotal.dividedBy(sampleCount);
            grandTotal = grandTotal.plus(rowTotal);
        }
        return new CenteringStats(rowMeans, grandTotal.dividedBy(sampleCount.multipliedBy(sampleCount)));
    }

    private static Num centeredDistance(Num[] values, CenteringStats stats, int row, int column) {
        return values[row].minus(values[column])
                .abs()
                .minus(stats.rowMeans()[row])
                .minus(stats.rowMeans()[column])
                .plus(stats.grandMean());
    }

    private record CenteringStats(Num[] rowMeans, Num grandMean) {
    }
}
