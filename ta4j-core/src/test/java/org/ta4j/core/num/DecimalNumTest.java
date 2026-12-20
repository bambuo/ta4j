/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.num;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertIndicatorNotEquals;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Timeout;
import java.util.concurrent.TimeUnit;

public class DecimalNumTest {

    private static final int NUMBARS = 10000;

    // 120 位精度
    private static final String SUPER_PRECISION_STRING = "1.234567890" + // 10
            "1234567890" + // 20
            "1234567890" + // 30
            "1234567890" + // 40
            "1234567890" + // 50
            "1234567890" + // 60
            "1234567890" + // 70
            "1234567890" + // 80
            "1234567890" + // 90
            "1234567890" + // 100
            "1234567890" + // 110
            "1234567890"; // 120
    // 120 位精度
    private static final String SUPER_PRECISION_LARGE_STRING = "1234567890" + // 10
            "1234567890" + // 20
            "1234567890" + // 30
            "1234567890" + // 40
            "1234567890" + // 50
            "1234567890" + // 60
            "1234567890" + // 70
            "1234567890" + // 80
            "1234567890" + // 90
            "1234567890" + // 100
            "1234567890" + // 110
            "1234567890"; // 120
    private static final Num FIRST_SUPER_PRECISION_NUM = DecimalNum.valueOf(SUPER_PRECISION_STRING);

    // 通过将精度传递给 valueOf()，以超过基于 SUPER_PRECISION_STRING 长度的自动精度。
    private final NumFactory superPrecisionFunc = DecimalNumFactory.getInstance(256);
    // 基于 SUPER_PRECISION_STRING 的长度自动设置精度（120）
    private final NumFactory precisionFunc = DecimalNumFactory.getInstance(120);
    private final NumFactory precision32Func = DecimalNumFactory.getInstance(32);
    private final NumFactory doubleFunc = DoubleNumFactory.getInstance();
    private final NumFactory lowPrecisionFunc = DecimalNumFactory.getInstance(3);

    private BarSeries superPrecisionSeries;
    private BarSeries precisionSeries;
    private BarSeries precision32Series;
    private BarSeries doubleSeries;
    private BarSeries lowPrecisionSeries;

    private Indicator<Num> superPrecisionIndicator;
    private Indicator<Num> precisionIndicator;
    private Indicator<Num> precision32Indicator;
    private Indicator<Num> doubleIndicator;
    private Indicator<Num> lowPrecisionIndicator;

    @Test
    public void floorAndCeilingPreserveLargeValuesAndContext() {
        MathContext context = new MathContext(50);
        DecimalNum positive = DecimalNum.valueOf(new BigDecimal("123456789012345678901234567890.9"), context);
        DecimalNum negative = DecimalNum.valueOf(new BigDecimal("-123456789012345678901234567890.9"), context);

        DecimalNum positiveFloor = (DecimalNum) positive.floor();
        DecimalNum negativeFloor = (DecimalNum) negative.floor();
        assertEquals(new BigDecimal("123456789012345678901234567890"), positiveFloor.getDelegate());
        assertEquals(new BigDecimal("123456789012345678901234567891"), positive.ceil().bigDecimalValue());
        assertEquals(new BigDecimal("-123456789012345678901234567891"), negativeFloor.getDelegate());
        assertEquals(new BigDecimal("-123456789012345678901234567890"), negative.ceil().bigDecimalValue());
        assertEquals(context, positiveFloor.getMathContext());
        assertEquals(context, negativeFloor.getMathContext());
    }

    @Test
    public void testPowNaNExponentReturnsNaN() {
        final Num x = DecimalNum.valueOf(2);
        assertTrue(x.pow(NaN.NaN).isNaN());
    }

    @Test
    public void testPowNegativeBaseFractionalExponentReturnsNaN() {
        final Num x = DecimalNum.valueOf(-4);
        final Num n = DecimalNum.valueOf(0.5);
        assertTrue(x.pow(n).isNaN());
    }

    @Test
    public void testPowZeroBaseNegativeExponentReturnsNaN() {
        final Num zero = DecimalNum.valueOf(0);
        final Num n = DecimalNum.valueOf(-0.5);
        assertTrue(zero.pow(n).isNaN());
    }

