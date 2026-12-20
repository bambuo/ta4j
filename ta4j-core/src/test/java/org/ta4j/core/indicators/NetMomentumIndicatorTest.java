/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.TraceTestLogger;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import static org.junit.jupiter.api.Assertions.*;

public class NetMomentumIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private BarSeries series;
    private ClosePriceIndicator closePrice;

    public NetMomentumIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @BeforeEach
    public void setUp() {
        this.series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        // 创建一个序列，其中的数值能够产生已知的 RSI 值
        series.barBuilder().closePrice(44.34).add();
        series.barBuilder().closePrice(44.09).add();
        series.barBuilder().closePrice(44.15).add();
        series.barBuilder().closePrice(43.61).add();
        series.barBuilder().closePrice(44.33).add();
        series.barBuilder().closePrice(44.83).add();
        series.barBuilder().closePrice(45.10).add();
        series.barBuilder().closePrice(45.42).add();
        series.barBuilder().closePrice(45.84).add();
        series.barBuilder().closePrice(46.08).add();
        series.barBuilder().closePrice(45.89).add();
        series.barBuilder().closePrice(46.03).add();
        series.barBuilder().closePrice(45.61).add();
        series.barBuilder().closePrice(46.28).add();
        series.barBuilder().closePrice(46.28).add();
        series.barBuilder().closePrice(46.00).add();
        series.barBuilder().closePrice(46.03).add();
        series.barBuilder().closePrice(46.41).add();
        series.barBuilder().closePrice(46.22).add();
        series.barBuilder().closePrice(45.64).add();

        closePrice = new ClosePriceIndicator(series);
    }

    @Test
    public void testWithRSIIndicator() {
        RSIIndicator rsi = new RSIIndicator(closePrice, 14);
        NetMomentumIndicator subject = NetMomentumIndicator.forRsi(rsi, 5);
        NetMomentumIndicator decayed = NetMomentumIndicator.forRsiWithDecay(rsi, 5, 0.9);

        // 不要评估数值，因为 RSI 的 NaN 值过早出现，这与 DecimalNum 的不兼容是不相容的。
        // 相反，在不调用计算的情况下，验证不稳定的 K 线传播行为。
        assertTrue(subject.getCountOfUnstableBars() >= rsi.getCountOfUnstableBars());
        assertTrue(decayed.getCountOfUnstableBars() >= rsi.getCountOfUnstableBars());
    }

    @Test
    public void testRsiUnstableNaNsAreIgnored() {
        RSIIndicator rsi = new RSIIndicator(closePrice, 14);
        NetMomentumIndicator subject = NetMomentumIndicator.forRsi(rsi, 5);
        NetMomentumIndicator decayed = NetMomentumIndicator.forRsiWithDecay(rsi, 5, 0.9);

        int stableIndex = series.getBarCount() - 1;
        assertFalse(rsi.getValue(stableIndex).isNaN(), "RSI should provide valid data once warmed up");
        assertFalse(subject.getValue(stableIndex).isNaN(), "Net momentum should recover from initial NaN inputs");
        assertFalse(decayed.getValue(stableIndex).isNaN(),
                "Net momentum with decay should recover from initial NaN inputs");
    }

    @Test
    public void testGeneralConstructor() {
        // 创建一个简单的振荡指标用于测试
        CachedIndicator<Num> oscillator = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                // 在 0 到 100 之间波动
                return numOf(50 + 30 * Math.sin(index * 0.5));
            }
        };

        NetMomentumIndicator subject = new NetMomentumIndicator(oscillator, 10, 50);

        assertNotNull(subject.getValue(10));
    }

    @Test
    public void testPositiveAndNegativeBalance() {
        // 创建一个在中性水平上下交替的指标
        CachedIndicator<Num> alternatingIndicator = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(index % 2 == 0 ? 60 : 40); // 高于或低于 50 的替代情况
            }
        };

        NetMomentumIndicator subject = new NetMomentumIndicator(alternatingIndicator, 3, 50);

        // 在索引 2 处：[60, 40, 60]——经过平滑处理和差分处理后，各项数值应达到平衡
        Num value = subject.getValue(2);
        assertNotNull(value);
    }

    @Test
    public void testGetCountOfUnstableBars() {
        RSIIndicator rsi = new RSIIndicator(closePrice, 14);
        NetMomentumIndicator subject = NetMomentumIndicator.forRsi(rsi, 5);

        int unstableBars = subject.getCountOfUnstableBars();
        assertTrue(unstableBars >= 5); // 至少时间周期
        assertTrue(unstableBars >= rsi.getCountOfUnstableBars()); // 至少要有不稳定的 RSIK 线
    }

    @Test
    public void testCachedValues() {
        // 使用无 NaN 的稳定振荡器进行缓存操作
        CachedIndicator<Num> oscillator = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(50 + 10 * Math.sin(index));
            }
        };
        NetMomentumIndicator subject = new NetMomentumIndicator(oscillator, 5, 50);

        // 获取两次值 - 应被缓存
        Num firstCall = subject.getValue(15);
        Num secondCall = subject.getValue(15);

        assertSame(firstCall, secondCall); // 由于缓存的原因，应该为相同对象
    }

    @Test
    public void testBullishPressureDepletesBattery() {
        // 创建一个趋势性指标（始终高于中性水平）
        CachedIndicator<Num> trendingUp = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(70); // 始终高于 50
            }
        };

        NetMomentumIndicator subject = new NetMomentumIndicator(trendingUp, 5, 50);

        // 经过几根 K 线后，高于开盘价的压力应该会减弱，从而推动股价反弹。
        Num balance = subject.getValue(10);
        assertTrue(balance.isNegative());
    }

    @Test
    public void testExtremeDistanceOutweighsRepeatedMildDistance() {
        CachedIndicator<Num> mildBullish = constantOscillator(70);
        CachedIndicator<Num> extremeBullish = constantOscillator(90);

        NetMomentumIndicator mild = new NetMomentumIndicator(mildBullish, 1, 50);
        NetMomentumIndicator extreme = new NetMomentumIndicator(extremeBullish, 1, 50);

        assertTrue(extreme.getValue(5).abs().isGreaterThan(mild.getValue(5).abs().multipliedBy(numOf(2))));
    }

    @Test
    public void testWithDifferentNeutralPivots() {
        // 使用非 NaN 振荡器来比较枢轴点的敏感性
        CachedIndicator<Num> oscillator = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(50 + 20 * Math.sin(index * 0.3));
            }
        };

        NetMomentumIndicator subject30 = new NetMomentumIndicator(oscillator, 5, 30);
        NetMomentumIndicator subject50 = new NetMomentumIndicator(oscillator, 5, 50);
        NetMomentumIndicator subject70 = new NetMomentumIndicator(oscillator, 5, 70);

        // 不同的枢轴点值应该产生不同的结果
        Num value30 = subject30.getValue(19);
        Num value50 = subject50.getValue(19);
        Num value70 = subject70.getValue(19);

        assertNotEquals(value30, value50);
        assertNotEquals(value50, value70);
    }

    @Test
    public void testExplicitDecayFactorOfOneMatchesDefault() {
        CachedIndicator<Num> oscillator = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(50 + 7 * Math.sin(index * 0.2));
            }
        };

        NetMomentumIndicator defaultDecay = new NetMomentumIndicator(oscillator, 8, 50);
        NetMomentumIndicator explicitDecay = new NetMomentumIndicator(oscillator, 8, 50, 1.0);

        for (int i = 0; i < series.getBarCount(); i++) {
            assertTrue(defaultDecay.getValue(i).isEqual(explicitDecay.getValue(i)));
        }
    }

    @Test
    public void testDecayFactorPullsTowardNeutral() {
        CachedIndicator<Num> constantAbove = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(70);
            }
        };

        int timeFrame = 5;
        NetMomentumIndicator noDecay = new NetMomentumIndicator(constantAbove, timeFrame, 50);
        NetMomentumIndicator decayed = new NetMomentumIndicator(constantAbove, timeFrame, 50, 0.8);

        // 在窗口填充完成后，衰减的序列应该更接近零。
        int targetIndex = Math.max(timeFrame, series.getBarCount() - 1);
        Num noDecayValue = noDecay.getValue(targetIndex);
        Num decayedValue = decayed.getValue(targetIndex);

        assertTrue(decayedValue.abs().isLessThan(noDecayValue.abs()));

        Num decay = numOf(0.8);
        Num decayAtWindow = decay.pow(timeFrame);

        KalmanFilterIndicator smoothed = new KalmanFilterIndicator(constantAbove);
        BinaryOperationIndicator deltaIndicator = BinaryOperationIndicator.difference(smoothed, 50);

        int unstableBars = decayed.getCountOfUnstableBars();
        Num expected = null;
        for (int i = 0; i <= targetIndex; i++) {
            if (i < unstableBars) {
                assertTrue(Num.isNaNOrNull(decayed.getValue(i)), "Expected NaN at index " + i);
                continue;
            }

            if (expected == null) {
                expected = contribution(deltaIndicator.getValue(i), 50);
                continue;
            }

            expected = expected.multipliedBy(decay).plus(contribution(deltaIndicator.getValue(i), 50));
            if (i >= timeFrame) {
                int expiredIndex = i - timeFrame;
                Num expired = expiredIndex < unstableBars ? numOf(0)
                        : contribution(deltaIndicator.getValue(expiredIndex), 50);
                expected = expected.minus(expired.multipliedBy(decayAtWindow));
            }
        }

        assertTrue(decayedValue.isEqual(expected));
    }

    @Test
    public void testDecayFactorZeroBehavesLikeInstantaneousContribution() {
        CachedIndicator<Num> varying = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(40 + 20 * Math.sin(index * 0.3));
            }
        };

        NetMomentumIndicator instant = new NetMomentumIndicator(varying, 6, 50, 0.0);
        KalmanFilterIndicator smoothed = new KalmanFilterIndicator(varying);
        BinaryOperationIndicator deltaIndicator = BinaryOperationIndicator.difference(smoothed, 50);

        int unstableBars = instant.getCountOfUnstableBars();
        for (int i = 0; i < unstableBars; i++) {
            assertTrue(Num.isNaNOrNull(instant.getValue(i)), "Expected NaN at index " + i);
        }

        for (int i = unstableBars; i < series.getBarCount(); i++) {
            Num expected = contribution(deltaIndicator.getValue(i), 50);
            assertTrue(instant.getValue(i).isEqual(expected), "Mismatch at index " + i);
        }
    }

    @Test
    public void testConstructorRejectsNonPositiveTimeframe() {
        RSIIndicator rsi = new RSIIndicator(closePrice, 14);
        assertThrows(IllegalArgumentException.class, () -> NetMomentumIndicator.forRsi(rsi, 0));
        assertThrows(IllegalArgumentException.class, () -> NetMomentumIndicator.forRsi(rsi, -5));
        assertThrows(IllegalArgumentException.class, () -> NetMomentumIndicator.forRsiWithDecay(rsi, 0, 0.9));
        assertThrows(IllegalArgumentException.class, () -> NetMomentumIndicator.forRsiWithDecay(rsi, -1, 0.9));
    }

    @Test
    public void testConstructorNullIndicator() {
        // 当前实现在传递 null 时将会抛出一个 NullPointerException 异常。
        assertThrows(NullPointerException.class, () -> new NetMomentumIndicator(null, 5, 50));

        assertThrows(NullPointerException.class, () -> new NetMomentumIndicator(closePrice, 5, null));
        assertThrows(NullPointerException.class, () -> new NetMomentumIndicator(closePrice, 5, 50, null));
        assertThrows(NullPointerException.class, () -> NetMomentumIndicator.forRsiWithDecay(null, 5, 0.9));
        assertThrows(NullPointerException.class,
                () -> NetMomentumIndicator.forRsiWithDecay(new RSIIndicator(closePrice, 14), 5, null));
    }

    @Test
    public void testConstructorRejectsDecayOutsideBounds() {
        CachedIndicator<Num> oscillator = buildOscillator();

        assertThrows(IllegalArgumentException.class, () -> new NetMomentumIndicator(oscillator, 5, 50, 1.5));
        assertThrows(IllegalArgumentException.class, () -> new NetMomentumIndicator(oscillator, 5, 50, -0.1));
    }

    @Test
    public void testConstructorRejectsNaNNeutralPivot() {
        CachedIndicator<Num> oscillator = buildOscillator();
        assertThrows(IllegalArgumentException.class, () -> new NetMomentumIndicator(oscillator, 5, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new NetMomentumIndicator(oscillator, 5, Double.NaN, 1.0));
    }

    @Test
    public void testConstructorRejectsInfiniteNeutralPivot() {
        CachedIndicator<Num> oscillator = buildOscillator();
        assertThrows(IllegalArgumentException.class,
                () -> new NetMomentumIndicator(oscillator, 5, Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class,
                () -> new NetMomentumIndicator(oscillator, 5, Double.NEGATIVE_INFINITY));
        assertThrows(IllegalArgumentException.class,
                () -> new NetMomentumIndicator(oscillator, 5, Double.POSITIVE_INFINITY, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new NetMomentumIndicator(oscillator, 5, Double.NEGATIVE_INFINITY, 1.0));
    }

    @Test
    public void testUnstableBoundaryEdges() {
        CachedIndicator<Num> oscillator = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(55);
            }
        };

        int timeFrame = 4;
        NetMomentumIndicator subject = new NetMomentumIndicator(oscillator, timeFrame, 50);
        int unstableBars = subject.getCountOfUnstableBars();

        assertTrue(Num.isNaNOrNull(subject.getValue(unstableBars - 1)), "Last unstable bar must be NaN");
        assertFalse(Num.isNaNOrNull(subject.getValue(unstableBars)), "First stable bar must be non-NaN");
    }

    @Test
    public void testDecayOneMatchesWindowedBatterySum() {
        double constantOsc = 60.0;
        double pivot = 50.0;
        int timeFrame = 5;
        CachedIndicator<Num> constantAbove = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(constantOsc);
            }
        };

        NetMomentumIndicator decayOne = new NetMomentumIndicator(constantAbove, timeFrame, pivot, 1.0);
        KalmanFilterIndicator smoothed = new KalmanFilterIndicator(constantAbove);
        BinaryOperationIndicator deltaIndicator = BinaryOperationIndicator.difference(smoothed, pivot);

        int unstableBars = decayOne.getCountOfUnstableBars();
        for (int i = unstableBars; i < series.getBarCount(); i++) {
            Num expected = numOf(0);
            int start = Math.max(0, i - timeFrame + 1);
            for (int j = start; j <= i; j++) {
                if (j >= unstableBars) {
                    expected = expected.plus(contribution(deltaIndicator.getValue(j), pivot));
                }
            }
            assertTrue(decayOne.getValue(i).isEqual(expected), "Decay=1 must match windowed battery sum at index " + i);
        }
    }

    @Test
    public void testDecayLessThanOneDeterministicWindow() {
        double constantOsc = 65.0;
        double pivot = 50.0;
        double decay = 0.85;
        int timeFrame = 6;
        CachedIndicator<Num> constantAbove = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(constantOsc);
            }
        };

        KalmanFilterIndicator smoothed = new KalmanFilterIndicator(constantAbove);
        BinaryOperationIndicator deltaIndicator = BinaryOperationIndicator.difference(smoothed, pivot);
        Num delta = contribution(deltaIndicator.getValue(series.getBarCount() - 1), pivot);

        Num decayNum = numOf(decay);
        Num decayAtWindow = decayNum.pow(timeFrame);
        Num steadyState = delta.multipliedBy(numOf(1).minus(decayAtWindow)).dividedBy(numOf(1).minus(decayNum));

        NetMomentumIndicator decayed = new NetMomentumIndicator(constantAbove, timeFrame, pivot, decay);
        int unstableBars = decayed.getCountOfUnstableBars();
        int lastIndex = series.getBarCount() - 1;

        assertTrue(lastIndex >= unstableBars + timeFrame,
                "After warmup, decayed value should converge toward steady state");
        Num actual = decayed.getValue(lastIndex);
        Num tolerance = numOf(1e-6);
        assertTrue(actual.minus(steadyState).abs().isLessThan(tolerance),
                "Decay<1 steady-state mismatch: actual=" + actual + " expected~" + steadyState);
    }

    @Test
    public void testUnstableBarsCountWithRSI() {
        RSIIndicator rsi = new RSIIndicator(closePrice, 14);
        NetMomentumIndicator subject = NetMomentumIndicator.forRsi(rsi, 5);

        // 在不评估数值的情况下验证计数关系
        assertTrue(subject.getCountOfUnstableBars() >= rsi.getCountOfUnstableBars());
    }

    @Test
    public void testTimeframeOneNeutralZero() {
        // 振荡器始终等于枢轴点（50）。在时间周期为 1 时，余额应为零。
        CachedIndicator<Num> constant50 = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(50);
            }
        };

        NetMomentumIndicator subject = new NetMomentumIndicator(constant50, 1, 50);

        // 检查几个索引
        for (int i = 0; i < series.getBarCount(); i++) {
            assertTrue(subject.getValue(i).isZero(), "Expected zero at index " + i);
        }
    }

    @Test
    public void testTimeframeOneSignMatchesBatteryOrientation() {
        // Oscillator 始终高于枢轴点
        CachedIndicator<Num> constantAbove = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(70);
            }
        };

        // Oscillator 始终低于枢轴点
        CachedIndicator<Num> constantBelow = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(30);
            }
        };

        NetMomentumIndicator above = new NetMomentumIndicator(constantAbove, 1, 50);
        NetMomentumIndicator below = new NetMomentumIndicator(constantBelow, 1, 50);

        assertTrue(above.getValue(0).isNegative());
        assertTrue(below.getValue(0).isPositive());
        assertTrue(above.getValue(10).isNegative());
        assertTrue(below.getValue(10).isPositive());
    }

    @Test
    public void testUnstableBarsEqualsOscillatorUnstableWhenZero() {
        // 创建无不稳定 K 线的振荡器
        CachedIndicator<Num> osc = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(50 + 10 * Math.sin(index));
            }
        };

        NetMomentumIndicator subject = new NetMomentumIndicator(osc, 5, 50);
        assertEquals(4, subject.getCountOfUnstableBars());
    }

    @Test
    public void testUnstableBarsIncludeSourceAndWindow() {
        CachedIndicator<Num> osc = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 3;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(55);
            }
        };

        NetMomentumIndicator subject = new NetMomentumIndicator(osc, 6, 50);
        assertEquals(8, subject.getCountOfUnstableBars());
        for (int i = 0; i < subject.getCountOfUnstableBars(); i++) {
            assertTrue(Num.isNaNOrNull(subject.getValue(i)), "Expected NaN at index " + i);
        }
    }

    @Test
    public void testFractionalNeutralPivotProducesExpectedValues() {
        CachedIndicator<Num> constant = new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(51.25);
            }
        };

        int timeFrame = 4;
        double pivot = 50.5;
        NetMomentumIndicator indicator = new NetMomentumIndicator(constant, timeFrame, pivot);

        int unstableBars = indicator.getCountOfUnstableBars();
        for (int i = 0; i < series.getBarCount(); i++) {
            Num actual = indicator.getValue(i);
            if (i < unstableBars) {
                assertTrue(Num.isNaNOrNull(actual), "Expected NaN at index " + i);
                continue;
            }
            int window = Math.min(i - unstableBars + 1, timeFrame);
            Num expected = contribution(numOf(51.25 - pivot), pivot).multipliedBy(numOf(window));
            assertTrue(actual.isEqual(expected), "Unexpected value at index " + i);
        }
    }

    @Test
    public void testOrderIndependenceOfAccessPattern() {
        CachedIndicator<Num> oscillatorSequential = buildOscillator();
        CachedIndicator<Num> oscillatorReverse = buildOscillator();

        int timeFrame = 6;
        NetMomentumIndicator sequential = new NetMomentumIndicator(oscillatorSequential, timeFrame, 50);
        NetMomentumIndicator reverse = new NetMomentumIndicator(oscillatorReverse, timeFrame, 50);

        int maxIndex = series.getBarCount() - 1;
        Num[] forwardValues = new Num[maxIndex + 1];
        for (int i = 0; i <= maxIndex; i++) {
            forwardValues[i] = sequential.getValue(i);
        }

        Num[] reverseValues = new Num[maxIndex + 1];
        for (int i = maxIndex; i >= 0; i--) {
            reverseValues[i] = reverse.getValue(i);
        }

        int unstableBars = sequential.getCountOfUnstableBars();
        Num tolerance = numOf(1e-9);
        for (int i = 0; i <= maxIndex; i++) {
            if (i < unstableBars) {
                assertTrue(Num.isNaNOrNull(forwardValues[i]), "Expected NaN at index " + i);
                assertTrue(Num.isNaNOrNull(reverseValues[i]), "Expected NaN at index " + i);
                continue;
            }
            Num delta = forwardValues[i].minus(reverseValues[i]).abs();
            assertTrue(delta.isLessThan(tolerance),
                    "Access-order dependent mismatch at index " + i + " (delta=" + delta + ")");
        }
    }

    @Test
    public void testLargeFirstAccessMatchesSequentialAccess() {
        BarSeries longSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).withDefaultData().build();

        NetMomentumIndicator sequential = new NetMomentumIndicator(new ClosePriceIndicator(longSeries), 30, 2500, 0.9);
        NetMomentumIndicator farFirst = new NetMomentumIndicator(new ClosePriceIndicator(longSeries), 30, 2500, 0.9);

        int targetIndex = 4000;
        Num expected = null;
        for (int i = 0; i <= targetIndex; i++) {
            expected = sequential.getValue(i);
        }

        Num actual = farFirst.getValue(targetIndex);
        Num tolerance = numOf(1e-9);
        assertTrue(expected.minus(actual).abs().isLessThan(tolerance),
                "Large first access mismatch: expected=" + expected + " actual=" + actual);
    }

    @Test
    public void testFarFirstAccessMatchesSequentialAccessOnPrunedSeries() {
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            BarSeries movingSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            movingSeries.setMaximumBarCount(5);

            for (int i = 0; i < 20; i++) {
                movingSeries.barBuilder().closePrice(55 + i).add();
            }

            NetMomentumIndicator sequential = new NetMomentumIndicator(new ClosePriceIndicator(movingSeries), 7, 50,
                    0.85);
            NetMomentumIndicator farFirst = new NetMomentumIndicator(new ClosePriceIndicator(movingSeries), 7, 50,
                    0.85);

            int beginIndex = movingSeries.getBeginIndex();
            int endIndex = movingSeries.getEndIndex();
            assertTrue(beginIndex <= endIndex, "Expected retained bars after populating the moving series");
            Num expected = sequential.getValue(beginIndex);
            for (int i = beginIndex + 1; i <= endIndex; i++) {
                expected = sequential.getValue(i);
            }

            Num actual = farFirst.getValue(endIndex);
            Num tolerance = numOf(1e-9);
            assertTrue(expected.minus(actual).abs().isLessThan(tolerance),
                    "Pruned-series large first access mismatch: expected=" + expected + " actual=" + actual);
        } finally {
            capture.close();
        }
    }

    @Test
    public void reanchorsAtFirstRetainedBarAfterStochasticInvalidation() {
        BarSeries movingSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int index = 0; index < 8; index++) {
            movingSeries.barBuilder().closePrice(40).add();
        }
        StochasticIndicator stochastic = new StochasticIndicator(new ClosePriceIndicator(movingSeries), 1);
        NetMomentumIndicator subject = new NetMomentumIndicator(stochastic, 2, 50, 0.5);
        subject.getValue(7);

        movingSeries.setMaximumBarCount(5);

        assertEquals(3, movingSeries.getBeginIndex());
        assertTrue(subject.getValue(3).isEqual(numOf(100)));
    }

    @Test
    public void retainsAllContributionsUntilTheFirstRetainedWindowExpires() {
        BarSeries movingSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int index = 0; index < 10; index++) {
            movingSeries.barBuilder().closePrice(60).add();
        }
        movingSeries.setMaximumBarCount(5);

        int timeFrame = 3;
        NetMomentumIndicator subject = new NetMomentumIndicator(new ConstantIndicator<>(movingSeries, numOf(60)),
                timeFrame, 50);
        int beginIndex = movingSeries.getBeginIndex();

        assertTrue(beginIndex > timeFrame);
        assertTrue(subject.getValue(beginIndex).isEqual(numOf(-12)));
        assertTrue(subject.getValue(beginIndex + 1).isEqual(numOf(-24)));
        assertTrue(subject.getValue(beginIndex + 2).isEqual(numOf(-36)));
    }

    @Test
    public void recomputedBandAnchorsExpirationAtRetainedHead() {
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            BarSeries movingSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            movingSeries.setMaximumBarCount(5);

            for (int i = 0; i < 20; i++) {
                movingSeries.barBuilder().closePrice(55 + i).add();
            }

            // 一个恒定的振荡器使得每个贡献值都恰好为-12（卡尔曼平滑后的 delta 为 10，通过枢轴点加权后的凸值為 50），因此，在保留的位置k
            // 处，预期的局部窗口和值为-12 * (k + 1)。
            CachedIndicator<Num> constantOscillator = new CachedIndicator<>(movingSeries) {
                @Override
                public int getCountOfUnstableBars() {
                    return 0;
                }

                @Override
                protected Num calculate(int index) {
                    return numOf(60);
                }
            };
            NetMomentumIndicator indicator = new NetMomentumIndicator(constantOscillator, 7, 50, 1.0);

            int beginIndex = movingSeries.getBeginIndex();
            Num contribution = numOf(-12);
            for (int i = beginIndex; i <= movingSeries.getEndIndex(); i++) {
                int windowPosition = i - beginIndex;
                Num expected = contribution.multipliedBy(numOf(windowPosition + 1));
                assertClose(indicator.getValue(i), expected, i);
            }
        } finally {
            capture.close();
        }
    }

    private void assertClose(Num actual, Num expected, int index) {
        assertTrue(actual.minus(expected).abs().isLessThan(numOf(1e-9)),
                "Anchored-expiration mismatch at index " + index + ": expected=" + expected + " actual=" + actual);
    }

    private CachedIndicator<Num> buildOscillator() {
        return new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                // 在 35 至 65 之间平稳波动
                return numOf(50 + 15 * Math.sin(index * 0.35));
            }
        };
    }

    private CachedIndicator<Num> constantOscillator(double value) {
        return new CachedIndicator<>(closePrice) {
            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }

            @Override
            protected Num calculate(int index) {
                return numOf(value);
            }
        };
    }

    private Num contribution(Num rawDistance, double pivot) {
        Num convexityScale = numOf(Math.max(Math.abs(pivot), 1.0d));
        Num distance = rawDistance.abs();
        Num convexDistance = distance.plus(distance.pow(2).dividedBy(convexityScale));
        return rawDistance.isNegative() ? convexDistance : convexDistance.negate();
    }
}
