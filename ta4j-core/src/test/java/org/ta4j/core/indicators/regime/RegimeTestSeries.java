/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.regime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.Arrays;
import java.util.Random;
import java.util.function.Function;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 具有已知行为的合成价格路径，适用于风险测试。
 */
final class RegimeTestSeries {

    private RegimeTestSeries() {
    }

    /** 收盘价 {@code exp(logPrices[i])}. */
    static BarSeries fromLogPrices(NumFactory numFactory, double[] logPrices) {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (double logPrice : logPrices) {
            series.barBuilder().closePrice(Math.exp(logPrice)).add();
        }
        return series;
    }

    /**
     * 给出的收盘价；{@code Double.NaN} 的开仓价格变为未定义的收盘价。
     */
    static BarSeries fromCloses(NumFactory numFactory, double[] closes) {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (double close : closes) {
            series.barBuilder().closePrice(Double.isNaN(close) ? NaN.NaN : numFactory.numOf(close)).add();
        }
        return series;
    }

    /** 对数价格基于每根 K 线后的对数收益率值计算，起始值为 {@code ln(100)}。 */
    static double[] cumulate(double[] returns) {
        double[] logPrices = new double[returns.length + 1];
        logPrices[0] = Math.log(100);
        for (int i = 0; i < returns.length; i++) {
            logPrices[i + 1] = logPrices[i] + returns[i];
        }
        return logPrices;
    }

    /** 以 {@code sigma} 的波动率为基础，生成高斯分布的收益率，每根 K 线对应一个收益率值。 */
    static double[] gaussianReturns(long seed, int count, double sigma) {
        Random random = new Random(seed);
        double[] returns = new double[count];
        for (int i = 0; i < count; i++) {
            returns[i] = sigma * random.nextGaussian();
        }
        return returns;
    }

    /** 在 {@code +magnitude} 和 {@code -magnitude} 之间交替出现的收益率。 */
    static double[] alternatingReturns(int count, double magnitude) {
        double[] returns = new double[count];
        for (int i = 0; i < count; i++) {
            returns[i] = i % 2 == 0 ? magnitude : -magnitude;
        }
        return returns;
    }

    static double[] concat(double[]... parts) {
        int length = 0;
        for (double[] part : parts) {
            length += part.length;
        }
        double[] joined = new double[length];
        int offset = 0;
        for (double[] part : parts) {
            System.arraycopy(part, 0, joined, offset, part.length);
            offset += part.length;
        }
        return joined;
    }

    static double[] constant(int count, double value) {
        double[] values = new double[count];
        Arrays.fill(values, value);
        return values;
    }

    static void assertClose(double expected, Num actual, double tolerance) {
        assertThat(actual.isNaN()).as("value is NaN").isFalse();
        assertThat(actual.doubleValue()).isCloseTo(expected, within(tolerance));
    }

    /**
     * 断言在追加未来 K 线后，过去的值永远不会改变：当 K 线被逐个读取时，基于完整历史数据的指标与基于前缀的历史数据的指标在匹配性上是一致的。
     */
    static void assertNoLookAhead(double[] logPrices, int prefixLength, Function<BarSeries, Indicator<Num>> factory) {
        NumFactory numFactory = DoubleNumFactory.getInstance();
        BarSeries full = fromLogPrices(numFactory, logPrices);
        Indicator<Num> onFull = factory.apply(full);

        double[] prefix = Arrays.copyOf(logPrices, prefixLength);
        Indicator<Num> onPrefix = factory.apply(fromLogPrices(numFactory, prefix));
        for (int i = 0; i < prefixLength; i++) {
            assertSame(i, onFull.getValue(i), onPrefix.getValue(i));
        }

        BarSeries growing = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        Indicator<Num> onGrowing = factory.apply(growing);
        Num[] firstReads = new Num[logPrices.length];
        for (int i = 0; i < logPrices.length; i++) {
            growing.barBuilder().closePrice(Math.exp(logPrices[i])).add();
            firstReads[i] = onGrowing.getValue(i);
        }
        for (int i = 0; i < logPrices.length; i++) {
            assertSame(i, onFull.getValue(i), firstReads[i]);
            assertSame(i, onFull.getValue(i), onGrowing.getValue(i));
        }
    }

    private static void assertSame(int index, Num expected, Num actual) {
        if (expected.isNaN()) {
            assertThat(actual.isNaN()).as("NaN at index %s", index).isTrue();
        } else {
            assertThat(actual.isNaN()).as("value at index %s", index).isFalse();
            assertThat(actual.doubleValue()).as("value at index %s", index)
                    .isCloseTo(expected.doubleValue(), within(1e-12));
        }
    }
}
