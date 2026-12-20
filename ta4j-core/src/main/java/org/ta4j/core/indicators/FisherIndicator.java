/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.LowestValueIndicator;
import org.ta4j.core.indicators.helpers.MedianPriceIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * - 费舍尔指标
 *
 * <p>
 * <b>API 说明：</b> 在最后的小数位上可能出现最小的偏差。 在计算过程中，该指标会将 {@link Num} 转换为 {@link Double
 * double}。
 * </p>
 *
 * @see <a href=
 *      "http://www.tradingsystemlab.com/files/The%20Fisher%20Transform.pdf">
 *      http://www.tradingsystemlab.com/files/The%20Fisher%20Transform.pdf</a>
 * @see <a href="https://www.investopedia.com/terms/f/fisher-transform.asp">
 *      https://www.investopedia.com/terms/f/fisher-transform.asp</a>
 */
public class FisherIndicator extends RecursiveCachedIndicator<Num> {

    private static final double ZERO_DOT_FIVE = 0.5;
    private static final double VALUE_MAX = 0.999;
    private static final double VALUE_MIN = -0.999;

    private final Indicator<Num> ref;
    private final int barCount;
    private final double alpha;
    private final double beta;
    private final double gamma;
    private final double delta;
    private final double densityFactor;
    private final boolean isPriceIndicator;
    private final transient Indicator<Num> intermediateValue;
    private final transient Num densityFactorNum;
    private final transient Num gammaNum;
    private final transient Num deltaNum;
    private final transient Num one;

    /**
     * 构造方法。
     *
     * @param series 序列
     */
    public FisherIndicator(BarSeries series) {
        this(new MedianPriceIndicator(series), 10);
    }

    /**
     * 构造方法（阿尔法 0.33，贝塔 0.67，伽马 0.5，德尔塔 0.5）。
     *
     * @param price    价格指标（通常表示为 {@link MedianPriceIndicator}）
     * @param barCount 时间周期（通常为 10）
     */
    public FisherIndicator(Indicator<Num> price, int barCount) {
        this(price, barCount, 0.33, 0.67, ZERO_DOT_FIVE, ZERO_DOT_FIVE, 1, true);
    }

    /**
     * 构造方法（伽马为 0.5，德尔塔为 0.5）
     *
     * @param price    价格指标（通常表示为 {@link MedianPriceIndicator}）
     * @param barCount 时间周期（通常为 10）
     * @param alpha    阿尔法值（通常为 0.33 或 0.5）
     * @param beta     贝塔值（通常为 0.67 或 0.5）
     */
    public FisherIndicator(Indicator<Num> price, int barCount, double alpha, double beta) {
        this(price, barCount, alpha, beta, ZERO_DOT_FIVE, ZERO_DOT_FIVE, 1, true);
    }

    /**
     * 构造方法。
     *
     * @param price    价格指标（通常表示为 {@link MedianPriceIndicator}）
     * @param barCount 时间周期（通常为 10）
     * @param alpha    阿尔法值（通常为 0.33 或 0.5）
     * @param beta     贝塔值（通常为 0.67 或 0.5）
     * @param gamma    伽马值（通常为 0.25 或 0.5）
     * @param delta    Delta（通常为 0.5）
     */
    public FisherIndicator(Indicator<Num> price, int barCount, double alpha, double beta, double gamma, double delta) {
        this(price, barCount, alpha, beta, gamma, delta, 1, true);
    }

    /**
     * 构造方法（阿尔法 0.33，贝塔 0.67，伽马 0.5，德尔塔 0.5）。
     *
     * @param ref              指标
     * @param barCount         时间周期（通常为 10）
     * @param isPriceIndicator 如果“ref”是一个价格指标，则设置为 true
     */
    public FisherIndicator(Indicator<Num> ref, int barCount, boolean isPriceIndicator) {
        this(ref, barCount, 0.33, 0.67, ZERO_DOT_FIVE, ZERO_DOT_FIVE, 1, isPriceIndicator);
    }

    /**
     * 构造方法（阿尔法 0.33，贝塔 0.67，伽马 0.5，德尔塔 0.5）。
     *
     * @param ref              指标
     * @param barCount         时间周期（通常为 10）
     * @param densityFactor    密度因子（通常为 1.0）
     * @param isPriceIndicator 如果“ref”是一个价格指标，则设置为 true
     */
    public FisherIndicator(Indicator<Num> ref, int barCount, double densityFactor, boolean isPriceIndicator) {
        this(ref, barCount, 0.33, 0.67, ZERO_DOT_FIVE, ZERO_DOT_FIVE, densityFactor, isPriceIndicator);
    }

