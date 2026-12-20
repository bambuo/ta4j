/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static java.util.Objects.requireNonNull;
import static org.ta4j.core.num.NaN.NaN;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.elliott.ElliottRatio.RatioType;
import org.ta4j.core.num.Num;

/**
 * 将斐波那契比率和通道对齐检查结果汇总到适合交易规则的汇合评分中。
 *
 * <p>
 * 当当前价格接近多个斐波那契回调/延伸水平，并且与预测的艾略特通道一致时，得分会增加。 使用此指标来过滤那些多个艾略特关系一致的条目，通常结合
 * {@link ElliottRatioIndicator} 和 {@link ElliottChannelIndicator} 一起使用。
 *
 * @since 0.22.0
 */
public class ElliottConfluenceIndicator extends CachedIndicator<Num> {

    private static final double[] DEFAULT_RETRACEMENT_LEVELS = { 0.236, 0.382, 0.5, 0.618, 0.786, 1.0 };
    private static final double[] DEFAULT_EXTENSION_LEVELS = { 1.272, 1.414, 1.618, 2.0 };

    private final Indicator<Num> priceIndicator;
    private final ElliottRatioIndicator ratioIndicator;
    private final ElliottChannelIndicator channelIndicator;
    private final List<Num> retracementLevels;
    private final List<Num> extensionLevels;
    private final Num ratioTolerance;
    private final Num channelTolerance;
    private final Num minimumScore;

    /**
     * 构建一个具有默认斐波那契级别的指标，绝对容差为 0.05，最小得分至少为 2。
     *
     * @param priceIndicator   价格参考（通常为收盘价）
     * @param ratioIndicator   比率检测器
     * @param channelIndicator 通道检测器
     * @since 0.22.0
     */
    public ElliottConfluenceIndicator(final Indicator<Num> priceIndicator, final ElliottRatioIndicator ratioIndicator,
            final ElliottChannelIndicator channelIndicator) {
        this(defaultConfig(priceIndicator, ratioIndicator, channelIndicator));
    }

    /**
     * 使用自定义比例、公差和最小得分来构建指标。
     *
     * @param priceIndicator    价格参考（通常为收盘价）
     * @param ratioIndicator    比率检测器
     * @param channelIndicator  通道检测器
     * @param retracementLevels 需要检查的反弹目标
     * @param extensionLevels   需要检查的扩展目标
     * @param ratioTolerance    比例目标周围的绝对容忍度
     * @param channelTolerance  应用于通道包容的绝对容忍度。
     * @param minimumScore      被视为匹配的最小融合得分
     * @since 0.22.0
     */
    public ElliottConfluenceIndicator(final Indicator<Num> priceIndicator, final ElliottRatioIndicator ratioIndicator,
            final ElliottChannelIndicator channelIndicator, final Collection<Num> retracementLevels,
            final Collection<Num> extensionLevels, final Num ratioTolerance, final Num channelTolerance,
            final Num minimumScore) {
        this(validatedConfig(priceIndicator, ratioIndicator, channelIndicator, retracementLevels, extensionLevels,
                ratioTolerance, channelTolerance, minimumScore));
    }

    private ElliottConfluenceIndicator(final Config config) {
        super(config.priceIndicator(), config.ratioIndicator(), config.channelIndicator());
        this.priceIndicator = config.priceIndicator();
        this.ratioIndicator = config.ratioIndicator();
        this.channelIndicator = config.channelIndicator();
        this.retracementLevels = config.retracementLevels();
        this.extensionLevels = config.extensionLevels();
        this.ratioTolerance = config.ratioTolerance();
        this.channelTolerance = config.channelTolerance();
        this.minimumScore = config.minimumScore();
    }

    private static Config defaultConfig(final Indicator<Num> priceIndicator, final ElliottRatioIndicator ratioIndicator,
            final ElliottChannelIndicator channelIndicator) {
        final BarSeries series = requireSeries(priceIndicator);
        return validatedConfig(priceIndicator, ratioIndicator, channelIndicator,
                toList(priceIndicator, DEFAULT_RETRACEMENT_LEVELS), toList(priceIndicator, DEFAULT_EXTENSION_LEVELS),
                series.numFactory().numOf(0.05), series.numFactory().numOf(0.5), series.numFactory().numOf(2));
    }

