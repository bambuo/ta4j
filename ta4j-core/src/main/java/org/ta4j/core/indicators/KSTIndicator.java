/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.num.Num;

/**
 * Know Sure Thing (KST) 指标。
 *
 * <pre>
 * RCMA1 = 对 Y1 周期变化率计算 X1 周期简单移动平均线
 * RCMA2 = 对 Y2 周期变化率计算 X2 周期简单移动平均线
 * RCMA3 = 对 Y3 周期变化率计算 X3 周期简单移动平均线
 * RCMA4 = 对 Y4 周期变化率计算 X4 周期简单移动平均线
 *
 * KST = (RCMA1 x 1) + (RCMA2 x 2) + (RCMA3 x 3) + (RCMA4 x 4)
 * </pre>
 *
 * @see <a href=
 *      "https://school.stockcharts.com/doku.php?id=technical_indicators:know_sure_thing_kst">
 *      https://school.stockcharts.com/doku.php?id=technical_indicators:know_sure_thing_kst
 *      </a>
 */
public class KSTIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int rcma1SMABarCount;
    private final int rcma1ROCBarCount;
    private final int rcma2SMABarCount;
    private final int rcma2ROCBarCount;
    private final int rcma3SMABarCount;
    private final int rcma3ROCBarCount;
    private final int rcma4SMABarCount;
    private final int rcma4ROCBarCount;
    private final transient SMAIndicator RCMA1;
    private final transient SMAIndicator RCMA2;
    private final transient SMAIndicator RCMA3;
    private final transient SMAIndicator RCMA4;
    private final transient Num RCMA1_Multiplier = getBarSeries().numFactory().one();
    private final transient Num RCMA2_Multiplier = getBarSeries().numFactory().numOf(2);
    private final transient Num RCMA3_Multiplier = getBarSeries().numFactory().numOf(3);
    private final transient Num RCMA4_Multiplier = getBarSeries().numFactory().numOf(4);

    /**
     * 使用以下默认参数构造指标：
     *
     * <ul>
     * <li>RCMA1 = 10 期变化率 10 期 SMA
     * <li>RCMA2 = 10 期周期 15 期变化率的短期移动平均
     * <li>RCMA3 = 20 周期变化率的标准差，周期长度为 10 年
     * <li>RCMA4 = 15 期移动平均 30 期变化率
     * </ul>
     *
     * @param indicator 输入指标 {@link Indicator}
     */
    public KSTIndicator(Indicator<Num> indicator) {
        this(indicator, 10, 10, 10, 15, 10, 20, 15, 30);
    }

    /**
     * 构造方法。
     *
     * @param indicator        指标。
     * @param rcma1SMABarCount RCMA1 简单移动平均周期。
     * @param rcma1ROCBarCount RCMA1 周期。
     * @param rcma2SMABarCount RCMA2 移动平均线周期。
     * @param rcma2ROCBarCount RCMA2 周期。
     * @param rcma3SMABarCount RCMA3 简单移动平均线周期。
     * @param rcma3ROCBarCount RCMA3 周期。
     * @param rcma4SMABarCount RCMA4 简单移动平均线周期。
     * @param rcma4ROCBarCount RCMA4 周期。
     */
    public KSTIndicator(Indicator<Num> indicator, int rcma1SMABarCount, int rcma1ROCBarCount, int rcma2SMABarCount,
            int rcma2ROCBarCount, int rcma3SMABarCount, int rcma3ROCBarCount, int rcma4SMABarCount,
            int rcma4ROCBarCount) {
        super(indicator);
        this.indicator = indicator;
        this.rcma1SMABarCount = rcma1SMABarCount;
        this.rcma1ROCBarCount = rcma1ROCBarCount;
        this.rcma2SMABarCount = rcma2SMABarCount;
        this.rcma2ROCBarCount = rcma2ROCBarCount;
        this.rcma3SMABarCount = rcma3SMABarCount;
        this.rcma3ROCBarCount = rcma3ROCBarCount;
        this.rcma4SMABarCount = rcma4SMABarCount;
        this.rcma4ROCBarCount = rcma4ROCBarCount;
        this.RCMA1 = new SMAIndicator(new ROCIndicator(indicator, rcma1ROCBarCount), rcma1SMABarCount);
        this.RCMA2 = new SMAIndicator(new ROCIndicator(indicator, rcma2ROCBarCount), rcma2SMABarCount);
        this.RCMA3 = new SMAIndicator(new ROCIndicator(indicator, rcma3ROCBarCount), rcma3SMABarCount);
        this.RCMA4 = new SMAIndicator(new ROCIndicator(indicator, rcma4ROCBarCount), rcma4SMABarCount);
    }

    @Override
    protected Num calculate(int index) {
        return ((RCMA1.getValue(index).multipliedBy(RCMA1_Multiplier))
                .plus(RCMA2.getValue(index).multipliedBy(RCMA2_Multiplier))
                .plus(RCMA3.getValue(index).multipliedBy(RCMA3_Multiplier))
                .plus(RCMA4.getValue(index).multipliedBy(RCMA4_Multiplier)));
    }

    @Override
    public int getCountOfUnstableBars() {
        int firstPair = Math.max(RCMA1.getCountOfUnstableBars(), RCMA2.getCountOfUnstableBars());
        int secondPair = Math.max(RCMA3.getCountOfUnstableBars(), RCMA4.getCountOfUnstableBars());
        return Math.max(firstPair, secondPair);
    }
}
