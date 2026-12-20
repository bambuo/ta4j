/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.bollinger;

import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 布林带宽度指标。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:bollinger_band_width">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:bollinger_band_width</a>
 */
public class BollingerBandWidthIndicator extends CachedIndicator<Num> {

    private final BollingerBandsUpperIndicator bbu;
    private final BollingerBandsMiddleIndicator bbm;
    private final BollingerBandsLowerIndicator bbl;

    /**
     * 构造方法。
     *
     * @param bbu 上带指标。
     * @param bbm 中间带指标。通常使用 {@code SMAIndicator} 表示。
     * @param bbl 下带指标。
     */
    public BollingerBandWidthIndicator(BollingerBandsUpperIndicator bbu, BollingerBandsMiddleIndicator bbm,
            BollingerBandsLowerIndicator bbl) {
        super(bbu, bbm, bbl);

        this.bbu = bbu.copy();
        this.bbm = bbm.copy();
        this.bbl = bbl.copy();
    }

    @Override
    protected Num calculate(int index) {
        return bbu.getValue(index)
                .minus(bbl.getValue(index))
                .dividedBy(bbm.getValue(index))
                .multipliedBy(getBarSeries().numFactory().hundred());
    }

    @Override
    public int getCountOfUnstableBars() {
        int unstableBars = Math.max(bbu.getCountOfUnstableBars(), bbm.getCountOfUnstableBars());
        return Math.max(unstableBars, bbl.getCountOfUnstableBars());
    }
}