    private static Config validatedConfig(final Indicator<Num> priceIndicator,
            final ElliottRatioIndicator ratioIndicator, final ElliottChannelIndicator channelIndicator,
            final Collection<Num> retracementLevels, final Collection<Num> extensionLevels, final Num ratioTolerance,
            final Num channelTolerance, final Num minimumScore) {
        final BarSeries series = requireSeries(priceIndicator);
        final Indicator<Num> validatedPriceIndicator = requireNonNull(priceIndicator, "priceIndicator");
        final ElliottRatioIndicator validatedRatioIndicator = requireNonNull(ratioIndicator, "ratioIndicator");
        final ElliottChannelIndicator validatedChannelIndicator = requireNonNull(channelIndicator, "channelIndicator");
        final List<Num> retracementSnapshot = toImmutableList(retracementLevels);
        final List<Num> extensionSnapshot = toImmutableList(extensionLevels);
        final Num validatedRatioTolerance = requireNonNull(ratioTolerance, "ratioTolerance");
        final Num validatedChannelTolerance = requireNonNull(channelTolerance, "channelTolerance");
        final Num validatedMinimumScore = requireNonNull(minimumScore, "minimumScore");
        return new Config(series, validatedPriceIndicator, validatedRatioIndicator, validatedChannelIndicator,
                retracementSnapshot, extensionSnapshot, validatedRatioTolerance, validatedChannelTolerance,
                validatedMinimumScore);
    }

    private static BarSeries requireSeries(final Indicator<Num> priceIndicator) {
        final BarSeries series = requireNonNull(priceIndicator, "priceIndicator").getBarSeries();
        if (series == null) {
            throw new IllegalArgumentException("Price indicator must expose a backing series");
        }
        return series;
    }

    private static List<Num> toList(final Indicator<Num> indicator, final double[] levels) {
        final List<Num> values = new ArrayList<>(levels.length);
        for (double level : levels) {
            values.add(indicator.getBarSeries().numFactory().numOf(level));
        }
        return values;
    }

    private static List<Num> toImmutableList(final Collection<Num> levels) {
        final List<Num> result = new ArrayList<>(levels.size());
        for (Num level : levels) {
            if (level != null) {
                result.add(level);
            }
        }
        return List.copyOf(result);
    }

    @Override
    protected Num calculate(final int index) {
        if (index < getBarSeries().getBeginIndex()) {
            return NaN;
        }
        int score = 0;

        final ElliottRatio ratio = ratioIndicator.getValue(index);
        if (matchesRatioLevel(ratio)) {
            score++;
        }

        final ElliottChannel channel = channelIndicator.getValue(index);
        final Num price = priceIndicator.getValue(index);
        if (channel != null && channel.isValid() && channel.contains(price, channelTolerance)) {
            score++;
        }

        return getBarSeries().numFactory().numOf(score);
    }

    private boolean matchesRatioLevel(final ElliottRatio ratio) {
        if (ratio == null || ratio.type() == RatioType.NONE) {
            return false;
        }
        final Num value = ratio.value();
        if (Num.isNaNOrNull(value)) {
            return false;
        }
        final List<Num> levels = ratio.type() == RatioType.RETRACEMENT ? retracementLevels : extensionLevels;
        for (Num level : levels) {
            if (Num.isNaNOrNull(level)) {
                continue;
            }
            final Num distance = value.minus(level).abs();
            if (!distance.isGreaterThan(ratioTolerance)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param index K 线索引
     * @return {@code true} 当缓存的关联得分达到或超过配置的最低得分时
     * @since 0.22.0
     */
    public boolean isConfluent(final int index) {
        final Num score = getValue(index);
        if (Num.isNaNOrNull(score)) {
            return false;
        }
        return score.isGreaterThanOrEqual(minimumScore);
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(Math.max(priceIndicator.getCountOfUnstableBars(), ratioIndicator.getCountOfUnstableBars()),
                channelIndicator.getCountOfUnstableBars());
    }

    ElliottConfluenceIndicator copy() {
        return new ElliottConfluenceIndicator(
                new Config(getBarSeries(), priceIndicator, ratioIndicator.copy(), channelIndicator.copy(),
                        retracementLevels, extensionLevels, ratioTolerance, channelTolerance, minimumScore));
    }

    private record Config(BarSeries series, Indicator<Num> priceIndicator, ElliottRatioIndicator ratioIndicator,
            ElliottChannelIndicator channelIndicator, List<Num> retracementLevels, List<Num> extensionLevels,
            Num ratioTolerance, Num channelTolerance, Num minimumScore) {
    }
}
