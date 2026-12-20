/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import static org.ta4j.core.num.NaN.NaN;

/**
 * Savitzky-Golay 移动平均线（SGMA）指标
 *
 * <p>
 * 该函数使用最高为 {@code polynomialOrder} 的多项式，对从请求索引开始到末尾的 {@code barCount}
 * 数值进行拟合，并返回该索引处拟合后的数值。由于只读取当前及之前的数据，因此结果不会依赖于之后的数据。最高为 {@code polynomialOrder}
 * 的多项式可以精确再现；0 阶多项式即为简单移动平均法。
 *
 * <p>
 * 在预热期间返回 {@code NaN}，当窗口在第一个保留的 K 线之前到达时，以及当窗口中的任何值为 {@code NaN} 或无限大时。 系数在
 * {@code double} 精度时一次性计算。
 */
public class SGMAIndicator extends CachedIndicator<Num> {

    /**
     * 最大的可接受窗口；系数分配分配 {@code barCount * (polynomialOrder + 1)} 值。
     */
    static final int MAX_BAR_COUNT = 10_001;
    /** 最大接受的多项式阶数。 */
    static final int MAX_POLYNOMIAL_ORDER = 32;

    private final int barCount;
    private final Indicator<Num> indicator;
    private final Num polynomialOrder;
    private final transient List<Num> coefficients;

    /**
     * 构造方法。
     *
     * @param indicator       指标
     * @param barCount        后延窗口长度，奇数，且最多为 10,001
     * @param polynomialOrder 拟合多项式的度数，小于 {@code barCount} 且最多为 32
     * @throws IllegalArgumentException 如果某个参数超出范围
     */
    public SGMAIndicator(Indicator<Num> indicator, int barCount, int polynomialOrder) {
        this(validatedConfig(indicator, barCount, polynomialOrder));
    }

    private SGMAIndicator(Config config) {
        // 注册源指标（不仅仅是其系列），使其重新基线策略在窗口起点前移后能够参与缓存失效处理。
        super(config.indicator());
        this.barCount = config.barCount();
        this.indicator = config.indicator();
        this.polynomialOrder = config.polynomialOrder();
        this.coefficients = config.coefficients();
    }

    private static Config validatedConfig(Indicator<Num> indicator, int barCount, int polynomialOrder) {
        Indicator<Num> validatedIndicator = Objects.requireNonNull(indicator, "indicator must not be null");
        Objects.requireNonNull(validatedIndicator.getBarSeries(), "indicator must reference a bar series");
        if (barCount % 2 == 0) {
            throw new IllegalArgumentException("Window size must be odd.");
        }
        if (polynomialOrder >= barCount) {
            throw new IllegalArgumentException("Polynomial order must be less than window size.");
        }
        if (barCount < 1 || barCount > MAX_BAR_COUNT) {
            throw new IllegalArgumentException("Window size must be in [1, " + MAX_BAR_COUNT + "].");
        }
        if (polynomialOrder < 0 || polynomialOrder > MAX_POLYNOMIAL_ORDER) {
            throw new IllegalArgumentException("Polynomial order must be in [0, " + MAX_POLYNOMIAL_ORDER + "].");
        }

        NumFactory numFactory = validatedIndicator.getBarSeries().numFactory();
        List<Num> coefficients = new ArrayList<>(barCount);
        for (double weight : endpointWeights(barCount, polynomialOrder)) {
            coefficients.add(numFactory.numOf(weight));
        }
        return new Config(validatedIndicator, barCount, numFactory.numOf(polynomialOrder), List.copyOf(coefficients));
    }

    @Override
    protected Num calculate(int index) {
        BarSeries series = getBarSeries();
        for (int attempt = 0;; attempt++) {
            if (seriesChangeRetriesExhausted(attempt)) {
                return NaN;
            }
            int beginIndex = series.getBeginIndex();
            int endpoint = Math.max(index, beginIndex);
            int firstIndex = endpoint - barCount + 1;
            if (beginIndex < 0 || endpoint < getCountOfUnstableBars() || firstIndex < beginIndex
                    || endpoint > series.getEndIndex()) {
                return NaN;
            }
            Num result = weightedWindowSum(firstIndex);
            if (series.getBeginIndex() == beginIndex) {
                return result;
            }
        }
    }

    private Num weightedWindowSum(int firstIndex) {
        Num result = getBarSeries().numFactory().zero();
        for (int offset = 0; offset < barCount; offset++) {
            Num value = indicator.getValue(firstIndex + offset);
            if (!Num.isFinite(value)) {
                return NaN;
            }
            try {
                result = result.plus(value.multipliedBy(coefficients.get(offset)));
            } catch (ArithmeticException unrepresentable) {
                return NaN;
            }
        }
        return Num.isFinite(result) ? result : NaN;
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + barCount - 1;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount + " polynomialOrder: " + polynomialOrder;
    }

    // 权重为Q R^-T b，适用于 Legendre 设计的薄 Householder QR。
    // [-1, 1]，其中b（每个基多项式在 1 处为全一）即为所有一。
    private static double[] endpointWeights(int barCount, int polynomialOrder) {
        int columns = polynomialOrder + 1;
        if (columns == barCount) {
            double[] interpolation = new double[barCount];
            interpolation[barCount - 1] = 1.0;
            return interpolation;
        }
        double[][] design = new double[columns][barCount];
        for (int row = 0; row < barCount; row++) {
            double t = barCount == 1 ? 1.0 : (2.0 * row - (barCount - 1)) / (barCount - 1);
            design[0][row] = 1.0;
            if (columns > 1) {
                design[1][row] = t;
            }
            for (int degree = 1; degree + 1 < columns; degree++) {
                design[degree + 1][row] = ((2 * degree + 1) * t * design[degree][row]
                        - degree * design[degree - 1][row]) / (degree + 1);
            }
        }

        double[] diagonal = new double[columns];
        for (int column = 0; column < columns; column++) {
            double[] reflector = design[column];
            double norm = 0;
            for (int row = column; row < barCount; row++) {
                norm = Math.hypot(norm, reflector[row]);
            }
            if (norm == 0) {
                throw new IllegalStateException("Savitzky-Golay design matrix is rank deficient");
            }
            diagonal[column] = reflector[column] > 0 ? -norm : norm;
            reflector[column] -= diagonal[column];
            for (int next = column + 1; next < columns; next++) {
                reflect(reflector, column, design[next]);
            }
        }

        double[] weights = new double[barCount];
        for (int column = 0; column < columns; column++) {
            double sum = 1.0;
            for (int previous = 0; previous < column; previous++) {
                sum -= design[column][previous] * weights[previous];
            }
            weights[column] = sum / diagonal[column];
        }
        for (int column = columns - 1; column >= 0; column--) {
            reflect(design[column], column, weights);
        }
        return weights;
    }

    private static void reflect(double[] reflector, int start, double[] target) {
        double reflectorNorm = 0;
        double projection = 0;
        for (int row = start; row < reflector.length; row++) {
            reflectorNorm += reflector[row] * reflector[row];
            projection += reflector[row] * target[row];
        }
        double scale = 2 * projection / reflectorNorm;
        for (int row = start; row < reflector.length; row++) {
            target[row] -= scale * reflector[row];
        }
    }

    private record Config(Indicator<Num> indicator, int barCount, Num polynomialOrder, List<Num> coefficients) {
    }
}
