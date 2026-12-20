/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static org.ta4j.core.num.NaN.NaN;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.elliott.ElliottRatio.RatioType;
import org.ta4j.core.num.Num;

/**
 * 计算连续艾略特波浪之间的斐波那契式比率。
 *
 * <p>
 * 该指标将最新的波动分类为回调或延伸：
 * <ul>
 * <li><b>回抽比例</b>：最新波动的幅度除以最近一次反向波动的幅度。</li>
 * <li><b>扩展值</b>：最新波动的振幅除以最近一次相同方向的前一波波动的振幅，但仅当最新波动在该方向上创下新的极端值时（即更高的高点/更低的最低点）进行计算。</li>
 * </ul>
 *
 * <p>
 * 在需要轻量级、每根 K 线对应的斐波那契比率信号以用于验证、一致性检查或图表注释时，可以使用此指标。对于多场景的比率评分，请使用
 * {@link ElliottScenarioGenerator} 或 {@link ElliottFibonacciValidator}。
 *
 * @since 0.22.0
 */
public class ElliottRatioIndicator extends CachedIndicator<ElliottRatio> {

    private final ElliottSwingIndicator swingIndicator;

    /**
     * 基于提供的波动检测器，创建一个比率指标。
     *
     * @param swingIndicator 交替波动的来源
     * @since 0.22.0
     */
    public ElliottRatioIndicator(final ElliottSwingIndicator swingIndicator) {
        this(validatedConfig(swingIndicator));
    }

    private ElliottRatioIndicator(final Config config) {
        super(config.swingIndicator());
        this.swingIndicator = config.swingIndicator();
    }

    private static Config validatedConfig(final ElliottSwingIndicator swingIndicator) {
        final ElliottSwingIndicator ownedSwingIndicator = Objects.requireNonNull(swingIndicator, "swingIndicator")
                .copy();
        return new Config(requireSeries(ownedSwingIndicator), ownedSwingIndicator);
    }

    private static BarSeries requireSeries(final ElliottSwingIndicator swingIndicator) {
        final BarSeries series = Objects.requireNonNull(swingIndicator, "swingIndicator").getBarSeries();
        if (series == null) {
            throw new IllegalArgumentException("Swing indicator must expose a backing series");
        }
        return series;
    }

    @Override
    protected ElliottRatio calculate(final int index) {
        final List<ElliottSwing> swings = swingIndicator.getValue(index);
        if (swings.size() < 2) {
            return new ElliottRatio(NaN, RatioType.NONE);
        }

        final ElliottSwing latest = swings.get(swings.size() - 1);
        final Num latestAmplitude = latest.amplitude();
        if (!Num.isValid(latestAmplitude)) {
            return new ElliottRatio(NaN, RatioType.NONE);
        }

        final int searchStart = swings.size() - 2;
        final int sameDirectionIndex = findMostRecentSwingIndex(swings, latest.isRising(), searchStart);
        final int oppositeDirectionIndex = findMostRecentSwingIndex(swings, !latest.isRising(), searchStart);

        if (sameDirectionIndex >= 0) {
            final ElliottSwing reference = swings.get(sameDirectionIndex);
            if (isExtensionExtreme(latest, reference)) {
                final ElliottRatio extension = ratio(latestAmplitude, reference, RatioType.EXTENSION);
                if (extension.type() != RatioType.NONE) {
                    return extension;
                }
            }
        }

        if (oppositeDirectionIndex >= 0) {
            final ElliottSwing reference = swings.get(oppositeDirectionIndex);
            return ratio(latestAmplitude, reference, RatioType.RETRACEMENT);
        }

        return new ElliottRatio(NaN, RatioType.NONE);
    }

    @Override
    public int getCountOfUnstableBars() {
        return swingIndicator.getCountOfUnstableBars();
    }

    private ElliottRatio ratio(final Num numerator, final ElliottSwing denominatorSwing, final RatioType type) {
        if (denominatorSwing == null) {
            return new ElliottRatio(NaN, RatioType.NONE);
        }
        if (!Num.isValid(numerator)) {
            return new ElliottRatio(NaN, RatioType.NONE);
        }
        final Num denominator = denominatorSwing.amplitude();
        if (!Num.isValid(denominator) || denominator.isZero()) {
            return new ElliottRatio(NaN, RatioType.NONE);
        }
        return new ElliottRatio(numerator.dividedBy(denominator), type);
    }

    private int findMostRecentSwingIndex(final List<ElliottSwing> swings, final boolean rising, final int startIndex) {
        for (int i = startIndex; i >= 0; i--) {
            final ElliottSwing swing = swings.get(i);
            if (swing != null && swing.isRising() == rising) {
                return i;
            }
        }
        return -1;
    }

    private boolean isExtensionExtreme(final ElliottSwing latest, final ElliottSwing reference) {
        if (latest == null || reference == null) {
            return false;
        }
        if (latest.isRising() != reference.isRising()) {
            return false;
        }
        final Num latestPrice = latest.toPrice();
        final Num referencePrice = reference.toPrice();
        if (!Num.isValid(latestPrice) || !Num.isValid(referencePrice)) {
            return false;
        }
        return latest.isRising() ? latestPrice.isGreaterThan(referencePrice) : latestPrice.isLessThan(referencePrice);
    }

    /**
     * @return 用于比率计算的底层波段指标
     * @since 0.22.0
     */
    public ElliottSwingIndicator getSwingIndicator() {
        return swingIndicator.copy();
    }

    ElliottRatioIndicator copy() {
        return new ElliottRatioIndicator(new Config(getBarSeries(), swingIndicator.copy()));
    }

    /**
     * 一个便捷的工具，用于检查最新的比率是否处于目标水平所设定的容忍区间之内。
     *
     * @param index     当前 K 线索引
     * @param target    目标斐波那契水平
     * @param tolerance 该水平线周围的对称绝对容忍度
     * @return 当绝对比率差异小于或等于 {@code tolerance} 时，使用 {@code true}。
     * @since 0.22.0
     */
    public boolean isNearLevel(final int index, final Num target, final Num tolerance) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(tolerance, "tolerance");
        final ElliottRatio ratio = getValue(index);
        if (ratio.type() == RatioType.NONE) {
            return false;
        }
        final Num value = ratio.value();
        if (!Num.isValid(value)) {
            return false;
        }
        final Num delta = value.minus(target).abs();
        return !delta.isGreaterThan(tolerance);
    }

    private record Config(BarSeries series, ElliottSwingIndicator swingIndicator) {
    }
}
