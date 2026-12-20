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
import org.ta4j.core.indicators.statistics.SimpleLinearRegressionIndicator;
import org.ta4j.core.indicators.statistics.SimpleLinearRegressionIndicator.SimpleLinearRegressionType;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 趋势减缓：对数价格滚动回归斜率的坡度，其符号使得趋势失去陡峭性时结果为正。
 *
 * <pre>
 * slope[i]        = 在 K 线区间 i - n + 1 .. i 内对 ln(price) 做普通最小二乘回归得到的斜率
 * acceleration[i] = 在 K 线区间 i - n + 1 .. i 内对 slope 做普通最小二乘回归得到的斜率
 * value[i]        = -sign(slope[i]) * acceleration[i]
 * </pre>
 *
 * <p>
 * 正值表示当前趋势，无论是上涨还是下跌，都趋于平缓；负值则表示趋势正在加剧。 对数价格使得不同资产及其价格水平之间的价值具有可比性（单位：每根 K
 * 线对应的对数收益率）。 默认窗口为 20 根 K 线在预热期，数值为 {@code NaN}（{@code 2 * (n - 1)} 根 K
 * 线），且价格处于平坦的斜坡上，同时价格为负值。 每根 K 线的顺序读取成本为O(1)，其中
 * {@link SimpleLinearRegressionIndicator} 可以使用其滚动路径（典型的窗口和精度）；否则，每根 K
 * 线的读取成本为O(n)。
 *
 * @since 0.30.2
 */
@SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Fail-fast parameter validation is a documented constructor contract; subclassing remains supported.")
public class TrendDecelerationIndicator extends CachedIndicator<Num> {

    /** 默认回归窗口 */
    public static final int DEFAULT_BAR_COUNT = 20;

    private final Indicator<Num> priceIndicator;
    private final int barCount;
    private final transient SimpleLinearRegressionIndicator slope;
    private final transient SimpleLinearRegressionIndicator acceleration;

    /**
     * 在 20 根 K 线窗口内，创建关闭价格的趋势减缓现象。
     *
     * @param series K 线序列
     * @since 0.30.2
     */
    public TrendDecelerationIndicator(BarSeries series) {
        this(new ClosePriceIndicator(series), DEFAULT_BAR_COUNT);
    }

    /**
     * 创建价格指标的趋势减缓功能。
     *
     * @param priceIndicator 正向价格来源
     * @param barCount       两个斜率的回归窗口（至少 2）
     * @since 0.30.2
     */
    public TrendDecelerationIndicator(Indicator<Num> priceIndicator, int barCount) {
        super(Objects.requireNonNull(priceIndicator, "priceIndicator must not be null"));
        if (barCount < 2) {
            throw new IllegalArgumentException("barCount must be >= 2");
        }
        this.priceIndicator = priceIndicator;
        this.barCount = barCount;
        this.slope = new SimpleLinearRegressionIndicator(new LogPrice(priceIndicator), barCount,
                SimpleLinearRegressionType.SLOPE);
        this.acceleration = new SimpleLinearRegressionIndicator(slope, barCount, SimpleLinearRegressionType.SLOPE);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num currentSlope = slope.getValue(index);
        Num currentAcceleration = acceleration.getValue(index);
        if (!Num.isFinite(currentSlope) || !Num.isFinite(currentAcceleration) || currentSlope.isZero()) {
            return NaN.NaN;
        }
        return currentSlope.isPositive() ? currentAcceleration.negate() : currentAcceleration;
    }

    /**
     * 返回对数价格与索引的回归斜率
     *
     * @param index K 线索引
     * @return 每根 K 线中的对数收益率斜率，或在预热期间为 {@code NaN}
     * @since 0.30.2
     */
    public Num slope(int index) {
        if (index < getBarSeries().getBeginIndex() + slope.getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        return slope.getValue(index);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.30.2
     */
    @Override
    public int getCountOfUnstableBars() {
        return acceleration.getCountOfUnstableBars();
    }

    /**
     * @return 价格来源
     * @since 0.30.2
     */
    public Indicator<Num> getPriceIndicator() {
        return priceIndicator;
    }

    /**
     * @return 回归窗口。
     * @since 0.30.2
     */
    public int getBarCount() {
        return barCount;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

    /** 正价格的自然对数；否则为 {@code NaN} */
    private static final class LogPrice extends CachedIndicator<Num> {

        private final Indicator<Num> price;

        private LogPrice(Indicator<Num> price) {
            super(price);
            this.price = price;
        }

        @Override
        protected Num calculate(int index) {
            Num value = price.getValue(index);
            if (!Num.isFinite(value) || !value.isPositive()) {
                return NaN.NaN;
            }
            Num logValue = value.log();
            return Num.isFinite(logValue) ? logValue : NaN.NaN;
        }

        @Override
        public int getCountOfUnstableBars() {
            return price.getCountOfUnstableBars();
        }
    }
}
