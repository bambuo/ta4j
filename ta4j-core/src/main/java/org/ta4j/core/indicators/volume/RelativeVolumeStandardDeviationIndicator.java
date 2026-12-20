/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.indicators.statistics.StandardDeviationIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 相对成交量标准差指标。这个指标用于计算相对成交量的标准差。
 * <p>
 * 相对成交量（通常称为 RVOL）是一个指标，它告诉交易者在特定时期内当前成交量与过去成交量的对比情况。
 * <p>
 * 该指标是通过将当前成交量与同一时期的平均成交量之比来计算的。随后会计算相对成交量的标准差，以了解市场的波动率。
 *
 * @see <a href=
 *      "https://www.tradingview.com/script/Eize4T9L-Relative-Volume-Standard-Deviation/">相对成交量标准差</a>
 */
public class RelativeVolumeStandardDeviationIndicator extends CachedIndicator<Num> {

    private final StandardDeviationIndicator volumeStandardDeviation;
    private final SMAIndicator averageVolume;
    private final VolumeIndicator volume;
    private final int barCount;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     */
    public RelativeVolumeStandardDeviationIndicator(BarSeries series, int barCount) {
        super(series);
        this.barCount = barCount;
        this.volume = new VolumeIndicator(series);
        this.averageVolume = new SMAIndicator(this.volume, barCount);
        this.volumeStandardDeviation = new StandardDeviationIndicator(volume, barCount);
    }

    @Override
    protected Num calculate(int index) {
        // 如果索引小于所需的不稳定 K 线数，则返回 NaN
        if (index < this.getCountOfUnstableBars()) {
            return NaN;
        }

        // 计算相对成交量标准差
        return this.volume.getValue(index)
                .minus(this.averageVolume.getValue(index))
                .dividedBy(this.volumeStandardDeviation.getValue(index));
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(averageVolume.getCountOfUnstableBars(), volumeStandardDeviation.getCountOfUnstableBars());
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
