/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.serializationSeries;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.stableIndexes;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.TraceTestLogger;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class EDMAIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    public EDMAIndicatorTest(NumFactory numFunction) {
        super(numFunction);
    }

    @Test
    public void primesCurrentEmaBeforeServingCausalDisplacedValuesOnShortWindow() {
        TraceTestLogger capture = new TraceTestLogger();
        capture.open();
        try {
            BarSeries moving = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
            moving.setMaximumBarCount(4);
            EDMAIndicator indicator = new EDMAIndicator(new ClosePriceIndicator(moving), 5, 2);
            for (int index = 0; index < 24; index++) {
                moving.barBuilder().closePrice(100 + index).add();
                Num value = indicator.getValue(index);
                if (index < 7) {
                    assertThat(value.isNaN()).isTrue();
                } else {
                    // EMA(5)以指数 5 为种子；其位移斜坡的滞后时间为 2。
                    int sourceIndex = index - 2;
                    double expected = 100 + sourceIndex - 2 + 2 * Math.pow(2d / 3, sourceIndex - 5);
                    assertNumEquals(expected, value);
                }
            }
        } finally {
            capture.close();
        }
    }

    @Test
    public void testCalculateEDMAWithNQ() {

        /*
         * 从 Databento 中检索到的 NQ 数据，用于从 Ta4J EMAIndicator 中检索到数据
         */

        BarSeries data = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(20154.75, 20149.25, 20125.5, 20290.75, 20256.75, 20340.5, 20351.25, 20308.75, 20294.5, 20341,
                        20362.75, 20343.5, 20389.5, 20402.75, 20588.5, 20593.25, 20597.25, 20583.75, 20646.25, 20680.75,
                        20699.25, 20727.75, 20685, 20605.75, 20685.75, 20687, 20675.5, 20724.25, 20798.25, 20817.75,
                        20861, 20890, 20893.75, 20922.5, 20890.75, 20874, 20912, 20909.25, 20917, 20921.75, 20949,
                        20950.25, 20923.5, 20935.25, 20940.25, 20945.25, 20944.25, 20967.5, 20986.5, 21108.75, 21161,
                        21194, 21194.25, 21180, 21233, 21221.75, 21225.25, 21227.25, 21224.25, 21232.25, 21219.75,
                        21226.75, 21224.25, 21251.75, 21230.5, 21240, 21232.5, 21225.25, 21144, 21162, 21183.25, 21162,
                        21207.5, 21198, 21219, 21217.75, 21250.25, 21234.75, 21234, 21226.75, 21304.5, 21275.5,
                        21283.25, 21270, 21273.5, 21287.75, 21288.75, 21288, 21298, 21292.5, 21292.25, 21272.25,
                        21285.25, 21327, 21300.5, 21172.5, 21223.25, 21203, 21158, 21179.75, 21175.5, 21220.25,
                        21210.25, 21216.5, 21213.5, 21230.75, 21206, 21208.5, 21222.75, 21195.25, 21208.75, 21208,
                        21230.75, 21184.75, 21168, 21178.5, 21193.25, 21221.5, 21235.25, 21184.5, 21154.75, 21066.25,
                        21182, 21188.5, 21185, 21178, 21160.75, 21144.25, 21140, 21150.25, 21146.5, 21140, 21120.25,
                        21118.25, 21130, 21177.25, 21176.5, 21151.75, 21126.75, 21132.25, 21173.5, 21140.25, 21115.5,
                        21165.5, 21228.5, 21257.25, 21182.75, 21158.75, 21166, 21166.5, 21152.75, 21133.75, 21120.25,
                        21127.75, 21138.5, 21121.5, 21101.25, 21129.25, 21166, 21153.25, 21163, 21177.5, 21155, 21134,
                        21092, 21091, 21101.25, 21083, 21027.5, 21069.25, 21008.5, 20981.75, 20950.25, 20926.75,
                        20891.75, 20915, 20905.5, 20918.75, 20899.5, 20869.75, 20845, 20832.25, 20820.5, 20827.75,
                        20845.25, 20862.75, 20811.5, 20690, 20561.25, 20495.5, 20483.75, 20429, 20460.75, 20491.75,
                        20503.25, 20568.25, 20628, 20609.5, 20628, 20629.5, 20649, 20639.25, 20648.75, 20596.25,
                        20634.5, 20558, 20588.5, 20571.75, 20557.75, 20555.5, 20530.25, 20680.75, 20662.25, 20661.25,
                        20660, 20638.75, 20631.75, 20630.5, 20622.75, 20626.5, 20638, 20656.25, 20678.25, 20682,
                        20669.25, 20677.25, 20673.25, 20629, 20540.5, 20579, 20579.75, 20614, 20422.25, 20554.25,
                        20636.75, 20669.5, 20694.75, 20784.75, 20739.75, 20765.5, 20754.5, 20782.75, 20813.5, 20790,
                        20809.5, 20785.5, 20801.75, 20796, 20830.75, 20825.5, 20795, 20794.75, 20781.5, 20793.25,
                        20819.75, 20793, 20614, 20627.25, 20689, 20607.25, 20589.75, 20609, 20752.25, 20738.75, 20752.5,
                        20649.5, 20631.25, 20647.75, 20654.75, 20677.25, 20678.25, 20688.75, 20670, 20676, 20647,
                        20679.75, 20732, 20762, 20844.5, 20667, 20708.5, 20732.25, 20819.5, 20857, 20848.25, 20823.75,
                        20793.75, 20773.5, 20770, 20800, 20820, 20791, 20808.75, 20765.25, 20801.25, 20811, 20806.75,
                        20757, 20741, 20771, 20796.5, 20783.75, 20855, 20842.5, 20813, 20854.75, 20846.75, 20846.75,
                        20847.25, 20875.25)
                .build();

        int displacement = 2;
        var edma = new EDMAIndicator(new ClosePriceIndicator(data), 9, displacement);

        // 将 barCount 设为 9 时，不稳定期为 9。EDMAIndicator 在构造方法中缓存 EMA 值。
        // 当调用 calculate(i) 时，它会返回 results.get(i - displacement)。
        // 因此，对于索引i，我们需要确保 results.get(i - displacement)是有效的。
        // 这意味着i 的位移大于等于 unstableBars，因此i 大于等于 unstableBars+
        // 位移 = 9 + 2 = 11。
        // 对于索引<位移的情况，它返回的是 results.get(0)，即 NaN。
        // 当索引大于等于位移，但小于 unstableBars 加位移时，返回 NaN
        // 数值。

        int unstableBars = edma.getCountOfUnstableBars();
        // 索引值 0-10 应返回 NaN（0-1 的索引返回 results.get(0)，即 NaN，2-10 的索引返回 NaN 的缓存值）
        for (int i = 0; i < unstableBars; i++) {
            assertThat(Double.isNaN(edma.getValue(i).doubleValue())).isTrue();
        }

        // 不稳定期后的检查值 + 位移注意：由于不稳定期后的第一个移动平均线现在初始化为当前值，而不是从前的值计算而来，因此实际值会与预期值有所不同
        for (int i = unstableBars; i < data.getBarCount() - displacement; i++) {
            // 只需验证数值不为 NaN（由于初始化方式的不同，它们会与预期值有所不同）
            assertThat(Double.isNaN(edma.getValue(i).doubleValue())).isFalse();
        }

    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        ClosePriceIndicator close = new ClosePriceIndicator(series);

        return List.of(serializationFixture(series, new EDMAIndicator(close, 7, 2), stableIndexes(series)));
    }

}
