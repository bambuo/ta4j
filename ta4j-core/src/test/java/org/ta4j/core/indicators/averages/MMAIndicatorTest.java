/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.ta4j.core.num.NaN.NaN;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.ExternalIndicatorTest;
import org.ta4j.core.Indicator;
import org.ta4j.core.TestUtils;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.XLSIndicatorTest;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import java.util.Arrays;
import java.util.List;

public class MMAIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private final ExternalIndicatorTest xls;

    public MMAIndicatorTest(NumFactory numFunction) {
        super((data, params) -> new MMAIndicator(data, (int) params[0]), numFunction);
        xls = new XLSIndicatorTest(this.getClass(), "MMA.xls", 6, numFunction);
    }

    private BarSeries data;

    @BeforeEach
    public void setUp() {
        data = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(64.75, 63.79, 63.73, 63.73, 63.55, 63.19, 63.91, 63.85, 62.95, 63.37, 61.33, 61.51)
                .build();
    }

    @Test
    public void firstValueShouldBeNaNDuringUnstablePeriod() {
        var actualIndicator = getIndicator(new ClosePriceIndicator(data), 1);
        // 当 barCount=1 时，不稳定期为 1，因此索引 0 应返回 NaN。
        assertThat(Double.isNaN(actualIndicator.getValue(0).doubleValue())).isTrue();
    }

    @Test
    public void mmaUsingBarCount10UsingClosePrice() {
        var actualIndicator = getIndicator(new ClosePriceIndicator(data), 10);
        // 指数 9 处于不稳定期（barCount=10，因此指数 0-9 均不稳定）
        assertThat(Double.isNaN(actualIndicator.getValue(9).doubleValue())).isTrue();
        // 索引 10 是不稳定期后的第一个有效值——初始值设为当前值
        assertEquals(61.33, actualIndicator.getValue(10).doubleValue(), TestUtils.GENERAL_OFFSET); // 第一个数值之后
                                                                                                   // 不稳定期 =
                                                                                                   // 当前值
        // 索引 11 是第一个计算得到的 MMA 值（来自索引 10）。
        // 当 barCount=10 时，乘数=1/10=0.1
        // MMA(11) = 61.33 + (61.51 - 61.33) * 0.1 ≈ 61.33 + 0.18 * 0.1 ≈ 61.33 + 0.018
        // ≈ 61.348
        Num value11 = actualIndicator.getValue(11);
        assertThat(value11.doubleValue()).isGreaterThan(61.33);
        assertThat(value11.doubleValue()).isLessThan(62.0);
    }

    @Test
    public void stackOverflowError() {
        var bigSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (int i = 0; i < 10000; i++) {
            bigSeries.barBuilder().closePrice(i).add();
        }
        var closePrice = new ClosePriceIndicator(bigSeries);
        var actualIndicator = getIndicator(closePrice, 10);
        // 如果在这里使用了 StackOverflowError，那么 RecursiveCachedIndicator 就无法按预期正常工作。
        assertEquals(9990.0, actualIndicator.getValue(9999).doubleValue(), TestUtils.GENERAL_OFFSET);
    }

    @Test
    public void testAgainstExternalData() throws Exception {
        var xlsClose = new ClosePriceIndicator(xls.getSeries());
        Indicator<Num> actualIndicator;

        actualIndicator = getIndicator(xlsClose, 1);
        // 当 barCount=1 时，不稳定期为 1，因此索引 0 返回的是 NaN
        // 的值。不稳定期之后的数值最初会有所不同，但最终应该会趋于一致。只需检查最终值即可。
        assertEquals(329.0, actualIndicator.getValue(actualIndicator.getBarSeries().getEndIndex()).doubleValue(),
                TestUtils.GENERAL_OFFSET);

        actualIndicator = getIndicator(xlsClose, 3);
        // 当 barCount=3 时，不稳定期为 3，因此索引 0-2 在不稳定期后的返回值最初会有所不同，但最终应趋于一致。只需检查结束值即可。
        assertEquals(327.2900, actualIndicator.getValue(actualIndicator.getBarSeries().getEndIndex()).doubleValue(),
                TestUtils.GENERAL_OFFSET);

        actualIndicator = getIndicator(xlsClose, 13);
        // 当 barCount=13 时，不稳定期为 13，因此索引 0-12 在不稳定期后的返回值最初会有所不同，但最终应趋于一致。只需检查结束值即可。
        assertEquals(326.9696, actualIndicator.getValue(actualIndicator.getBarSeries().getEndIndex()).doubleValue(),
                TestUtils.GENERAL_OFFSET);
    }

    @Test
    public void returnsNaNWhenCurrentValueIsNaN() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10, 11, 12, 13, 14).build();
        List<Num> values = Arrays.asList(numFactory.numOf(10.0), numFactory.numOf(11.0), numFactory.numOf(12.0), NaN,
                numFactory.numOf(14.0));
        MockIndicator mockIndicator = new MockIndicator(series, values);
        MMAIndicator mma = new MMAIndicator(mockIndicator, 3);

        // 索引 0、1、2 处于不稳定期（barCount=3）
        assertThat(Double.isNaN(mma.getValue(0).doubleValue())).isTrue();
        assertThat(Double.isNaN(mma.getValue(1).doubleValue())).isTrue();
        assertThat(Double.isNaN(mma.getValue(2).doubleValue())).isTrue();
        // 索引 3：当前值为 NaN，应返回 NaN
        assertThat(Double.isNaN(mma.getValue(3).doubleValue())).isTrue();
    }

    @Test
    public void recoversFromNaNInPreviousValue() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10, 11, 12, 13, 14).build();
        List<Num> values = Arrays.asList(numFactory.numOf(10.0), numFactory.numOf(11.0), numFactory.numOf(12.0), NaN,
                numFactory.numOf(14.0));
        MockIndicator mockIndicator = new MockIndicator(series, values);
        MMAIndicator mma = new MMAIndicator(mockIndicator, 3);

        // 索引 0、1、2 处于不稳定期（barCount=3）
        assertThat(Double.isNaN(mma.getValue(0).doubleValue())).isTrue();
        assertThat(Double.isNaN(mma.getValue(1).doubleValue())).isTrue();
        assertThat(Double.isNaN(mma.getValue(2).doubleValue())).isTrue();

        // 索引 3：当前值为 NaN，应返回 NaN
        assertThat(Double.isNaN(mma.getValue(3).doubleValue())).isTrue();

        // 索引 4 应该恢复——当前一个值为 NaN 时，重置为当前值（14.0）
        Num value4 = mma.getValue(4);
        assertThat(value4).isEqualByComparingTo(numFactory.numOf(14.0));
    }

    @Test
    public void preventsNaNContamination() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10, 11, 12, 13, 14, 15, 16)
                .build();
        List<Num> values = Arrays.asList(numFactory.numOf(10.0), numFactory.numOf(11.0), numFactory.numOf(12.0), NaN,
                numFactory.numOf(14.0), numFactory.numOf(15.0), numFactory.numOf(16.0));
        MockIndicator mockIndicator = new MockIndicator(series, values);
        MMAIndicator mma = new MMAIndicator(mockIndicator, 3);

        // 索引 0、1、2 处于不稳定期（barCount=3）
        assertThat(Double.isNaN(mma.getValue(0).doubleValue())).isTrue();
        assertThat(Double.isNaN(mma.getValue(1).doubleValue())).isTrue();
        assertThat(Double.isNaN(mma.getValue(2).doubleValue())).isTrue();

        // 索引 3：当前值为 NaN，应返回 NaN
        assertThat(Double.isNaN(mma.getValue(3).doubleValue())).isTrue();

        // 索引 4 应该恢复（重置为当前值 14.0）。
        Num value4 = mma.getValue(4);
        assertThat(value4).isEqualByComparingTo(numFactory.numOf(14.0));

        // 索引 5 应继续正常的 MMA 计算（未受污染）
        Num value5 = mma.getValue(5);
        assertThat(value5).isNotNull();
        assertThat(Double.isNaN(value5.doubleValue())).isFalse();
    }

    @Test
    public void handlesNonZeroBeginIndex() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(10, 11, 12, 13, 14, 15)
                .build();
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        MMAIndicator mma = new MMAIndicator(closePrice, 3);

        int beginIndex = series.getBeginIndex();
        int unstableBars = mma.getCountOfUnstableBars();
        // 在不稳定时期，应返回 NaN
        for (int i = beginIndex; i < beginIndex + unstableBars; i++) {
            assertThat(Double.isNaN(mma.getValue(i).doubleValue())).isTrue();
        }
        // 在不稳定期过后，应返回有效值
        Num valueAfterUnstable = mma.getValue(beginIndex + unstableBars);
        assertThat(Double.isNaN(valueAfterUnstable.doubleValue())).isFalse();
    }

    @Test
    public void serializationRoundTrip() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15)
                .build();
        Indicator<Num> base = new ClosePriceIndicator(series);
        MMAIndicator original = new MMAIndicator(base, 5);

        String json = original.toJson();
        @SuppressWarnings("unchecked")
        Indicator<Num> reconstructed = (Indicator<Num>) Indicator.fromJson(series, json);

        assertThat(reconstructed).isInstanceOf(MMAIndicator.class);
        assertThat(reconstructed.toDescriptor()).isEqualTo(original.toDescriptor());

        // 在不稳定时期后比较数值
        int unstableBars = original.getCountOfUnstableBars();
        for (int i = series.getBeginIndex() + unstableBars; i <= series.getEndIndex(); i++) {
            Num expected = original.getValue(i);
            Num actual = reconstructed.getValue(i);
            if (Num.isNaNOrNull(expected) || Num.isNaNOrNull(actual)) {
                assertThat(Num.isNaNOrNull(actual)).isEqualTo(Num.isNaNOrNull(expected));
            } else {
                assertThat(actual).isEqualTo(expected);
            }
        }
    }
}
