/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.MethodSource;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.Indicator;
import org.ta4j.core.IndicatorFactory;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 抽象测试类用于扩展 BarSeries，同时包含其他测试案例。扩展类将被调用两次。第一次使用
 * {@link DecimalNum#valueOf}，第二次使用 {@link DoubleNum#valueOf}
 * 作为<code>Function<Number, Num></></code>参数。这应该确保定义的测试案例适用于这两种数据类型。
 *
 * @param <D> 测试对象的数据来源，用于 Excel
 *            工作表验证（可以是<code>Indicator<Num></code>或<code>BarSeries</code>等）。
 * @param <I> 测试指标的通用类（可以是<code>Num</code>、<code>Boolean</code>等）
 */
@ParameterizedClass(name = "Test Case: {index} (1=DoubleNum, 2=DecimalNum)")
@MethodSource("function")
public abstract class AbstractIndicatorTest<D, I> {

    public final NumFactory numFactory;

    /**
     * 每个子类对应的工厂数量；{@link ParameterizedClass} 和 {@link MethodSource} 是继承的，因此子类只声明
     * {@code NumFactory} 构造方法。
     *
     * @return 待测试的生产工厂
     */
    public static List<NumFactory> function() {
        return List.of(DoubleNumFactory.getInstance(), DecimalNumFactory.getInstance());
    }

    private final IndicatorFactory<D, I> factory;

    /**
     * 构造方法。
     *
     * @param factory    IndicatorFactory 用于根据给定数据和参数构建指标。
     * @param numFactory 将数字转换为数值实现的过程（由 Junit 自动插入）
     */
    public AbstractIndicatorTest(IndicatorFactory<D, I> factory, NumFactory numFactory) {
        this.numFactory = numFactory;
        this.factory = factory;
    }

    /**
     * 构造方法
     *
     * @param numFactory 将数字转换为数值实现的函数（由 Junit 自动插入）
     */
    public AbstractIndicatorTest(NumFactory numFactory) {
        this.numFactory = numFactory;
        this.factory = null;
    }

    /**
     * 从数据和参数中生成一个指标
     *
     * @param data   指标数据
     * @param params 指标参数
     * @return 从给定参数中的 indicator<I>
     */
    public Indicator<I> getIndicator(D data, Object... params) {
        assert factory != null;
        return factory.getIndicator(data, params);
    }

    @Test
    public void serializationFixturesRoundTrip() {
        for (IndicatorSerializationFixture<?> fixture : serializationFixtures()) {
            IndicatorSerializationRoundTripTestSupport.assertIndicatorRoundTrips(fixture);
        }
    }

    protected List<IndicatorSerializationFixture<?>> serializationFixtures() {
        return List.of();
    }

    protected static <T> IndicatorSerializationFixture<T> serializationFixture(BarSeries series,
            Indicator<T> indicator) {
        return new IndicatorSerializationFixture<>(series, indicator, representativeIndexes(series));
    }

    protected static <T> IndicatorSerializationFixture<T> serializationFixture(BarSeries series, Indicator<T> indicator,
            int... indexes) {
        return new IndicatorSerializationFixture<>(series, indicator, indexes);
    }

    protected Num numOf(Number n) {
        return numFactory.numOf(n);
    }

    public BarSeries getBarSeries(String name) {
        return new BaseBarSeriesBuilder().withNumFactory(numFactory).withName(name).build();
    }

    private static int[] representativeIndexes(BarSeries series) {
        int beginIndex = series.getBeginIndex();
        int endIndex = series.getEndIndex();
        if (endIndex < beginIndex) {
            return new int[0];
        }
        int middleIndex = beginIndex + (endIndex - beginIndex) / 2;
        if (beginIndex == endIndex) {
            return new int[] { beginIndex };
        }
        if (middleIndex == beginIndex || middleIndex == endIndex) {
            return new int[] { beginIndex, endIndex };
        }
        return new int[] { beginIndex, middleIndex, endIndex };
    }

    protected record IndicatorSerializationFixture<T>(BarSeries series, Indicator<T> indicator, int[] indexes) {

        public IndicatorSerializationFixture {
            Objects.requireNonNull(series, "series");
            Objects.requireNonNull(indicator, "indicator");
            indexes = Objects.requireNonNull(indexes, "indexes").clone();
        }

        @Override
        public int[] indexes() {
            return indexes.clone();
        }
    }
}
