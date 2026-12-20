/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.ichimoku;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 一目云：Senkou Span A（领先一目云）指标。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:ichimoku_cloud">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:ichimoku_cloud</a>
 */
public class IchimokuSenkouSpanAIndicator extends CachedIndicator<Num> {

    /** Tenkan-sen 指标。 */
    private final IchimokuTenkanSenIndicator conversionLine;

    /** Kijun-sen 指标 */
    private final IchimokuKijunSenIndicator baseLine;

    /** 云位偏移。 */
    private final int offset;

    /**
     * 构造方法，{@code offset} = 26。
     *
     * @param series K 线序列
     */
    public IchimokuSenkouSpanAIndicator(BarSeries series) {
        this(series, new IchimokuTenkanSenIndicator(series), new IchimokuKijunSenIndicator(series), 26);
    }

    /**
     * 构造方法。
     *
     * @param series                 K 线序列
     * @param barCountConversionLine 转换线的时间周期（通常为 9）
     * @param barCountBaseLine       基线的时间周期（通常为 26 个周期）
     */
    public IchimokuSenkouSpanAIndicator(BarSeries series, int barCountConversionLine, int barCountBaseLine) {
        this(series, new IchimokuTenkanSenIndicator(series, barCountConversionLine),
                new IchimokuKijunSenIndicator(series, barCountBaseLine), 26);
    }

    /**
     * 构造方法。
     *
     * @param series         K 线序列
     * @param conversionLine 转换行
     * @param baseLine       基线
     * @param offset         云层位移（偏移量）随时间向前移动
     */
    public IchimokuSenkouSpanAIndicator(BarSeries series, IchimokuTenkanSenIndicator conversionLine,
            IchimokuKijunSenIndicator baseLine, int offset) {
        super(series);
        this.conversionLine = conversionLine.copy();
        this.baseLine = baseLine.copy();
        this.offset = offset;
    }

    @Override
    protected Num calculate(int index) {
        // 在索引=7 时，我们需要索引=3，且偏移量为 5。
        int spanIndex = index - offset + 1;
        if (spanIndex >= getBarSeries().getBeginIndex()) {
            return conversionLine.getValue(spanIndex)
                    .plus(baseLine.getValue(spanIndex))
                    .dividedBy(getBarSeries().numFactory().two());
        } else {
            return NaN.NaN;
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        int baseUnstableBars = Math.max(conversionLine.getCountOfUnstableBars(), baseLine.getCountOfUnstableBars());
        return baseUnstableBars + offset - 1;
    }
}
