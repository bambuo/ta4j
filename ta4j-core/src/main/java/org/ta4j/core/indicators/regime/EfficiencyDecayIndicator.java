/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.regime;

import java.util.Objects;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.DifferenceIndicator;
import org.ta4j.core.indicators.helpers.RunningTotalIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 效率衰减：自当前趋势开始以来，Kaufman 效率比率从峰值下降了多少。
 *
 * <pre>
 * ER[i]    = |price[i] - price[i - n]| / sum(|price[k] - price[k - 1]|, k = i - n + 1 .. i)
 * dir[i]   = sign(price[i] - price[i - n])
 * peak[i]  = max(ER[j .. i]), 其中 j 是当前连续同向且 dir 非零的第一根 K 线索引
 * value[i] = 1 - ER[i] / peak[i]
 * </pre>
 *
 * <p>
 * 该值等于 {@code 0}，而趋势则像开始以来一样保持高效，当趋势转变为噪声时，该值接近 {@code 1}。 当 {@code n}-K
 * 线的方向发生翻转时，趋势会重新开始。 默认窗口为 20 根 K 线在预热期（{@code n} 根 K 线），无方向变化的 K
 * 线（无净变化或无移动）以及未定义的价位上，数值为 {@code NaN}；此类 K 线出现后，峰值会重新开始计算。 每根 K
 * 线在连续读取时成本为O(1)。
 *
 * <p>
 * 运行峰值取决于趋势开始以来的每一根 K 线，因此在一个有界序列中，它携带的状态是从已移除的 K 线中计算得出的。
 *
 * @see <a href=
 *      "https://school.stockcharts.com/doku.php?id=technical_indicators:kaufman_s_adaptive_moving_average">
 *      考夫曼效率比</a>
 * @since 0.30.2
 */
@SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Fail-fast parameter validation is a documented constructor contract; subclassing remains supported.")
public class EfficiencyDecayIndicator extends CachedIndicator<Num> {

    /** 默认效率比率窗口 */
    public static final int DEFAULT_BAR_COUNT = 20;

    private final Indicator<Num> priceIndicator;
    private final int barCount;
    private final transient EfficiencyRatio efficiencyRatio;
    private final transient PeakEfficiency peakEfficiency;

    /**
     * 在 20 根 K 线窗口内，计算收盘价之间的效率衰减。
     *
     * @param series K 线序列
     * @since 0.30.2
     */
    public EfficiencyDecayIndicator(BarSeries series) {
        this(new ClosePriceIndicator(series), DEFAULT_BAR_COUNT);
    }

    /**
     * 创建价格指标的效率衰减值。
     *
     * @param priceIndicator 价格来源
     * @param barCount       效率比率窗口（至少 1）。
     * @since 0.30.2
     */
    public EfficiencyDecayIndicator(Indicator<Num> priceIndicator, int barCount) {
        super(Objects.requireNonNull(priceIndicator, "priceIndicator must not be null"));
        if (barCount < 1) {
            throw new IllegalArgumentException("barCount must be >= 1");
        }
        this.priceIndicator = priceIndicator;
        this.barCount = barCount;
        this.efficiencyRatio = new EfficiencyRatio(priceIndicator, barCount);
        this.peakEfficiency = new PeakEfficiency(efficiencyRatio);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num ratio = efficiencyRatio.getValue(index);
        Num peak = peakEfficiency.getValue(index).abs();
        if (!Num.isFinite(ratio) || !Num.isFinite(peak) || !peak.isPositive()) {
            return NaN.NaN;
        }
        return getBarSeries().numFactory().one().minus(ratio.dividedBy(peak));
    }

    /**
     * 返回 Kaufman 效率比率，以索引表示
     *
     * @param index K 线索引
     * @return 效率比率在 {@code [0, 1]} 中，或当未定义时采用 {@code NaN}
     * @since 0.30.2
     */
    public Num efficiencyRatio(int index) {
        return efficiencyRatio.getValue(index);
    }

    /**
     * 返回自当前趋势开始以来的最高效率比率。
     *
     * @param index K 线索引
     * @return 峰值效率比率，或 {@code NaN}（在未定义时）
     * @since 0.30.2
     */
    public Num peakEfficiencyRatio(int index) {
        return peakEfficiency.getValue(index).abs();
    }

    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.30.2
     */
    @Override
    public int getCountOfUnstableBars() {
        return efficiencyRatio.getCountOfUnstableBars();
    }

    /**
     * @return 价格来源
     * @since 0.30.2
     */
    public Indicator<Num> getPriceIndicator() {
        return priceIndicator;
    }

    /**
     * @return 效率比率窗口
     * @since 0.30.2
     */
    public int getBarCount() {
        return barCount;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

    /**
     * 签署的 Kaufman 效率比率：正值表示净上涨，负值表示净下跌，因此峰值追踪器能够在不进行第二次读取的情况下检测到方向反转。
     */
    private static final class EfficiencyRatio extends CachedIndicator<Num> {

        private final Indicator<Num> price;
        private final int barCount;
        private final RunningTotalIndicator pathLength;

        private EfficiencyRatio(Indicator<Num> price, int barCount) {
            super(price);
            this.price = price;
            this.barCount = barCount;
            this.pathLength = new RunningTotalIndicator(NumericIndicator.of(new DifferenceIndicator(price)).abs(),
                    barCount);
        }

        @Override
        protected Num calculate(int index) {
            return signedRatio(index).abs();
        }

        private Num signedRatio(int index) {
            if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
                return NaN.NaN;
            }
            Num current = price.getValue(index);
            Num previous = price.getValue(index - barCount);
            Num path = pathLength.getValue(index);
            if (!Num.isFinite(current) || !Num.isFinite(previous) || !Num.isFinite(path) || !path.isPositive()) {
                return NaN.NaN;
            }
            Num ratio = current.minus(previous).dividedBy(path);
            return Num.isFinite(ratio) ? ratio : NaN.NaN;
        }

        @Override
        public int getCountOfUnstableBars() {
            return price.getCountOfUnstableBars() + barCount;
        }
    }

    /**
     * 当前趋势运行期间，效率比率的峰值与趋势方向一致，因此重复出现的峰值代表了趋势的方向，而不是重新读取一个可能已经不再适用的、较早的、无法再计算的比率。
     */
    private static final class PeakEfficiency extends RecursiveCachedIndicator<Num> {

        private final EfficiencyRatio efficiencyRatio;

        private PeakEfficiency(EfficiencyRatio efficiencyRatio) {
            super(efficiencyRatio);
            this.efficiencyRatio = efficiencyRatio;
        }

        @Override
        protected Num calculate(int index) {
            Num signed = efficiencyRatio.signedRatio(index);
            if (!Num.isFinite(signed) || signed.isZero()) {
                return NaN.NaN;
            }
            int previousIndex = index - 1;
            if (previousIndex < getBarSeries().getBeginIndex()) {
                return signed;
            }
            Num previousPeak = getValue(previousIndex);
            if (!Num.isFinite(previousPeak) || previousPeak.isPositive() != signed.isPositive()) {
                return signed;
            }
            return signed.isPositive() ? previousPeak.max(signed) : previousPeak.min(signed);
        }

        @Override
        public int getCountOfUnstableBars() {
            return efficiencyRatio.getCountOfUnstableBars();
        }
    }
}
