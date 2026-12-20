/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

/**
 * 看涨踢脚 K 线指标。
 *
 * <p>
 * 在索引 {@code i} 处检测到，此时以 {@code i} 结束的两次 K 线序列满足以下条件：
 *
 * <pre>
 * first.isBullish() &amp;&amp; second.isBearish() &amp;&amp; isMarubozu(i - 1) &amp;&amp; isMarubozu(i) &amp;&amp; bodyTop(i) &lt; bodyBottom(i - 1)
 * </pre>
 *
 * 其中 {@code bodyTop = max(open, close)}、{@code bodyBottom = min(open, close)} 和
 * {@code isMarubozu(k) = isLongBody(k) &amp;&amp; isShortShadow(k, upper) &amp;&amp; isShortShadow(k, lower)}
 * {@code isLongBody} 要求实体长度严格大于 {@code averagePeriod}-K 线之前的平均实体长度（因子 1.0），而
 * {@code isShortShadow} 要求影线长度不超过 {@code 0.1} 之前平均范围，因此这两根 K 线都是连体 K
 * 线（长实体，影线可以忽略不计）。 实体缺口的要求非常严格：第二实体必须严格低于第一实体的底部开始。
 *
 * <p>
 * 默认的 {@code averagePeriod} 为
 * {@value CandleThresholdSupport#DEFAULT_AVERAGE_PERIOD} 根 K 线。
 *
 * <p>
 * 该模式的极性由第二根 K 线决定：对于看跌的突破，第二根 K 线为看跌形态，而第一根 K 线为看涨形态，两者呈相反趋势，并且以缺口形式分隔。
 *
 * <p>
 * 该指标不评估趋势或方向背景：它仅报告两根 K 线的形态。传统的熊势反转解读并不适用于此类指标。
 *
 * @see <a href="https://www.investopedia.com/terms/k/kickerpattern.asp">
 *      https://www.investopedia.com/terms/k/kickerpattern.asp</a>
 * @since 0.22.2
 */
public class BearishKickerIndicator extends CandlePatternIndicator {

    private final int averagePeriod;
    private final transient Indicator<Num> upperShadow;
    private final transient Indicator<Num> lowerShadow;

    /**
     * 使用默认周期为 5 天的自适应基线。
     *
     * @param series K 线序列
     */
    public BearishKickerIndicator(final BarSeries series) {
        this(series, CandleThresholdSupport.DEFAULT_AVERAGE_PERIOD);
    }

    /**
     * 构造方法。
     *
     * @param series        K 线序列
     * @param averagePeriod 前一支 K 线的数量被平均到长体线和短影线基线中（至少 1 个）。
     * @since 0.24.2
     */
    public BearishKickerIndicator(final BarSeries series, final int averagePeriod) {
        super(series, CandleThresholdSupport.forSeries(series, averagePeriod));
        this.averagePeriod = averagePeriod;
        this.upperShadow = thresholds.upperShadow();
        this.lowerShadow = thresholds.lowerShadow();
    }

    @Override
    int latestBaselineIndex(final int index) {
        return index - 1;
    }

    @Override
    protected Boolean calculate(int index) {
        if (index - 1 < getBarSeries().getBeginIndex()) {
            // 反击线（Kicker）形态由两根 K 线构成
            return false;
        }
        Bar firstBar = getBarSeries().getBar(index - 1);
        Bar secondBar = getBarSeries().getBar(index);
        // 可选的 OHLC 端点不携带实体或影线几何信息；实体和影线指标会在非有限保护区内引用空价格。
        if (firstBar.getOpenPrice() == null || firstBar.getHighPrice() == null || firstBar.getLowPrice() == null
                || firstBar.getClosePrice() == null || secondBar.getOpenPrice() == null
                || secondBar.getHighPrice() == null || secondBar.getLowPrice() == null
                || secondBar.getClosePrice() == null) {
            return false;
        }
        // 非有限影线测量是未定义的；如果采用取反的短影线检查方式，这些测量将被视为可以忽略不计。
        if (!Num.isFinite(upperShadow.getValue(index - 1)) || !Num.isFinite(lowerShadow.getValue(index - 1))
                || !Num.isFinite(upperShadow.getValue(index)) || !Num.isFinite(lowerShadow.getValue(index))) {
            return false;
        }
        boolean firstMarubozu = firstBar.isBullish() && thresholds.isLongBody(index - 1)
                && thresholds.isShortShadow(index - 1, upperShadow) && thresholds.isShortShadow(index - 1, lowerShadow);
        boolean secondMarubozu = secondBar.isBearish() && thresholds.isLongBody(index)
                && thresholds.isShortShadow(index, upperShadow) && thresholds.isShortShadow(index, lowerShadow);
        if (firstMarubozu && secondMarubozu) {
            Num firstBodyBottom = firstBar.getOpenPrice().min(firstBar.getClosePrice());
            Num secondBodyTop = secondBar.getOpenPrice().max(secondBar.getClosePrice());
            // 第二个实体必须严格低于第一个实体。符号零首先被规范化：DoubleNum 的订单在-0.0 到+0.0 之间，因此两个数值为零的端点 otherwise
            // 会显示一个虚拟的间隙。
            return !(secondBodyTop.isZero() && firstBodyBottom.isZero()) && secondBodyTop.isLessThan(firstBodyBottom);

        }
        return false;
    }

    @Override
    public int getCountOfUnstableBars() {
        return averagePeriod + 1;
    }
}
