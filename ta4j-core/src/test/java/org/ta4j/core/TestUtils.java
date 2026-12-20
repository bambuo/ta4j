/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.math.BigDecimal;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.ta4j.core.mocks.MockBarBuilderFactory;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@code Num} 测试的工具类。
 */
public class TestUtils {

    /** 双相等性检查的偏移量 */
    public static final double GENERAL_OFFSET = 0.0001;

    private static final Logger log = LoggerFactory.getLogger(TestUtils.class);

    /**
     * 验证实际的 {@code Num} 值是否等于给定的 {@code String} 表示形式。
     *
     * @param expected 将给定的 {@code String} 表示形式与实际值进行比较
     * @param actual   实际的 {@code Num} 数值
     * @throws AssertionError 如果实际值不等于给定的 {@code String} 表示形式
     */
    public static void assertNumEquals(String expected, Num actual) {
        assertEquals(actual.getNumFactory().numOf(new BigDecimal(expected)), actual);
    }

    /**
     * 验证实际得到的 {@code Num} 值是否等于给定的 {@code Num} 值。
     *
     * @param expected 将给定的 {@code Num} 表示形式与实际值进行比较
     * @param actual   实际的 {@code Num} 数值
     * @throws AssertionError 如果实际值不等于给定的 {@code Num} 表示形式
     */
    public static void assertNumEquals(Num expected, Num actual) {
        assertEquals(expected, actual);
    }

    /**
     * 验证实际的 {@code Num} 值是否等于给定的 {@code Num} 表示值（在正偏移范围内）。
     *
     * @param expected 将给定的 {@code Num} 表示形式与实际值进行比较
     * @param actual   实际的 {@code Num} 数值
     * @param offset   预期值与实际值之间的允许差异
     * @throws AssertionError 如果实际值不等于给定的 {@code Num} 表示形式在偏移范围内的数值
     */
    public static void assertNumEquals(Num expected, Num actual, double offset) {
        if (Num.isNaNOrNull(expected) || Num.isNaNOrNull(actual)) {
            boolean expectedIsNaN = Num.isNaNOrNull(expected);
            boolean actualIsNaN = Num.isNaNOrNull(actual);
            if (expectedIsNaN != actualIsNaN) {
                throw new AssertionError("Expected: " + expected + " Actual: " + actual);
            }
            return;
        }
        assertEquals(expected.doubleValue(), actual.doubleValue(), offset);
    }

    /**
     * 验证实际的 {@code Num} 值是否等于给定的 {@code int} 表示形式。
     *
     *
     * @param expected 将给定的 {@code int} 表示形式与实际值进行比较
     * @param actual   实际的 {@code Num} 数值
     * @throws AssertionError 如果实际值不等于给定的 {@code int} 表示形式
     */
    public static void assertNumEquals(int expected, Num actual) {
        if (actual.isNaN()) {
            throw new AssertionError("Expected: " + expected + " Actual: " + actual);
        }
        assertEquals(actual.getNumFactory().numOf(expected), actual);
    }

    /**
     * 验证实际的 {@code Num} 值是否等于给定的 {@code double} 表示值（在正偏移范围内）。
     *
     * @param expected 将给定的 {@code double} 表示形式与实际值进行比较
     * @param actual   实际的 {@code Num} 数值
     * @throws AssertionError 如果实际值不等于给定的 {@code double} 表示形式
     */
    public static void assertNumEquals(double expected, Num actual) {
        assertEquals(expected, actual.doubleValue(), GENERAL_OFFSET);
    }

    /**
     * 验证实际的 {@code Num} 值并不等于给定的 {@code int} 表示值。
     *
     * @param actual     实际的 {@code Num} 数值
     * @param unexpected 将给定的 {@code int} 表示形式与实际值进行比较
     * @throws AssertionError 如果实际值等于给定的 {@code int} 表示
     */
    public static void assertNumNotEquals(int unexpected, Num actual) {
        assertNotEquals(actual.getNumFactory().numOf(unexpected), actual);
    }