    @Test
    public void testPowPrimitiveNaNOrInfiniteExponentReturnsNaN() {
        final Num x = DecimalNum.valueOf(2);
        assertTrue(x.pow(DoubleNum.valueOf(Double.NaN)).isNaN());
        assertTrue(x.pow(DoubleNum.valueOf(Double.POSITIVE_INFINITY)).isNaN());
    }

    @Test
    public void testPowNegativeBaseNegativeFractionalExponentAtUnlimitedPrecisionReturnsNaN() {
        final Num x = DecimalNum.valueOf(BigDecimal.valueOf(-4), MathContext.UNLIMITED);
        final Num n = DecimalNum.valueOf(BigDecimal.valueOf(-2.5), MathContext.UNLIMITED);
        assertTrue(x.pow(n).isNaN());
    }

    @Test
    public void testPowNegativeWholeExponentAtUnlimitedPrecisionReturnsReciprocal() {
        final Num two = DecimalNum.valueOf(BigDecimal.valueOf(2), MathContext.UNLIMITED);
        final Num minusOne = DecimalNum.valueOf(BigDecimal.valueOf(-1), MathContext.UNLIMITED);
        final Num minusTwo = DecimalNum.valueOf(BigDecimal.valueOf(-2), MathContext.UNLIMITED);

        assertEquals(0, new BigDecimal("0.5").compareTo(new BigDecimal(two.pow(minusOne).toString())));
        assertEquals(0, new BigDecimal("0.25").compareTo(new BigDecimal(two.pow(minusTwo).toString())));
        // 1/3 不会终止；取倒数时会进行四舍五入处理，而不是直接舍入。
        final Num three = DecimalNum.valueOf(BigDecimal.valueOf(3), MathContext.UNLIMITED);
        assertTrue(!three.pow(minusOne).isNaN());
    }

    @Test
    public void testPowOverflowExponentReturnsNaN() {
        final Num two = DecimalNum.valueOf("2");
        assertTrue(two.pow(DecimalNum.valueOf(SUPER_PRECISION_LARGE_STRING)).isNaN());
        assertTrue(two.pow(1_000_000_000).isNaN());
        assertTrue(DecimalNum.valueOf("0").pow(-1).isNaN());
    }

    @Test
    public void testRemainderByZeroReturnsNaN() {
        assertTrue(DecimalNum.valueOf("5").remainder(DecimalNum.valueOf("0")).isNaN());
    }

    @Test
    public void testFactoryNumOfNonFiniteReturnsNaN() {
        NumFactory factory = DecimalNumFactory.getInstance();
        assertTrue(factory.numOf(Double.NaN).isNaN());
        assertTrue(factory.numOf(Double.POSITIVE_INFINITY).isNaN());
        assertTrue(factory.numOf(Float.NEGATIVE_INFINITY).isNaN());
    }

    @Test
    public void testPowLargeBase() {
        final Num x = DecimalNum.valueOf(SUPER_PRECISION_STRING);
        final Num n = DecimalNum.valueOf("512");
        final Num result = x.pow(n);
        assertNumEquals(DecimalNum.valueOf(
                "71724632698264595311439425390811606219342673848.4006139819755840062853530122432564321605895163413448768150879157699962725"),
                result);
        assertEquals(120, ((BigDecimal) result.getDelegate()).precision());
        assertEquals(120, ((DecimalNum) result).getMathContext().getPrecision());
    }

    @Test
    @Timeout(value = 2000, unit = TimeUnit.MILLISECONDS)
    public void testPowLargeFractionalExponentStaysWithinPrecision() {
        // 将短周期延长至一年，使得收益率约为 1/年；该指数的整个部分必须以工作精度进行计算，而不是精确计算。
        final Num x = precision32Func.numOf("1.01");
        final Num result = x.pow(precision32Func.numOf("262800.5"));
        final BigDecimal power = (BigDecimal) result.getDelegate();
        assertEquals(32, power.precision());
        // log10(1.01^262800.5) = 1135.6…，因此首位数字为 10^1135。
        assertEquals(1135, power.precision() - power.scale() - 1);
    }

    @Test
    public void testPowNegativeFractionalExponent() {
        final Num x = precision32Func.numOf("4");
        assertNumEquals(precision32Func.numOf("0.03125"), x.pow(precision32Func.numOf("-2.5")));
    }

