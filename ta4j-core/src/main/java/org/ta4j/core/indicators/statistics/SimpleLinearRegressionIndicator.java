/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.averages.LWMAIndicator;
import org.ta4j.core.indicators.helpers.RunningTotalIndicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.Num;

/**
 * 简单线性回归指标。
 *
 * <p>
 * 一种移动线性回归（即时间周期内的最小二乘法）。
 *
 * <pre>
 * y = slope * x + intercept
 * </pre>
 *
 * see <a href=
 * "http://introcs.cs.princeton.edu/java/97data/LinearRegression.java.html">LinearRegression</a>
 */
public class SimpleLinearRegressionIndicator extends CachedIndicator<Num> {

    /**
     * {@link SimpleLinearRegressionIndicator} 的结果类型。
     */
    public enum SimpleLinearRegressionType {
        Y, SLOPE, INTERCEPT
    }

    private final Indicator<Num> indicator;
    private final int barCount;
    private Num slope;
    private Num intercept;
    private final SimpleLinearRegressionType type;
    private final transient LWMAIndicator weightedAverage;
    private final transient RunningTotalIndicator total;
    private final transient RunningTotalIndicator prefixWeighted;

    /**
     * 公式 (y = 斜率 * x + 截距) 的 y 值的构造方法。
     *
     * @param indicator 公式中的x 值的指标。
     * @param barCount  计算周期
     */
    public SimpleLinearRegressionIndicator(Indicator<Num> indicator, int barCount) {
        this(indicator, barCount, SimpleLinearRegressionType.Y);
    }

    /**
     * 构造方法。
     *
     * @param indicator 公式中的x 值的指标。
     * @param barCount  计算周期
     * @param type      结果值的类型（y、斜率、截距）
     */
    public SimpleLinearRegressionIndicator(Indicator<Num> indicator, int barCount, SimpleLinearRegressionType type) {
        super(indicator);
        this.indicator = indicator;
        this.barCount = barCount;
        this.type = type;
        this.weightedAverage = new LWMAIndicator(indicator, barCount);
        this.total = new RunningTotalIndicator(indicator, barCount);
        this.prefixWeighted = new RunningTotalIndicator(new CachedIndicator<Num>(indicator) {
            @Override
            protected Num calculate(int index) {
                return indicator.getValue(index).multipliedBy(getBarSeries().numFactory().numOf((long) index + 1));
            }

            @Override
            public int getCountOfUnstableBars() {
                return indicator.getCountOfUnstableBars();
            }
        }, barCount);
    }

    /**
     * 返回为执行工作预算配置的反向回归窗口。
     *
     * @return 配置的 K 线数量
     * @since 0.29.1
     */
    public int getBarCount() {
        return barCount;
    }

    @Override
    protected Num calculate(int index) {
        final int startIndex = Math.max(Math.max(0, getBarSeries().getBeginIndex()), index - barCount + 1);
        if (index - startIndex + 1 < 2) {
            // 观测值不足，无法计算回归线
            return NaN;
        }
        Num rolling = calculateRolling(startIndex, index);
        if (rolling != null) {
            return rolling;
        }
        calculateRegressionLine(startIndex, index);

        if (type == SimpleLinearRegressionType.SLOPE) {
            return slope;
        }

        if (type == SimpleLinearRegressionType.INTERCEPT) {
            return intercept;
        }

        return slope.multipliedBy(getBarSeries().numFactory().numOf(index)).plus(intercept);
    }

    private Num calculateRolling(int start, int index) {
        var factory = getBarSeries().numFactory();
        int count = index - start + 1;
        boolean fullWindow = count == barCount && index >= weightedAverage.getCountOfUnstableBars();
        if (barCount < 2 || barCount > 10000 || index > 1000000 || (!fullWindow && start != 0)
                || (factory.zero() instanceof DecimalNum decimal && decimal.getMathContext().getPrecision() < 16)) {
            return null;
        }
        try {
            long observations = count;
            Num n = factory.numOf(observations);
            Num sumX = factory.numOf(observations * (observations + 1) / 2);
            Num sumX2 = factory.numOf(observations * (observations + 1) * (2 * observations + 1) / 6);
            Num sumY = total.getValue(index);
            Num sumXY = fullWindow ? weightedAverage.getValue(index).multipliedBy(sumX)
                    : prefixWeighted.getValue(index);
            Num first = n.multipliedBy(sumXY);
            Num second = sumX.multipliedBy(sumY);
            Num numerator = first.minus(second);
            Num denominator = n.multipliedBy(sumX2).minus(sumX.multipliedBy(sumX));
            if (!Num.isFinite(sumY) || !Num.isFinite(sumXY) || !Num.isFinite(numerator) || !Num.isFinite(denominator)
                    || denominator.isZero() || numerator.abs()
                            .isLessThanOrEqual(first.abs().max(second.abs()).dividedBy(factory.numOf(100000000)))) {
                return null;
            }
            Num lineSlope = numerator.dividedBy(denominator);
            Num xBar = factory.numOf(start).plus(factory.numOf(count - 1).dividedBy(factory.numOf(2)));
            Num lineIntercept = sumY.dividedBy(n).minus(lineSlope.multipliedBy(xBar));
            Num result = type == SimpleLinearRegressionType.SLOPE ? lineSlope
                    : type == SimpleLinearRegressionType.INTERCEPT ? lineIntercept
                            : lineSlope.multipliedBy(factory.numOf(index)).plus(lineIntercept);
            return Num.isFinite(result) ? result : null;
        } catch (ArithmeticException e) {
            return null;
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + Math.max(1, barCount - 1);
    }

    /**
     * 计算回归线。
     *
     * @param startIndex K 线序列的起始索引（包括起始索引）
     * @param endIndex   K 线序列中的结束索引（包括在内）
     */
    private void calculateRegressionLine(int startIndex, int endIndex) {
        final var numFactory = getBarSeries().numFactory();
        Num zero = numFactory.zero();
        // 第一步：计算 xBar 和 yBar
        Num sumX = zero;
        Num sumY = zero;
        for (int i = startIndex; i <= endIndex; i++) {
            sumX = sumX.plus(numFactory.numOf(i));
            sumY = sumY.plus(indicator.getValue(i));
        }
        Num nbObservations = numFactory.numOf(endIndex - startIndex + 1);
        Num xBar = sumX.dividedBy(nbObservations);
        Num yBar = sumY.dividedBy(nbObservations);

        // 第二次迭代：计算斜率和截距
        Num xxBar = zero;
        Num xyBar = zero;
        for (int i = startIndex; i <= endIndex; i++) {
            Num dX = numFactory.numOf(i).minus(xBar);
            Num dY = indicator.getValue(i).minus(yBar);
            xxBar = xxBar.plus(dX.multipliedBy(dX));
            xyBar = xyBar.plus(dX.multipliedBy(dY));
        }

        slope = xyBar.dividedBy(xxBar);
        intercept = yBar.minus(slope.multipliedBy(xBar));
    }
}
