/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.RunningTotalIndicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.Num;

/**
 * 质量指数指标
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:mass_index">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:mass_index</a>
 */
public class MassIndexIndicator extends CachedIndicator<Num> {

    private final transient EMAIndicator singleEma;
    private final transient EMAIndicator doubleEma;
    private final transient RunningTotalIndicator ratioTotal;
    private final int emaBarCount;
    private final int barCount;

    /**
     * 构造方法。
     *
     * @param series      K 线序列
     * @param emaBarCount 指数平滑移动平均线的时间周期（通常为 9）
     * @param barCount    计算周期
     */
    public MassIndexIndicator(BarSeries series, int emaBarCount, int barCount) {
        BinaryOperationIndicator highLowDifferential = BinaryOperationIndicator
                .difference(new HighPriceIndicator(series), new LowPriceIndicator(series));
        EMAIndicator first = new EMAIndicator(highLowDifferential, emaBarCount);
        EMAIndicator second = new EMAIndicator(first, emaBarCount);
        super(first, second);
        this.emaBarCount = emaBarCount;
        this.barCount = barCount;
        this.singleEma = first;
        this.ratioTotal = new RunningTotalIndicator(BinaryOperationIndicator.quotient(first, second), barCount);
        this.doubleEma = second; // 与 DoubleEMAIndicator 不同的公式
    }

    @Override
    protected Num calculate(int index) {
        final int startIndex = Math.max(0, index - barCount + 1);
        if (barCount > 1 && startIndex >= getBarSeries().getBeginIndex()
                && (!(getBarSeries().numFactory().zero() instanceof DecimalNum decimal)
                        || decimal.getMathContext().getPrecision() >= 16)) {
            return ratioTotal.getValue(index);
        }
        Num massIndex = getBarSeries().numFactory().zero();
        for (int i = startIndex; i <= index; i++) {
            Num emaRatio = singleEma.getValue(i).dividedBy(doubleEma.getValue(i));
            massIndex = massIndex.plus(emaRatio);
        }
        return massIndex;
    }

    @Override
    public int getCountOfUnstableBars() {
        int emaUnstableBars = singleEma.getCountOfUnstableBars() + doubleEma.getCountOfUnstableBars();
        return emaUnstableBars + barCount - 1;
    }
}