    @Test
    public void testPowWholeNumExponentKeepsUnlimitedPrecisionExact() {
        final NumFactory unlimited = DecimalNumFactory.getInstance(MathContext.UNLIMITED);
        final BigDecimal base = new BigDecimal("1.23456789012345678901");
        final Num powered = unlimited.numOf(base).pow(unlimited.numOf(3));

        assertEquals(0, base.pow(3).compareTo((BigDecimal) powered.getDelegate()));
    }

    @Test
    public void decimalNumTest() {
        init();
        test();
    }

    private void init() {
        final Duration timePeriod = Duration.ofDays(1);
        Instant endTime = Instant.now();
        final double[] deltas = { 20.8, 30.1, -15.3, 10.2, -16.7, -9.8 };
        Num superPrecisionNum = FIRST_SUPER_PRECISION_NUM;
        this.superPrecisionSeries = new BaseBarSeriesBuilder().withName("superPrecision")
                .withNumFactory(this.superPrecisionFunc)
                .build();
        this.precisionSeries = new BaseBarSeriesBuilder().withName("precision")
                .withNumFactory(this.precisionFunc)
                .build();
        this.precision32Series = new BaseBarSeriesBuilder().withName("precision32")
                .withNumFactory(this.precision32Func)
                .build();
        this.doubleSeries = new BaseBarSeriesBuilder().withName("double").withNumFactory(this.doubleFunc).build();
        this.lowPrecisionSeries = new BaseBarSeriesBuilder().withName("lowPrecision")
                .withNumFactory(this.lowPrecisionFunc)
                .build();

        for (int i = 0; i < NUMBARS; i++) {
            this.superPrecisionSeries.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(endTime)
                    .openPrice(superPrecisionNum.toString())
                    .closePrice(superPrecisionNum.toString())
                    .highPrice(superPrecisionNum.toString())
                    .lowPrice(superPrecisionNum.toString())
                    .volume("0")
                    .amount("0")
                    .trades("0")
                    .add();
            this.precisionSeries.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(endTime)
                    .openPrice(superPrecisionNum.toString())
                    .closePrice(superPrecisionNum.toString())
                    .highPrice(superPrecisionNum.toString())
                    .lowPrice(superPrecisionNum.toString())
                    .amount("0")
                    .volume("0")
                    .trades("0")
                    .add();
            this.precision32Series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(endTime)
                    .openPrice(superPrecisionNum.toString())
                    .closePrice(superPrecisionNum.toString())
                    .highPrice(superPrecisionNum.toString())
                    .lowPrice(superPrecisionNum.toString())
                    .amount("0")
                    .volume("0")
                    .trades("0")
                    .add();
            this.doubleSeries.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(endTime)
                    .openPrice(superPrecisionNum.toString())
                    .closePrice(superPrecisionNum.toString())
                    .highPrice(superPrecisionNum.toString())
                    .lowPrice(superPrecisionNum.toString())
                    .amount("0")
                    .volume("0")
                    .trades("0")
                    .add();
            this.lowPrecisionSeries.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(endTime)
                    .openPrice(superPrecisionNum.toString())
                    .closePrice(superPrecisionNum.toString())
                    .highPrice(superPrecisionNum.toString())
                    .lowPrice(superPrecisionNum.toString())
                    .amount("0")
                    .volume("0")
                    .trades("0")
                    .add();
            endTime = endTime.plus(timePeriod);
            superPrecisionNum = superPrecisionNum.plus(DecimalNum.valueOf(deltas[i % 6]));
        }

    }

