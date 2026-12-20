/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.bars.TimeBarBuilder;
import org.ta4j.core.bars.TimeBarBuilderFactory;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.mocks.MockBarBuilderFactory;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@link ConcurrentBarSeriesBuilder} 的全面单元测试。
 *
 * @since 0.22.2
 */
public class ConcurrentBarSeriesBuilderTest extends AbstractIndicatorTest<BarSeries, Num> {

    public ConcurrentBarSeriesBuilderTest(NumFactory numFactory) {
        super(numFactory);
    }

    // ========== 构造方法和默认值测试 ==========

    @Test
    public void testDefaultConstructor() {
        ConcurrentBarSeriesBuilder builder = new ConcurrentBarSeriesBuilder();
        assertNotNull(builder);
    }

    @Test
    public void testBuildWithDefaults() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().build();

        assertEquals("unnamed_series", series.getName());
        assertEquals(0, series.getBarCount());
        assertEquals(-1, series.getBeginIndex());
        assertEquals(-1, series.getEndIndex());
        assertTrue(series.isEmpty());
        assertEquals(Integer.MAX_VALUE, series.getMaximumBarCount());
        assertTrue(series.numFactory() instanceof DecimalNumFactory);
        assertTrue(series.barBuilderFactory() instanceof TimeBarBuilderFactory);
    }

    // ========== withName() 测试 ==========

    @Test
    public void testWithName() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("MySeries").build();

        assertEquals("MySeries", series.getName());
    }

    @Test
    public void testWithNameNull() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName(null).build();

        assertEquals("unnamed_series", series.getName());
    }

    @Test
    public void testWithNameEmptyString() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("").build();

        assertEquals("", series.getName());
    }

    @Test
    public void testWithNameChaining() {
        ConcurrentBarSeriesBuilder builder = new ConcurrentBarSeriesBuilder();
        ConcurrentBarSeriesBuilder result = builder.withName("Test");
        assertSame(builder, result);
    }

    // ========== withBars() 测试 ==========

    @Test
    public void testWithBars() {
        List<Bar> bars = createTestBars(3);
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("testWithBarsSeries")
                .withBars(bars)
                .build();

        assertEquals(3, series.getBarCount());
        assertEquals(0, series.getBeginIndex());
        assertEquals(2, series.getEndIndex());
        assertFalse(series.isEmpty());
    }

    @Test
    public void testWithBeginIndexPreservesAbsoluteIndexesThroughAppendAndPruning() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withBars(createTestBars(3))
                .withNumFactory(numFactory)
                .withBeginIndex(100)
                .withMaxBarCount(3)
                .build();

        assertEquals(100, series.getBeginIndex());
        assertEquals(102, series.getEndIndex());
        assertEquals(100, series.getRemovedBarsCount());
        assertEquals(createTestBars(3).get(0), series.getBar(100));

        series.addBar(createTestBar(3));

        assertEquals(101, series.getBeginIndex());
        assertEquals(103, series.getEndIndex());
        assertEquals(101, series.getRemovedBarsCount());
        assertEquals(createTestBar(3), series.getBar(103));
    }

    @Test
    public void testWithBeginIndexClampsSubSeriesToRetainedWindow() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withBars(createTestBars(3))
                .withNumFactory(numFactory)
                .withBeginIndex(50)
                .build();

        ConcurrentBarSeries subSeries = series.getSubSeries(0, 52);

        assertEquals(50, subSeries.getBeginIndex());
        assertEquals(51, subSeries.getEndIndex());
        assertEquals(series.getBar(50), subSeries.getBar(50));
    }

    @Test
    public void testWithBeginIndexSupportsIntegerMaximumWithoutWrapping() {
        Bar first = createTestBar(0);
        Bar second = createTestBar(1);
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withBars(List.of(first))
                .withNumFactory(numFactory)
                .withBeginIndex(Integer.MAX_VALUE)
                .build();

        assertEquals(Integer.MAX_VALUE, series.getBeginIndex());
        assertEquals(Integer.MAX_VALUE, series.getEndIndex());
        assertThrows(ArithmeticException.class, () -> series.addBar(second));
        assertEquals(1, series.getBarCount());
        assertThrows(ArithmeticException.class,
                () -> new ConcurrentBarSeriesBuilder().withBars(List.of(first, second))
                        .withNumFactory(numFactory)
                        .withBeginIndex(Integer.MAX_VALUE)
                        .build());
    }

    @Test
    public void testWithBeginIndexRejectsNegativeValues() {
        assertThrows(IllegalArgumentException.class, () -> new ConcurrentBarSeriesBuilder().withBeginIndex(-1));
    }

    @Test
    public void testClearRestoredSeriesResetsInitialIndex() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withBars(createTestBars(1))
                .withNumFactory(numFactory)
                .withBeginIndex(40)
                .withMaxBarCount(10)
                .build();

        series.clear();
        series.addBar(createTestBar(1));

        assertEquals(0, series.getBeginIndex());
        assertEquals(0, series.getEndIndex());
        assertEquals(10, series.getMaximumBarCount());
    }

    @Test
    public void testWithBarsEmptyList() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("testWithBarsEmptyListSeries")
                .withBars(Collections.emptyList())
                .build();

        assertEquals(0, series.getBarCount());
        assertEquals(-1, series.getBeginIndex());
        assertEquals(-1, series.getEndIndex());
        assertTrue(series.isEmpty());
    }

    @Test
    public void testWithBarsCreatesCopy() {
        List<Bar> originalBars = createTestBars(3);
        List<Bar> barsCopy = new ArrayList<>(originalBars);
        ConcurrentBarSeriesBuilder builder = new ConcurrentBarSeriesBuilder().withName("testWithBarsCreatesCopySeries")
                .withBars(barsCopy);

        // 修改原始列表
        barsCopy.add(createTestBar(3));

        ConcurrentBarSeries series = builder.build();
        assertEquals(3, series.getBarCount()); // 仍应为 3，而非 4
    }

    @Test
    public void testWithBarsChaining() {
        ConcurrentBarSeriesBuilder builder = new ConcurrentBarSeriesBuilder();
        ConcurrentBarSeriesBuilder result = builder.withBars(Collections.emptyList());
        assertSame(builder, result);
    }

    // ========== withNumFactory() 测试 ==========

    @Test
    public void testWithNumFactory() {
        NumFactory customFactory = numFactory instanceof DoubleNumFactory ? DecimalNumFactory.getInstance()
                : DoubleNumFactory.getInstance();

        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("testWithNumFactorySeries")
                .withNumFactory(customFactory)
                .build();

        assertSame(customFactory, series.numFactory());
    }

    @Test
    public void testWithNumFactoryChaining() {
        ConcurrentBarSeriesBuilder builder = new ConcurrentBarSeriesBuilder();
        ConcurrentBarSeriesBuilder result = builder.withNumFactory(numFactory);
        assertSame(builder, result);
    }

    // ========== withBarBuilderFactory() 测试 ==========

    @Test
    public void testWithBarBuilderFactory() {
        BarBuilderFactory customFactory = new MockBarBuilderFactory();

        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("testWithBarBuilderFactorySeries")
                .withBarBuilderFactory(customFactory)
                .build();

        assertSame(customFactory, series.barBuilderFactory());
    }

    @Test
    public void testWithBarBuilderFactoryChaining() {
        ConcurrentBarSeriesBuilder builder = new ConcurrentBarSeriesBuilder();
        BarBuilderFactory factory = new MockBarBuilderFactory();
        ConcurrentBarSeriesBuilder result = builder.withBarBuilderFactory(factory);
        assertSame(builder, result);
    }

    // ========== withMaxBarCount() 测试 ==========

    @Test
    public void testWithMaxBarCount() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("testWithMaxBarCountSeries")
                .withMaxBarCount(100)
                .build();

        assertEquals(100, series.getMaximumBarCount());
    }

    @Test
    public void testWithMaxBarCountAtMaxValueKeepsSeriesUnconstrained() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder()
                .withName("testWithMaxBarCountAtMaxValueKeepsSeriesUnconstrainedSeries")
                .withMaxBarCount(Integer.MAX_VALUE)
                .build();

        series.setMaximumBarCount(100);
        assertEquals(100, series.getMaximumBarCount());
    }

    @Test
    public void testWithMaxBarCountZero() {
        // 最大 K 线数量必须严格为正数
        assertThrows(IllegalArgumentException.class,
                () -> new ConcurrentBarSeriesBuilder().withName("testWithMaxBarCountZeroSeries")
                        .withMaxBarCount(0)
                        .build());
    }

    @Test
    public void testWithMaxBarCountNegative() {
        // 最大 K 线数量必须严格为正数
        assertThrows(IllegalArgumentException.class,
                () -> new ConcurrentBarSeriesBuilder().withName("testWithMaxBarCountNegativeSeries")
                        .withMaxBarCount(-1)
                        .build());
    }

    @Test
    public void testWithMaxBarCountChaining() {
        ConcurrentBarSeriesBuilder builder = new ConcurrentBarSeriesBuilder();
        ConcurrentBarSeriesBuilder result = builder.withMaxBarCount(100);
        assertSame(builder, result);
    }

    // ==================== Builder Pattern (Fluent Interface) Tests
    // ====================

    @Test
    public void testFluentInterfaceChaining() {
        List<Bar> bars = createTestBars(2);
        BarBuilderFactory factory = new MockBarBuilderFactory();

        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("FluentTest")
                .withBars(bars)
                .withNumFactory(numFactory)
                .withBarBuilderFactory(factory)
                .withMaxBarCount(50)
                .build();

        assertEquals("FluentTest", series.getName());
        assertEquals(2, series.getBarCount());
        assertSame(numFactory, series.numFactory());
        assertSame(factory, series.barBuilderFactory());
        assertEquals(50, series.getMaximumBarCount());
        // 受限状态是内部的，不通过公共 API 公开
    }

    @Test
    public void testBuildWithoutMaxBarCountIsConstrained() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder()
                .withName("testBuildWithoutMaxBarCountIsConstrainedSeries")
                .withBars(createTestBars(1))
                .build();

        assertThrows(IllegalStateException.class, () -> series.setMaximumBarCount(50));
    }

    @Test
    public void testBuildWithMaxBarCountAllowsUpdates() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder()
                .withName("testBuildWithMaxBarCountAllowsUpdatesSeries")
                .withBars(createTestBars(1))
                .withMaxBarCount(50)
                .build();

        series.setMaximumBarCount(75);
        assertEquals(75, series.getMaximumBarCount());
    }

    // ========== 构建后重置测试 ==========

    @Test
    public void testBuilderResetsAfterBuild() {
        ConcurrentBarSeriesBuilder builder = new ConcurrentBarSeriesBuilder().withName("First").withMaxBarCount(100);

        ConcurrentBarSeries first = builder.build();
        assertEquals("First", first.getName());
        assertEquals(100, first.getMaximumBarCount());
        // 受限状态是内部的，不通过公共 API 公开

        // 构建器应该被重置，因此第二次构建应该使用默认设置
        ConcurrentBarSeries second = builder.build();
        assertEquals("unnamed_series", second.getName());
        assertEquals(Integer.MAX_VALUE, second.getMaximumBarCount());
        // 受限状态是内部的，不通过公共 API 公开
    }

    @Test
    public void testBuilderResetsBarsAfterBuild() {
        List<Bar> bars1 = createTestBars(3);
        ConcurrentBarSeriesBuilder builder = new ConcurrentBarSeriesBuilder()
                .withName("testBuilderResetsBarsAfterBuildSeries")
                .withBars(bars1);

        ConcurrentBarSeries first = builder.build();
        assertEquals(3, first.getBarCount());

        // 构建器应被重置，因此第二次构建应为空
        ConcurrentBarSeries second = builder.withName("testBuilderResetsBarsAfterBuildSeries").build();
        assertEquals(0, second.getBarCount());
    }

    // ========== 使用所有配置进行测试 ==========

    @Test
    public void testBuildWithAllConfigurations() {
        List<Bar> bars = createTestBars(5);
        NumFactory customNumFactory = numFactory instanceof DoubleNumFactory ? DecimalNumFactory.getInstance()
                : DoubleNumFactory.getInstance();
        BarBuilderFactory customBarFactory = new MockBarBuilderFactory();

        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("CompleteTest")
                .withBars(bars)
                .withNumFactory(customNumFactory)
                .withBarBuilderFactory(customBarFactory)
                .withMaxBarCount(200)
                .build();

        assertEquals("CompleteTest", series.getName());
        assertEquals(5, series.getBarCount());
        assertEquals(0, series.getBeginIndex());
        assertEquals(4, series.getEndIndex());
        assertSame(customNumFactory, series.numFactory());
        assertSame(customBarFactory, series.barBuilderFactory());
        assertEquals(200, series.getMaximumBarCount());
        // 受限状态是内部的，不通过公共 API 公开
        assertFalse(series.isEmpty());
    }

    @Test
    public void testBuildWithEmptyBarsAndAllConfigurations() {
        NumFactory customNumFactory = numFactory instanceof DoubleNumFactory ? DecimalNumFactory.getInstance()
                : DoubleNumFactory.getInstance();
        BarBuilderFactory customBarFactory = new MockBarBuilderFactory();

        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("EmptyBarsTest")
                .withBars(Collections.emptyList())
                .withNumFactory(customNumFactory)
                .withBarBuilderFactory(customBarFactory)
                .withMaxBarCount(50)
                .build();

        assertEquals("EmptyBarsTest", series.getName());
        assertEquals(0, series.getBarCount());
        assertEquals(-1, series.getBeginIndex());
        assertEquals(-1, series.getEndIndex());
        assertSame(customNumFactory, series.numFactory());
        assertSame(customBarFactory, series.barBuilderFactory());
        assertEquals(50, series.getMaximumBarCount());
        // 受限状态是内部的，不通过公共 API 公开
        assertTrue(series.isEmpty());
    }

    // ========== 多次构建测试 ==========

    @Test
    public void testMultipleBuilds() {
        ConcurrentBarSeriesBuilder builder = new ConcurrentBarSeriesBuilder();

        ConcurrentBarSeries series1 = builder.withName("Series1").build();
        ConcurrentBarSeries series2 = builder.withName("Series2").withMaxBarCount(100).build();
        ConcurrentBarSeries series3 = builder.withName("Series3").withBars(createTestBars(2)).build();

        assertEquals("Series1", series1.getName());
        assertEquals("Series2", series2.getName());
        assertEquals(100, series2.getMaximumBarCount());
        assertEquals("Series3", series3.getName());
        assertEquals(2, series3.getBarCount());
    }

    // ========== 边缘案例测试 ==========

    @Test
    public void testBuildWithSingleBar() {
        List<Bar> singleBar = createTestBars(1);
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("testBuildWithSingleBarSeries")
                .withBars(singleBar)
                .build();

        assertEquals(1, series.getBarCount());
        assertEquals(0, series.getBeginIndex());
        assertEquals(0, series.getEndIndex());
    }

    @Test
    public void testBuildWithLargeBarCount() {
        List<Bar> manyBars = createTestBars(1000);
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("testBuildWithLargeBarCountSeries")
                .withBars(manyBars)
                .build();

        assertEquals(1000, series.getBarCount());
        assertEquals(0, series.getBeginIndex());
        assertEquals(999, series.getEndIndex());
    }

    @Test
    public void testBuildWithMaxBarCountApplied() {
        List<Bar> bars = createTestBars(10);
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("testBuildWithMaxBarCountAppliedSeries")
                .withBars(bars)
                .withMaxBarCount(5)
                .build();

        // Max 条数立即生效，因此应仅保留 5 条条。当条数被移除时，beginIndex 会根据 removedBarsCount 进行调整。
        assertEquals(5, series.getBarCount());
        assertEquals(5, series.getMaximumBarCount());
        assertEquals(5, series.getBeginIndex()); // 在移除 5 根 K 线后进行调整
        assertEquals(9, series.getEndIndex()); // 索引末尾保持为 9（原始最后一根 K 线）。
        assertEquals(5, series.getRemovedBarsCount());
    }

    @Test
    public void testBuildReturnsConcurrentBarSeries() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder()
                .withName("testBuildReturnsConcurrentBarSeriesSeries")
                .build();
        assertTrue(series instanceof ConcurrentBarSeries);
    }

    // ========== 空参数处理测试 ==========

    @Test
    public void testWithBarsNull() {
        assertThrows(NullPointerException.class, () -> {
            new ConcurrentBarSeriesBuilder().withBars(null);
        });
    }

    @Test
    public void testWithNumFactoryNull() {
        // Null numFactory 应该被接受（在构建时会使用默认值或失败）。实际上，从实现来看，它只是将变量赋值为
        // null。让我们验证一下它不会立即抛出异常。
        ConcurrentBarSeriesBuilder builder = new ConcurrentBarSeriesBuilder();
        builder.withNumFactory(null);
        // 工程可能会失败，但建筑工人可以接受零。
    }

    @Test
    public void testWithBarBuilderFactoryNull() {
        // 应接受 Null barBuilderFactory（将在构建过程中使用默认值或失败）
        ConcurrentBarSeriesBuilder builder = new ConcurrentBarSeriesBuilder();
        builder.withBarBuilderFactory(null);
        // 工程可能会失败，但建筑工人可以接受零。
    }

    // ========== 构建器状态隔离测试 ==========

    @Test
    public void testBuilderStateIsolation() {
        List<Bar> bars1 = createTestBars(3);
        List<Bar> bars2 = createTestBars(5);

        ConcurrentBarSeriesBuilder builder = new ConcurrentBarSeriesBuilder().withName("Test1")
                .withBars(bars1)
                .withMaxBarCount(100);

        ConcurrentBarSeries series1 = builder.build();

        // 修改第二序列的构建器
        builder.withName("Test2").withBars(bars2).withMaxBarCount(200);

        ConcurrentBarSeries series2 = builder.build();

        // 第一个序列不应受到影响
        assertEquals("Test1", series1.getName());
        assertEquals(3, series1.getBarCount());
        assertEquals(100, series1.getMaximumBarCount());

        // 第二个系列应该有新的值
        assertEquals("Test2", series2.getName());
        assertEquals(5, series2.getBarCount());
        assertEquals(200, series2.getMaximumBarCount());
    }

    // ========== 默认 BarBuilderFactory 测试 ==========

    @Test
    public void testDefaultBarBuilderFactory() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder().withName("testDefaultBarBuilderFactorySeries")
                .build();
        BarBuilderFactory factory = series.barBuilderFactory();
        assertNotNull(factory);
        assertTrue(factory instanceof TimeBarBuilderFactory);
    }

    @Test
    public void testDefaultBarBuilderFactoryCreatesRealtimeBars() {
        ConcurrentBarSeries series = new ConcurrentBarSeriesBuilder()
                .withName("testDefaultBarBuilderFactoryCreatesRealtimeBarsSeries")
                .build();
        BarBuilderFactory factory = series.barBuilderFactory();

        // 默认工厂应生成实时 K 线（TimeBarBuilderFactory(true)）
        BarBuilder builder = factory.createBarBuilder(series);
        assertNotNull(builder);
    }

    // ========== UNNAMED_SERIES_NAME 常量测试 ==========

    @Test
    public void testUnnamedSeriesNameConstant() {
        ConcurrentBarSeries series1 = new ConcurrentBarSeriesBuilder().build();
        ConcurrentBarSeries series2 = new ConcurrentBarSeriesBuilder().withName(null).build();

        assertEquals("unnamed_series", series1.getName());
        assertEquals("unnamed_series", series2.getName());
    }

    // ========== 辅助方法 ==========

    private List<Bar> createTestBars(int count) {
        List<Bar> bars = new ArrayList<>();
        Instant baseTime = Instant.parse("2024-01-01T00:00:00Z");
        for (int i = 0; i < count; i++) {
            bars.add(createTestBar(i, baseTime));
        }
        return bars;
    }

    private Bar createTestBar(int index) {
        return createTestBar(index, Instant.parse("2024-01-01T00:00:00Z"));
    }

    private Bar createTestBar(int index, Instant baseTime) {
        return new TimeBarBuilder(numFactory).timePeriod(Duration.ofDays(1))
                .endTime(baseTime.plus(Duration.ofDays(index)))
                .openPrice(numOf(index + 1))
                .highPrice(numOf(index + 2))
                .lowPrice(numOf(index))
                .closePrice(numOf(index + 1.5))
                .volume(numOf(index * 100))
                .amount(numOf(index * 1000))
                .trades(index * 10L)
                .build();
    }
}
