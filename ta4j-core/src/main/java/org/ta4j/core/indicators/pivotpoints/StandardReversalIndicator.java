/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.pivotpoints;

import static org.ta4j.core.num.NaN.NaN;

import java.util.List;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 枢轴反转指标。
 *
 * @see <a href=
 *      "https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-overlays/pivot-points">
 *      https://chartschool.stockcharts.com/table-of-contents/technical-indicators-and-overlays/technical-overlays/pivot-points</a>
 */
public class StandardReversalIndicator extends RecursiveCachedIndicator<Num> {

    private final PivotPointIndicator pivotPointIndicator;
    private final PivotLevel level;
    private final Num two;

    /**
     * 构造方法。
     *
     * 计算相应枢轴点的（标准）反转点。
     *
     * @param pivotPointIndicator 此次反转的 {@link PivotPointIndicator}
     * @param level               此次反转的 {@link PivotLevel}
     */
    public StandardReversalIndicator(PivotPointIndicator pivotPointIndicator, PivotLevel level) {
        super(pivotPointIndicator.copy());
        this.pivotPointIndicator = pivotPointIndicator.copy();
        this.level = level;
        this.two = pivotPointIndicator.getBarSeries().numFactory().numOf(2);
    }

    @Override
    protected Num calculate(int index) {
        List<Integer> barsOfPreviousPeriod = pivotPointIndicator.getBarsOfPreviousPeriod(index);
        if (barsOfPreviousPeriod.isEmpty()) {
            return NaN;
        }
        switch (level) {
        case RESISTANCE_3:
            return calculateR3(barsOfPreviousPeriod, index);
        case RESISTANCE_2:
            return calculateR2(barsOfPreviousPeriod, index);
        case RESISTANCE_1:
            return calculateR1(barsOfPreviousPeriod, index);
        case SUPPORT_1:
            return calculateS1(barsOfPreviousPeriod, index);
        case SUPPORT_2:
            return calculateS2(barsOfPreviousPeriod, index);
        case SUPPORT_3:
            return calculateS3(barsOfPreviousPeriod, index);
        default:
            return NaN;
        }
    }

    /**
     * 反转水平指的是相同的索引枢轴值，并且它们本身没有历史依赖性，因此递归默认设置被禁用。
     *
     * @return {@code false}
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return false;
    }

    /**
     * 基础 pivottable 的回放范围涵盖了无限多根 K 线，因此零稳定计数会保留那些仍然依赖于被移除的 K 线的反转值：
     * 在窗口起点前移时，整个缓存会被丢弃，因此每个保留的索引都需要从剩余的 K
     * 线中重新计算。通过明确的政策声明，还可以重置递归消费者，这些消费者无法在重新基准化的数值上继续延续链条。
     *
     * @return {@code true}
     */
    @Override
    protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
        return true;
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }

    private Num calculateR3(List<Integer> barsOfPreviousPeriod, int index) {
        BarSeries series = getBarSeries();
        Bar firstBar = series.getBar(barsOfPreviousPeriod.get(0));
        Num low = firstBar.getLowPrice();
        Num high = firstBar.getHighPrice();
        for (int i = 1; i < barsOfPreviousPeriod.size(); i++) {
            Bar iBar = series.getBar(barsOfPreviousPeriod.get(i));
            low = iBar.getLowPrice().min(low);
            high = iBar.getHighPrice().max(high);
        }
        return high.plus(two.multipliedBy((pivotPointIndicator.getValue(index).minus(low))));
    }

    private Num calculateR2(List<Integer> barsOfPreviousPeriod, int index) {
        BarSeries series = getBarSeries();
        Bar firstBar = series.getBar(barsOfPreviousPeriod.get(0));
        Num low = firstBar.getLowPrice();
        Num high = firstBar.getHighPrice();
        for (int i = 1; i < barsOfPreviousPeriod.size(); i++) {
            Bar iBar = series.getBar(barsOfPreviousPeriod.get(i));
            low = iBar.getLowPrice().min(low);
            high = iBar.getHighPrice().max(high);
        }
        return pivotPointIndicator.getValue(index).plus((high.minus(low)));
    }

    private Num calculateR1(List<Integer> barsOfPreviousPeriod, int index) {
        BarSeries series = getBarSeries();
        Num low = series.getBar(barsOfPreviousPeriod.get(0)).getLowPrice();
        for (int i = 1; i < barsOfPreviousPeriod.size(); i++) {
            low = series.getBar(barsOfPreviousPeriod.get(i)).getLowPrice().min(low);
        }
        return two.multipliedBy(pivotPointIndicator.getValue(index)).minus(low);
    }

    private Num calculateS1(List<Integer> barsOfPreviousPeriod, int index) {
        BarSeries series = getBarSeries();
        Num high = series.getBar(barsOfPreviousPeriod.get(0)).getHighPrice();
        for (int i = 1; i < barsOfPreviousPeriod.size(); i++) {
            high = series.getBar(barsOfPreviousPeriod.get(i)).getHighPrice().max(high);
        }
        return two.multipliedBy(pivotPointIndicator.getValue(index)).minus(high);
    }

    private Num calculateS2(List<Integer> barsOfPreviousPeriod, int index) {
        BarSeries series = getBarSeries();
        Bar firstBar = series.getBar(barsOfPreviousPeriod.get(0));
        Num high = firstBar.getHighPrice();
        Num low = firstBar.getLowPrice();
        for (int i = 1; i < barsOfPreviousPeriod.size(); i++) {
            Bar iBar = series.getBar(barsOfPreviousPeriod.get(i));
            high = iBar.getHighPrice().max(high);
            low = iBar.getLowPrice().min(low);
        }
        return pivotPointIndicator.getValue(index).minus((high.minus(low)));
    }

    private Num calculateS3(List<Integer> barsOfPreviousPeriod, int index) {
        BarSeries series = getBarSeries();
        Bar firstBar = series.getBar(barsOfPreviousPeriod.get(0));
        Num high = firstBar.getHighPrice();
        Num low = firstBar.getLowPrice();
        for (int i = 1; i < barsOfPreviousPeriod.size(); i++) {
            Bar iBar = series.getBar(barsOfPreviousPeriod.get(i));
            high = iBar.getHighPrice().max(high);
            low = iBar.getLowPrice().min(low);
        }
        return low.minus(two.multipliedBy((high.minus(pivotPointIndicator.getValue(index)))));
    }
}