    public void test() {
        final Num num = this.superPrecisionFunc.numOf(new BigDecimal(SUPER_PRECISION_STRING));
        // 获取 MathContext 中的最大精度
        assertEquals(256, ((DecimalNum) num).getMathContext().getPrecision());
        // 从委托中获取自动精度。
        assertEquals(120, ((BigDecimal) num.getDelegate()).precision());

        assertEquals(120, ((BigDecimal) FIRST_SUPER_PRECISION_NUM.getDelegate()).precision());
        assertEquals(120, (((DecimalNum) FIRST_SUPER_PRECISION_NUM).getMathContext().getPrecision()));
        assertEquals(120, ((BigDecimal) this.superPrecisionSeries.getBar(0).getClosePrice().getDelegate()).precision());
        assertEquals(120, ((BigDecimal) this.precisionSeries.getBar(0).getClosePrice().getDelegate()).precision());
        assertEquals(17, (new BigDecimal(this.doubleSeries.getBar(0).getClosePrice().toString())).precision());
        assertEquals(3, (new BigDecimal(this.lowPrecisionSeries.getBar(0).getClosePrice().toString())).precision());

        assertNumEquals(DecimalNum.valueOf(
                "1.23456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890"),
                this.superPrecisionSeries.getBar(0).getClosePrice());
        assertNumEquals(DecimalNum.valueOf(
                "1.23456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890"),
                this.precisionSeries.getBar(0).getClosePrice());
        assertNumEquals(DecimalNum.valueOf("1.2345678901234567890123456789012"),
                this.precision32Series.getBar(0).getClosePrice());
        assertNumEquals(DecimalNum.valueOf("1.2345678901234567"),
                DecimalNum.valueOf(this.doubleSeries.getBar(0).getClosePrice().toString()));
        assertNumEquals(DecimalNum.valueOf("1.23"), this.lowPrecisionSeries.getBar(0).getClosePrice());

        final Indicator<Num> superPrecisionClose = new ClosePriceIndicator(this.superPrecisionSeries);
        final Indicator<Num> precisionClose = new ClosePriceIndicator(this.precisionSeries);
        final Indicator<Num> precision32Close = new ClosePriceIndicator(this.precision32Series);
        final Indicator<Num> doubleClose = new ClosePriceIndicator(this.doubleSeries);
        final Indicator<Num> lowPrecisionClose = new ClosePriceIndicator(this.lowPrecisionSeries);

        this.superPrecisionIndicator = new RSIIndicator(superPrecisionClose, 200);
        this.precisionIndicator = new RSIIndicator(precisionClose, 200);
        this.precision32Indicator = new RSIIndicator(precision32Close, 200);
        this.doubleIndicator = new RSIIndicator(doubleClose, 200);
        this.lowPrecisionIndicator = new RSIIndicator(lowPrecisionClose, 200);

        calculateSuperPrecision();
        calculatePrecision();
        calculatePrecision32();
        calculateDouble();
        calculateLowPrecision();

        // 与 SuperPrecision 相关的准确性
        assertIndicatorEqualsAfterUnstablePeriod(this.superPrecisionIndicator, this.precisionIndicator,
                DecimalNum.valueOf(
                        "0.00000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000001"));
        assertIndicatorNotEquals(this.superPrecisionIndicator, this.precisionIndicator, DecimalNum.valueOf(
                "0.000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000001"));
        assertIndicatorEqualsAfterUnstablePeriod(this.superPrecisionIndicator, this.precision32Indicator,
                DecimalNum.valueOf("0.0000000000000000000000000001"));
        assertIndicatorNotEquals(this.superPrecisionIndicator, this.precision32Indicator,
                DecimalNum.valueOf("0.00000000000000000000000000001"));
        assertIndicatorEqualsAfterUnstablePeriod(this.superPrecisionIndicator, this.doubleIndicator,
                DecimalNum.valueOf("0.000000000001"));
        assertIndicatorNotEquals(this.superPrecisionIndicator, this.doubleIndicator,
                DecimalNum.valueOf("0.0000000000001"));
        assertIndicatorEqualsAfterUnstablePeriod(this.superPrecisionIndicator, this.lowPrecisionIndicator,
                DecimalNum.valueOf("4"));
        assertIndicatorNotEquals(this.superPrecisionIndicator, this.lowPrecisionIndicator, DecimalNum.valueOf("3.6"));
        // 与精度相关的准确性
        assertIndicatorEqualsAfterUnstablePeriod(this.precisionIndicator, this.precision32Indicator,
                DecimalNum.valueOf("0.0000000000000000000000000001"));
        assertIndicatorNotEquals(this.precisionIndicator, this.precision32Indicator,
                DecimalNum.valueOf("0.00000000000000000000000000001"));
        assertIndicatorEqualsAfterUnstablePeriod(this.precisionIndicator, this.doubleIndicator,
                DecimalNum.valueOf("0.000000000001"));
        assertIndicatorNotEquals(this.precisionIndicator, this.doubleIndicator, DecimalNum.valueOf("0.0000000000001"));
        assertIndicatorEqualsAfterUnstablePeriod(this.precisionIndicator, this.lowPrecisionIndicator,
                DecimalNum.valueOf("4"));
        assertIndicatorNotEquals(this.precisionIndicator, this.lowPrecisionIndicator, DecimalNum.valueOf("3.6"));
        // 与 Precision32 相关的准确性
        assertIndicatorEqualsAfterUnstablePeriod(this.precision32Indicator, this.doubleIndicator,
                DecimalNum.valueOf("0.000000000001"));
        assertIndicatorNotEquals(this.precision32Indicator, this.doubleIndicator,
                DecimalNum.valueOf("0.0000000000001"));
        assertIndicatorEqualsAfterUnstablePeriod(this.precision32Indicator, this.lowPrecisionIndicator,
                DecimalNum.valueOf("4"));
        assertIndicatorNotEquals(this.precision32Indicator, this.lowPrecisionIndicator, DecimalNum.valueOf("3.6"));
        // 准确性相对于双精度数值而言较低。
        assertIndicatorEqualsAfterUnstablePeriod(this.doubleIndicator, this.lowPrecisionIndicator,
                DecimalNum.valueOf("4"));
        assertIndicatorNotEquals(this.doubleIndicator, this.lowPrecisionIndicator, DecimalNum.valueOf("3.6"));

        // 这有助于进行内存快照操作
        // Thread.sleep(1000000);
    }

