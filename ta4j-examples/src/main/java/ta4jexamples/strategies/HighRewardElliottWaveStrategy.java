/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.strategies;

import java.util.Objects;
import java.util.Set;

import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseStrategy;
import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.elliott.ElliottPhase;
import org.ta4j.core.indicators.elliott.EmpiricalElliottWaveForecastIndicator;
import org.ta4j.core.indicators.elliott.EmpiricalElliottWaveForecastIndicator.WaveForecast;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.AbstractRule;
import org.ta4j.core.rules.AverageTrueRangeTrailingStopLossRule;
import org.ta4j.core.rules.StopGainRule;
import org.ta4j.core.rules.StopLossRule;
import org.ta4j.core.rules.TrailingStopGainRule;
import org.ta4j.core.rules.WaitForRule;

/**
 * 在日内艾略特趋势中，通过经验性分析反复出现相同的趋势阶段，同时拒绝为没有可比历史结构的序列创建计数方法。
 *
 * <h2>标题论点</h2>
 * <p>
 * Elliott 标签在这里很有用，它们是一种简洁的市场位置描述方式，并不是说每个图表都必须包含一种确定的五波模式。 一分钟和五分钟的加密货币 K
 * 线在上涨和下跌之间反复交替。 当因果艾略特趋势线在之前的 K 线中识别出某种结构时，类似的 ATR 归一化收益率、波动范围和成交量条件为当前决策 K
 * 线中的可能上涨阶段提供了经验性预测。 该策略仅在那种分布足够集中时才生效；没有历史结构意味着没有预测，也就没有交易。
 *
 * <p>
 * 长仓操作的目标是看涨趋势的不对称部分：第一浪的起始点以及从第二、第四浪的底部开始的确认反转点。 仅波相是不够的，因此开仓交易点还需要确认出现三根 K
 * 线的局部低点。 平仓要求相应的局部高点，或者波 1、3 和 5 的相位转换。
 * 因为任何波浪解释都可能突然失败，这些论点都是以固定止损、利润目标、跟踪收益保护、ATR 移动止损以及最大持有时间来构成的 OR 组合。
 * 波浪预测寻找机会；组合指标则控制着错误的成本。
 *
 * <p>
 * 这个示例故意没有使用传统的序列化标签构造方法或兼容性解析器。请通过 {@link Settings}
 * 进行配置；之前提到的方向、风险收益、交替、SMA、RSI 和 MACD 等概念已经不再使用，而是被移除了。
 *
 * @since 0.22.2
 */
public final class HighRewardElliottWaveStrategy extends BaseStrategy {

    private static final String NAME = "HighRewardElliottWaveStrategy";

    /**
     * 构建一分钟/五分钟策略，采用保守的默认设置。
     *
     * @param series 日内 K 线序列
     */
    public HighRewardElliottWaveStrategy(final BarSeries series) {
        this(series, Settings.intradayDefaults());
    }

    /**
     * 使用明确的预测和风险设置来构建策略。
     *
     * @param series   日内 K 线序列
     * @param settings 策略设置
     */
    public HighRewardElliottWaveStrategy(final BarSeries series, final Settings settings) {
        this(settings, prepare(series, settings,
                new EmpiricalElliottWaveForecastIndicator(series, settings.forecastSettings())));
    }

    HighRewardElliottWaveStrategy(final BarSeries series, final Settings settings,
            final Indicator<WaveForecast> forecast) {
        this(settings, prepare(series, settings, forecast));
    }

    private HighRewardElliottWaveStrategy(final Settings settings, final PreparedRules rules) {
        super(NAME, rules.entryRule(), rules.exitRule(), rules.unstableBars());
        Objects.requireNonNull(settings, "settings");
    }

    private static PreparedRules prepare(final BarSeries series, final Settings settings,
            final Indicator<WaveForecast> forecast) {
        Objects.requireNonNull(series, "series");
        Settings validatedSettings = Objects.requireNonNull(settings, "settings");
        Indicator<WaveForecast> validatedForecast = Objects.requireNonNull(forecast, "forecast");
        if (!IndicatorUtils.isSameSeries(series, validatedForecast.getBarSeries())) {
            throw new IllegalArgumentException("forecast must use the same BarSeries instance");
        }

        ClosePriceIndicator close = new ClosePriceIndicator(series);
        Rule entry = new WaveEntryRule(close, validatedForecast, validatedSettings.minimumPhaseProbability());
        Rule wavePeak = new WavePeakExitRule(close, validatedForecast, validatedSettings.minimumPhaseProbability());
        Rule composite = new StopLossRule(close, validatedSettings.fixedStopLossPercentage())
                .or(new StopGainRule(close, validatedSettings.profitTargetPercentage()))
                .or(new TrailingStopGainRule(close,
                        series.numFactory().numOf(validatedSettings.trailingStopPercentage()),
                        validatedSettings.trailingLookbackBars()))
                .or(new AverageTrueRangeTrailingStopLossRule(series, close, validatedSettings.atrBarCount(),
                        validatedSettings.atrMultiplier(), validatedSettings.trailingLookbackBars()))
                .or(new WaitForRule(Trade.TradeType.BUY, validatedSettings.maximumHoldingBars()));
        return new PreparedRules(entry, wavePeak.or(composite), validatedForecast.getCountOfUnstableBars());
    }

