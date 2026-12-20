/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.mocks;

import java.time.Duration;
import java.time.Instant;

import org.ta4j.core.Bar;
import org.ta4j.core.num.Num;

/**
 * 用于边界测试的 {@link Bar} 值，这些测试需要 {@link org.ta4j.core.BaseBar} 验证能够排除的异常价格，例如来自
 * {@link org.ta4j.core.num.DoubleNumFactory} 的非有限值。生产级 K
 * 线构建器会强制要求开盘价、高点和收盘价的逻辑关系，因此，将未定义的价格输入到指标管道中，只能采用原始实现方式。
 */
public final class NonFiniteBar implements Bar {

    private static final long serialVersionUID = 1L;

    private final Instant beginTime;

    private final Duration timePeriod;

    private final Num open;

    private final Num high;

    private final Num low;

    private final Num close;

    /**
     * 构造方法。
     *
     * @param beginTime K 线开始时间；最终结束时间必须严格在目标序列的最后一个结束时间之后。
     * @param open      开盘价；可能是非整数值
     * @param high      最高价；可能是非有限的
     * @param low       低价；可能是非有限的
     * @param close     收盘价；可能为非整数值
     */
    public NonFiniteBar(Instant beginTime, Num open, Num high, Num low, Num close) {
        this.beginTime = beginTime;
        this.timePeriod = Duration.ofDays(1);
        this.open = open;
        this.high = high;
        this.low = low;
        this.close = close;
    }

    @Override
    public Duration getTimePeriod() {
        return timePeriod;
    }

    @Override
    public Instant getBeginTime() {
        return beginTime;
    }

    @Override
    public Instant getEndTime() {
        return beginTime.plus(timePeriod);
    }

    @Override
    public Num getOpenPrice() {
        return open;
    }

    @Override
    public Num getHighPrice() {
        return high;
    }

    @Override
    public Num getLowPrice() {
        return low;
    }

    @Override
    public Num getClosePrice() {
        return close;
    }

    @Override
    public Num getVolume() {
        return open.getNumFactory().zero();
    }

    @Override
    public Num getAmount() {
        return open.getNumFactory().zero();
    }

    @Override
    public long getTrades() {
        return 0;
    }

    @Override
    public void addTrade(Num tradeVolume, Num tradePrice) {
        // 边界固定点无需进行聚合处理。
    }

    @Override
    public void addPrice(Num price) {
        // 边界固定点无需进行聚合处理。
    }
}
