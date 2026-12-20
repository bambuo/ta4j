/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 交叉指标。
 *
 * <p>
 * 一个布尔指标，用于监控两个指标的交叉情况。
 */
public class CrossIndicator extends CachedIndicator<Boolean> {

    /** 上轨指标 */
    private final Indicator<Num> up;

    /** 下轨指标 */
    private final Indicator<Num> low;

    /**
     * 构造方法。
     *
     * @param up  上方的指标
     * @param low 下方的指标
     */
    public CrossIndicator(Indicator<Num> up, Indicator<Num> low) {
        super(up.getBarSeries(), up, low);
        this.up = up;
        this.low = low;
    }

    @Override
    protected Boolean calculate(int index) {
        int unstableBoundary = Math.max(up.getCountOfUnstableBars(), low.getCountOfUnstableBars());
        Num currentUp = up.getValue(index);
        Num currentLow = low.getValue(index);

        int i = index;
        if (i <= unstableBoundary || currentUp.isGreaterThanOrEqual(currentLow)) {
            return false;
        }

        do {
            i--;
        } while (i > unstableBoundary && up.getValue(i).isEqual(low.getValue(i)));

        return up.getValue(i).isGreaterThan(low.getValue(i));
    }

    @Override
    public int getCountOfUnstableBars() {
        int unstableBoundary = Math.max(up.getCountOfUnstableBars(), low.getCountOfUnstableBars());
        return unstableBoundary + 1;
    }

    /** @return 初始下界指标 */
    public Indicator<Num> getLow() {
        return low;
    }

    /** @return 初始上界指标 */
    public Indicator<Num> getUp() {
        return up;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " " + low + " " + up;
    }
}
