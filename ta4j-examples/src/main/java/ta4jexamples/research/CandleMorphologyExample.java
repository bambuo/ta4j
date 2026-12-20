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
import org.ta4j.core.indicators.candles.CandleBodyIndicator;
import org.ta4j.core.indicators.candles.CandleRangeIndicator;
import org.ta4j.core.indicators.candles.LowerShadowIndicator;
import org.ta4j.core.indicators.candles.UpperShadowIndicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.OverIndicatorRule;
import org.ta4j.core.rules.UnderIndicatorRule;

/**
 * 演示了一个可复制的“自创 K 线形态”规则
 *
 * <p>
 * 这个合成序列以强健的实体和较小的影线作为结束特征。这个自定义形态规则是专门针对这个例子而设计的；它展示了与几何原语的直接组合，而不是定义一个新的命名模式。
 * </p>
 * <p>
 * 这个类及其 {@code main} 方法为公共成员，因为 ta4j-examples 是一个可运行的示例目录：这些示例作为 JVM
 * 入口点直接执行（{@code java ta4jexamples.research.CandleMorphologyExample}），这需要一个公开的类来暴露一个公共的静态
 * {@code main} 方法。这是对库代码默认的包私有属性的有意例外，并且仅限于示例模块使用。
 * </p>
 *
 * @since 0.24.2
 */
public class CandleMorphologyExample {

    private static final Logger LOG = LogManager.getLogger(CandleMorphologyExample.class);
    private static final int CONTEXT_PERIOD = 20;

    /**
     * 运行确定性 K 线形态组合示例。
     *
     * @param args 忽略
     */
    public static void main(String[] args) {
        BarSeries series = buildSeries();
        Rule customMorphology = customMorphology(series);
        int index = series.getEndIndex();

        LOG.info("index={} customMorphology={}", index, customMorphology.isSatisfied(index));
    }

    static BarSeries buildSeries() {

        BarSeries series = new BaseBarSeriesBuilder().withName("Candle morphology example").build();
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

    static Rule customMorphology(BarSeries series) {
        Indicator<Num> body = new CandleBodyIndicator(series);
        Indicator<Num> range = new CandleRangeIndicator(series);
        Indicator<Num> upperShadow = new UpperShadowIndicator(series);
        Indicator<Num> lowerShadow = new LowerShadowIndicator(series);
        Indicator<Num> halfRange = BinaryOperationIndicator.product(range, 0.5);
        Indicator<Num> tenthRange = BinaryOperationIndicator.product(range, 0.1);
        return new OverIndicatorRule(body, halfRange).and(new UnderIndicatorRule(upperShadow, tenthRange))
                .and(new UnderIndicatorRule(lowerShadow, tenthRange));
    }
}
