/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.research;

import java.time.Duration;
import java.time.Instant;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.candles.PiercingLineIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.PreviousValueIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.BooleanIndicatorRule;
import org.ta4j.core.rules.UnderIndicatorRule;

/**
 * 演示了在明确的市场背景下构建命名模式的过程。
 *
 * <p>
 * {@link PiercingLineIndicator} 仅报告两 K
 * 线形态：它不评估在形态出现之前是否有一段下跌趋势。这个例子是根据收盘价构建了一个仅基于趋势的规则，并将其与所命名的形态相结合，因此这个组合规则描述了传统的看涨反转解释，而不会在形态指标中隐藏任何趋势模型。
 * </p>
 * <p>
 * 规则会比较原始的指标数值，并不强制要求指标在不稳定窗口期间保持稳定，因此组合后的规则可以在上下文平均值仍处于部分窗口期间发出信号。{@link #firstReliableIndex(BarSeries)}
 * 表示合并后的预热区间（在此设置中为索引 21）；{@code main} 则通过 never 评估该规则下的指标值来应用这一机制。
 * </p>
 * <p>
 * 这个类及其 {@code main} 方法为公共成员，因为 ta4j-examples 是一个可运行的示例目录：这些示例作为 JVM
 * 入口点直接执行（{@code java ta4jexamples.research.NamedPatternContextExample}），这需要一个公开的类来暴露一个公共的静态
 * {@code main} 方法。 这是对库代码中包私有默认设置的故意例外，仅适用于示例模块。
 * </p>
 *
 * @since 0.24.2
 */
public class NamedPatternContextExample {

    private static final Logger LOG = LogManager.getLogger(NamedPatternContextExample.class);
    private static final int CONTEXT_PERIOD = 20;
    private static final int PATTERN_WIDTH = 2;

    /**
     * 运行确定性命名模式与上下文模式的示例。
     *
     * @param args 忽略
     */
    public static void main(String[] args) {
        BarSeries series = buildSeries();
        Rule pattern = pattern(series);
        Rule priorDowntrend = priorDowntrend(series);
        Rule reversalCandidate = pattern.and(priorDowntrend);
        int firstReliableIndex = firstReliableIndex(series);
        int endIndex = series.getEndIndex();
        if (endIndex < firstReliableIndex) {
            LOG.info("Series too short: endIndex={} firstReliableIndex={}; skipping rule evaluation", endIndex,
                    firstReliableIndex);
            return;
        }
        int index = Math.max(firstReliableIndex, endIndex);

        LOG.info("firstReliableIndex={} index={} pattern={} priorDowntrend={} reversalCandidate={}", firstReliableIndex,
                index, pattern.isSatisfied(index), priorDowntrend.isSatisfied(index),
                reversalCandidate.isSatisfied(index));
    }

    static BarSeries buildSeries() {

        BarSeries series = new BaseBarSeriesBuilder().withName("Named pattern context example").build();
        Instant firstEndTime = Instant.parse("2024-01-01T00:00:00Z");
        for (int index = 0; index < CONTEXT_PERIOD; index++) {
            double openPrice = 120.0 - index;
            addBar(series, firstEndTime.plus(Duration.ofDays(index)), openPrice, openPrice - 1.0, openPrice + 0.5,
                    openPrice - 1.5);
        }
        addBar(series, firstEndTime.plus(Duration.ofDays(CONTEXT_PERIOD)), 99.0, 93.0, 99.5, 92.5);
        addBar(series, firstEndTime.plus(Duration.ofDays(CONTEXT_PERIOD + 1)), 92.0, 97.0, 97.5, 91.5);
        return series;
    }

    private static void addBar(BarSeries series, Instant endTime, double openPrice, double closePrice, double highPrice,
            double lowPrice) {
        series.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(endTime)
                .openPrice(openPrice)
                .highPrice(highPrice)
                .lowPrice(lowPrice)
                .closePrice(closePrice)
                .add();
    }

    static Rule pattern(BarSeries series) {
        return new BooleanIndicatorRule(new PiercingLineIndicator(series));
    }

    static Rule priorDowntrend(BarSeries series) {
        Indicator<Num> close = new ClosePriceIndicator(series);
        Indicator<Num> closeBeforePattern = new PreviousValueIndicator(close, PATTERN_WIDTH);
        Indicator<Num> averageBeforePattern = averageBeforePattern(close);
        return new UnderIndicatorRule(closeBeforePattern, averageBeforePattern);
    }

    /**
     * 第一根 K 线，其上下文平均覆盖整个 {@value #CONTEXT_PERIOD}-K 线窗口，在模式出现前已移动了
     * {@value #PATTERN_WIDTH} 根 K 线：该序列从模式的索引位置开始，随后是模式出现时移动平均线不稳定 K
     * 线的计数。在较低索引位置的信号仅表示部分上下文窗口，因此必须忽略这些信号。
     *
     * @param series K 线序列
     * @return 第一个索引，在此索引处组合规则开始生效。
     */
    static int firstReliableIndex(BarSeries series) {
        Indicator<Num> close = new ClosePriceIndicator(series);
        return series.getBeginIndex() + Math.max(new PiercingLineIndicator(series).getCountOfUnstableBars(),
                averageBeforePattern(close).getCountOfUnstableBars());
    }

    private static Indicator<Num> averageBeforePattern(Indicator<Num> close) {
        return new PreviousValueIndicator(new SMAIndicator(close, CONTEXT_PERIOD), PATTERN_WIDTH);
    }
}
