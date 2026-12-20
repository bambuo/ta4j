/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * K 线体高度指标
 *
 * <p>
 * 提供一根 K 线中开盘价与收盘价之间的绝对差值，即 {@code |close - open|}. 该数值代表 K 线体的高度，对于结构良好的 OHLCK
 * 线来说，这一数值始终为非负值。 开盘价或收盘价缺失或非有限值的 K 线
 * {@link NaN#NaN}；对溢出有限操作数的减法运算会报告非有限溢出值，同时保留溢出的部分，使其与缺失的部分能够区分开来。
 *
 * <p>
 * 与已弃用的 {@link RealBodyIndicator} 不同，后者报告的是收盘价与开盘价的差值，该指标则报告的是实体的幅度。方向性检查应使用
 * {@link Bar#isBullish()} 或 {@link Bar#isBearish()}，而不是实线的符号。
 *
 * @since 0.24.2
 */
public class CandleBodyIndicator extends CachedIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public CandleBodyIndicator(BarSeries series) {
        super(series);
    }

    @Override
    protected Num calculate(int index) {
        Bar t = getBarSeries().getBar(index);
        Num open = t.getOpenPrice();
        Num close = t.getClosePrice();
        if (!Num.isFinite(open) || !Num.isFinite(close)) {
            return NaN.NaN;
        }
        // 如果一个对象的有限操作数超出数值类型的表示范围（|关闭 - 打开|超出可表示的范围），则该对象将保持非有限大小，而不是被限制为
        // NaN。这样，用户可以区分出溢出的对象和因输入真正不可用而缺失的对象。
        return close.minus(open).abs();
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }
}
