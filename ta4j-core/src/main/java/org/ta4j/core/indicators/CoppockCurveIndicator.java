/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.WMAIndicator;
import org.ta4j.core.indicators.helpers.SumIndicator;
import org.ta4j.core.num.Num;

/**
 * 科波克曲线指标
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:coppock_curve">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:coppock_curve</a>
 */
public class CoppockCurveIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int longRoCBarCount;
    private final int shortRoCBarCount;
    private final int wmaBarCount;
    private final transient WMAIndicator wma;

    /**
     * 使用以下默认参数构造指标：
     *
     * <ul>
     * <li>{@code longRoCBarCount} = 14
     * <li>{@code shortRoCBarCount} = 11
     * <li>{@code wmaBarCount} = 10
     * </ul>
     *
     * @param indicator 指标
     */
    public CoppockCurveIndicator(Indicator<Num> indicator) {
        this(indicator, 14, 11, 10);
    }

    /**
     * 构造方法。
     *
     * @param indicator        指标（通常为收盘价）
     * @param longRoCBarCount  长期 RoC 的时间周期
     * @param shortRoCBarCount 短期 RoC 的时间周期
     * @param wmaBarCount      时间周期（适用于 WMA）
     */
    public CoppockCurveIndicator(Indicator<Num> indicator, int longRoCBarCount, int shortRoCBarCount, int wmaBarCount) {
        super(indicator);
        this.indicator = indicator;
        this.longRoCBarCount = longRoCBarCount;
        this.shortRoCBarCount = shortRoCBarCount;
        this.wmaBarCount = wmaBarCount;
        SumIndicator sum = new SumIndicator(new ROCIndicator(indicator, longRoCBarCount),
                new ROCIndicator(indicator, shortRoCBarCount));
        this.wma = new WMAIndicator(sum, wmaBarCount);
    }

    @Override
    protected Num calculate(int index) {
        return wma.getValue(index);
    }

    @Override
    public int getCountOfUnstableBars() {
        return wma.getCountOfUnstableBars();
    }
}
