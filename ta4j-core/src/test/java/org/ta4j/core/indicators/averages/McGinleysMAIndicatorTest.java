/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import static org.ta4j.core.TestUtils.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.MathContext;
import java.math.RoundingMode;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.CsvTestUtils;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.StochasticIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class McGinleysMAIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    public McGinleysMAIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    @Test
    public void mcginleysIndicatorTest() {

        MockIndicator mock = CsvTestUtils.getCsvFile(McGinleysMAIndicatorTest.class, "McGinley.csv", numFactory);

        BarSeries barSeries = mock.getBarSeries();

        MCGinleyMAIndicator mcg = new MCGinleyMAIndicator(new ClosePriceIndicator(barSeries), 14);

        for (int i = 1; i < barSeries.getBarCount(); i++) {

            Num expected = mock.getValue(i);
            Num value = mcg.getValue(i);

            assertNumEquals(expected.doubleValue(), value);
        }
    }

    @Test
    public void speedRatioUsesFourthPowerOfPriceRatio() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).withData(10, 20).build();
        MCGinleyMAIndicator mcg = new MCGinleyMAIndicator(new ClosePriceIndicator(series), 2);

        assertNumEquals(10, mcg.getValue(0));
        // 10 + (20 - 10) / (2 * (20 / 10)^4) = 10 + 10 / 32
        assertNumEquals(10.3125, mcg.getValue(1));
    }

    @Test
    public void returnsNaNWhenTheSpeedRatioNeedsRounding() {
        BarSeries strict = new MockBarSeriesBuilder()
                .withNumFactory(DecimalNumFactory.getInstance(new MathContext(3, RoundingMode.UNNECESSARY)))
                .withData(396, 792)
                .build();
        MCGinleyMAIndicator mcg = new MCGinleyMAIndicator(new ClosePriceIndicator(strict), 99);

        assertNumEquals(396, mcg.getValue(0));
        // 99 * (792 / 396)^4 = 1584，需要第四位数字
        assertSame(NaN.NaN, mcg.getValue(1));
    }

    @Test
    public void returnsNaNWhenTheValueOverflows() {
        BarSeries doubles = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(Double.MAX_VALUE, -Double.MAX_VALUE)
                .build();
        MCGinleyMAIndicator mcg = new MCGinleyMAIndicator(new ClosePriceIndicator(doubles), 1);

        // 价格变化 -2 * 双精度数。MAX_VALUE 溢出到双精度数的负无穷远处
        assertSame(NaN.NaN, mcg.getValue(1));
    }

    @Test
    public void returnsNaNWhenTheSpeedRatioOverflows() {
        BarSeries doubles = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(1, 1e80)
                .build();
        MCGinleyMAIndicator mcg = new MCGinleyMAIndicator(new ClosePriceIndicator(doubles), 2);

        // (1e80 / 1)^4 的溢出情况，除以该值后，平均值将为 1
        assertSame(NaN.NaN, mcg.getValue(1));

        BarSeries finite = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance())
                .withData(10, 20)
                .build();
        assertNumEquals(10.3125, new MCGinleyMAIndicator(new ClosePriceIndicator(finite), 2).getValue(1));
    }

    @Test
    public void returnsNaNWhenTheBarCountNeedsRounding() {
        BarSeries strict = new MockBarSeriesBuilder()
                .withNumFactory(DecimalNumFactory.getInstance(new MathContext(3, RoundingMode.UNNECESSARY)))
                .withData(10, 10)
                .build();
        MCGinleyMAIndicator mcg = new MCGinleyMAIndicator(new ClosePriceIndicator(strict), 1234);

        assertNumEquals(10, mcg.getValue(0));
        // 1234 需要第四位数字
        assertSame(NaN.NaN, mcg.getValue(1));
    }

    @Test
    public void headAdvanceReanchorsRecursionAtFirstRetainedBar() {
        // McGinley 递归开仓索引 - 1，因此当递归因窗口起点前移而中断时，必须重新锚定在第一个保留的 K 线上，而不是返回到已移除的索引
        // 0。随机源在推进过程中将其整个缓存数据丢弃（保留的头部区域为零），因此新的种子值就是其在索引 3 处的零值。除以零则会导致结果为无穷大。
        // 由于之前的平均值尚未定义，因此下一个值应为 NaN，而不是来自预推进链中的陈旧缓存的 NaN。
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (double close : new double[] { 10, 20, 30, 40, 40, 40, 40, 40 }) {
            series.barBuilder().openPrice(close).closePrice(close).highPrice(close).lowPrice(close).add();
        }
        StochasticIndicator stochastic = new StochasticIndicator(new ClosePriceIndicator(series), 3);
        MCGinleyMAIndicator mcg = new MCGinleyMAIndicator(stochastic, 2);
        mcg.getValue(7); // 前进前的 NaN 链

        series.setMaximumBarCount(5);
        assertEquals(3, series.getBeginIndex());

        // 重新锚定的递归种子在第一个保留的源值处开始（平坦的保留窗口留下一个零随机范围），然后向前递归到一个未定义的 0/0 比例。前缀链在前进之前一直服务于索引
        // 3 的陈旧 NaN 缓存，而在完全清除后经过索引 0 时引发了错误。
        assertNumEquals(0, mcg.getValue(3));
        assertTrue(Num.isNaNOrNull(mcg.getValue(4)));
    }
}
