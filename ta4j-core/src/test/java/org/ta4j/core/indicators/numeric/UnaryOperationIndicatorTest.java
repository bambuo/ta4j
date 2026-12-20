/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.numeric;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.FixedIndicator;
import org.ta4j.core.indicators.helpers.DifferenceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;
import static org.ta4j.core.indicators.IndicatorUtils.isSameSeries;
import static org.assertj.core.api.Assertions.assertThat;

public class UnaryOperationIndicatorTest extends AbstractIndicatorTest<UnaryOperationIndicator, Num> {

    public UnaryOperationIndicatorTest(final NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void testSqrt() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 4, 9, 16, 25).build();
        final var indicator = new ClosePriceIndicator(series);

        final var result = UnaryOperationIndicator.sqrt(indicator);

        assertNumEquals(1, result.getValue(0));
        assertNumEquals(2, result.getValue(1));
        assertNumEquals(3, result.getValue(2));
        assertNumEquals(4, result.getValue(3));
        assertNumEquals(5, result.getValue(4));
    }

    @Test
    public void testAbs() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(-5, -2, 0, 3, -7).build();
        final var indicator = new ClosePriceIndicator(series);

        final var result = UnaryOperationIndicator.abs(indicator);

        assertNumEquals(5, result.getValue(0));
        assertNumEquals(2, result.getValue(1));
        assertNumEquals(0, result.getValue(2));
        assertNumEquals(3, result.getValue(3));
        assertNumEquals(7, result.getValue(4));
    }

    @Test
    public void testPow() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(2, 3, 4, 5, 6).build();
        final var indicator = new ClosePriceIndicator(series);

        final var result = UnaryOperationIndicator.pow(indicator, 2);

        assertNumEquals(4, result.getValue(0));
        assertNumEquals(9, result.getValue(1));
        assertNumEquals(16, result.getValue(2));
        assertNumEquals(25, result.getValue(3));
        assertNumEquals(36, result.getValue(4));
    }

    @Test
    public void testPowWithDecimal() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(4, 9, 16, 25, 36).build();
        final var indicator = new ClosePriceIndicator(series);

        final var result = UnaryOperationIndicator.pow(indicator, 0.5);

        assertNumEquals(2, result.getValue(0));
        assertNumEquals(3, result.getValue(1));
        assertNumEquals(4, result.getValue(2));
        assertNumEquals(5, result.getValue(3));
        assertNumEquals(6, result.getValue(4));
    }

    @Test
    public void testPowWithZero() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(2, 3, 4, 5, 6).build();
        final var indicator = new ClosePriceIndicator(series);

        final var result = UnaryOperationIndicator.pow(indicator, 0);

        assertNumEquals(1, result.getValue(0));
        assertNumEquals(1, result.getValue(1));
        assertNumEquals(1, result.getValue(2));
        assertNumEquals(1, result.getValue(3));
        assertNumEquals(1, result.getValue(4));
    }

    @Test
    public void testPowWithOne() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(2, 3, 4, 5, 6).build();
        final var indicator = new ClosePriceIndicator(series);

        final var result = UnaryOperationIndicator.pow(indicator, 1);

        assertNumEquals(2, result.getValue(0));
        assertNumEquals(3, result.getValue(1));
        assertNumEquals(4, result.getValue(2));
        assertNumEquals(5, result.getValue(3));
        assertNumEquals(6, result.getValue(4));
    }

    @Test
    public void testLog() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, Math.E, 10, 100, Math.E * Math.E)
                .build();
        final var indicator = new ClosePriceIndicator(series);

        final var result = UnaryOperationIndicator.log(indicator);

        assertNumEquals(0, result.getValue(0));
        assertNumEquals(1, result.getValue(1));
        assertNumEquals(Math.log(10), result.getValue(2));
        assertNumEquals(Math.log(100), result.getValue(3));
        assertNumEquals(2, result.getValue(4));
    }

    @Test
    public void testLogWithSmallValue() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(0.1, 0.01, 0.001).build();
        final var indicator = new ClosePriceIndicator(series);

        final var result = UnaryOperationIndicator.log(indicator);

        assertNumEquals(Math.log(0.1), result.getValue(0));
        assertNumEquals(Math.log(0.01), result.getValue(1));
        assertNumEquals(Math.log(0.001), result.getValue(2));
    }

    @Test
    public void testSqrtOnNegativeInput() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(-1, -4, -9, -16, -25).build();
        final var indicator = new ClosePriceIndicator(series);

        final var result = UnaryOperationIndicator.sqrt(indicator);

        assertTrue(result.getValue(0).isNaN(), "sqrt(-1) should be NaN");
        assertTrue(result.getValue(1).isNaN(), "sqrt(-4) should be NaN");
        assertTrue(result.getValue(2).isNaN(), "sqrt(-9) should be NaN");
        assertTrue(result.getValue(3).isNaN(), "sqrt(-16) should be NaN");
        assertTrue(result.getValue(4).isNaN(), "sqrt(-25) should be NaN");
    }

    @Test
    public void testLogOnZeroAndNegativeInput() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(0, -1, -5, -10).build();
        final var indicator = new ClosePriceIndicator(series);

        final var result = UnaryOperationIndicator.log(indicator);

        // 在数学上，log(0)应该为-Infinity，但实现中可能会返回 NaN
        final Num logZero = result.getValue(0);
        if (logZero.isNaN()) {
            // 实现返回 NaN，用于计算 log(0)
            assertTrue(logZero.isNaN(), "log(0) should be NaN or -Infinity");
        } else {
            // 如果执行返回-Infinity，请进行验证
            assertTrue(Double.isInfinite(logZero.doubleValue()) && logZero.doubleValue() == Double.NEGATIVE_INFINITY,
                    "log(0) should be -Infinity");
        }

        // 对数（负数）应始终为 NaN
        assertTrue(result.getValue(1).isNaN(), "log(-1) should be NaN");
        assertTrue(result.getValue(2).isNaN(), "log(-5) should be NaN");
        assertTrue(result.getValue(3).isNaN(), "log(-10) should be NaN");
    }

    @Test
    public void testPowWithNegativeBaseAndFractionalExponent() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(-4, -9, -16, -25).build();
        final var indicator = new ClosePriceIndicator(series);

        // 当指数为分数时，即非整数指数时，应将其设置为 NaN。注意：在 DecimalNum 实现中，当 Math.pow 返回 NaN/Infinity
        // 时，会抛出 NumberFormatException 错误；而 DoubleNum 则应该返回 NaN。
        final var resultHalf = UnaryOperationIndicator.pow(indicator, 0.5);
        final var resultThird = UnaryOperationIndicator.pow(indicator, 1.0 / 3.0);
        final var resultTwoThirds = UnaryOperationIndicator.pow(indicator, 2.0 / 3.0);

        for (int i = 0; i < series.getBarCount(); i++) {
            try {
                final Num halfResult = resultHalf.getValue(i);
                final Num thirdResult = resultThird.getValue(i);
                final Num twoThirdsResult = resultTwoThirds.getValue(i);

                // 对于 DoubleNum，Math.pow(-4, 0.5)返回的是 Double 类型。对于 NaN，它被封装在 DoubleNumDoubleNum
                // 中，但不覆盖 isNaN()方法，因此我们检查底层的基本 double 值。对于 DecimalNum，应该会抛出
                // NumberFormatException（在下面处理）。
                assertTrue(Num.isNaNOrNull(halfResult),
                        "pow(" + series.getBar(i).getClosePrice() + ", 0.5) should be NaN, but got: " + halfResult);
                assertTrue(Num.isNaNOrNull(thirdResult),
                        "pow(" + series.getBar(i).getClosePrice() + ", 1/3) should be NaN, but got: " + thirdResult);
                assertTrue(Num.isNaNOrNull(twoThirdsResult), "pow(" + series.getBar(i).getClosePrice()
                        + ", 2/3) should be NaN, but got: " + twoThirdsResult);
            } catch (NumberFormatException e) {
                // 当 Math.pow 返回 NaN 或 Infinity 时，DecimalNum 会抛出 NumberFormatException
                // 异常。这也是一个边缘情况，应该记录下来。异常消息可能会因 BigDecimal 的实现方式而有所不同，因此我们只验证是否发生了异常，而不是具体的信息。当
                // pow(负数, 小数) 的结果为 NaN 时，应该处理 DecimalNum 的情况。
            }
        }
    }

    @Test
    public void testSubstitute_ReplacesNaNWithCorrectValue() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        Indicator<Num> indicator = new FixedIndicator<>(series, numOf(1), NaN.NaN, numOf(3), NaN.NaN, numOf(5));

        Num valueToReplace = NaN.NaN;
        Num replacementValue = numOf(0);

        UnaryOperationIndicator subject = UnaryOperationIndicator.substitute(indicator, valueToReplace,
                replacementValue);

        assertNumEquals(numFactory.one(), subject.getValue(0));
        assertNumEquals(numFactory.zero(), subject.getValue(1));
        assertNumEquals(numOf(3), subject.getValue(2));
        assertNumEquals(numOf(0), subject.getValue(3));
        assertNumEquals(numOf(5), subject.getValue(4));
    }

    @Test
    public void testGetCountOfUnstableBars() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5).build();
        final var indicator = new MockIndicator(series, 1, numOf(1));

        final var result = UnaryOperationIndicator.sqrt(indicator);

        assertEquals(1, result.getCountOfUnstableBars());
    }

    @Test
    public void testGetBarSeries() {
        final var series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3, 4, 5).build();
        final var indicator = new ClosePriceIndicator(series);

        final var result = UnaryOperationIndicator.sqrt(indicator);

        assertTrue(isSameSeries(series, result.getBarSeries()));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void serializationRoundTrip() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, -2, 3, -4, 5, -6).build();
        Indicator<Num> base = new ClosePriceIndicator(series);
        Indicator<Num> priceChange = new DifferenceIndicator(base);
        UnaryOperationIndicator original = UnaryOperationIndicator.abs(priceChange);

        String json = original.toJson();
        Indicator<Num> reconstructed = (Indicator<Num>) Indicator.fromJson(series, json);

        assertThat(reconstructed).isInstanceOf(UnaryOperationIndicator.class);
        assertEquals(original.toDescriptor(), reconstructed.toDescriptor());

        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertNumEquals(original.getValue(i), reconstructed.getValue(i));
        }
    }
}
