/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.averages.MMAIndicator;
import org.ta4j.core.indicators.helpers.TRIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 平均真实距离指标。
 */
public class ATRIndicator extends CachedIndicator<Num> {

    /**
     * 逻辑源保持不变，因此描述符序列化能够保留自定义价格输入。
     */
    private final TRIndicator tr;
    private final transient int trueRangeUnstableBars;
    private final transient MMAIndicator averageTrueRangeIndicator;
    private final int barCount;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     */
    public ATRIndicator(BarSeries series, int barCount) {
        this(new TRIndicator(series), barCount);
    }

    /**
     * 构造方法。
     *
     * @param tr       {@link TRIndicator}
     * @param barCount 计算周期
     */
    public ATRIndicator(TRIndicator tr, int barCount) {
        this(validatedConfig(tr, barCount));
    }

    private ATRIndicator(Config config) {
        this(config, new MMAIndicator(config.trueRangeIndicator(), config.barCount()));
    }

    private ATRIndicator(Config config, MMAIndicator averageTrueRangeIndicator) {
        super(averageTrueRangeIndicator);
        this.tr = config.trueRangeIndicator();
        this.trueRangeUnstableBars = config.trueRangeUnstableBars();
        this.barCount = config.barCount();
        this.averageTrueRangeIndicator = averageTrueRangeIndicator;
    }

    private static Config validatedConfig(TRIndicator tr, int barCount) {
        TRIndicator validatedTrueRange = Objects.requireNonNull(tr, "tr");
        return new Config(validatedTrueRange, validatedTrueRange.getCountOfUnstableBars(), barCount);
    }

    @Override
    protected Num calculate(int index) {
        Num averageTrueRange = averageTrueRangeIndicator.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        return averageTrueRange;
    }

    @Override
    public int getCountOfUnstableBars() {
        return trueRangeUnstableBars + getBarCount();
    }

    /**
     * @return {@code true}，因为 Wilder 平均法保留了全部历史数据。
     * @since 0.27.1
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    /** @return 该指标 K 线序列的真实波幅指标 */
    public TRIndicator getTRIndicator() {
        return new TRIndicator(getBarSeries());
    }

    /** @return {@link #averageTrueRangeIndicator} 的 K 线数量 */
    public int getBarCount() {
        return barCount;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + getBarCount();
    }

    private record Config(TRIndicator trueRangeIndicator, int trueRangeUnstableBars, int barCount) {
    }
}
