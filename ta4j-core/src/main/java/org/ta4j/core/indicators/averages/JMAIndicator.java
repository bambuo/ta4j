/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * Jurik 移动平均线指标（JMA Indicator）
 *
 * JMA，即 Jurik 移动平均线，是由 Mark Jurik 开发的一种移动平均线方法。它的特点在于能够比传统的移动平均线如 SMA（简单移动平均线）或
 * EMA（指数移动平均线）更平滑地响应价格变化，同时避免了这些平均线所伴随的延迟。
 * <p>
 * 在有界序列中，保留的值会保持完整的历史记录。 请阅读每个新增的 K 线，以继续该流程，其成本与保留的窗口无关，包括一根 K 线的窗口。 在清除 K
 * 线之前，必须消耗完最终化的输入变异：采用一根 K 线的保留方式，应在最后一次变异之后但在追加之前进行读取，或者至少保留两根 K
 * 线，以便在下一次读取时重新计算前一根 K 线。 一个新的指标，或者一个每次都丢失所有有效缓存的前身及其所需输入的读者，会从第一个保留的 K
 * 线开始生成新的指标。
 *
 */
public class JMAIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator; // 基础指标（例如，收盘价）。
    private final int barCount; // 进行 JMA 计算的周期
    private final Num phase; // 相位调整（通常在-100 到+100 之间）
    private final Num power; // 平滑系数（默认为 2）
    private final transient StateIndicator state;
    private final transient int unstableBars;

    /**
     * 构造方法。
     *
     * @param indicator 输入指标（例如，收盘价）。
     * @param barCount  JMA 的周期数。
     * @param phase     相位调整（-100 至+100）
     * @param power     平滑功率因子（默认值为 2）。
     */
    public JMAIndicator(Indicator<Num> indicator, int barCount, double phase, double power) {
        this(new StateIndicator(indicator, barCount, phase, power));
    }

    private JMAIndicator(StateIndicator state) {
        super(state);
        this.state = state;
        this.indicator = state.indicator;
        this.barCount = state.barCount;
        this.phase = state.phase;
        this.power = state.power;
        this.unstableBars = indicator.getCountOfUnstableBars() + barCount;
    }

    @Override
    protected Num calculate(int index) {
        return state.getValue(index).jma;
    }

    /**
     * 保留由共享递归状态承载的完整历史数据。
     *
     * @return {@code true}
     * @since 0.27.1
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    /**
     * 在一个缓存中拥有所有四个递归组件，包括修订无效、有限保留时间和并发的最后一笔发布。
     */
    private static final class StateIndicator extends RecursiveCachedIndicator<JmaData> {

        private final Indicator<Num> indicator;
        private final int barCount;
        private final Num phase;
        private final Num power;
        private final Num alpha;
        private final Num beta;
        private final Num phaseRatio;
        private final NumFactory numFactory;

        private StateIndicator(Indicator<Num> indicator, int barCount, double phase, double power) {
            super(indicator);
            this.indicator = indicator;
            this.barCount = barCount;
            this.numFactory = indicator.getBarSeries().numFactory();
            this.phase = numFactory.numOf(Math.min(Math.max(phase, -100), 100));
            this.power = numFactory.numOf(Math.max(1, power));
            Num scaledPeriod = numFactory.numOf(0.45).multipliedBy(numFactory.numOf(barCount - 1));
            this.beta = scaledPeriod.dividedBy(scaledPeriod.plus(numFactory.two()));
            this.phaseRatio = this.phase.dividedBy(numFactory.numOf(100)).plus(numFactory.numOf(1.5));
            this.alpha = beta.pow(this.power);
        }

        @Override
        protected JmaData calculate(int index) {
            while (true) {
                int beginIndex = getBarSeries().getBeginIndex();
                if (beginIndex < 0) {
                    return new JmaData(NaN.NaN, NaN.NaN, NaN.NaN, NaN.NaN);
                }
                if (index < beginIndex) {
                    return getValue(beginIndex);
                }
                JmaData previous = index == beginIndex ? getCachedValueOrNull(index - 1) : getValue(index - 1);
                Num currentPrice = indicator.getValue(index);
                JmaData result;
                if (previous == null) {
                    Num zero = numFactory.zero();
                    result = new JmaData(currentPrice, zero, zero, currentPrice);
                } else {
                    Num e0 = currentPrice.multipliedBy(numFactory.one().minus(alpha))
                            .plus(previous.e0.multipliedBy(alpha));
                    Num e1 = currentPrice.minus(e0)
                            .multipliedBy(numFactory.one().minus(beta))
                            .plus(previous.e1.multipliedBy(beta));
                    Num e2 = e0.plus(phaseRatio.multipliedBy(e1))
                            .minus(previous.jma)
                            .multipliedBy(numFactory.one().minus(alpha).pow(2))
                            .plus(previous.e2.multipliedBy(alpha.pow(2)));
                    result = new JmaData(e0, e1, e2, previous.jma.plus(e2));
                }
                if (getBarSeries().getBeginIndex() == beginIndex) {
                    return result;
                }
            }
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount + " phase: " + phase + " power: " + power;
    }

    @Override
    public int getCountOfUnstableBars() {
        return unstableBars;
    }

    record JmaData(Num e0, Num e1, Num e2, Num jma) {

    }

}
