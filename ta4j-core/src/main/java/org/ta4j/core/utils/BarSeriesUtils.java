/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.utils;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.ta4j.core.aggregator.BaseBarSeriesAggregator;
import org.ta4j.core.aggregator.BarSeriesAggregator;
import org.ta4j.core.aggregator.DurationBarAggregator;
import org.ta4j.core.aggregator.BarAggregator;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.BarSeries;
import org.ta4j.core.num.Num;
import org.ta4j.core.Bar;

/**
 * {@link BarSeries} 的常用实用工具和辅助方法。
 */
public final class BarSeriesUtils {

    /**
     * 按 {@link Bar#getEndTime()} 的值从低到高对 K 线进行排序。
     */
    public static final Comparator<Bar> sortBarsByTime = (b1, b2) -> b1.getEndTime().compareTo(b2.getEndTime());

    private BarSeriesUtils() {
    }

    /**
     * 按 {@code timePeriod} 对列表中的 K 线进行聚合。新的 {@code timePeriod} 必须是实际时间段的乘积。
     *
     * @param barSeries            barSeries
     * @param timePeriod           汇总 K 线数据的目标时间区间
     * @param aggregatedSeriesName 聚合的 barSeries 名称
     * @return 聚合的 barSeries
     */
    public static BarSeries aggregateBars(BarSeries barSeries, Duration timePeriod, String aggregatedSeriesName) {
        final BarAggregator durationAggregator = new DurationBarAggregator(timePeriod, true);
        final BarSeriesAggregator seriesAggregator = new BaseBarSeriesAggregator(durationAggregator);
        return seriesAggregator.aggregate(barSeries, aggregatedSeriesName);
    }

    /**
     * 我们可以假设，由市场数据提供方所提供的最终化的 K 线数据之后将不会发生变化。 这种情况比较罕见，但根据交易所的不同，他们保留对已确定的 K
     * 线进行更新的权利。 该方法会找到并替换那些后来被市场数据提供者更改的潜在 K 线数据。 它还可以用于检查不同市场数据提供商的 K 线数据是否一致。
     * 此方法仅替换已有 K 线，<b>不会</b>补齐缺失的 K 线。
     *
     * @param barSeries barSeries
     * @param newBar    比同一现有 K 线具有优先权的 K 线
     * @return 之前的那根 K 线被 newBar 替代，如果没有替代的话，则表示为 null。
     * @throws UnsupportedOperationException 如果某个匹配的 K 线需要替换，但系列实现并未提供支持的替换路径。
     */
    public static Bar replaceBarIfChanged(BarSeries barSeries, Bar newBar) {
        List<Bar> bars = barSeries.getBarData();
        if (bars == null || bars.isEmpty())
            return null;
        for (int i = 0; i < bars.size(); i++) {
            Bar bar = bars.get(i);
            boolean isSameBar = bar.getBeginTime().equals(newBar.getBeginTime())
                    && bar.getEndTime().equals(newBar.getEndTime())
                    && bar.getTimePeriod().equals(newBar.getTimePeriod());
            if (isSameBar && !bar.equals(newBar)) {
                if (!(barSeries instanceof BaseBarSeries baseBarSeries)) {
                    throw new UnsupportedOperationException("Cannot replace bars for " + barSeries.getClass().getName()
                            + "; use a BaseBarSeries-backed implementation");
                }
                baseBarSeries.replaceBar(barSeries.getBeginIndex() + i, newBar);
                return bar;
            }
        }
        return null;
    }

    /**
     * 查找可能缺失的 K 线。返回列表中包含每个缺失 K 线的 {@code endTime} 值。一根 K 线可能缺失的情况有：(1) 下一根 K
     * 线开始的时间不是前一根 K 线结束时间，或者(2) 任何开盘价、最高价、最低价信息缺失。
     *
     * <b>注意：</b> 市场关闭时间（例如，周末、节假日）会导致误检测到的缺失 K 线，客户应忽略这些时间。
     *
     * @param barSeries       barSeries
     * @param findOnlyNaNBars 仅查找具有未定义价格的 K 线
     * @return 可能缺失的 K 线列表
     */
    public static List<Instant> findMissingBars(BarSeries barSeries, boolean findOnlyNaNBars) {
        List<Bar> bars = barSeries.getBarData();
        if (bars == null || bars.isEmpty())
            return new ArrayList<>();
        Duration duration = bars.iterator().next().getTimePeriod();
        List<Instant> missingBars = new ArrayList<>();
        for (int i = 0; i < bars.size(); i++) {
            Bar bar = bars.get(i);
            if (!findOnlyNaNBars) {
                Bar nextBar = i + 1 < bars.size() ? bars.get(i + 1) : null;
                Duration incDuration = Duration.ZERO;
                if (nextBar != null) {
                    // 市场关闭时间也被视为缺失的 K 线
                    while (nextBar.getBeginTime().minus(incDuration).isAfter(bar.getEndTime())) {
                        missingBars.add(bar.getEndTime().plus(incDuration).plus(duration));
                        incDuration = incDuration.plus(duration);
                    }
                }
            }
            boolean noFullData = bar.getOpenPrice().isNaN() || bar.getHighPrice().isNaN() || bar.getLowPrice().isNaN();
            if (noFullData) {
                missingBars.add(bar.getEndTime());
            }
        }
        return missingBars;
    }