    /**
     * 验证两个指标的大小和数值到偏移量的一致性
     *
     * @param expected 预期值的指标
     * @param actual   实际值的指标
     */
    public static void assertIndicatorEquals(Indicator<Num> expected, Indicator<Num> actual) {
        org.junit.jupiter.api.Assertions.assertEquals(expected.getBarSeries().getBarCount(),
                actual.getBarSeries().getBarCount(), "Size does not match,");
        for (int i = 0; i < expected.getBarSeries().getBarCount(); i++) {
            Num expectedValue = expected.getValue(i);
            Num actualValue = actual.getValue(i);

            // 处理 NaN 值——如果两个都为 NaN，则它们匹配；如果只有一个为 NaN，则它们不匹配。
            if (Num.isNaNOrNull(expectedValue) || Num.isNaNOrNull(actualValue)) {
                boolean expectedIsNaN = Num.isNaNOrNull(expectedValue);
                boolean actualIsNaN = Num.isNaNOrNull(actualValue);
                if (expectedIsNaN != actualIsNaN) {
                    throw new AssertionError(String.format("Failed at index %s: %s expected %s but actual was %s", i,
                            actual.toString(), expectedValue, actualValue));
                }
                // 这两个都是 NaN 级别，继续到下一个索引
                continue;
            }

            assertEquals(expectedValue.doubleValue(), actualValue.doubleValue(), GENERAL_OFFSET,
                    String.format("Failed at index %s: %s", i, actual.toString()));
        }
    }

    /**
     * 验证两个指标要么大小不同，要么数值与偏移量不同
     *
     * @param expected 预期值的指标
     * @param actual   实际值的指标
     */
    public static void assertIndicatorNotEquals(Indicator<Num> expected, Indicator<Num> actual) {
        if (expected.getBarSeries().getBarCount() != actual.getBarSeries().getBarCount())
            return;
        for (int i = 0; i < expected.getBarSeries().getBarCount(); i++) {
            if (Math.abs(expected.getValue(i).doubleValue() - actual.getValue(i).doubleValue()) > GENERAL_OFFSET)
                return;
        }
        throw new AssertionError("Indicators match to " + GENERAL_OFFSET);
    }

    /**
     * 验证实际的 {@code Num} 值并不等于给定的 {@code String} 表示值。
     *
     * @param actual   实际的 {@code Num} 数值
     * @param expected 将给定的 {@code String} 表示形式与实际值进行比较
     * @throws AssertionError 如果实际值等于给定的 {@code String} 表示
     */
    public static void assertNumNotEquals(String expected, Num actual) {
        assertNotEquals(actual.getNumFactory().numOf(new BigDecimal(expected)), actual);
    }

    /**
     * 验证实际的 {@code Num} 值不等于给定的 {@code Num} 值。
     *
     * @param actual   实际的 {@code Num} 数值
     * @param expected 将给定的 {@code Num} 表示形式与实际值进行比较
     * @throws AssertionError 如果实际值等于给定的 {@code Num} 表示
     */
    public static void assertNumNotEquals(Num expected, Num actual) {
        assertNotEquals(expected, actual);
    }

    /**
     * 验证实际的 {@code Num} 值是否不等于给定的 {@code double} 表示值（在正偏移范围内）。
     *
     * @param actual   实际的 {@code Num} 数值
     * @param expected 将给定的 {@code double} 表示形式与实际值进行比较
     * @throws AssertionError 如果实际值等于给定的 {@code double} 表示
     */
    public static void assertNumNotEquals(double expected, Num actual) {
        assertNotEquals(expected, actual.doubleValue(), GENERAL_OFFSET);
    }