    /**
     * 构造方法
     *
     * @param ref              指标
     * @param barCount         时间周期（通常为 10）
     * @param alpha            阿尔法值（通常为 0.33 或 0.5）
     * @param beta             贝塔值（通常为 0.67 或 0.5）
     * @param gamma            伽马值（通常为 0.25 或 0.5）
     * @param delta            Delta（通常为 0.5）
     * @param densityFactor    密度因子（通常为 1.0）
     * @param isPriceIndicator 如果“ref”是一个价格指标，则设置为 true
     */
    public FisherIndicator(Indicator<Num> ref, int barCount, final double alpha, final double beta, final double gamma,
            final double delta, double densityFactor, boolean isPriceIndicator) {
        super(ref);
        this.ref = ref;
        this.barCount = barCount;
        this.alpha = alpha;
        this.beta = beta;
        this.gamma = gamma;
        this.delta = delta;
        this.densityFactor = densityFactor;
        this.isPriceIndicator = isPriceIndicator;
        final var numFactory = getBarSeries().numFactory();
        this.gammaNum = numFactory.numOf(gamma);
        this.deltaNum = numFactory.numOf(delta);
        this.densityFactorNum = numFactory.numOf(densityFactor);
        this.one = numFactory.one();

        Num alphaNum = numFactory.numOf(alpha);
        Num betaNum = numFactory.numOf(beta);
        final Indicator<Num> periodHigh = new HighestValueIndicator(
                isPriceIndicator ? new HighPriceIndicator(ref.getBarSeries()) : ref, barCount);
        final Indicator<Num> periodLow = new LowestValueIndicator(
                isPriceIndicator ? new LowPriceIndicator(ref.getBarSeries()) : ref, barCount);

        this.intermediateValue = new RecursiveCachedIndicator<Num>(ref) {

            @Override
            protected Num calculate(int index) {
                if (index <= getBarSeries().getBeginIndex()) {
                    // 有界序列可以丢弃之前的递归值。
                    return numFactory.zero();
                }

                // 数值 = (alpha * 2 * ((ref - MinL) / (MaxH - MinL) - 0.5) + beta *
                // priorValue) / densityFactor
                Num currentRef = FisherIndicator.this.ref.getValue(index);
                Num minL = periodLow.getValue(index);
                Num maxH = periodHigh.getValue(index);
                Num term1 = currentRef.minus(minL).dividedBy(maxH.minus(minL)).minus(numFactory.numOf(ZERO_DOT_FIVE));
                Num term2 = alphaNum.multipliedBy(numFactory.numOf(2)).multipliedBy(term1);
                Num previous = getValue(index - 1);
                Num priorValue = previous.isNaN() ? numFactory.zero() : previous;
                Num term3 = term2.plus(betaNum.multipliedBy(priorValue));
                return term3.dividedBy(FisherIndicator.this.densityFactorNum);
            }

            @Override
            public int getCountOfUnstableBars() {
                return Math.max(periodHigh.getCountOfUnstableBars(), periodLow.getCountOfUnstableBars());
            }

        };
    }

    @Override
    protected Num calculate(int index) {
        final var numFactory = getBarSeries().numFactory();
        if (index <= getBarSeries().getBeginIndex()) {
            // 有界序列可以丢弃之前的递归值。
            return numFactory.zero();
        }

        Num value = intermediateValue.getValue(index);
        if (!Num.isFinite(value)) {
            return NaN.NaN;
        }

        if (value.isGreaterThan(numFactory.numOf(VALUE_MAX))) {
            value = numFactory.numOf(VALUE_MAX);
        } else if (value.isLessThan(numFactory.numOf(VALUE_MIN))) {
            value = numFactory.numOf(VALUE_MIN);
        }

        // Fisher = 伽马 * 对数((1 + 价值) / (1 - 价值)) + 德尔塔 * priorFisher
        Num term1 = numFactory.numOf((Math.log(one.plus(value).dividedBy(one.minus(value)).doubleValue())));
        Num previous = getValue(index - 1);
        Num term2 = previous.isNaN() ? numFactory.zero() : previous;
        return gammaNum.multipliedBy(term1).plus(deltaNum.multipliedBy(term2));
    }

    @Override
    public int getCountOfUnstableBars() {
        return intermediateValue.getCountOfUnstableBars();
    }

}
