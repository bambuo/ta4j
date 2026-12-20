/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.adx;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * +DM 指标。
 *
 * <p>
 * 方向性移动系统的一部分
 */
public class PlusDMIndicator extends CachedIndicator<Num> {

    /**
     * 构造方法。
     *
     * @param series K 线序列
     */
    public PlusDMIndicator(BarSeries series) {
        super(series);
    }

    @Override
    protected Num calculate(int index) {
        final var numFactory = getBarSeries().numFactory();
        if (index == 0) {
            return numFactory.zero();
        }
        final Bar prevBar = getBarSeries().getBar(index - 1);
        final Bar currentBar = getBarSeries().getBar(index);

        final Num upMove = currentBar.getHighPrice().minus(prevBar.getHighPrice());
        final Num downMove = prevBar.getLowPrice().minus(currentBar.getLowPrice());
        if (upMove.isGreaterThan(downMove) && upMove.isGreaterThan(numFactory.zero())) {
            return upMove;
        } else {
            return numFactory.zero();
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        return 1;
    }
}