    /**
     * 验证两个指标的大小和值是否相同。
     *
     * @param expected 预期值的指标
     * @param actual   实际值的指标
     */
    public static void assertIndicatorEquals(Indicator<Num> expected, Indicator<Num> actual, Num delta) {
        org.junit.jupiter.api.Assertions.assertEquals(expected.getBarSeries().getBarCount(),
                actual.getBarSeries().getBarCount(), "Size does not match,");
        for (int i = expected.getBarSeries().getBeginIndex(); i < expected.getBarSeries().getEndIndex(); i++) {
            Num expectedValue = expected.getValue(i);
            Num actualValue = actual.getValue(i);

            if (expectedValue.isNaN() || actualValue.isNaN()) {
                if (expectedValue.isNaN() && actualValue.isNaN()) {
                    continue;
                }
                throw new AssertionError(String.format("Failed at index %s: expected %s but actual was %s", i,
                        expectedValue, actualValue));
            }

            // 通过字符串转换为 DecimalNum（自动精度）可以避免类型转换异常
            Num exp = DecimalNum.valueOf(expectedValue.toString());
            Num act = DecimalNum.valueOf(actualValue.toString());
            Num result = exp.minus(act).abs();
            if (result.isGreaterThan(delta)) {
                log.debug("{} expected does not match", exp);
                log.debug("{} actual", act);
                log.debug("{} offset", delta);
                String expString = exp.toString();
                String actString = act.toString();
                int minLen = Math.min(expString.length(), actString.length());
                if (expString.length() > minLen)
                    expString = expString.substring(0, minLen) + "..";
                if (actString.length() > minLen)
                    actString = actString.substring(0, minLen) + "..";
                throw new AssertionError(
                        String.format("Failed at index %s: expected %s but actual was %s", i, expString, actString));
            }
        }
    }

    /**
     * 验证两个指标要么大小不同，要么数值与偏移量不同
     *
     * @param expected 预期值的指标
     * @param actual   实际值的指标
     * @param delta    指标必须与之不同的偏移量
     */
    public static void assertIndicatorNotEquals(Indicator<Num> expected, Indicator<Num> actual, Num delta) {
        if (expected.getBarSeries().getBarCount() != actual.getBarSeries().getBarCount()) {
            return;
        }
        for (int i = 0; i < expected.getBarSeries().getBarCount(); i++) {
            Num expectedValue = expected.getValue(i);
            Num actualValue = actual.getValue(i);

            // 处理可能出现的 NaN 值，采用双重表示方式
            if (expectedValue.isNaN() || actualValue.isNaN()) {
                if (!expectedValue.isNaN() || !actualValue.isNaN()) {
                    return; // 发现 NaN 不匹配 - 测试通过
                }
                continue; // NaNs，继续检查其他数值
            }

            Num exp = DecimalNum.valueOf(expectedValue.toString());
            Num act = DecimalNum.valueOf(actualValue.toString());
            Num result = exp.minus(act).abs();
            if (result.isGreaterThan(delta)) {
                return;
            }
        }
        throw new AssertionError("Indicators match to " + delta);
    }

    /**
     * 构建一个 {@link BaseBarSeries}，其保留的窗口占据 {@link Integer#MAX_VALUE} 下方的索引范围，其中
     * {@link org.ta4j.core.indicators.CachedIndicator} 中的“丢弃所有”哨兵与实际的 K
     * 线索引相碰撞。该包专用的构造方法仅从这个包中访问，因此 {@code org.ta4j.core} 之外的测试通过此工厂来创建此类序列。
     *
     * @param bars             K 线数据
     * @param beginIndex       第一个保留的索引
     * @param endIndex         最后一个可用索引
     * @param removedBarsCount 在保留的存储之前的所有 K 线数量
     * @return 饱和序列
     */
    public static BaseBarSeries saturatedRetainedWindowSeries(List<Bar> bars, int beginIndex, int endIndex,
            int removedBarsCount) {
        return new BaseBarSeries("saturated", bars, beginIndex, endIndex, removedBarsCount, false,
                DoubleNumFactory.getInstance(), new MockBarBuilderFactory());
    }

    /**
     * 构建一个 {@link BaseBarSeries}，其 {@link Object#equals}
     * 与该方法产生的所有其他序列发生碰撞：身份分组必须将每个实例视为独立的依赖项。
     *
     * @param name       系列名称
     * @param bars       K 线数据
     * @param numFactory 在 {@link Num Num} 实现中使用的数值工厂
     * @return 序列
     */
    public static BaseBarSeries equalsCollidingSeries(String name, List<Bar> bars, NumFactory numFactory) {
        return new BaseBarSeries(name, bars, 0, bars.size() - 1, 0, false, numFactory, new MockBarBuilderFactory()) {
            @Override
            public boolean equals(Object other) {
                return other != null && other.getClass() == getClass();
            }

            @Override
            public int hashCode() {
                return 42;
            }
        };
    }
}