    // 为内存/CPU 分析，分别使用不同的方法

    private void calculateSuperPrecision() {
        final Indicator<Num> indicator = this.superPrecisionIndicator;
        for (int i = indicator.getBarSeries().getBeginIndex(); i < indicator.getBarSeries().getEndIndex(); i++) {
            indicator.getValue(i);
        }
    }

    private void calculatePrecision() {
        final Indicator<Num> indicator = this.precisionIndicator;
        for (int i = indicator.getBarSeries().getBeginIndex(); i < indicator.getBarSeries().getEndIndex(); i++) {
            indicator.getValue(i);
        }
    }

    private void calculatePrecision32() {
        final Indicator<Num> indicator = this.precision32Indicator;
        for (int i = indicator.getBarSeries().getBeginIndex(); i < indicator.getBarSeries().getEndIndex(); i++) {
            indicator.getValue(i);
        }
    }

    private void calculateDouble() {
        final Indicator<Num> indicator = this.doubleIndicator;
        for (int i = indicator.getBarSeries().getBeginIndex(); i < indicator.getBarSeries().getEndIndex(); i++) {
            indicator.getValue(i);
        }
    }

    private void calculateLowPrecision() {
        final Indicator<Num> indicator = this.lowPrecisionIndicator;
        for (int i = indicator.getBarSeries().getBeginIndex(); i < indicator.getBarSeries().getEndIndex(); i++) {
            indicator.getValue(i);
        }
    }

    private void assertIndicatorEqualsAfterUnstablePeriod(Indicator<Num> expected, Indicator<Num> actual, Num delta) {
        int startIndex = Math.max(expected.getBarSeries().getBeginIndex(),
                Math.max(actual.getBarSeries().getBeginIndex(),
                        Math.max(expected.getCountOfUnstableBars(), actual.getCountOfUnstableBars())));
        int endIndex = Math.min(expected.getBarSeries().getEndIndex(), actual.getBarSeries().getEndIndex());

        for (int i = startIndex; i <= endIndex; i++) {
            Num expectedValue = expected.getValue(i);
            Num actualValue = actual.getValue(i);

            if (expectedValue.isNaN() || actualValue.isNaN()) {
                if (!(expectedValue.isNaN() && actualValue.isNaN())) {
                    throw new AssertionError(String.format("Failed at index %s: expected %s but actual was %s", i,
                            expectedValue, actualValue));
                }
                continue;
            }

            Num exp = DecimalNum.valueOf(expectedValue.toString());
            Num act = DecimalNum.valueOf(actualValue.toString());
            Num difference = exp.minus(act).abs();
            if (difference.isGreaterThan(delta)) {
                throw new AssertionError(
                        String.format("Failed at index %s: expected %s but actual was %s", i, exp, act));
            }
        }
    }