    /**
     * 关于经验性进入和复合平仓策略的设置。
     *
     * @param forecastSettings        经验性艾略特预测设置
     * @param minimumPhaseProbability 最小模态阶段概率
     * @param fixedStopLossPercentage 从开仓点开始，以百分比表示的实际损失
     * @param profitTargetPercentage  目标价格以百分比形式从开仓价开始计算
     * @param trailingStopPercentage  有利范围的回归百分比
     * @param trailingLookbackBars    采用 trailing high 和 ATR 回测
     * @param atrBarCount             ATR 窗口
     * @param atrMultiplier           ATR 尾随停止乘数
     * @param maximumHoldingBars      进入后的超时时间
     */
    public record Settings(EmpiricalElliottWaveForecastIndicator.Settings forecastSettings,
            double minimumPhaseProbability, double fixedStopLossPercentage, double profitTargetPercentage,
            double trailingStopPercentage, int trailingLookbackBars, int atrBarCount, double atrMultiplier,
            int maximumHoldingBars) {

        public Settings {
            Objects.requireNonNull(forecastSettings, "forecastSettings");
            requireUnitInterval("minimumPhaseProbability", minimumPhaseProbability);
            requireNonNegative("fixedStopLossPercentage", fixedStopLossPercentage);
            requireNonNegative("profitTargetPercentage", profitTargetPercentage);
            requireNonNegative("trailingStopPercentage", trailingStopPercentage);
            if (trailingLookbackBars <= 0 || atrBarCount <= 0 || maximumHoldingBars <= 0) {
                throw new IllegalArgumentException("bar counts must be > 0");
            }
            if (!Double.isFinite(atrMultiplier) || atrMultiplier <= 0.0d) {
                throw new IllegalArgumentException("atrMultiplier must be finite and > 0");
            }
        }

        /**
         * @return 针对一分钟或五分钟周期的加密货币 K 线图的默认设置
         */
        public static Settings intradayDefaults() {
            return new Settings(EmpiricalElliottWaveForecastIndicator.Settings.intradayDefaults(), 0.55d, 1.5d, 4.0d,
                    1.25d, 120, 14, 3.0d, 360);
        }

        private static void requireUnitInterval(final String name, final double value) {
            if (!Double.isFinite(value) || value <= 0.0d || value > 1.0d) {
                throw new IllegalArgumentException(name + " must be in (0, 1]");
            }
        }

        private static void requireNonNegative(final String name, final double value) {
            if (!Double.isFinite(value) || value < 0.0d) {
                throw new IllegalArgumentException(name + " must be finite and >= 0");
            }
        }
    }

    private static final class WaveEntryRule extends AbstractRule {

        private static final Set<ElliottPhase> ENTRY_PHASES = Set.of(ElliottPhase.WAVE1, ElliottPhase.WAVE2,
                ElliottPhase.WAVE4);

        private final ClosePriceIndicator close;
        private final Indicator<WaveForecast> forecast;
        private final double minimumProbability;

        private WaveEntryRule(final ClosePriceIndicator close, final Indicator<WaveForecast> forecast,
                final double minimumProbability) {
            this.close = close;
            this.forecast = forecast;
            this.minimumProbability = minimumProbability;
        }

        @Override
        public boolean isSatisfied(final int index, final TradingRecord tradingRecord) {
            if (index <= close.getBarSeries().getBeginIndex() + 1) {
                return false;
            }
            WaveForecast current = forecast.getValue(index);
            ElliottPhase phase = current.mostLikelyPhase();
            boolean upwardTurn = close.getValue(index).isGreaterThan(close.getValue(index - 1))
                    && close.getValue(index - 1).isLessThanOrEqual(close.getValue(index - 2));
            boolean satisfied = current.isStable() && ENTRY_PHASES.contains(phase)
                    && meetsProbability(current, minimumProbability) && upwardTurn;
            traceIsSatisfied(index, satisfied);
            return satisfied;
        }
    }

    private static final class WavePeakExitRule extends AbstractRule {

        private static final Set<ElliottPhase> PEAK_PHASES = Set.of(ElliottPhase.WAVE1, ElliottPhase.WAVE3,
                ElliottPhase.WAVE5);

        private final ClosePriceIndicator close;
        private final Indicator<WaveForecast> forecast;
        private final double minimumProbability;

        private WavePeakExitRule(final ClosePriceIndicator close, final Indicator<WaveForecast> forecast,
                final double minimumProbability) {
            this.close = close;
            this.forecast = forecast;
            this.minimumProbability = minimumProbability;
        }

        @Override
        public boolean isSatisfied(final int index, final TradingRecord tradingRecord) {
            if (index <= close.getBarSeries().getBeginIndex() + 1) {
                return false;
            }
            WaveForecast current = forecast.getValue(index);
            WaveForecast previous = forecast.getValue(index - 1);
            boolean downwardTurn = close.getValue(index).isLessThan(close.getValue(index - 1))
                    && close.getValue(index - 1).isGreaterThanOrEqual(close.getValue(index - 2));
            boolean currentPeakReversal = current.isStable() && PEAK_PHASES.contains(current.mostLikelyPhase())
                    && meetsProbability(current, minimumProbability) && downwardTurn;
            boolean transitionedFromPeak = previous.isStable() && PEAK_PHASES.contains(previous.mostLikelyPhase())
                    && meetsProbability(previous, minimumProbability) && current.isStable()
                    && current.mostLikelyPhase() != previous.mostLikelyPhase();
            boolean satisfied = currentPeakReversal || transitionedFromPeak;
            traceIsSatisfied(index, satisfied);
            return satisfied;
        }
    }

    private static boolean meetsProbability(final WaveForecast forecast, final double threshold) {
        Num probability = forecast.probability();
        return !Num.isNaNOrNull(probability)
                && probability.isGreaterThanOrEqual(probability.getNumFactory().numOf(threshold));
    }

    private record PreparedRules(Rule entryRule, Rule exitRule, int unstableBars) {
    }
}
