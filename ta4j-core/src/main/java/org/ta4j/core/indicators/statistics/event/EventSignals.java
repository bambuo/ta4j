/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics.event;

import java.util.Objects;
import java.util.function.IntPredicate;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;

/**
 * 将事件源转换为 {@link EventSignal} 格式的内部适配器；不属于公共 API 的一部分。
 *
 * <p>
 * {@link Indicator} 适配器仅将 {@link Boolean#TRUE} 视为一个事件； {@code null} 和
 * {@code false} 的值不属于事件。该谓词适配器适用于内部测试和基准测试，这些测试使用显式的索引谓词来调用匹配器，而不是使用完整的指标。
 */
final class EventSignals {

    private EventSignals() {
    }

    /**
     * 将布尔指标作为事件信号进行适配。
     *
     * <p>
     * 该序列和不稳定 K 线的边界取自于指标本身。
     *
     * @param indicator 需要适应的指标
     * @return 在指标的 K 线序列上触发事件信号
     */
    static EventSignal fromIndicator(Indicator<Boolean> indicator) {
        Objects.requireNonNull(indicator, "indicator");
        return new IndicatorEventSignal(indicator);
    }

    /**
     * 将显式谓词作为事件信号。
     *
     * <p>
     * 用于推动与索引谓词相关的匹配器的内部测试和基准测试；该谓词需要接收 K 线索引，并且必须具有确定性。
     *
     * @param series       谓词是在该系列上进行评估的。
     * @param unstableBars 需要统计那些预测结果不可靠的前导 K 线的数量；该数值必须为 {@code >= 0}
     * @param predicate    事件谓词
     * @return 一个事件信号，超过 {@code series}
     */
    static EventSignal fromPredicate(BarSeries series, int unstableBars, IntPredicate predicate) {
        Objects.requireNonNull(series, "series");
        if (unstableBars < 0) {
            throw new IllegalArgumentException("unstableBars must be >= 0");
        }
        Objects.requireNonNull(predicate, "predicate");
        return new PredicateEventSignal(series, unstableBars, predicate);
    }

    private static final class IndicatorEventSignal implements EventSignal {

        private final Indicator<Boolean> indicator;

        private IndicatorEventSignal(Indicator<Boolean> indicator) {
            this.indicator = indicator;
        }

        @Override
        public BarSeries getBarSeries() {
            return indicator.getBarSeries();
        }

        @Override
        public int getCountOfUnstableBars() {
            return indicator.getCountOfUnstableBars();
        }

        @Override
        public boolean isEvent(int index) {
            return Boolean.TRUE.equals(indicator.getValue(index));
        }
    }

    private static final class PredicateEventSignal implements EventSignal {

        private final BarSeries series;
        private final int unstableBars;
        private final IntPredicate predicate;

        private PredicateEventSignal(BarSeries series, int unstableBars, IntPredicate predicate) {
            this.series = series;
            this.unstableBars = unstableBars;
            this.predicate = predicate;
        }

        @Override
        public BarSeries getBarSeries() {
            return series;
        }

        @Override
        public int getCountOfUnstableBars() {
            return unstableBars;
        }

        @Override
        public boolean isEvent(int index) {
            return predicate.test(index);
        }
    }
}
