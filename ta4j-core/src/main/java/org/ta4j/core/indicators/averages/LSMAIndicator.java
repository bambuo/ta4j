/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.RunningTotalIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 最小二乘法移动平均线（LSMA）指标。
 *
 * 最小二乘移动平均线（LSMA），也被称为线性回归线或终点移动平均线，是一种独特的移动平均方法，它最小化了数据点与回归线之间的平方差之和。
 * 与其他计算价格简单或加权平均值的移动平均线不同，LSMA 将直线拟合到特定时期的价格数据上，并以这条线的终点作为平均值。 这使得 LSMA
 * 在预测趋势方面非常有效，同时减少了延迟，因此在技术分析中非常受欢迎。
 *
 * 斜率 = (N * ∑(X * Y) - ∑(X) * ∑(Y)) / (N * ∑(X^2) - (∑(X))^2)
 *
 * 截距 = (∑(Y) - 斜率 * ∑(X)) / N
 *
 * lsma = 斜率 * x + 截距
 *
 */
public class LSMAIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;
    private final NumFactory numFactory;
    private final transient LWMAIndicator weightedAverage;
    private final transient RunningTotalIndicator total;

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param barCount  移动平均线的时间窗口
     */
    public LSMAIndicator(Indicator<Num> indicator, int barCount) {
        super(indicator);

        this.indicator = indicator;
        this.barCount = barCount;
        this.numFactory = indicator.getBarSeries().numFactory();
        this.weightedAverage = new LWMAIndicator(indicator, barCount);
        this.total = new RunningTotalIndicator(indicator, barCount);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        Num fast = calculateRolling(index);
        if (fast != null) {
            return fast;
        }

        Num zero = numFactory.zero();
        Num sumX = zero;
        Num sumY = zero;
        Num sumXY = zero;
        Num sumX2 = zero;

        int startIdx = index - barCount + 1;
        for (int i = 0; i < barCount; i++) {
            int currentIndex = startIdx + i;
            Num x = numFactory.numOf(i + 1); // 以 1 为基数的指数X
            Num y = indicator.getValue(currentIndex); // Y 值为价格

            sumX = sumX.plus(x);
            sumY = sumY.plus(y);
            sumXY = sumXY.plus(x.multipliedBy(y));
            sumX2 = sumX2.plus(x.multipliedBy(x));
        }

        Num numBarCount = numFactory.numOf(barCount);

        // 计算斜率
        Num numerator = numBarCount.multipliedBy(sumXY).minus(sumX.multipliedBy(sumY));
        Num denominator = numBarCount.multipliedBy(sumX2).minus(sumX.multipliedBy(sumX));

        if (denominator.isZero()) {
            return zero;
        }

        Num slope = numerator.dividedBy(denominator);
        Num intercept = sumY.minus(slope.multipliedBy(sumX)).dividedBy(numBarCount);

        return slope.multipliedBy(numBarCount).plus(intercept);
    }

    private Num calculateRolling(int index) {
        int start = index - barCount + 1;
        if (barCount <= 1 || barCount > 10000 || start < Math.max(0, getBarSeries().getBeginIndex())
                || !RollingWeighted.supports(numFactory.zero())) {
            return null;
        }
        try {
            long count = barCount;
            Num n = numFactory.numOf(count);
            Num sumX = numFactory.numOf(count * (count + 1) / 2);
            Num sumX2 = numFactory.numOf(count * (count + 1) * (2 * count + 1) / 6);
            Num sumY = total.getValue(index);
            Num sumXY = weightedAverage.getValue(index).multipliedBy(sumX);
            Num first = n.multipliedBy(sumXY);
            Num second = sumX.multipliedBy(sumY);
            Num numerator = first.minus(second);
            Num denominator = n.multipliedBy(sumX2).minus(sumX.multipliedBy(sumX));
            if (!Num.isFinite(sumY) || !Num.isFinite(sumXY) || !Num.isFinite(numerator) || !Num.isFinite(denominator)
                    || denominator.isZero() || numerator.abs()
                            .isLessThanOrEqual(first.abs().max(second.abs()).dividedBy(numFactory.numOf(100000000)))) {
                return null;
            }
            Num slope = numerator.dividedBy(denominator);
            Num intercept = sumY.minus(slope.multipliedBy(sumX)).dividedBy(n);
            Num result = slope.multipliedBy(n).plus(intercept);
            return Num.isFinite(result) ? result : null;
        } catch (ArithmeticException e) {
            return null;
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + barCount - 1;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
