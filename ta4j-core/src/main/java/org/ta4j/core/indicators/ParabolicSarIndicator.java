/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.ta4j.core.num.NaN.NaN;

import java.util.function.IntConsumer;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.LowestValueIndicator;
import org.ta4j.core.num.Num;

/**
 * 抛物线 SAR 指标。
 *
 * <p>
 * 在移动序列中，每根 K 线上的读数会持续显示 SAR、趋势、极端值和加速度等信息。这些特征在序列的保留期间保持不变，并且缓存状态受到序列限制。
 * 一个新的实例，或者其前驱历史不再可用的实例，在保留的头部开始：其第一个值是 NaN，第二个值用于检测初始趋势。它无法重建从未观察到的历史。
 *
 * @see <a href=
 *      "https://www.investopedia.com/trading/introduction-to-parabolic-sar/">
 *      https://www.investopedia.com/trading/introduction-to-parabolic-sar/</a>
 * @see <a href="https://www.investopedia.com/terms/p/parabolicindicator.asp">
 *      https://www.investopedia.com/terms/p/parabolicindicator.asp</a>
 */
public class ParabolicSarIndicator extends RecursiveCachedIndicator<Num> {

    private final Num maxAcceleration;
    private final Num accelerationStart;
    private final Num accelerationIncrement;
    private final transient SarStateIndicator stateIndicator;

    /**
     * 使用以下默认参数构造指标：
     *
     * <ul>
     * <li>{@code accelerationStart} = 0.02
     * <li>{@code maxAcceleration} = 0.2
     * <li>{@code accelerationIncrement} = 0.02
     * </ul>
     *
     * @param series 该指标的 K 线序列
     */
    public ParabolicSarIndicator(BarSeries series) {
        this(series, series.numFactory().numOf(0.02), series.numFactory().numOf(0.2), series.numFactory().numOf(0.02));
    }

    /**
     * Constructor，{@code increment} = 0.02。
     *
     * @param series            该指标的 K 线序列
     * @param accelerationStart 加速因子
     * @param maxAcceleration   最大加速度
     */
    public ParabolicSarIndicator(BarSeries series, Num accelerationStart, Num maxAcceleration) {
        this(series, accelerationStart, maxAcceleration, series.numFactory().numOf(0.02));
    }

    /**
     * 构造方法。
     *
     * @param series                该指标的 K 线序列
     * @param accelerationStart     加速度因子（通常为 0.02）
     * @param maxAcceleration       最大加速度（通常为 0.2）
     * @param accelerationIncrement 增量步长（通常为 0.02）
     */
    public ParabolicSarIndicator(BarSeries series, Num accelerationStart, Num maxAcceleration,
            Num accelerationIncrement) {
        this(series, accelerationStart, maxAcceleration, accelerationIncrement, null);
    }

    // 一个有界观察者可以测试不依赖时间计数的实际元组计算。
    ParabolicSarIndicator(BarSeries series, Num accelerationStart, Num maxAcceleration, Num accelerationIncrement,
            IntConsumer calculationObserver) {
        this(new SarStateIndicator(series, accelerationStart, maxAcceleration, accelerationIncrement,
                calculationObserver), accelerationStart, maxAcceleration, accelerationIncrement);
    }

    private ParabolicSarIndicator(SarStateIndicator stateIndicator, Num accelerationStart, Num maxAcceleration,
            Num accelerationIncrement) {
        super(stateIndicator);
        this.stateIndicator = stateIndicator;
        this.maxAcceleration = maxAcceleration;
        this.accelerationStart = accelerationStart;
        this.accelerationIncrement = accelerationIncrement;
    }

    @Override
    protected Num calculate(int index) {
        return stateIndicator.getValue(index).sar();
    }

    @Override
    public int getCountOfUnstableBars() {
        return stateIndicator.getCountOfUnstableBars();
    }

    /** 修订版本，包括独特的第一根 K 线种子。 */
    private record SarState(Num sar, Num extreme, Num acceleration, boolean upTrend, boolean initialized) {
    }

    private static final class SarStateIndicator extends RecursiveCachedIndicator<SarState> {
        private final LowPriceIndicator lowPriceIndicator;
        private final LowestValueIndicator lowestValueIndicator;
        private final HighPriceIndicator highPriceIndicator;
        private final HighestValueIndicator highestValueIndicator;
        private final Num accelerationStart;
        private final Num maxAcceleration;
        private final Num accelerationIncrement;

        private final transient IntConsumer calculationObserver;

