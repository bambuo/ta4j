/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 对 {@link BlockBootstrapNulls} 成员生成的单元测试，以及返回计算边缘情况的测试，这些边缘情况位于双范围之外。
 */
class BlockBootstrapNullsTest {

    @Test
    void memberClosesStayFiniteWhenSampledReturnSpansDoubleRange() {
        // exp(ln(MAX/MIN))本身超出了双精度数的范围；重构必须通过累积的 log-close 结构，以防止有限的源路径出现无限 close（或下游的
        // NaN）在空成员中。
        final BarSeries source = new BaseBarSeriesBuilder().withName("member-overflow")
                .withNumFactory(DoubleNumFactory.getInstance())
                .build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        final double[] closes = { Double.MIN_VALUE, Double.MAX_VALUE };
        for (int index = 0; index < closes.length; index++) {
            final Num close = DoubleNum.valueOf(closes[index]);
            source.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close)
                    .lowPrice(close)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }

        // 两根 K 线 -> 相当于一次对数收益率，所以每个成员都会绘制它。
        for (final BarSeries member : BlockBootstrapNulls.generate(source, 1, 8, 11L)) {
            for (int offset = 0; offset < 2; offset++) {
                final Num close = member.getBar(offset).getClosePrice();
                // 该合同是一个有限的正数闭合；一个等于 DoubleMAX_VALUE 本身的重构仍然是可以表示的。
                final double narrowed = close.doubleValue();
                assertTrue(Double.isFinite(narrowed) && narrowed > 0d,
                        "member close at bar " + offset + " not representable: " + close);
            }
        }
    }

    @Test
    void memberGenerationRejectsCumulativePathBeyondDoubleRange() {
        // 两个可单独表示的+598 收益在过去达到了双峰；
        // 第二步必须失败，以失败告终，而不是以无意义的失败呈现。
        final BarSeries source = source3Bar("cumulative-overflow");
        assertThrows(IllegalStateException.class,
                () -> BlockBootstrapNulls.generateMember(source, new double[] { 598.8d, 598.8d }, 8, 7L, 0));
    }

    @Test
    void memberGenerationKeepsRepresentableTinyCloseAfterSteepNegativeReturn() {
        final BarSeries source = doubleSeries("near-underflow-negative", Double.MAX_VALUE);
        final double returnToMinValue = Math.log(Double.MIN_VALUE) - Math.log(Double.MAX_VALUE);
        final BarSeries member = BlockBootstrapNulls.generateMember(source, new double[] { returnToMinValue }, 8, 7L,
                0);
        final double close = member.getBar(1).getClosePrice().doubleValue();
        assertTrue(Double.isFinite(close) && close > 0d, "representable tiny close was lost: " + close);
    }

    @Test
    void memberGenerationRejectsSteepNegativeReturnBelowDoubleRange() {
        // 从微小的起点开始，一个急剧的负面样本收益率逐渐积累到较低的水平
        // 双范围；直接负指数运算仍会向下溢至零，因此必须拒绝该结果，而不是记录一个非正的接近值。
        final BarSeries source = doubleSeries("steep-negative", Double.MIN_VALUE);
        assertThrows(IllegalStateException.class,
                () -> BlockBootstrapNulls.generateMember(source, new double[] { -3000d }, 8, 7L, 0));
    }

    @Test
    void memberClosesStayRepresentableOnFlatMinValueSource() {
        // 一个平坦的 MIN_VALUE 来源产生零收益率；每个成员关闭值等于
        // MIN_VALUE。累计的对数关闭值接近-744，但直接乘积是可表示的，并且必须战胜崩溃后的 fallback。
        final BarSeries source = doubleSeries("flat-min", Double.MIN_VALUE);
        for (final BarSeries member : BlockBootstrapNulls.generate(source, 1, 8, 13L)) {
            for (int offset = 0; offset < member.getBarCount(); offset++) {
                final double close = member.getBar(offset).getClosePrice().doubleValue();
                assertTrue(Double.isFinite(close) && close > 0d,
                        "member close at bar " + offset + " not representable: " + close);
            }
        }
    }

    @Test
    void intrabarScalingStaysFiniteWhenProductOverflows() {
        // 即使数学上精确缩放的值可以表示，memberClose 这个数值仍然会溢出：先计算比例，然后再进行乘法。
        final Num scaled = BlockBootstrapNulls.scaled(DoubleNum.valueOf(1e308), DoubleNum.valueOf(Double.MAX_VALUE),
                DoubleNum.valueOf(Double.MAX_VALUE));
        assertEquals(1e308d, scaled.doubleValue(), 1e292d);
    }

    @Test
    void intrabarScalingRetriesAfterRatioOverflow() {
        final Num scaled = BlockBootstrapNulls.scaled(DoubleNum.valueOf(Double.MAX_VALUE),
                DoubleNum.valueOf(Double.MIN_VALUE), DoubleNum.valueOf(Double.MIN_VALUE));

        assertEquals(Double.MAX_VALUE, scaled.doubleValue());
    }

    @Test
    void intrabarScalingClampsPositiveUnderflowToClose() {
        final Num scaled = BlockBootstrapNulls.scaled(DoubleNum.valueOf(Double.MIN_VALUE),
                DoubleNum.valueOf(Double.MAX_VALUE), DoubleNum.valueOf(Double.MIN_VALUE));

        assertEquals(Double.MIN_VALUE, scaled.doubleValue());
    }

    @Test
    void memberBarsPreserveSubnormalScaledWicks() {
        final BarSeries source = new BaseBarSeriesBuilder().withName("subnormal-wick")
                .withNumFactory(DoubleNumFactory.getInstance())
                .build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        final Num close = DoubleNum.valueOf(Double.MAX_VALUE);
        source.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(start.plus(Duration.ofDays(1)))
                .openPrice(close)
                .highPrice(close)
                .lowPrice(close)
                .closePrice(close)
                .volume(1)
                .amount(close)
                .trades(1)
                .add();
        source.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(start.plus(Duration.ofDays(2)))
                .openPrice(close)
                .highPrice(close)
                .lowPrice(Double.MIN_VALUE)
                .closePrice(close)
                .volume(1)
                .amount(close)
                .trades(1)
                .add();

        final BarSeries member = BlockBootstrapNulls.generate(source, 1, 1, 19L).get(0);
        assertEquals(Double.MIN_VALUE, member.getBar(1).getLowPrice().doubleValue());
    }

    @Test
    void memberBarsKeepHighAndLowAroundScaledOpenAndClose() {
        final BarSeries source = new BaseBarSeriesBuilder().withName("scaled-ohlc-bounds")
                .withNumFactory(DoubleNumFactory.getInstance())
                .build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        final Num sourceClose = DoubleNum.valueOf(Double.MIN_VALUE);
        final Num scaledOpen = DoubleNum.valueOf(2d * Double.MIN_VALUE);
        source.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(start.plus(Duration.ofDays(1)))
                .openPrice(sourceClose)
                .highPrice(sourceClose)
                .lowPrice(sourceClose)
                .closePrice(sourceClose)
                .volume(1)
                .amount(sourceClose)
                .trades(1)
                .add();
        source.barBuilder()
                .timePeriod(Duration.ofDays(1))
                .endTime(start.plus(Duration.ofDays(2)))
                .openPrice(scaledOpen)
                .highPrice(Double.MAX_VALUE)
                .lowPrice(sourceClose)
                .closePrice(sourceClose)
                .volume(1)
                .amount(sourceClose)
                .trades(1)
                .add();

        final BarSeries member = BlockBootstrapNulls.generateMember(source,
                new double[] { -Math.log(Double.MIN_VALUE) }, 1, 23L, 0);
        final Bar bar = member.getBar(1);
        assertEquals(2d, bar.getOpenPrice().doubleValue());
        assertEquals(2d, bar.getHighPrice().doubleValue());
        assertEquals(1d, bar.getLowPrice().doubleValue());
        assertEquals(1d, bar.getClosePrice().doubleValue());
    }

    @Test
    void memberBarsStayFiniteOnFlatMaxValueSource() {
        // 所有平盘的 MAX_VALUE 源代码的 OHLC 值均等于其收盘价，因此
        // 内嵌比例因子必须恰好为 1；短路情况必须保证液滴数量有限，而不是无限增大到 MAX * MAX / MAX。
        final BarSeries source = doubleSeries("flat-max", Double.MAX_VALUE);
        for (final BarSeries member : BlockBootstrapNulls.generate(source, 1, 8, 17L)) {
            for (int offset = 0; offset < member.getBarCount(); offset++) {
                final Bar bar = member.getBar(offset);
                for (final Num price : new Num[] { bar.getOpenPrice(), bar.getHighPrice(), bar.getLowPrice(),
                        bar.getClosePrice() }) {
                    assertTrue(
                            price.isPositive()
                                    && (!(price.getDelegate() instanceof Double delegate) || Double.isFinite(delegate)),
                            "non-representable price " + price + " at bar " + offset);
                }
            }
        }
    }

    @Test
    void logReturnsRejectsNonFiniteDoubleNumClose() {
        // DoubleNumFactory 接受 POSITIVE_INFINITY，并且 isPositive() 为 true；
        // 在原始逻辑或分解后的对数能够运行之前就拒绝它。
        final BarSeries source = doubleSeries("infinite-close", Double.POSITIVE_INFINITY);
        assertThrows(IllegalArgumentException.class, () -> BlockBootstrapNulls.logReturns(source));
    }

    @Test
    void bootstrapAcceptsOrdinaryPricesFromBoundedFactory() {
        final NumFactory numFactory = new BoundedDoubleNumFactory();
        final BarSeries source = new BaseBarSeriesBuilder().withName("bounded-factory")
                .withNumFactory(numFactory)
                .build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < 2; index++) {
            final Num close = numFactory.numOf(100 + index);
            source.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close)
                    .lowPrice(close)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }

        final List<BarSeries> members = BlockBootstrapNulls.generate(source, 1, 2, 31L);

        assertEquals(2, members.size());
        for (final BarSeries member : members) {
            assertEquals(source.getBarCount(), member.getBarCount());
            assertTrue(member.getLastBar().getClosePrice().isPositive());
        }
    }

    private static BarSeries doubleSeries(final String name, final double close) {
        return doubleSeries(name, close, 2);
    }

    private static BarSeries source3Bar(final String name) {
        return doubleSeries(name, 1d, 3);
    }

    private static BarSeries doubleSeries(final String name, final double close, final int barCount) {
        final BarSeries series = new BaseBarSeriesBuilder().withName(name)
                .withNumFactory(org.ta4j.core.num.DoubleNumFactory.getInstance())
                .build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        final Num closeNum = DoubleNum.valueOf(close);
        for (int index = 1; index <= barCount; index++) {
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index)))
                    .openPrice(closeNum)
                    .highPrice(closeNum)
                    .lowPrice(closeNum)
                    .closePrice(closeNum)
                    .volume(1)
                    .amount(closeNum)
                    .trades(1)
                    .add();
        }
        return series;
    }

    @Test
    void bootstrapMemberShapeTravelsWithSampledReturns() {
        final BarSeries source = buildWickSeries();
        final List<BarSeries> members = BlockBootstrapNulls.generate(source, 3, 1, 7L);
        final BarSeries member = members.get(0);

        // 回归：使用 K 线来保持原始的时间顺序，因此
        // 每个成员都继承了真实序列的 K 线序列。每个成员的 K 线必须包含该持仓所对应的原始 K 线的 OHLC 比率。
        final double[] sourceReturns = new double[source.getBarCount() - 1];
        for (int offset = 1; offset < source.getBarCount(); offset++) {
            sourceReturns[offset - 1] = Math.log(source.getBar(offset).getClosePrice().doubleValue()
                    / source.getBar(offset - 1).getClosePrice().doubleValue());
        }
        boolean sawRelocatedShape = false;
        for (int offset = 1; offset < member.getBarCount(); offset++) {
            final double drawnReturn = Math.log(member.getBar(offset).getClosePrice().doubleValue()
                    / member.getBar(offset - 1).getClosePrice().doubleValue());
            int shapePosition = -1;
            for (int candidate = 0; candidate < sourceReturns.length; candidate++) {
                if (Math.abs(sourceReturns[candidate] - drawnReturn) < 1e-12) {
                    shapePosition = candidate + 1;
                    break;
                }
            }
            assertTrue(shapePosition >= 0, "member return not drawn from the observed tape at offset " + offset);
            final double expectedRatio = source.getBar(shapePosition).getHighPrice().doubleValue()
                    / source.getBar(shapePosition).getClosePrice().doubleValue();
            final double actualRatio = member.getBar(offset).getHighPrice().doubleValue()
                    / member.getBar(offset).getClosePrice().doubleValue();
            assertEquals(expectedRatio, actualRatio, 1e-9, "wick ratio not traveling with sampled return");
            final double chronologicalRatio = source.getBar(offset).getHighPrice().doubleValue()
                    / source.getBar(offset).getClosePrice().doubleValue();
            if (Math.abs(chronologicalRatio - actualRatio) > 1e-9) {
                sawRelocatedShape = true;
            }
        }
        assertTrue(sawRelocatedShape, "sampling never relocated a wick shape; test lost discriminating power");
    }

    @Test
    void logReturnsKeepTinyHighPrecisionMoves() {
        // 在 DecimalNum 中，1e30 -> 1e30+1 确实发生了变化，但其比值
        // 当双精度浮点数精确到 1.0 时，计算 Num 中的相对差异时，会保留 1e-30 的对数收益率，而不是记录为零。
        final String[] closes = { "1e30", "1000000000000000000000000000001", "1e30",
                "1000000000000000000000000000001" };
        final BarSeries source = new BaseBarSeriesBuilder().withName("tiny-decimal")
                .withNumFactory(DecimalNumFactory.getInstance())
                .build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < closes.length; index++) {
            final Num close = DecimalNum.valueOf(closes[index]);
            source.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close)
                    .lowPrice(close)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }

        final double[] returns = BlockBootstrapNulls.logReturns(source);
        assertEquals(3, returns.length);
        assertEquals(1e-30d, returns[0], 1e-45d);
        assertEquals(-1e-30d, returns[1], 1e-45d);
        assertEquals(1e-30d, returns[2], 1e-45d);
    }

    @Test
    void memberGenerationKeepsTinyDecimalMove() {
        final NumFactory numFactory = DecimalNumFactory.getInstance(40);
        final BarSeries source = new BaseBarSeriesBuilder().withName("tiny-decimal-member")
                .withNumFactory(numFactory)
                .build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        final Num close = numFactory.one();
        for (int index = 0; index < 2; index++) {
            source.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close)
                    .lowPrice(close)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }

        final BarSeries member = BlockBootstrapNulls.generateMember(source, new double[] { 1e-30d }, 1, 7L, 0);

        assertTrue(member.getBar(1).getClosePrice().isGreaterThan(member.getBar(0).getClosePrice()),
                "active DecimalNum exponentiation must preserve a tiny positive return");
    }

    @Test
    void expNumDerivesEulerBaseInActiveDecimalDomain() {
        // 一个整数形式的返回值遵循整数指数路径：分数部分没有任何贡献，只有欧拉底数会参与乘法运算。如果通过双精度浮点数（如
        // 2.718281828459045）来缩小底数范围，那么e^5 的值将偏差大约 4e-14——这种偏差在双精度比较中无法察觉，但在 DecimalNum
        // 的精度要求下却会导致致命的问题。
        final NumFactory numFactory = DecimalNumFactory.getInstance(40);
        final BarSeries source = new BaseBarSeriesBuilder().withName("integral-exp-decimal")
                .withNumFactory(numFactory)
                .build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        final Num close = numFactory.one();
        for (int index = 0; index < 2; index++) {
            source.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close)
                    .lowPrice(close)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }

        final BarSeries member = BlockBootstrapNulls.generateMember(source, new double[] { 5d }, 1, 7L, 0);

        // 精确到 5 到 40 位有效数字。
        final BigDecimal expected = new BigDecimal("148.4131591025766034211155800405522796235");
        final BigDecimal actual = (BigDecimal) member.getBar(1).getClosePrice().getDelegate();
        assertTrue(actual.subtract(expected).abs().compareTo(new BigDecimal("1e-25")) < 0,
                "integral exponent must reconstruct e^y from the active-domain Euler base: " + actual);
    }

    @Test
    void expNumHandlesWholeExponentsBeyondIntRange() {
        final NumFactory numFactory = DecimalNumFactory.getInstance(20);
        final BarSeries source = new BaseBarSeriesBuilder().withName("large-integral-exp-decimal")
                .withNumFactory(numFactory)
                .build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        final Num close = numFactory.one();
        for (int index = 0; index < 2; index++) {
            source.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close)
                    .lowPrice(close)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }

        final BarSeries member = BlockBootstrapNulls.generateMember(source, new double[] { 3_000_000_000d }, 1, 7L, 0);
        final BigDecimal actual = (BigDecimal) member.getBar(1).getClosePrice().getDelegate();
        assertTrue(actual.scale() < -1_000_000_000,
                "large integral exponent must not be truncated to int: " + actual.scale());
    }

    @Test
    void logReturnsSurviveRatiosBeyondDoubleRange() {
        // 从 1 跃升至 1e400 的单一 K 线没有有限的双比关系；幅度分解仍应得到±ln(1e400)，而不是……
        // +-无穷大，并且重建必须能够在 Num 中表示。
        final String[] closes = { "1", "1e400", "1" };
        final BarSeries source = new BaseBarSeriesBuilder().withName("beyond-double")
                .withNumFactory(DecimalNumFactory.getInstance())
                .build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < closes.length; index++) {
            final Num close = DecimalNum.valueOf(closes[index]);
            source.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close)
                    .lowPrice(close)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }

        final double[] returns = BlockBootstrapNulls.logReturns(source);
        final double expected = 400 * Math.log(10);
        assertEquals(expected, returns[0], 1e-9d);
        assertEquals(-expected, returns[1], 1e-9d);

        final BarSeries member = BlockBootstrapNulls.generate(source, 2, 1, 7L).get(0);
        final Num jump = member.getBar(1).getClosePrice().dividedBy(member.getBar(0).getClosePrice());
        assertTrue(jump.isPositive());
    }

    @Test
    void logReturnsTerminateWhenDoubleNumRatioOverflows() {
        // MIN_VALUE -> MAX_VALUE 已经超过了 DoubleNum 的比例；
        // 分解后的关闭日志的差异必须以有限值结束，而不是永远延续到无限的数值。
        final BarSeries source = new BaseBarSeriesBuilder().withName("double-overflow")
                .withNumFactory(org.ta4j.core.num.DoubleNumFactory.getInstance())
                .build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        final double[] closes = { Double.MIN_VALUE, Double.MAX_VALUE, Double.MIN_VALUE };
        for (int index = 0; index < closes.length; index++) {
            final Num close = org.ta4j.core.num.DoubleNum.valueOf(closes[index]);
            source.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(close)
                    .highPrice(close)
                    .lowPrice(close)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }

        final double[] returns = BlockBootstrapNulls.logReturns(source);
        final double expected = Math.log(Double.MAX_VALUE) - Math.log(Double.MIN_VALUE);
        assertEquals(expected, returns[0], 1e-6d);
        assertEquals(-expected, returns[1], 1e-6d);
    }

    @Test
    void bootstrapStaysInNumDomainForHugeDecimalPrices() {
        // 超出双精度范围时：在 Num 域中，返回比率保持有限，而双精度缩小通常用于产生无穷大，并因 positivity 失败而终止生成。
        final String[] closes = { "1e400", "2e400", "1e400", "2e400", "1e400", "2e400", "1e400", "2e400" };
        final BarSeries source = new BaseBarSeriesBuilder().withName("huge-decimal")
                .withNumFactory(DecimalNumFactory.getInstance())
                .build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < closes.length; index++) {
            final Num close = DecimalNum.valueOf(closes[index]);
            final Num open = close.multipliedBy(DecimalNum.valueOf("0.99"));
            source.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(open)
                    .highPrice(close)
                    .lowPrice(open)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }

        final BarSeries member = BlockBootstrapNulls.generate(source, 3, 1, 7L).get(0);
        assertEquals(source.getBarCount(), member.getBarCount());
        for (int offset = 1; offset < member.getBarCount(); offset++) {
            final double ratio = member.getBar(offset)
                    .getClosePrice()
                    .dividedBy(member.getBar(offset - 1).getClosePrice())
                    .doubleValue();
            assertTrue(ratio == 2.0d || ratio == 0.5d, "unexpected member ratio " + ratio);
        }
    }

    private static final class BoundedDoubleNumFactory implements NumFactory {

        private static final long serialVersionUID = 1L;
        private static final double MAXIMUM_INPUT = 1_000_000d;
        private static final DoubleNumFactory DELEGATE = DoubleNumFactory.getInstance();

        @Override
        public Num minusOne() {
            return DELEGATE.minusOne();
        }

        @Override
        public Num zero() {
            return DELEGATE.zero();
        }

        @Override
        public Num one() {
            return DELEGATE.one();
        }

        @Override
        public Num two() {
            return DELEGATE.two();
        }

        @Override
        public Num three() {
            return DELEGATE.three();
        }

        @Override
        public Num hundred() {
            return DELEGATE.hundred();
        }

        @Override
        public Num thousand() {
            return DELEGATE.thousand();
        }

        @Override
        public Num numOf(final Number number) {
            return numOf(number.toString());
        }

        @Override
        public Num numOf(final String number) {
            final double value = Double.parseDouble(number);
            if (!Double.isFinite(value) || Math.abs(value) > MAXIMUM_INPUT) {
                throw new IllegalArgumentException("value outside bounded test domain: " + number);
            }
            return DELEGATE.numOf(number);
        }
    }

    @Test
    void memberRegeneratesExactlyTheEnsembleMemberAtItsIndex() {
        final BarSeries source = buildWickSeries();
        final long seed = 77L;
        final List<BarSeries> ensemble = BlockBootstrapNulls.generate(source, 3, 4, seed);

        for (int memberIndex = 0; memberIndex < ensemble.size(); memberIndex++) {
            final BarSeries expected = ensemble.get(memberIndex);
            final BarSeries regenerated = BlockBootstrapNulls.member(source, 3, seed, memberIndex);
            assertEquals(expected.getBarCount(), regenerated.getBarCount());
            for (int index = expected.getBeginIndex(); index <= expected.getEndIndex(); index++) {
                final Bar expectedBar = expected.getBar(index);
                final Bar actualBar = regenerated.getBar(index);
                final String label = "member " + memberIndex + " bar " + index;
                assertEquals(expectedBar.getEndTime(), actualBar.getEndTime(), label);
                assertEquals(expectedBar.getOpenPrice(), actualBar.getOpenPrice(), label);
                assertEquals(expectedBar.getHighPrice(), actualBar.getHighPrice(), label);
                assertEquals(expectedBar.getLowPrice(), actualBar.getLowPrice(), label);
                assertEquals(expectedBar.getClosePrice(), actualBar.getClosePrice(), label);
            }
        }
        assertThrows(IllegalArgumentException.class, () -> BlockBootstrapNulls.member(source, 3, seed, -1));
        assertThrows(IllegalArgumentException.class, () -> BlockBootstrapNulls.member(source, 0, seed, 0));
    }

    /** 由形状传递断言共享的合成灯芯带 */
    private static BarSeries buildWickSeries() {
        final double[] closes = { 100, 101.5, 99.2, 104.1, 102.3, 107.8, 105.2, 110.9, 108.4, 113.6, 111.1, 116.9 };
        final BarSeries series = new BaseBarSeriesBuilder().withName("synthetic-wicks").build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < closes.length; index++) {
            final double close = closes[index];
            final double high = close * (1 + (index % 5 + 1) / 50.0);
            final double low = close * (1 - (index % 3 + 1) / 60.0);
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(low + (high - low) / 3)
                    .highPrice(high)
                    .lowPrice(low)
                    .closePrice(close)
                    .volume(1)
                    .amount(close)
                    .trades(1)
                    .add();
        }
        return series;
    }
}