    /**
     * 获取一个新的 BarSeries，该新对象是从提供的 barSeries 中克隆而来的，其中的 K 线数据由 conversionFunction
     * 进行转换。返回的 barSeries 继承了来自提供的 barSeries 的 {@code beginIndex}、{@code endIndex} 和
     * {@code maximumBarCount}。
     *
     * @param barSeries  BarSeries
     * @param numFactory 生成用于转换后的 K 线图的数字；通过这种方式，我们可以将 {@link Number} 转换为 {@link Num
     *                   Num implementation}
     * @return 新的克隆 BarSeries，通过 num 函数的转换实现了 K 线的显示
     */
    public static BarSeries convertBarSeries(BarSeries barSeries, NumFactory numFactory) {
        List<Bar> bars = barSeries.getBarData();
        if (bars == null || bars.isEmpty())
            return barSeries;
        var convertedBarSeries = new BaseBarSeriesBuilder().withName(barSeries.getName())
                .withNumFactory(numFactory)
                .build();
        for (int i = barSeries.getBeginIndex(); i <= barSeries.getEndIndex(); i++) {
            Bar bar = bars.get(i);
            convertedBarSeries.barBuilder()
                    .timePeriod(bar.getTimePeriod())
                    .endTime(bar.getEndTime())
                    .openPrice(bar.getOpenPrice().getDelegate())
                    .highPrice(bar.getHighPrice().getDelegate())
                    .lowPrice(bar.getLowPrice().getDelegate())
                    .closePrice(bar.getClosePrice().getDelegate())
                    .volume(bar.getVolume().getDelegate())
                    .amount(bar.getAmount().getDelegate())
                    .trades(bar.getTrades())
                    .add();
        }

        if (barSeries.getMaximumBarCount() > 0) {
            convertedBarSeries.setMaximumBarCount(barSeries.getMaximumBarCount());
        }

        return convertedBarSeries;
    }

    /**
     * 在 barSeries 中找到重叠的 K 线。
     *
     * @param barSeries 带有 K 线数据的 K 线序列
     * @return 重叠的 K 线。
     */
    public static List<Bar> findOverlappingBars(BarSeries barSeries) {
        List<Bar> bars = barSeries.getBarData();
        if (bars == null || bars.isEmpty())
            return new ArrayList<>();
        Duration period = bars.iterator().next().getTimePeriod();
        List<Bar> overlappingBars = new ArrayList<>();
        for (int i = 0; i < bars.size(); i++) {
            Bar bar = bars.get(i);
            Bar nextBar = i + 1 < bars.size() ? bars.get(i + 1) : null;
            if (nextBar != null) {
                if (bar.getEndTime().isAfter(nextBar.getBeginTime())
                        || bar.getBeginTime().plus(period).isBefore(nextBar.getBeginTime())) {
                    overlappingBars.add(nextBar);
                }
            }
        }
        return overlappingBars;
    }

    /**
     * 将 {@code newBars} 增加到 {@code barSeries}。
     *
     * @param barSeries BarSeries
     * @param newBars   将添加的新 K 线
     */
    public static void addBars(BarSeries barSeries, List<Bar> newBars) {
        if (newBars != null && !newBars.isEmpty()) {
            sortBars(newBars);
            for (Bar bar : newBars) {
                if (barSeries.isEmpty() || bar.getEndTime().isAfter(barSeries.getLastBar().getEndTime())) {
                    barSeries.addBar(bar);
                }
            }
        }
    }

    /**
     * 按 {@link Bar#getEndTime()} 将 K 线按升序顺序排列（时间越早的 K 线在前面）。
     *
     * @param bars K 线
     * @return 排序后的 K 线
     */
    public static List<Bar> sortBars(List<Bar> bars) {
        if (!bars.isEmpty()) {
            bars.sort(BarSeriesUtils.sortBarsByTime);
        }
        return bars;
    }

    /**
     * 计算 K 线结束时间之间的经过时间，以年为单位。
     *
     * @param series        K 线序列
     * @param previousIndex 之前的索引
     * @param currentIndex  当前索引
     * @return 以零为限，对于非正的差值，经过年数的时间会被限制。
     * @since 0.22.2
     */
    public static Num deltaYears(BarSeries series, int previousIndex, int currentIndex) {
        return deltaYears(series.getBar(previousIndex).getEndTime(), series.getBar(currentIndex).getEndTime(),
                series.numFactory());
    }

    /**
     * 计算两根 K 线结束时间之间的经过时间，以年为单位，适用于那些捕获了这些时间而不是从实时序列中读取时间的用户。
     *
     * @param previousEndTime 之前的 K 线结束时间
     * @param currentEndTime  后期 K 线结束时间
     * @param numFactory      结果的生成工厂
     * @return 以零为限，对于非正的差值，经过年数的时间会被限制。
     * @since 0.25.1
     */
    public static Num deltaYears(Instant previousEndTime, Instant currentEndTime, NumFactory numFactory) {
        long seconds = Duration.between(previousEndTime, currentEndTime).getSeconds();
        return seconds <= 0 ? numFactory.zero()
                : numFactory.numOf(seconds).dividedBy(numFactory.numOf(TimeConstants.SECONDS_PER_YEAR));
    }

}