        private SarStateIndicator(BarSeries series, Num accelerationStart, Num maxAcceleration,
                Num accelerationIncrement, IntConsumer calculationObserver) {
            super(series);
            this.lowPriceIndicator = new LowPriceIndicator(series);
            this.lowestValueIndicator = new LowestValueIndicator(lowPriceIndicator, 2);
            this.highPriceIndicator = new HighPriceIndicator(series);
            this.highestValueIndicator = new HighestValueIndicator(highPriceIndicator, 2);
            this.accelerationStart = accelerationStart;
            this.maxAcceleration = maxAcceleration;
            this.accelerationIncrement = accelerationIncrement;
            this.calculationObserver = calculationObserver;
        }

        @Override
        protected SarState calculate(int index) {
            if (calculationObserver != null) {
                calculationObserver.accept(index);
            }
            while (true) {
                int beginIndex = getBarSeries().getBeginIndex();
                if (beginIndex < 0) {
                    return new SarState(NaN, NaN, getBarSeries().numFactory().zero(), false, false);
                }
                if (index < beginIndex) {
                    return getValue(beginIndex);
                }
                SarState state;
                if (index == beginIndex) {
                    state = new SarState(NaN, getBarSeries().getBar(index).getClosePrice(),
                            getBarSeries().numFactory().zero(), false, false);
                } else {
                    // 在读取当前输入之前，先解析完整的 predecessor。
                    // A NaN SAR 仍然可以是有效的初始化阶段。
                    SarState previous = getValue(index - 1);
                    state = advance(index, previous);
                }
                if (getBarSeries().getBeginIndex() == beginIndex) {
                    return state;
                }
                // 已移除的输入/前驱不得发布混合头元组。
            }
        }

        private SarState advance(int index, SarState previous) {
            if (!previous.initialized()) {
                boolean upTrend = getBarSeries().getBar(index - 1)
                        .getClosePrice()
                        .isLessThan(getBarSeries().getBar(index).getClosePrice());
                Num sar = upTrend ? lowestValueIndicator.getValue(index - 1)
                        : highestValueIndicator.getValue(index - 1);
                Num extreme = upTrend ? highestValueIndicator.getValue(index - 1)
                        : lowestValueIndicator.getValue(index - 1);
                return new SarState(sar, extreme, accelerationStart, upTrend, true);
            }

            Num priorSar = previous.sar();
            boolean upTrend = previous.upTrend();
            Num extreme = previous.extreme();
            Num high = highPriceIndicator.getValue(index);
            Num low = lowPriceIndicator.getValue(index);
            Num acceleration = previous.acceleration();
            Num sar = priorSar.plus(acceleration.multipliedBy(extreme.minus(priorSar)));

            if (upTrend) {
                if (low.isLessThan(sar)) {
                    sar = extreme;
                    acceleration = accelerationStart;
                    extreme = low;
                    upTrend = false;
                } else if (high.isGreaterThan(extreme)) {
                    extreme = high;
                    acceleration = acceleration.plus(accelerationIncrement);
                    if (acceleration.isGreaterThan(maxAcceleration)) {
                        acceleration = maxAcceleration;
                    }
                }
            } else {
                if (high.isGreaterThanOrEqual(sar)) {
                    sar = extreme;
                    acceleration = accelerationStart;
                    extreme = high;
                    upTrend = true;
                } else if (low.isLessThan(extreme)) {
                    extreme = low;
                    acceleration = acceleration.plus(accelerationIncrement);
                    if (acceleration.isGreaterThan(maxAcceleration)) {
                        acceleration = maxAcceleration;
                    }
                }
            }

            if (upTrend) {
                Num lowestPriceOfTwoPreviousBars = lowestValueIndicator.getValue(index - 1);
                if (sar.isGreaterThan(lowestPriceOfTwoPreviousBars)) {
                    sar = lowestPriceOfTwoPreviousBars;
                }
            } else {
                Num highestPriceOfTwoPreviousBars = highestValueIndicator.getValue(index - 1);
                if (sar.isLessThan(highestPriceOfTwoPreviousBars)) {
                    sar = highestPriceOfTwoPreviousBars;
                }
            }
            return new SarState(sar, extreme, acceleration, upTrend, true);
        }

        @Override
        public int getCountOfUnstableBars() {
            return Math.max(lowestValueIndicator.getCountOfUnstableBars(),
                    highestValueIndicator.getCountOfUnstableBars());
        }
    }
}
