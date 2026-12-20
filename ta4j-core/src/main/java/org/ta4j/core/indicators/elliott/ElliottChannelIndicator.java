/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static org.ta4j.core.num.NaN.NaN;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 根据最近的最高点和最低点，绘制艾略特价格通道。
 *
 * <p>
 * 该指标通过利用最新的两个最高价和最低价，重新计算每根 K 线上的预测通道，从而反映了
 * {@link org.ta4j.core.indicators.pivotpoints.PivotPointIndicator} 的滚动窗口设计。
 *
 * <p>
 * 在需要每根 K 线的通道边界进行验证、图表叠加或置信度评分时，可以使用此指标。它通常与 {@link ElliottScenarioIndicator}
 * 一起使用，或者通过 {@link ElliottWaveFacade} 进行访问。
 *
 * @since 0.22.0
 */
public class ElliottChannelIndicator extends CachedIndicator<ElliottChannel> {

    private final ElliottSwingIndicator swingIndicator;

    /**
     * 从提供的波动源构建通道指标。
     *
     * @param swingIndicator 交替波动的来源
     * @since 0.22.0
     */
    public ElliottChannelIndicator(final ElliottSwingIndicator swingIndicator) {
        this(validatedConfig(swingIndicator));
    }

    private ElliottChannelIndicator(final Config config) {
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
    protected ElliottChannel calculate(final int index) {
        final List<ElliottSwing> swings = swingIndicator.getValue(index);
        if (swings.size() < 4) {
            return new ElliottChannel(NaN, NaN, NaN);
        }

        final List<ElliottSwing> rising = latestSwingsByDirection(swings, true);
        final List<ElliottSwing> falling = latestSwingsByDirection(swings, false);
        if (rising.size() < 2 || falling.size() < 2) {
            return new ElliottChannel(NaN, NaN, NaN);
        }

        final PivotLine upperLine = projectLine(rising.get(rising.size() - 2), rising.get(rising.size() - 1), index);
        final PivotLine lowerLine = projectLine(falling.get(falling.size() - 2), falling.get(falling.size() - 1),
                index);
        if (!upperLine.isValid() || !lowerLine.isValid()) {
            return new ElliottChannel(NaN, NaN, NaN);
        }

        final Num median = upperLine.value.plus(lowerLine.value).dividedBy(getBarSeries().numFactory().two());
        return new ElliottChannel(upperLine.value, lowerLine.value, median);
    }

    private List<ElliottSwing> latestSwingsByDirection(final List<ElliottSwing> swings, final boolean rising) {
        final List<ElliottSwing> filtered = new ArrayList<>(2);
        for (int i = swings.size() - 1; i >= 0 && filtered.size() < 2; i--) {
            final ElliottSwing swing = swings.get(i);
            if (swing.isRising() == rising) {
                filtered.add(swing);
            }
        }
        Collections.reverse(filtered);
        return filtered;
    }

    private PivotLine projectLine(final ElliottSwing older, final ElliottSwing newer, final int index) {
        if (older == null || newer == null) {
            return PivotLine.invalid();
        }
        final int span = newer.toIndex() - older.toIndex();
        if (span == 0) {
            return PivotLine.invalid();
        }
        final Num spanNum = getBarSeries().numFactory().numOf(span);
        if (spanNum.isZero()) {
            return PivotLine.invalid();
        }
        final Num slope = newer.toPrice().minus(older.toPrice()).dividedBy(spanNum);
        final int distance = index - newer.toIndex();
        final Num projected = newer.toPrice().plus(slope.multipliedBy(getBarSeries().numFactory().numOf(distance)));
        if (Num.isNaNOrNull(projected)) {
            return PivotLine.invalid();
        }
        return new PivotLine(projected);
    }

    @Override
    public int getCountOfUnstableBars() {
        return swingIndicator.getCountOfUnstableBars();
    }

    /**
     * @return 用于通道预测的底层波段指标
     * @since 0.22.0
     */
    public ElliottSwingIndicator getSwingIndicator() {
        return swingIndicator.copy();
    }

    ElliottChannelIndicator copy() {
        return new ElliottChannelIndicator(new Config(getBarSeries(), swingIndicator.copy()));
    }

    private record PivotLine(Num value) {

        private static PivotLine invalid() {
            return new PivotLine(NaN);
        }

        private boolean isValid() {
            return Num.isValid(value);
        }
    }

    private record Config(BarSeries series, ElliottSwingIndicator swingIndicator) {
    }
}