    @Test
    public void testValueOfForFloatNaNShouldThrowNumberFormatException() {
        assertThrows(NumberFormatException.class, () -> {
            DecimalNum.valueOf(Float.NaN);
        });
    }

    @Test
    public void testValueOfForDoubleNaNShouldThrowNumberFormatException() {
        assertThrows(NumberFormatException.class, () -> {
            DecimalNum.valueOf(Double.NaN);
        });
    }

    @Test
    public void testEqualsDecimalNumWithDoubleNum() {
        final DoubleNum doubleNum = DoubleNum.valueOf(3.0);
        final DecimalNum decimalNum = DecimalNum.valueOf(3.0);

        assertNotEquals(decimalNum, doubleNum);
    }

    @Test
    public void testEqualsHashCodeContractAcrossScales() {
        final DecimalNum num1 = DecimalNum.valueOf("1.0");
        final DecimalNum num2 = DecimalNum.valueOf("1.00");

        assertEquals(num1, num2);
        assertEquals(num1.hashCode(), num2.hashCode());
    }

    @Test
    public void testHashSetLookupAcrossScales() {
        final HashSet<DecimalNum> nums = new HashSet<>();
        nums.add(DecimalNum.valueOf("1.0"));

        assertTrue(nums.contains(DecimalNum.valueOf("1.00")));
    }

    @Test
    public void testZeroEquals() {
        final Num num1 = DecimalNum.valueOf(-0.0);
        final Num num2 = DecimalNum.valueOf(0.0);

        assertTrue(num1.isEqual(num2));
    }

    @Test
    public void testExpZero() {
        final Num zero = DecimalNum.valueOf(0);
        final Num result = zero.exp();
        assertNumEquals(1, result);
    }

    @Test
    public void testExpOne() {
        final Num one = DecimalNum.valueOf(1);
        final Num result = one.exp();
        // e ≈ 2.718281828459046（默认精度为四舍五入）
        assertNumEquals("2.718281828459046", result);
    }

    @Test
    public void testExpNegativeOne() {
        final Num negOne = DecimalNum.valueOf(-1);
        final Num result = negOne.exp();
        // e^-1 ≈ 0.3678794411714424（采用默认精度进行四舍五入）
        assertNumEquals("0.3678794411714424", result);
    }

    @Test
    public void testExpTwo() {
        final Num two = DecimalNum.valueOf(2);
        final Num result = two.exp();
        // e^2 ≈ 7.389056098930649（采用默认精度进行四舍五入）
        assertNumEquals("7.389056098930649", result);
    }

    @Test
    public void testExpHighPrecision() {
        final NumFactory highPrecisionFactory = DecimalNumFactory.getInstance(40);
        final Num one = highPrecisionFactory.one();
        final Num result = one.exp();
        // 以 40 位小数的精度表示
        assertNumEquals("2.718281828459045235360287471352662497761", result);
    }

    @Test
    public void testExpSmallValue() {
        final Num small = DecimalNum.valueOf("0.1");
        final Num result = small.exp();
        // e^0.1 ≈ 1.1051709180756477
        assertNumEquals("1.1051709180756477", result);
    }

    @Test
    public void testSqrtSubnormalAndExactContexts() {
        // 低于正常数的 4E-324，RoundingMode.UNNECESSARY
        MathContext mcUnnecessary = new MathContext(16, java.math.RoundingMode.UNNECESSARY);
        Num subnormalNum = DecimalNum.valueOf("4E-324", mcUnnecessary);
        assertNumEquals(DecimalNum.valueOf("2E-162", mcUnnecessary), subnormalNum.sqrt());

        // 低于正常数的 4E-324，对应 MathContext.UNLIMITED
        Num subnormalUnlimited = DecimalNum.valueOf("4E-324", MathContext.UNLIMITED);
        assertNumEquals(DecimalNum.valueOf("2E-162", MathContext.UNLIMITED), subnormalUnlimited.sqrt());

        // 使用 MathContext 进行非精确平方根计算时，将采用默认精度
        Num twoUnlimited = DecimalNum.valueOf("2", MathContext.UNLIMITED);
        assertNumEquals(DecimalNum.valueOf("1.414213562373095"), twoUnlimited.sqrt());

        // 精确的平方根，MathContext.UNLIMITED
        Num fourUnlimited = DecimalNum.valueOf("4", MathContext.UNLIMITED);
        assertNumEquals(DecimalNum.valueOf("2", MathContext.UNLIMITED), fourUnlimited.sqrt());
    }

