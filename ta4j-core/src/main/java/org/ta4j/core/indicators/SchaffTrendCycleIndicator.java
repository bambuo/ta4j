/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.num.Num;

/**
 * Schaff 趋势周期（STC）指标。
 *
 * <p>
 * 将 MACD 动量与随机计算相结合，以加速趋势检测。
 *
 * <p>
 * 在具有足够保留的历史数据的有界序列的每个附加 K 线上阅读时，完整的链条在窗口起点前移期间持续存在。
 * 保留的结果包括之前观察到的历史数据，包括随机阶段的最后一个非平坦值。 在固定的时间间隔内，正常的追加/读取操作与存储能力无关。
 * 一个新的实例或链条，由明确重置的源头所无效化，实际上是从现有历史数据中衍生出来的；被移除的 K 线永远无法重建。
 *
 * @see <a href=
 *      "https://www.investopedia.com/articles/forex/10/schaff-trend-cycle-indicator.asp">
 *      Investopedia：沙夫趋势周期指标</a>
 * @since 0.20
 */
public class SchaffTrendCycleIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int fastPeriod;
    private final int slowPeriod;
    private final int cycleLength;
    private final int smoothingPeriod;
    private final transient EMAIndicator stcSmoothed;

    /**
     * 构造方法采用常见的参数化方式（{@code fast}=23, {@code slow}=50, {@code cycleLength}=10,
     * {@code smoothingPeriod}=3）。
     *
     * @param indicator 基础 {@link Indicator}
     * @since 0.20
     */
    public SchaffTrendCycleIndicator(Indicator<Num> indicator) {
        this(validatedConfig(indicator, 23, 50, 10, 3));
    }

    /**
     * 构造方法。
     *
     * @param indicator       基础 {@link Indicator}
     * @param fastPeriod      快速 EMA 周期（MACD 短周期）
     * @param slowPeriod      缓慢的 EMA 周期（MACD 长期周期）
     * @param cycleLength     随机指标回溯长度
     * @param smoothingPeriod 应用于随机指标计算的 EMA 平滑期。
     * @since 0.20
     */
    public SchaffTrendCycleIndicator(Indicator<Num> indicator, int fastPeriod, int slowPeriod, int cycleLength,
            int smoothingPeriod) {
        this(validatedConfig(indicator, fastPeriod, slowPeriod, cycleLength, smoothingPeriod));
    }

    private SchaffTrendCycleIndicator(Config config) {
        super(config.stcSmoothed());
        this.indicator = config.indicator();
        this.fastPeriod = config.fastPeriod();
        this.slowPeriod = config.slowPeriod();
        this.cycleLength = config.cycleLength();
        this.smoothingPeriod = config.smoothingPeriod();
        this.stcSmoothed = config.stcSmoothed();
    }

    private static Config validatedConfig(Indicator<Num> indicator, int fastPeriod, int slowPeriod, int cycleLength,
            int smoothingPeriod) {
        if (fastPeriod < 1 || slowPeriod < 1 || cycleLength < 1 || smoothingPeriod < 1) {
            throw new IllegalArgumentException("All Schaff Trend Cycle periods must be positive integers");
        }
        if (fastPeriod >= slowPeriod) {
            throw new IllegalArgumentException("Slow period must be greater than fast period for MACD calculation");
        }

        MACDIndicator macd = new MACDIndicator(indicator, fastPeriod, slowPeriod);
        StochasticIndicator macdStochastic = new ContinuedStochasticIndicator(macd, cycleLength);
        EMAIndicator macdStochasticSmoothed = new EMAIndicator(macdStochastic, smoothingPeriod);
        StochasticIndicator cycleStochastic = new ContinuedStochasticIndicator(macdStochasticSmoothed, cycleLength);
        EMAIndicator stcSmoothed = new EMAIndicator(cycleStochastic, smoothingPeriod);
        return new Config(indicator, fastPeriod, stcSmoothed, slowPeriod, cycleLength, smoothingPeriod);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        return stcSmoothed.getValue(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        // 指标链为：
        // MACD (slowPeriod) -> 随机指标 (cycleLength) -> 指数移动平均线 (smoothingPeriod) ->
        // 随机（cycleLength） -> EMA（smoothingPeriod）
        // 不稳定期会不断叠加
        return slowPeriod + cycleLength + smoothingPeriod + cycleLength + smoothingPeriod;
    }

    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    private record Config(Indicator<Num> indicator, int fastPeriod, EMAIndicator stcSmoothed, int slowPeriod,
            int cycleLength, int smoothingPeriod) {
    }

    /**
     * 将随机波动的平段趋势保持在这个持续的构成中。 独立随机指标保持其保留窗口重置策略。
     */
    private static final class ContinuedStochasticIndicator extends StochasticIndicator {

        private ContinuedStochasticIndicator(Indicator<Num> indicator, int lookback) {
            super(indicator, lookback);
        }

        @Override
        protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
            return false;
        }
    }
}
