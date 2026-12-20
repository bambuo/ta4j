/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseStrategy;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Strategy;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.cost.ZeroCostModel;
import org.ta4j.core.indicators.helpers.FixedIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.rules.FixedRule;

public class ProcessCapabilityPositionSizerTest {

    private static final NumFactory DECIMAL_NUM_FACTORY = DecimalNumFactory.getInstance();

    private NumFactory numFactory = DoubleNumFactory.getInstance();

    private Num numOf(Number value) {
        return numFactory.numOf(value);
    }

    private void runWithNumFactory(NumFactory factory, Runnable test) {
        NumFactory previousFactory = numFactory;
        numFactory = factory;
        try {
            test.run();
        } finally {
            numFactory = previousFactory;
        }
    }

    @Test
    public void usesEntryIndexForSizing() {
        runWithNumFactory(DECIMAL_NUM_FACTORY, this::assertUsesEntryIndexForSizing);
        assertUsesEntryIndexForSizing();
    }

    private void assertUsesEntryIndexForSizing() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(series, numOf(0), numOf(5), numOf(15));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, 100, 10);

        // amount = baseAmount / (1 + max(0, statistic) / controlLimit)，计算结果
        // 在输入索引处，而不是在信号索引处。
        assertNumEquals(100, sizer.amount(context(series, 0, 0)));
        assertNumEquals(200.0 / 3.0, sizer.amount(context(series, 1, 1)));
        assertNumEquals(40, sizer.amount(context(series, 0, 2)));
    }

    @Test
    public void failsOpenOnNonFiniteStatistic() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(series, numOf(0), NaN.NaN, numOf(15));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, 100, 10);

        assertNumEquals(100, sizer.amount(context(series, 1, 1)));
    }

    @Test
    public void underflowReturnsEpsilonAmount() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(series, numOf(0), numOf(Double.MAX_VALUE));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, 100, Double.MIN_NORMAL);

        // DoubleNum: 统计数据 / controlLimit 无限延伸，逐渐崩溃
        // 衰减量降至零；在工厂阶段，调整器会将其调整到工厂预设的 epsilon 值，而不是在回测中输出一个非正值。
        assertNumEquals(numFactory.epsilon(), sizer.amount(context(series, 1, 1)));
    }

    @Test
    public void underflowFloorDoesNotExceedBaseAmount() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(series, numOf(0), numOf(Double.MAX_VALUE));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, Double.MIN_NORMAL, Double.MIN_NORMAL);

        // 衰减后的数值会趋于零，但 epsilon 的下限绝不能超过配置的基础数值。
        assertNumEquals(Double.MIN_NORMAL, sizer.amount(context(series, 1, 1)));
    }

    @Test
    public void acceptsControlLimitBeyondDoubleRangeForDecimalNum() {
        runWithNumFactory(DECIMAL_NUM_FACTORY, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
            FixedIndicator<Num> statistic = new FixedIndicator<>(series, DECIMAL_NUM_FACTORY.numOf(0),
                    DECIMAL_NUM_FACTORY.numOf(5));
            PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, 100, new BigDecimal("1e400"));
            PositionSizer bigIntegerSizer = new ProcessCapabilityPositionSizer(statistic, 100, BigInteger.TEN.pow(400));

            // DecimalNum 正好等于 1e400；分母 1 + 5/1e400 四舍五入后等于 1，从而保留了完整的基数金额。
            assertNumEquals(100, sizer.amount(context(series, 1, 1)));
            assertNumEquals(100, bigIntegerSizer.amount(context(series, 1, 1)));
        });
    }

    @Test
    public void limitOutsideCapabilityFactoryRangeSizesAgainstContextFactory() {
        // 即使能力工厂（DoubleNum）无法表示某个控制限，也必须接受只能通过尺寸上下文来表示的控制限（DecimalNum 上下文携带
        // 1e400）。在这种情况下，配置好的限号将无损保留，并在尺寸确定时通过上下文工厂进行转换，而不是与能力进行验证。
        // 工厂在构造方法中的范围。
        BarSeries capabilitySeries = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(1, 2)
                .build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(capabilitySeries, DoubleNumFactory.getInstance().numOf(0),
                DoubleNumFactory.getInstance().numOf(1));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, 100, new BigDecimal("1e400"));

        runWithNumFactory(DECIMAL_NUM_FACTORY, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            // DecimalNum 将统计比率 1/1e400 精确整除；分母 1 + 1e-400 四舍五入后等于 1，从而保留了完整的基数。
            assertNumEquals(numFactory.numOf(100), sizer.amount(context(series, 1, 1)));
        });
    }

    @Test
    public void coercesStatisticIntoContextFactory() {
        // 在 DoubleNum 回测环境中使用的 DecimalNum 能力统计数据必须被强制使用，而不是混合使用不同的工厂。
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> decimalStatistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(5));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(decimalStatistic, 100, 10);

        runWithNumFactory(DoubleNumFactory.getInstance(), () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            // 100 / (1 + 5 / 10) = 200 / 3.
            assertNumEquals(200.0 / 3.0, sizer.amount(context(series, 1, 1)));
        });
    }

    @Test
    public void coercesValuesIntoExactContextFactoryConfiguration() {
        // 在实现类中存在 NumFactory.produces()次匹配，因此即使回测上下文使用具有不同精度的
        // DecimalNumFactory，DecimalNum
        // 个统计数据和基础金额也能通过校验。这两个值必须通过上下文工厂的精确配置进行四舍五入，而不是泄露指标的精度。
        // 进入尺寸计算系统。
        NumFactory precisionTenFactory = DecimalNumFactory.getInstance(10);
        NumFactory precisionOneFactory = DecimalNumFactory.getInstance(1);
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(precisionTenFactory).withData(1, 2).build();
        FixedIndicator<Num> decimalStatistic = new FixedIndicator<>(decimalSeries, precisionTenFactory.numOf(0),
                precisionTenFactory.numOf(new BigDecimal("0.3333333333")));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(decimalStatistic, new BigDecimal("0.16"), 1);

        runWithNumFactory(precisionOneFactory, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            // 精度将统计比率 1/3 调整为 0.3，基础数值 0.16 调整为 0.2，分母 1+0.3 恢复为 1：
            // amount = 0.2 * 1 / 1 = 0.2。指标的精度为 10
            // 算术运算结果为 0.16 * 1 / 1.333333333 = 0.12。
            assertNumEquals(0.2, sizer.amount(context(series, 1, 1)));
        });
    }

    @Test
    public void coarseIndicatorFactoryStandardizesAtDestinationPrecision() {
        // 一个精度为 1 的计算工厂在精度为 10 的上下文中计算出 1/3 的结果为 0.3，而 100 的分母则被缩小到约
        // 76.923。通过将操作数强制纳入该上下文，可以使结果在目标精度下保持：精度为 10 的计算会将 100/(1+1/3)计算为 75.00000002。
        NumFactory precisionOneFactory = DecimalNumFactory.getInstance(1);
        NumFactory precisionTenFactory = DecimalNumFactory.getInstance(10);
        BarSeries indicatorSeries = new MockBarSeriesBuilder().withNumFactory(precisionOneFactory)
                .withData(1, 2)
                .build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(indicatorSeries, precisionOneFactory.numOf(0),
                precisionOneFactory.numOf(1));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, 100, 3);

        runWithNumFactory(precisionTenFactory, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            assertNumEquals(numFactory.numOf(new BigDecimal("75.00000002")), sizer.amount(context(series, 1, 1)), 0);
        });
    }

    @Test
    public void directDampingAvoidsReciprocalRounding() {
        NumFactory precisionTenFactory = DecimalNumFactory.getInstance(10);
        BarSeries indicatorSeries = new MockBarSeriesBuilder().withNumFactory(precisionTenFactory)
                .withData(1, 2)
                .build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(indicatorSeries, precisionTenFactory.numOf(0),
                precisionTenFactory.numOf(new BigDecimal("3.141592653")));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("0.2"), BigDecimal.ONE);

        runWithNumFactory(precisionTenFactory, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            assertNumEquals(numFactory.numOf(new BigDecimal("0.04829060141")), sizer.amount(context(series, 1, 1)), 0);
        });
    }

    @Test
    public void controlLimitSurvivesCoarseCapabilityFactoryRounding() {
        // 精度-1 的能力工厂会折已配置的限制
        // 3.14159 到 3；尺寸调整必须通过上下文工厂来强制处理无损耗的极限值，使其结果与精度为 10 的指标结果完全匹配。
        NumFactory precisionOneFactory = DecimalNumFactory.getInstance(1);
        NumFactory precisionTenFactory = DecimalNumFactory.getInstance(10);
        BarSeries coarseSeries = new MockBarSeriesBuilder().withNumFactory(precisionOneFactory).withData(1, 2).build();
        FixedIndicator<Num> coarseStatistic = new FixedIndicator<>(coarseSeries, precisionOneFactory.numOf(0),
                precisionOneFactory.numOf(1));
        PositionSizer coarseSizer = new ProcessCapabilityPositionSizer(coarseStatistic, 100, new BigDecimal("3.14159"));
        BarSeries fineSeries = new MockBarSeriesBuilder().withNumFactory(precisionTenFactory).withData(1, 2).build();
        FixedIndicator<Num> fineStatistic = new FixedIndicator<>(fineSeries, precisionTenFactory.numOf(0),
                precisionTenFactory.numOf(1));
        PositionSizer fineSizer = new ProcessCapabilityPositionSizer(fineStatistic, 100, new BigDecimal("3.14159"));

        runWithNumFactory(precisionTenFactory, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            assertNumEquals(fineSizer.amount(context(series, 1, 1)), coarseSizer.amount(context(series, 1, 1)));
        });
    }

    @Test
    public void lossyContextCoercionFallsBackToRawControlLimit() {
        // 精度为 1 的功能工厂会四舍五入配置的限制值，即 3.14159。
        // 当统计数据的上下文强制条件满足时（在 DoubleNum 上下文中为 1e400），回退比率必须使无损耗的原始形式能够反映出
        // 3.14159，而不是四舍五入后的 3。
        NumFactory precisionOneFactory = DecimalNumFactory.getInstance(1);
        BarSeries indicatorSeries = new MockBarSeriesBuilder().withNumFactory(precisionOneFactory)
                .withData(1, 2)
                .build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(indicatorSeries, precisionOneFactory.numOf(0),
                precisionOneFactory.numOf(new BigDecimal("1e400")));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1e400"),
                new BigDecimal("3.14159"));

        runWithNumFactory(DoubleNumFactory.getInstance(), () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            BigDecimal expected = new BigDecimal("1e400").divide(
                    BigDecimal.ONE
                            .add(new BigDecimal("1e400").divide(new BigDecimal("3.14159"), MathContext.DECIMAL128)),
                    MathContext.DECIMAL128);
            assertNumEquals(numFactory.numOf(expected), sizer.amount(context(series, 1, 1)));
        });
    }

    @Test
    public void recoveredQuotientUnderflowingTheContextFactoryFloorsAtEpsilon() {
        // 1e160 / 1e-160
        // 的溢出会超出双精度数的限制；而十进制格式的、经过阻尼处理的商（~1e-50）则会导致以浮点数为基础的环境中的数值降为零，并且会将其舍入到 epsilon
        // 值。
        NumFactory doubleNumFactory = DoubleNumFactory.getInstance();
        BarSeries indicatorSeries = new MockBarSeriesBuilder().withNumFactory(doubleNumFactory).withData(1, 2).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(indicatorSeries, doubleNumFactory.numOf(0),
                doubleNumFactory.numOf(new BigDecimal("1e160")));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1e270"),
                new BigDecimal("1e-160"));

        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatBackedFactory()).withData(1, 2).build();
        Num amount = sizer.amount(context(series, 1, 1));

        assertTrue(amount.isPositive());
        assertNumEquals(floatBackedFactory().epsilon(), amount);
    }

    @Test
    public void positiveOverflowCoercionSaturatesToEpsilonFloor() {
        // 一个 DecimalNum 统计量为 1e400，在其自身工厂中是一个有限值，但当强制转换为 DoubleNum
        // 上下文时，会溢出到+无穷大：尺寸调整器会饱和到 epsilon 的 floors，而不是正常崩溃。
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> decimalStatistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(new BigDecimal("1e400")));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(decimalStatistic, 100, 10);

        runWithNumFactory(DoubleNumFactory.getInstance(), () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            assertNumEquals(numFactory.epsilon(), sizer.amount(context(series, 1, 1)));
        });
    }

    @Test
    public void exactDecimalCoercionPreservesRatioOutsideDoubleRange() {
        // 一个有限的 DecimalNum 统计数据 1e400 在转换到不同的 DecimalNumFactory
        // 上下文中时，其数值特性保持不变：可表示性依然存在。
        // 衰减量 100 / (1 + 1e400) = 1e-398 必须返回
        // 双溢出艾普索尔地板，仅适用于双支持的上下文。
        NumFactory precisionFiftyFactory = DecimalNumFactory.getInstance(50);
        NumFactory precisionThirtyFactory = DecimalNumFactory.getInstance(30);
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(precisionFiftyFactory)
                .withData(1, 2)
                .build();
        FixedIndicator<Num> decimalStatistic = new FixedIndicator<>(decimalSeries, precisionFiftyFactory.numOf(0),
                precisionFiftyFactory.numOf(new BigDecimal("1e400")));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(decimalStatistic, 100, 1);

        runWithNumFactory(precisionThirtyFactory, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            // 两个操作数都采用双精度浮点表示，因此，确切的 BigDecimal 值是与 epsilon 舍入值相区别的。
            assertNumEquals(numFactory.numOf(new BigDecimal("1e-398")), sizer.amount(context(series, 1, 1)), 0);
        });
    }

    @Test
    public void configuredBaseAmountSurvivesCapabilityFactoryPrecision() {
        // 构造方法必须无损地保留已配置的基准损失量：
        // 一个精度为 1 的功能工厂会将 1.2345 四舍五入到 1，而将其四舍五入后的结果强制转换为精度为 10
        // 的上下文会导致已四舍五入的数字永久丢失。因此，必须通过在上下文工厂中进行四舍五入来处理原始数值。
        NumFactory precisionOneFactory = DecimalNumFactory.getInstance(1);
        NumFactory precisionTenFactory = DecimalNumFactory.getInstance(10);
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(precisionOneFactory).withData(1, 2).build();
        FixedIndicator<Num> decimalStatistic = new FixedIndicator<>(decimalSeries, precisionOneFactory.numOf(0),
                precisionOneFactory.numOf(0));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(decimalStatistic, new BigDecimal("1.2345"), 10);

        runWithNumFactory(precisionTenFactory, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            // 零统计值完全安全，并且会返回完整的基数，不会发生变化。因此，该断言隔离了基数强制性的影响。
            assertNumEquals(numFactory.numOf(new BigDecimal("1.2345")), sizer.amount(context(series, 1, 1)), 0);
        });
    }

    @Test
    public void integralBaseAmountsConvertWithoutDoubleRounding() {
        // Long.MAX_VALUE 和较大的 BigInteger 可以直接转换为 BigDecimal，因此通过 doubleValue
        // 的往返操作不会损失任何精度（这会使 Long.MAX_VALUE 向上取整一个 ulp）。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(series, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(0));
        PositionSizer longSizer = new ProcessCapabilityPositionSizer(statistic, Long.MAX_VALUE, 10);
        PositionSizer bigIntegerSizer = new ProcessCapabilityPositionSizer(statistic,
                new BigInteger("10000000000000000000000001"), 10);

        runWithNumFactory(DECIMAL_NUM_FACTORY, () -> {
            // 零统计结果完全安全，会返回完整的基数数值，不会进行任何转换。
            assertNumEquals(numFactory.numOf(BigDecimal.valueOf(Long.MAX_VALUE)),
                    longSizer.amount(context(series, 1, 1)), 0);
            assertNumEquals(numFactory.numOf(new BigDecimal("10000000000000000000000001")),
                    bigIntegerSizer.amount(context(series, 1, 1)), 0);
        });
    }

    @Test
    public void overflowingBaseAmountSaturatesInsteadOfEpsilonFallback() {
        // DoubleNumFactory 将超大的 BigDecimal 基础数量转换为
        // 正无穷；相同的工厂快速路径不得发布该非有限值。真正的衰减量（1e400 /
        // 1.5）超出了原始双精度数的范围，因此调整器在工厂上限处饱和，而不是对已限定的基数进行衰减或回落到 epsilon 下限。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(series, numOf(0), numOf(5));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1e400"), 10);

        Num amount = sizer.amount(context(series, 1, 1));
        assertNumEquals(numOf(Double.MAX_VALUE), amount, 0);
    }

    @Test
    public void positiveUnderflowingBaseAmountSaturatesToEpsilonFloor() {
        // 一个 DecimalNum 基量的 1e-400 在其自身工厂中是正的，但在强制转换为 DoubleNum
        // 上下文时却会降为零：尺寸调整器将其饱和度调整到上下文的 epsilon，而不是返回零并终止 BarSeriesManager 验证过程。
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> decimalStatistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(5));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(decimalStatistic, new BigDecimal("1e-400"), 10);

        runWithNumFactory(DoubleNumFactory.getInstance(), () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            Num amount = sizer.amount(context(series, 1, 1));
            assertTrue(amount.isPositive());
            assertTrue(amount.isLessThanOrEqual(numFactory.epsilon()));
        });
    }

    @Test
    public void zeroStatisticReturnsFullBaseAmountDespiteUnderflowedControlLimit() {
        // 在A DecimalNum 控制限下，1e-400 的下限降至零。
        // DoubleNum 上下文；零统计值绝对是安全的，必须以完整的基准量来呈现，而不是通过 NaN 比例降至 epsilon 回退值。
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> decimalStatistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(0));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(decimalStatistic, 100, new BigDecimal("1e-400"));

        runWithNumFactory(DoubleNumFactory.getInstance(), () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            assertNumEquals(100, sizer.amount(context(series, 1, 1)));
        });
    }

    @Test
    public void positiveOverflowingBaseAmountSaturatesToMaxFiniteValue() {
        // A DecimalNum 基础数量为 1e400 时，在其自身环境中是正值，但当强制转换为 DoubleNum 上下文时，会溢出至+无穷大：
        // 该尺寸设置会将其饱和度设置为最大的有限值，而不是返回无穷大并终止 BarSeriesManager 验证过程。
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> decimalStatistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(1));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(decimalStatistic, new BigDecimal("1e400"), 10);

        runWithNumFactory(DoubleNumFactory.getInstance(), () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            Num amount = sizer.amount(context(series, 1, 1));
            assertTrue(Num.isFinite(amount));
            assertTrue(amount.isGreaterThan(numOf(Double.MAX_VALUE / 2)));
        });
    }

    @Test
    public void underflowedPositiveStatisticKeepsExactRatio() {
        // 一个正的 DecimalNum 统计值，为 1e-400，会降至零。
        // DoubleNum 上下文；控制限为 1e-400 时，真实的标准化比率恰好为
        // 1，因此尺寸设定器必须以基础量的一半来设定尺寸，而不是将强制的零误认为完全安全的参数，从而导致返回完整的尺寸。
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> decimalStatistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(new BigDecimal("1e-400")));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(decimalStatistic, 100, new BigDecimal("1e-400"));

        runWithNumFactory(DoubleNumFactory.getInstance(), () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            assertNumEquals(50, sizer.amount(context(series, 1, 1)));
        });
    }

    @Test
    public void negativeOverflowCoercionFailsOpen() {
        // 在 DoubleNum 上下文中，一个 DecimalNum 统计值为-1e400 会被强制为-Infinity：max(0,
        // -Inf)将为零，因此尺寸调整功能会失败。
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> decimalStatistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(new BigDecimal("-1e400")));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(decimalStatistic, 100, 10);

        runWithNumFactory(DoubleNumFactory.getInstance(), () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            assertNumEquals(100, sizer.amount(context(series, 1, 1)));
        });
    }

    @Test
    public void floatBackedContextSaturatesOverflowingSafePathAmount() {
        // 一个带有浮点数的上下文工厂溢出了一个强制为 1e39 基本数量
        // 对于非有限值，安全路径会将其原封不动地返回，因此最终的双范围上限必须达到浮点数的上限，而不是给 BarSeriesManager 一个非有限的数量。
        NumFactory floatBackedFactory = floatBackedFactory();
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0), NaN.NaN);
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, 1e39, 10);

        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatBackedFactory).withData(1, 2).build();
        Num amount = sizer.amount(context(series, 1, 1));

        assertTrue(Num.isFinite(amount));
        assertNumEquals(Float.MAX_VALUE, amount);
    }

    @Test
    public void narrowContextPreservesRepresentableDampedQuotient() {
        // A DecimalNum 的统计数据/controlLimit 比率为
        // 1e39，作为原始双精度数，该比值是有限的，但在基于浮点的上下文工厂中会发生溢出。阻尼商（baseAmount 为 1e38 除以 1e39
        // 的比率）是可以表示的，因此尺寸计算程序必须以双精度空间进行计算并强制转换结果，而不是简化为上下文的 epsilon 值。
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(new BigDecimal("1e39")));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1e38"), 1);

        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatBackedFactory()).withData(1, 2).build();

        assertNumEquals(0.1, sizer.amount(context(series, 1, 1)));
    }

    @Test
    public void overflowingBaseDampsInDoubleSpaceInsteadOfPublishingNonFiniteAmount() {
        // 一个 DecimalNum 基量的 1e39 超出了基于浮点的上下文工厂的表示范围，导致结果变为非有限数值。但阻尼商（1e39 /
        // 6）是可以表示的：尺寸计算器必须以双倍空间格式计算该结果，并对结果进行强制类型转换，而不是输出一个非有限数值。
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(5));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1e39"), 1);

        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatBackedFactory()).withData(1, 2).build();
        Num amount = sizer.amount(context(series, 1, 1));

        assertTrue(Num.isFinite(amount));
        assertNumEquals(numOf(1e39 / 6.0), amount);
    }

    @Test
    public void overflowingBaseBeyondDoubleRangeSaturatesAtContextCeiling() {
        // 一个 DecimalNum 的 1e400
        // 基数既超出了基于浮点数的上下文工厂的范围，也超出了原始双精度数的范围，因此实际的阻尼商超出了工厂的上限：尺寸调整器必须达到浮点数的上限，而不是输出一个非有限的数量。
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(5));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1e400"), 1);

        BarSeries series = new MockBarSeriesBuilder().withNumFactory(floatBackedFactory()).withData(1, 2).build();
        Num amount = sizer.amount(context(series, 1, 1));

        assertTrue(Num.isFinite(amount));
        assertNumEquals(numOf(Float.MAX_VALUE), amount);
    }

    @Test
    public void coarseDecimalContextSaturatesBeyondDoubleRangeAtTrueCeiling() {
        // 一个精度为 2 的 DecimalNum 上下文会将双精度数 MAX_VALUE（1.7977e308）舍入到 1.8e308，而 doubleValue
        // 是非有限的，因此仍然能舍入到有限双精度数的最大上下文值为 1.7e308。饱和值必须采用这个上限，而不是保守的 9.0e307，这是
        // Double.MAX_VALUE/2 回退方案所给出的结果。
        NumFactory precisionTwoFactory = DecimalNumFactory.getInstance(2);
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(0));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1e400"), 10);

        BarSeries series = new MockBarSeriesBuilder().withNumFactory(precisionTwoFactory).withData(1, 2).build();
        Num amount = sizer.amount(context(series, 1, 1));

        assertTrue(Num.isFinite(amount));
        assertEquals(1.7e308, amount.doubleValue(), 0.0);
    }

    @Test
    public void overflowingIndicatorRatioRecomputesInWiderContextFactory() {
        // DoubleNum 无法表示 Double 类型。MAX_VALUE/DoubleMIN_VALUE（实际比例约为
        // 3.6e631），因此标准化后的统计数据会超出指标的极限值。DecimalNum
        // 上下文可以包含该比例：尺寸调整器必须在上下文工厂中重新计算该比例，并返回可表示的数值，而不是使用 epsilon 舍入方式。
        BarSeries indicatorSeries = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(1, 2)
                .build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(indicatorSeries, DoubleNumFactory.getInstance().numOf(0),
                DoubleNumFactory.getInstance().numOf(Double.MAX_VALUE));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, 1, Double.MIN_VALUE);

        runWithNumFactory(DECIMAL_NUM_FACTORY, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            Num amount = sizer.amount(context(series, 1, 1));

            assertTrue(Num.isFinite(amount));
            assertTrue(amount.isPositive());
            assertTrue(amount.isLessThan(numFactory.one()));
            assertTrue(amount.doubleValue() == 0.0);
        });
    }

    @Test
    public void dampedQuotientRecoversFromExactDecimalsWhenRatioExceedsDoubleRange() {
        // 一个十进制基数为 1e400，统计量为 1e400，控制限值为 1，这些数值在原始双精度数范围内可以标准化，但阻尼后的商 1e400 / (1 +
        // 1e400) 约等于 1：调整器必须在缩小到双精度数范围之前，将精确的小数形式进行转换，而不是直接转换为 epsilon 下限。
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(new BigDecimal("1e400")));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1e400"), 1);

        runWithNumFactory(DoubleNumFactory.getInstance(), () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            Num amount = sizer.amount(context(series, 1, 1));

            assertTrue(Num.isFinite(amount));
            assertNumEquals(numFactory.numOf(1), amount, 0);
        });
    }

    @Test
    public void oversizedBaseWithFiniteRatioDampsInDecimalSpaceBeforeNarrowing() {
        // 在 DoubleNum 上下文中，一个 DecimalNum 的基数为 1e400，具有 1e100 的有限标准化比例：强制转换后的基数在
        // Double.MAX_VALUE 处饱和，其阻尼系数（MAX_VALUE / (1 + 1e100)）约为 1.8e208，远小于实际商 1e400 /
        // (1 + 1e100)，约为 1e300。在之前，必须先对无损耗的十进制形式进行划分。
        // 缩小结果范围
        BarSeries decimalSeries = new MockBarSeriesBuilder().withNumFactory(DECIMAL_NUM_FACTORY).withData(1, 2).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(decimalSeries, DECIMAL_NUM_FACTORY.numOf(0),
                DECIMAL_NUM_FACTORY.numOf(new BigDecimal("1e100")));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1e400"), 1);

        runWithNumFactory(DoubleNumFactory.getInstance(), () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            Num amount = sizer.amount(context(series, 1, 1));

            assertTrue(Num.isFinite(amount));
            assertNumEquals(numFactory.numOf(1e300), amount, 0);
        });
    }

    @Test
    public void overflowingRatioWithOversizedBaseDampsBeforeFlooring() {
        // 统计数据 == 双数.MAX_VALUE 超过 controlLimit ==
        // 双 MIN_VALUE 溢出了两个工厂（比例约为 3.67e631），但衰减后的商基数/（1 + 比例）约为
        // 2.73e-232：可以表示。调整器必须分割所有三个操作数的无损耗十进制形式，而不是在最低位进行舍入。
        // 上下文为 epsilon；当基数更大时，商会溢出，而真实结果会在工厂的极限值处饱和。
        BarSeries doubleSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(doubleSeries, numOf(0), numOf(Double.MAX_VALUE));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1e400"), Double.MIN_VALUE);
        PositionSizer overflowing = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1e1000"),
                Double.MIN_VALUE);

        runWithNumFactory(DoubleNumFactory.getInstance(), () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();

            Num amount = sizer.amount(context(series, 1, 1));

            assertTrue(Num.isFinite(amount));
            assertTrue(amount.isPositive());
            BigDecimal ratio = BigDecimal.valueOf(Double.MAX_VALUE)
                    .divide(BigDecimal.valueOf(Double.MIN_VALUE), MathContext.DECIMAL128);
            BigDecimal expected = new BigDecimal("1e400").divide(BigDecimal.ONE.add(ratio, MathContext.DECIMAL128),
                    MathContext.DECIMAL128);
            assertNumEquals(numFactory.numOf(expected), amount, 0);

            Num saturated = overflowing.amount(context(series, 1, 1));
            assertTrue(Double.isFinite(saturated.doubleValue()));
            assertTrue(saturated.isGreaterThanOrEqual(numFactory.numOf(Double.MAX_VALUE / 2)));
        });
    }

    @Test
    public void decimalSafePathSaturatesBaseAmountBeyondDoubleRange() {
        // A DecimalNum 基础数量为 1e400，在其自身工厂中为正，安全路径会将其保持不变，但其 doubleValue()为无穷大：最终上限必须在
        // BarSeriesManager 的基于双倍的验证中达到双顶限。
        runWithNumFactory(DECIMAL_NUM_FACTORY, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            FixedIndicator<Num> statistic = new FixedIndicator<>(series, numFactory.numOf(0), NaN.NaN);
            PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1e400"), 10);

            Num amount = sizer.amount(context(series, 1, 1));

            assertTrue(Double.isFinite(amount.doubleValue()));
            assertTrue(amount.isGreaterThanOrEqual(numFactory.numOf(Double.MAX_VALUE / 2)));
        });
    }

    @Test
    public void decimalDampedPathSaturatesAmountBeyondDoubleRange() {
        // 在 baseAmount 和 controlLimit 都为 1e400 的 BigDecimal 支持上下文中，衰减后的数值仍保持为
        // 1e400：Num-finite，但其 doubleValue()为无穷大，因此最终上限必须在 BarSeriesManager
        // 的基于双倍的验证中达到双顶限。
        runWithNumFactory(DECIMAL_NUM_FACTORY, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            FixedIndicator<Num> statistic = new FixedIndicator<>(series, numFactory.numOf(0), numFactory.numOf(5));
            PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1e400"),
                    new BigDecimal("1e400"));

            Num amount = sizer.amount(context(series, 1, 1));

            assertTrue(Double.isFinite(amount.doubleValue()));
            assertTrue(amount.isGreaterThanOrEqual(numFactory.numOf(Double.MAX_VALUE / 2)));
        });
    }

    @Test
    public void unlimitedDecimalContextSizesExactly() {
        NumFactory unlimited = DecimalNumFactory.getInstance(MathContext.UNLIMITED);
        runWithNumFactory(unlimited, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(unlimited).withData(1, 2, 3).build();
            FixedIndicator<Num> statistic = new FixedIndicator<>(series, unlimited.zero(), unlimited.one(),
                    unlimited.three());
            PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, 100, 3);

            assertExactAmount("100", sizer.amount(context(series, 0, 0)));
            assertExactAmount("75", sizer.amount(context(series, 1, 1)));
            assertExactAmount("50", sizer.amount(context(series, 2, 2)));
        });
    }

    @Test
    public void unlimitedDecimalContextSizesExactlyAcrossMixedFactories() {
        NumFactory unlimited = DecimalNumFactory.getInstance(MathContext.UNLIMITED);
        BarSeries doubleSeries = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(1, 2)
                .build();
        PositionSizer doubleSizer = new ProcessCapabilityPositionSizer(
                new FixedIndicator<>(doubleSeries, doubleSeries.numFactory().zero(), doubleSeries.numFactory().one()),
                100, 3);
        BarSeries unlimitedSeries = new MockBarSeriesBuilder().withNumFactory(unlimited).withData(1, 2).build();
        PositionSizer unlimitedSizer = new ProcessCapabilityPositionSizer(
                new FixedIndicator<>(unlimitedSeries, unlimited.zero(), unlimited.one()), 100, 3);

        runWithNumFactory(unlimited, () -> assertExactAmount("75", doubleSizer.amount(context(unlimitedSeries, 1, 1))));
        runWithNumFactory(DECIMAL_NUM_FACTORY, () -> {
            BarSeries finiteSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2).build();
            PositionSizer finiteSizer = new ProcessCapabilityPositionSizer(
                    new FixedIndicator<>(finiteSeries, numFactory.zero(), numFactory.one()), 100, 3);
            Num expected = finiteSizer.amount(context(finiteSeries, 1, 1));
            assertEquals(expected, unlimitedSizer.amount(context(finiteSeries, 1, 1)));
        });
    }

    @Test
    public void unlimitedDecimalContextRoundsNonTerminatingAmount() {
        NumFactory unlimited = DecimalNumFactory.getInstance(MathContext.UNLIMITED);
        runWithNumFactory(unlimited, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(unlimited).withData(1, 2).build();
            FixedIndicator<Num> statistic = new FixedIndicator<>(series, unlimited.numOf(4),
                    unlimited.numOf(new BigDecimal("1e-20000")));
            PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, 100, 3);

            assertExactAmount(BigDecimal.valueOf(300).divide(BigDecimal.valueOf(7), MathContext.DECIMAL128).toString(),
                    sizer.amount(context(series, 0, 0)));
            assertExactAmount("100", sizer.amount(context(series, 1, 1)));
        });
    }

    @Test
    public void unlimitedDecimalContextSizesExtremeScalesWithoutOverflow() {
        NumFactory unlimited = DecimalNumFactory.getInstance(MathContext.UNLIMITED);
        runWithNumFactory(unlimited, () -> {
            BarSeries series = new MockBarSeriesBuilder().withNumFactory(unlimited).withData(1, 2).build();
            BigDecimal tiny = new BigDecimal(BigInteger.ONE, Integer.MAX_VALUE);
            BigDecimal huge = new BigDecimal(BigInteger.ONE, -Integer.MAX_VALUE);
            FixedIndicator<Num> statistic = new FixedIndicator<>(series, unlimited.numOf(tiny), unlimited.numOf(huge));

            assertExactAmount("0.05", new ProcessCapabilityPositionSizer(statistic, new BigDecimal("0.1"), tiny)
                    .amount(context(series, 0, 0)));
            assertExactAmount("75",
                    new ProcessCapabilityPositionSizer(new FixedIndicator<>(series, unlimited.one(), unlimited.one()),
                            100, 3).amount(context(series, 0, 0)));
            assertExactAmount("3E" + (2 - (long) Integer.MAX_VALUE),
                    new ProcessCapabilityPositionSizer(statistic, 100, 3).amount(context(series, 1, 1)));
            assertExactAmount("3E" + (-(long) Integer.MAX_VALUE),
                    new ProcessCapabilityPositionSizer(statistic, new BigDecimal("1.0"), 3)
                            .amount(context(series, 1, 1)));
            Num underflow = new ProcessCapabilityPositionSizer(statistic, new BigDecimal("0.1"), 3)
                    .amount(context(series, 1, 1));
            assertExactAmount(unlimited.epsilon().bigDecimalValue().toString(), underflow);
            assertExactAmount("0.1", new ProcessCapabilityPositionSizer(statistic, huge, new BigDecimal("0.1"))
                    .amount(context(series, 1, 1)));
            BigDecimal hugeBase = new BigDecimal(new BigInteger("10000000000000000000000000000000000001"),
                    Integer.MIN_VALUE);
            FixedIndicator<Num> two = new FixedIndicator<>(series, unlimited.two(), unlimited.two());
            assertEquals(Double.MAX_VALUE,
                    new ProcessCapabilityPositionSizer(two, hugeBase, 1).amount(context(series, 0, 0)).doubleValue());
        });
    }

    private static void assertExactAmount(String expected, Num amount) {
        assertEquals(0, new BigDecimal(expected).compareTo(amount.bigDecimalValue()), amount::toString);
    }

    @Test
    public void rejectsInvalidParameters() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(series, numOf(0), numOf(5), numOf(15));

        assertThrows(NullPointerException.class, () -> new ProcessCapabilityPositionSizer(null, 100, 10));
        assertThrows(IllegalArgumentException.class, () -> new ProcessCapabilityPositionSizer(statistic, -1, 10));
        assertThrows(IllegalArgumentException.class, () -> new ProcessCapabilityPositionSizer(statistic, 100, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new ProcessCapabilityPositionSizer(statistic, 100, Double.NaN));
    }

    @Test
    public void rejectsNonFiniteCustomNumbersWithDocumentedMessage() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(series, numOf(0), numOf(5), numOf(15));

        for (double value : new double[] { Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY }) {
            Number customNumber = new DoubleValueNumber(value);
            IllegalArgumentException baseError = assertThrows(IllegalArgumentException.class,
                    () -> new ProcessCapabilityPositionSizer(statistic, customNumber, 10));
            assertEquals("baseAmount must be finite", baseError.getMessage());
            IllegalArgumentException limitError = assertThrows(IllegalArgumentException.class,
                    () -> new ProcessCapabilityPositionSizer(statistic, 100, customNumber));
            assertEquals("controlLimit must be finite", limitError.getMessage());
        }
    }

    @Test
    public void acceptsFiniteCustomNumber() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(1, 2, 3).build();
        FixedIndicator<Num> statistic = new FixedIndicator<>(series, numOf(0), numOf(5), numOf(15));
        PositionSizer sizer = new ProcessCapabilityPositionSizer(statistic, new DoubleValueNumber(12.5),
                new DoubleValueNumber(2.5));

        assertNumEquals(12.5, sizer.amount(context(series, 0, 0)));
    }

    private static final class DoubleValueNumber extends Number {

        private static final long serialVersionUID = 1L;

        private final double value;

        private DoubleValueNumber(double value) {
            this.value = value;
        }

        @Override
        public int intValue() {
            return (int) value;
        }

        @Override
        public long longValue() {
            return (long) value;
        }

        @Override
        public float floatValue() {
            return (float) value;
        }

        @Override
        public double doubleValue() {
            return value;
        }
    }

    /**
     * 一个浮点数范围的工厂：超过浮点数上限的数值会被强制转换为非有限值，而低于下限的数值则会被转换为零，从而模拟了在基于双精度数的测试套件中由浮点数支持的环境。
     */
    private NumFactory floatBackedFactory() {
        return new NumFactory() {
            private final NumFactory delegate = DoubleNumFactory.getInstance();

            @Override
            public Num minusOne() {
                return delegate.minusOne();
            }

            @Override
            public Num zero() {
                return delegate.zero();
            }

            @Override
            public Num one() {
                return delegate.one();
            }

            @Override
            public Num two() {
                return delegate.two();
            }

            @Override
            public Num three() {
                return delegate.three();
            }

            @Override
            public Num hundred() {
                return delegate.hundred();
            }

            @Override
            public Num thousand() {
                return delegate.thousand();
            }

            @Override
            public Num numOf(Number number) {
                double value = number.doubleValue();
                if (Math.abs(value) > Float.MAX_VALUE) {
                    return NaN.NaN;
                }
                if (value != 0 && Math.abs(value) < Float.MIN_VALUE) {
                    return delegate.zero();
                }
                return delegate.numOf(number);
            }

            @Override
            public Num numOf(String number) {
                return numOf(Double.valueOf(number));
            }
        };
    }

    private PositionSizer.Context context(BarSeries series, int signalIndex, int entryIndex) {
        Strategy strategy = new BaseStrategy(new FixedRule(), new FixedRule());
        TradingRecord tradingRecord = new BaseTradingRecord();
        return new PositionSizer.Context(signalIndex, entryIndex, numOf(1), strategy, series, TradeType.BUY,
                tradingRecord, new ZeroCostModel(), new ZeroCostModel());
    }
}
