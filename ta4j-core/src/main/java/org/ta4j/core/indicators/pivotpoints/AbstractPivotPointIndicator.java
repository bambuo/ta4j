/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.pivotpoints;

import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.List;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 基于时间段的枢轴点指标的基础抽象类，用于根据时间段计算枢轴点。
 * <p>
 * 这个类提供了一些通用功能，用于根据配置的 {@link TimeLevel} 来确定哪些 K 线属于前一个周期（日、周、月、年）。
 *
 * @since 0.20
 */
public abstract class AbstractPivotPointIndicator extends CachedIndicator<Num> {

    /** 用于计算枢轴点的时间级别。 */
    protected final TimeLevel timeLevel;

    /**
     * 构造方法。
     *
     * @param series    在给定时间级别上，具有足够 endTime 的每根 K 线的 K 线序列
     * @param timeLevel 用于枢轴计算的相应 {@link TimeLevel}
     * @since 0.20
     */
    protected AbstractPivotPointIndicator(BarSeries series, TimeLevel timeLevel) {
        super(series);
        this.timeLevel = timeLevel;
    }

    @Override
    protected Num calculate(int index) {
        return calcPivotPoint(getBarsOfPreviousPeriod(index));
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }

    /**
     * 根据前一时期的 K 线数据，计算枢轴点值。
     *
     * @param barsOfPreviousPeriod 上一期 K 线的索引列表
     * @return 计算出的枢轴点值，如果列表为空则显示为 NaN
     * @since 0.20
     */
    protected abstract Num calcPivotPoint(List<Integer> barsOfPreviousPeriod);

    /**
     * 计算前一时期 K 线的指数。
     *
     * @param index 当前条目的索引
     * @return 上一期 K 线的索引列表
     * @since 0.20
     */
    public List<Integer> getBarsOfPreviousPeriod(int index) {
        List<Integer> previousBars = new ArrayList<>();

        if (timeLevel == TimeLevel.BARBASED) {
            previousBars.add(Math.max(0, index - 1));
            return previousBars;
        }
        if (index <= getBarSeries().getBeginIndex()) {
            return previousBars;
        }

        final Bar currentBar = getBarSeries().getBar(index);

        // 在相同时期（日、周等）的 K 线 1 中采取退步策略，包括 beginIndex，这样该系列的第一根 K 线可以作为当前时期的边界
        while (index - 1 >= getBarSeries().getBeginIndex()
                && getPeriod(getBarSeries().getBar(index - 1)) == getPeriod(currentBar)) {
            index--;
        }

        // 索引 = 同一时期的最后一根柱子；索引-1 = 前一时期的第一个柱子
        long previousPeriod = getPreviousPeriod(currentBar, index - 1);
        // 包含前一时期的所有 K 线，如果 beginIndex 处的 K 线属于该时期，则也包括它。
        while (index - 1 >= getBarSeries().getBeginIndex()
                && getPeriod(getBarSeries().getBar(index - 1)) == previousPeriod) { // 而上一时期的 K 线
            index--;
            previousBars.add(index);
        }
        return previousBars;
    }

    /**
     * 根据配置的时间级别，获取给定 K 线的周期标识符。
     *
     * @param bar 用于确定周期的 K 线
     * @return 时期标识符（年份中的日、周数、月或年份）
     * @since 0.20
     */
    protected long getPeriod(Bar bar) {
        var zonedEndTime = bar.getZonedEndTime();
        switch (timeLevel) {
        case DAY:
            return zonedEndTime.getDayOfYear();
        case WEEK:
            return zonedEndTime.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
        case MONTH:
            return zonedEndTime.getMonthValue();
        default: // YEAR
            return zonedEndTime.getYear();
        }
    }

    /**
     * 根据配置的时间级别，获取给定 K 线对应的前一时期标识符。
     *
     * @param bar                当前 K 线
     * @param indexOfPreviousBar 要检查的上一根 K 线的索引
     * @return 上一时期标识符
     * @since 0.20
     */
    protected long getPreviousPeriod(Bar bar, int indexOfPreviousBar) {
        var zonedEndTime = bar.getZonedEndTime();
        switch (timeLevel) {
        case DAY: // 则返回前一天
            if (indexOfPreviousBar >= getBarSeries().getBeginIndex()) {
                // 前一日不计算周末和节假日，同时也不计算跨越年度边界的情况，年度日期会在这些情况下重新开始计算。
                return getPeriod(getBarSeries().getBar(indexOfPreviousBar));
            }
            return zonedEndTime.minusDays(1).getDayOfYear();
        case WEEK: // 返回上周的值
            return zonedEndTime.minusWeeks(1).get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
        case MONTH: // 环比变化。
            return zonedEndTime.minusMonths(1).getMonthValue();
        default: // 返回去年的值
            return zonedEndTime.minusYears(1).getYear();
        }
    }

    /**
     * 窗口起点前移可能会截断第一个保留的日历周期，从而改变该周期及后续周期中的枢轴值。第二个后续周期仅读取完整的后续周期，因此其缓存值仍然有效。基于 K
     * 线的枢轴计算仅读取前一根 K 线数据。
     *
     * @param firstRetainedIndex 可供使用的第一个序列索引
     * @return 第一个与被移除的 K 线无关的缓存索引
     */
    @Override
    protected int minimumCacheableIndexAfterHeadAdvance(int firstRetainedIndex) {
        if (timeLevel == TimeLevel.BARBASED) {
            return firstRetainedIndex == Integer.MAX_VALUE ? Integer.MAX_VALUE : firstRetainedIndex + 1;
        }
        return firstIndexAfterAffectedCalendarPeriods(firstRetainedIndex);
    }

    /**
     * 在截断后的时期包含最新的 K
     * 线时，如果枢轴值仍然被追加，则会根据截断时期重新进行基准调整。明确声明完全无效可以重置递归消费者，因为它们无法在改变的值之后继续延续链条；之前受影响的时期只会重新评估消费者已经读取过的值。
     *
     * @return {@code true} 当受影响的日历期间达到最新的 K 线时
     */
    @Override
    protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
        int firstRetainedIndex = getBarSeries().getBeginIndex();
        if (timeLevel == TimeLevel.BARBASED || firstRetainedIndex < 0) {
            return false;
        }
        return firstIndexAfterAffectedCalendarPeriods(firstRetainedIndex) == Integer.MAX_VALUE;
    }

    private int firstIndexAfterAffectedCalendarPeriods(int firstRetainedIndex) {
        int endIndex = getBarSeries().getEndIndex();
        if (firstRetainedIndex >= endIndex) {
            return Integer.MAX_VALUE;
        }
        int index = firstRetainedIndex;
        long firstPeriod = getPeriod(getBarSeries().getBar(index));
        while (index < endIndex && getPeriod(getBarSeries().getBar(index + 1)) == firstPeriod) {
            index++;
        }
        if (index == endIndex) {
            return Integer.MAX_VALUE;
        }
        index++;
        long followingPeriod = getPeriod(getBarSeries().getBar(index));
        while (index < endIndex && getPeriod(getBarSeries().getBar(index + 1)) == followingPeriod) {
            index++;
        }
        return index == endIndex ? Integer.MAX_VALUE : index + 1;
    }

}