    @Test
    public void testExpLargeValue() {
        final Num large = DecimalNum.valueOf(10);
        final Num result = large.exp();
        // e^10 ≈ 22026.46579480673（采用默认精度四舍五入）
        assertNumEquals("22026.46579480673", result);
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    public void unlimitedPrecisionPowersAreBoundedInSize() {
        final DecimalNum two = DecimalNum.valueOf(BigDecimal.valueOf(2), MathContext.UNLIMITED);

        assertTrue(two.pow(999_999_999).isNaN());
        assertTrue(two.pow(DecimalNum.valueOf(BigDecimal.valueOf(999_999_999), MathContext.UNLIMITED)).isNaN());
        assertNumEquals("1024", two.pow(10));
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    public void unlimitedPrecisionNegativePowersRoundInsteadOfExpanding() {
        final DecimalNum two = DecimalNum.valueOf(BigDecimal.valueOf(2), MathContext.UNLIMITED);

        final Num tiny = two.pow(-999_999_999);
        final Num viaNum = two.pow(DecimalNum.valueOf(BigDecimal.valueOf(-999_999_999), MathContext.UNLIMITED));

        assertTrue(tiny.isPositive());
        assertEquals(tiny, viaNum);
        assertNumEquals("0.25", two.pow(-2));
    }

    @Test
    public void hashCodeHandlesScalesWhoseStrippedFormOverflows() {
        final DecimalNum huge = DecimalNum.valueOf(new BigDecimal(java.math.BigInteger.TEN, Integer.MIN_VALUE),
                MathContext.UNLIMITED);
        final DecimalNum same = DecimalNum.valueOf(new BigDecimal(java.math.BigInteger.valueOf(100), Integer.MIN_VALUE),
                MathContext.UNLIMITED);
        final DecimalNum sameShifted = DecimalNum.valueOf(
                new BigDecimal(java.math.BigInteger.valueOf(1000), Integer.MIN_VALUE + 1), MathContext.UNLIMITED);

        assertNotEquals(huge.hashCode(), same.hashCode());
        assertEquals(same, sameShifted);
        assertEquals(same.hashCode(), sameShifted.hashCode());
    }

    @Test
    public void testSerializationRoundTrip() throws Exception {
        final DecimalNum original = DecimalNum.valueOf("123.456789");
        final DecimalNum restored = (DecimalNum) deserialize(serialize(original));
        assertEquals(original, restored);
        assertEquals(original.getMathContext(), restored.getMathContext());
        assertEquals(original.getDelegate(), restored.getDelegate());
    }

    @Test
    public void testDeserializationRejectsNullDelegate() {
        final SerializedDecimalNumState state = new SerializedDecimalNumState(null, MathContext.DECIMAL64);
        assertThrows(InvalidObjectException.class, () -> restoreState(state));
    }

    @Test
    public void testDeserializationRejectsNullMathContext() {
        final SerializedDecimalNumState state = new SerializedDecimalNumState(BigDecimal.TEN, null);
        assertThrows(InvalidObjectException.class, () -> restoreState(state));
    }

    private static byte[] serialize(final Object value) throws IOException {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
            out.flush();
            return bytes.toByteArray();
        }
    }

    private static Object deserialize(final byte[] bytes) throws IOException, ClassNotFoundException {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            return in.readObject();
        }
    }

    private static Object restoreState(final SerializedDecimalNumState state) throws Exception {
        final byte[] bytes = serialize(state);
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes)) {
            @Override
            protected ObjectStreamClass readClassDescriptor() throws IOException, ClassNotFoundException {
                ObjectStreamClass descriptor = super.readClassDescriptor();
                return descriptor.getName().equals(SerializedDecimalNumState.class.getName())
                        ? ObjectStreamClass.lookup(DecimalNum.class)
                        : descriptor;
            }
        }) {
            return input.readObject();
        }
    }

    private static final class SerializedDecimalNumState implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;
        private final BigDecimal delegate;
        private final MathContext mathContext;

        private SerializedDecimalNumState(final BigDecimal delegate, final MathContext mathContext) {
            this.delegate = delegate;
            this.mathContext = mathContext;
        }
    }

}
