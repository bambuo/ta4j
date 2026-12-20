/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.indicators.statistics.StandardDeviationIndicator;
import org.ta4j.core.indicators.statistics.ZScoreIndicator;
import org.ta4j.core.num.Num;

/**
 * 滚动Z 值用于衡量一个指标与参考信号的拉伸程度。
 *
 * <p>
 * 该指标计算源指标与参考指标之间的偏差，然后通过偏差序列的滚动标准差对该偏差进行归一化处理。正值表示源指标高于参考指标，负值表示源指标低于参考指标，而接近零的值表示几乎没有偏差。
 * </p>
 *
 * <p>
 * 默认的便捷构造方法使用收盘价和简单移动平均线，但调用者可以提供任何源/参考对，例如 VWAP、锚定 VWAP 或带区间的中点。
 * </p>
 *
 * @since 0.22.7
 */
public class StretchZScoreIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> sourceIndicator;
    private final Indicator<Num> referenceIndicator;
    private final transient Indicator<Num> deviationIndicator;
    private final transient StandardDeviationIndicator standardDeviationIndicator;
    private final transient ZScoreIndicator zScoreIndicator;
    private final int barCount;

    /**
     * 创建一个与滚动 SMA 参考值相对的收盘价延伸指标。
     *
     * @param series   K 线序列
     * @param barCount 用于拉伸计算的滚动窗口。
     * @since 0.22.7
     */
    public StretchZScoreIndicator(BarSeries series, int barCount) {
        this(validatedConfig(series, barCount));
    }

    /**
     * 创建一个与滚动 SMA 参考值相对的拉伸指标，该参考值由提供的源指标构建而成。
     *
     * @param sourceIndicator 源指标用于标准化
     * @param barCount        用于拉伸计算的滚动窗口。
     * @since 0.22.7
     */
    public StretchZScoreIndicator(Indicator<Num> sourceIndicator, int barCount) {
        this(validatedConfig(sourceIndicator, barCount));
    }

    /**
     * 为自定义源/参考对创建一个拉伸指标。
     *
     * @param sourceIndicator    应测量其波动幅度的指标
     * @param referenceIndicator 作为参考水平的指标
     * @param barCount           用于拉伸计算的滚动窗口。
     * @since 0.22.7
     */
    public StretchZScoreIndicator(Indicator<Num> sourceIndicator, Indicator<Num> referenceIndicator, int barCount) {
        this(validatedConfig(sourceIndicator, referenceIndicator, barCount));
    }

    private StretchZScoreIndicator(Config config) {
        super(config.zScoreIndicator());
        this.sourceIndicator = config.sourceIndicator();
        this.referenceIndicator = config.referenceIndicator();
        this.barCount = config.barCount();
        this.deviationIndicator = config.deviationIndicator();
        this.standardDeviationIndicator = config.standardDeviationIndicator();
        this.zScoreIndicator = config.zScoreIndicator();
    }

    private static Config validatedConfig(BarSeries series, int barCount) {
        return validatedConfig(new ClosePriceIndicator(series), barCount);
    }

    private static Config validatedConfig(Indicator<Num> sourceIndicator, int barCount) {
        Indicator<Num> validatedSourceIndicator = Objects.requireNonNull(sourceIndicator, "sourceIndicator");
        return validatedConfig(validatedSourceIndicator, new SMAIndicator(validatedSourceIndicator, barCount),
                barCount);
    }

    private static Config validatedConfig(Indicator<Num> sourceIndicator, Indicator<Num> referenceIndicator,
            int barCount) {
        BarSeries series = IndicatorUtils.requireSameSeries(sourceIndicator, referenceIndicator);
        if (barCount < 1) {
            throw new IllegalArgumentException("barCount must be greater than zero");
        }
        Indicator<Num> validatedSourceIndicator = Objects.requireNonNull(sourceIndicator, "sourceIndicator");
        Indicator<Num> validatedReferenceIndicator = Objects.requireNonNull(referenceIndicator, "referenceIndicator");
        Indicator<Num> deviationIndicator = NumericIndicator.of(validatedSourceIndicator)
                .minus(validatedReferenceIndicator);
        StandardDeviationIndicator standardDeviationIndicator = new StandardDeviationIndicator(deviationIndicator,
                barCount);
        ZScoreIndicator zScoreIndicator = new ZScoreIndicator(deviationIndicator, standardDeviationIndicator);
        return new Config(series, validatedSourceIndicator, validatedReferenceIndicator, deviationIndicator,
                standardDeviationIndicator, zScoreIndicator, barCount);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.7
     */
    @Override
    protected Num calculate(int index) {
        return zScoreIndicator.getValue(index);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.7
     */
    @Override
    public int getCountOfUnstableBars() {
        return zScoreIndicator.getCountOfUnstableBars();
    }

    /**
     * @return 源指标已归一化
     * @since 0.22.7
     */
    public Indicator<Num> getSourceIndicator() {
        return sourceIndicator;
    }

    /**
     * @return 用作拉伸锚点的参考指标。
     * @since 0.22.7
     */
    public Indicator<Num> getReferenceIndicator() {
        return referenceIndicator;
    }

    /**
     * @return 偏差指标（{@code source - reference}）
     * @since 0.22.7
     */
    public Indicator<Num> getDeviationIndicator() {
        return deviationIndicator;
    }

    /**
     * @return 偏差序列的滚动标准差
     * @since 0.22.7
     */
    public StandardDeviationIndicator getStandardDeviationIndicator() {
        Indicator<Num> deviation = NumericIndicator.of(sourceIndicator).minus(referenceIndicator);
        return new StandardDeviationIndicator(deviation, barCount);
    }

    /**
     * @return 用于拉伸计算的滚动 K 线计数
     * @since 0.22.7
     */
    public int getBarCount() {
        return barCount;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.7
     */
    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

    private record Config(BarSeries series, Indicator<Num> sourceIndicator, Indicator<Num> referenceIndicator,
            Indicator<Num> deviationIndicator, StandardDeviationIndicator standardDeviationIndicator,
            ZScoreIndicator zScoreIndicator, int barCount) {
    }
}
