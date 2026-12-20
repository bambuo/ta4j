/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.serializationSeries;
import static org.ta4j.core.indicators.IndicatorSerializationRoundTripTestSupport.stableIndexes;

import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.ta4j.core.TestUtils.assertNumEquals;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.indicators.CachedIndicator;
import java.util.concurrent.atomic.AtomicBoolean;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class AnchoredVWAPIndicatorTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    private BarSeries series;

    /**
     * 创建一个新的 AnchoredVWAPIndicatorTest 实例。
     */
    public AnchoredVWAPIndicatorTest(NumFactory numFactory) {
        super(numFactory);
    }

    /**
     * 初始化这些场景中使用的测试夹具。
     */
    @BeforeEach
    public void setUp() {
        series = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        series.barBuilder().openPrice(10).closePrice(10).highPrice(10).lowPrice(10).volume(100).add();
        series.barBuilder().openPrice(11).closePrice(11).highPrice(11).lowPrice(11).volume(200).add();
        series.barBuilder().openPrice(12).closePrice(12).highPrice(12).lowPrice(12).volume(150).add();
        series.barBuilder().openPrice(13).closePrice(13).highPrice(13).lowPrice(13).volume(300).add();
        series.barBuilder().openPrice(14).closePrice(14).highPrice(14).lowPrice(14).volume(250).add();
    }

    /**
     * 实现从固定索引开始的锚定功能。
     */
    @Test
    public void anchoredFromFixedIndex() {
        var anchored = new AnchoredVWAPIndicator(series, 2);

        assertThat(anchored.getAnchorIndex(4)).isEqualTo(2);
        assertThat(anchored.getWindowStartIndex(4)).isEqualTo(2);
        assertNumEquals((12 * 150 + 13 * 300 + 14 * 250) / 700d, anchored.getValue(4));
    }

    /**
     * 在信号出现时执行锚定重置操作。
     */
    @Test
    public void anchorResetsOnSignal() {
        var signal = new AnchorSignal(series, 0, 0, 3);
        var anchored = new AnchoredVWAPIndicator(series, signal);

        assertThat(anchored.getAnchorIndex(2)).isEqualTo(0);
        assertNumEquals((10 * 100 + 11 * 200 + 12 * 150) / 450d, anchored.getValue(2));

        assertThat(anchored.getAnchorIndex(3)).isEqualTo(3);
        assertNumEquals(13d, anchored.getValue(3));

        assertThat(anchored.getAnchorIndex(4)).isEqualTo(3);
        assertNumEquals((13 * 300 + 14 * 250) / 550d, anchored.getValue(4));
    }

    /**
     * 在序列开始之前实施固定价格锁定。
     */
    @Test
    public void clampsAnchorBeforeSeriesStart() {
        var anchored = new AnchoredVWAPIndicator(series, -5);

        assertThat(anchored.getAnchorIndex(0)).isEqualTo(series.getBeginIndex());
        assertNumEquals(10d, anchored.getValue(0));
    }

    /**
     * 实现来自不同系列的拒绝信号。
     */
    @Test
    public void rejectsAnchorSignalFromDifferentSeries() {
        var otherSeries = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        otherSeries.barBuilder().openPrice(1).closePrice(1).highPrice(1).lowPrice(1).volume(1).add();
        var alienSignal = new AnchorSignal(otherSeries, 0, 0);

        assertThatThrownBy(() -> new AnchoredVWAPIndicator(series, alienSignal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("bar series");
    }

    /**
     * 验证往返序列化与反序列化功能是否正常。
     */
    @Test
    public void shouldRoundTripSerializeAndDeserialize() {
        var anchored = new AnchoredVWAPIndicator(series, 1);

        String json = anchored.toJson();
        Indicator<?> restored = Indicator.fromJson(series, json);

        assertThat(restored).isInstanceOf(AnchoredVWAPIndicator.class);
        var restoredIndicator = (AnchoredVWAPIndicator) restored;
        assertThat(restoredIndicator.toDescriptor()).isEqualTo(anchored.toDescriptor());
        assertThat(restoredIndicator.getCountOfUnstableBars()).isEqualTo(anchored.getCountOfUnstableBars());
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertThat(restoredIndicator.getValue(i)).isEqualByComparingTo(anchored.getValue(i));
            assertThat(restoredIndicator.getAnchorIndex(i)).isEqualTo(anchored.getAnchorIndex(i));
        }
    }

    /**
     * 验证不稳定的 K 线是否跟随输入的预热阶段。
     */
    @Test
    public void unstableBarsTrackInputWarmup() {
        BarSeries syntheticSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 1, 1, 1, 1, 1)
                .build();
        MockIndicator price = new MockIndicator(syntheticSeries, 1,
                List.of(numOf(10), numOf(11), numOf(12), numOf(13), numOf(14), numOf(15)));
        MockIndicator volume = new MockIndicator(syntheticSeries, 4, List.of(numFactory.one(), numFactory.one(),
                numFactory.one(), numFactory.one(), numFactory.one(), numFactory.one()));
        AnchoredVWAPIndicator indicator = new AnchoredVWAPIndicator(price, volume, 0);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(4);
        assertThat(indicator.getValue(3).isNaN()).isTrue();
        assertNumEquals(12, indicator.getValue(4));
    }

    /**
     * 验证不稳定的 K 线包含锚定信号预热期。
     */
    @Test
    public void unstableBarsIncludeAnchorSignalWarmup() {
        BarSeries syntheticSeries = new MockBarSeriesBuilder().withNumFactory(numFactory)
                .withData(1, 1, 1, 1, 1, 1)
                .build();
        MockIndicator price = new MockIndicator(syntheticSeries, 1,
                List.of(numOf(10), numOf(11), numOf(12), numOf(13), numOf(14), numOf(15)));
        MockIndicator volume = new MockIndicator(syntheticSeries, 4, List.of(numFactory.one(), numFactory.one(),
                numFactory.one(), numFactory.one(), numFactory.one(), numFactory.one()));
        Indicator<Boolean> signal = new AnchorSignal(syntheticSeries, 5, 2);

        AnchoredVWAPIndicator indicator = new AnchoredVWAPIndicator(price, volume, signal, 0);

        assertThat(indicator.getCountOfUnstableBars()).isEqualTo(5);
    }

    private static final class AnchorSignal implements Indicator<Boolean> {

        private final BarSeries series;
        private final Set<Integer> anchors;
        private final int unstableBars;

        /**
         * 实现了锚定信号。
         */
        private AnchorSignal(BarSeries series, int unstableBars, int... anchorIndexes) {
            this.series = series;
            this.unstableBars = unstableBars;
            this.anchors = new HashSet<>();
            for (int index : anchorIndexes) {
                anchors.add(index);
            }
        }

        /**
         * 返回请求索引处的值。
         */
        @Override
        public Boolean getValue(int index) {
            return anchors.contains(index);
        }

        /**
         * 返回与这个指标绑定的 K 线序列
         */
        @Override
        public BarSeries getBarSeries() {
            return series;
        }

        /**
         * 返回在数值变得可靠之前所需的不稳定 K 线的数量。
         */
        @Override
        public int getCountOfUnstableBars() {
            return unstableBars;
        }
    }

    @Override
    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        BarSeries series = serializationSeries(numFactory);
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        VolumeIndicator volume = new VolumeIndicator(series);

        return List
                .of(serializationFixture(series, new AnchoredVWAPIndicator(close, volume, 5), stableIndexes(series)));
    }

    @Test
    public void transientAnchorSignalIsUncachedNaN() {
        BarSeries prices = unitVolumeSeries(10, 20, 30, 40);
        AtomicBoolean signalFailing = new AtomicBoolean(true);
        var anchored = new AnchoredVWAPIndicator(new ClosePriceIndicator(prices), new VolumeIndicator(prices),
                anchorSignal(prices, 1, signalFailing), 0);

        assertThat(anchored.getValue(2).isNaN()).isTrue();
        signalFailing.set(false);

        assertNumEquals(25, anchored.getValue(2));
        assertThat(anchored.getAnchorIndex(2)).isEqualTo(1);
    }

    @Test
    public void falseAnchorSignalKeepsTheDefaultAnchor() {
        BarSeries prices = unitVolumeSeries(10, 20, 30, 40);
        var anchored = new AnchoredVWAPIndicator(new ClosePriceIndicator(prices), new VolumeIndicator(prices),
                anchorSignal(prices, -1, new AtomicBoolean(false)), 0);

        assertNumEquals(20, anchored.getValue(2));
        assertThat(anchored.getAnchorIndex(2)).isEqualTo(0);
    }

    private BarSeries unitVolumeSeries(double... closes) {
        BarSeries prices = new MockBarSeriesBuilder().withNumFactory(numFactory).build();
        for (double close : closes) {
            prices.barBuilder().openPrice(close).highPrice(close).lowPrice(close).closePrice(close).volume(1).add();
        }
        return prices;
    }

    private static CachedIndicator<Boolean> anchorSignal(BarSeries prices, int anchorIndex,
            AtomicBoolean signalFailing) {
        return new CachedIndicator<>(prices) {
            @Override
            protected Boolean calculate(int index) {
                if (index == anchorIndex && signalFailing.get()) {
                    markResultTransient();
                    return false;
                }
                return index == anchorIndex;
            }

            @Override
            public int getCountOfUnstableBars() {
                return 0;
            }
        };
    }
}
