/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.CloseLocationValueIndicator;
import org.ta4j.core.indicators.helpers.RunningTotalIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 查金资金流量指标（CMF indicator）。
 *
 * <p>
 * {@code CMF = sum(CLV * volume) / sum(volume)} 超过 {@code barCount} 的 K 线；在已移除
 * K 线的序列中，窗口的起始点不会早于第一个保留的 K 线。一个不是有限值的和或商，或者一个中间值或商，而活跃 {@code MathContext}
 * 无法表示（例如： {@code UNLIMITED}，或 {@code RoundingMode.UNNECESSARY}（在需要四舍五入的情况下），返回
 * {@code NaN}。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:chaikin_money_flow_cmf">
 *      http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators:chaikin_money_flow_cmf"</a>
 * @see <a href=
 *      "http://www.fmlabs.com/reference/default.htm?url=ChaikinMoneyFlow.htm">
 *      http://www.fmlabs.com/reference/default.htm?url=ChaikinMoneyFlow.htm</a>
 */
public class ChaikinMoneyFlowIndicator extends CachedIndicator<Num> {

    private final CloseLocationValueIndicator clvIndicator;
    private final VolumeIndicator volumeIndicator;
    private final transient RunningTotalIndicator moneyFlowTotal;
    private final int barCount;

    /**
     * 构造方法。
     *
     * @param series   K 线序列
     * @param barCount 计算周期
     */
    public ChaikinMoneyFlowIndicator(BarSeries series, int barCount) {
        super(series);
        this.barCount = barCount;
        this.clvIndicator = new CloseLocationValueIndicator(series);
        this.volumeIndicator = new VolumeIndicator(series, barCount);
        this.moneyFlowTotal = new RunningTotalIndicator(new CachedIndicator<Num>(series) {
            @Override
            protected Num calculate(int index) {
                return getMoneyFlowVolume(index);
            }

            @Override
            public int getCountOfUnstableBars() {
                return clvIndicator.getCountOfUnstableBars();
            }
        }, barCount);
    }

    @Override
    protected Num calculate(int index) {
        try {
            int beginIndex = Math.max(0, getBarSeries().getBeginIndex());
            int requestedStart = Math.max(0, index - barCount + 1);
            // 被移除的索引读取了第一个保留的 K 线，因此一个能够延续的窗口
            // 保留的头部会多次计算该 K 线；从头部开始，如 VolumeIndicator（其下方为遗留窗口）
            int startIndex = index < beginIndex ? requestedStart : Math.max(beginIndex, requestedStart);
            Num sumOfMoneyFlowVolume;
            if (barCount > 1 && requestedStart >= beginIndex
                    && (!(getBarSeries().numFactory().zero() instanceof DecimalNum decimal)
                            || decimal.getMathContext().getPrecision() >= 16)) {
                sumOfMoneyFlowVolume = moneyFlowTotal.getValue(index);
            } else {
                sumOfMoneyFlowVolume = getBarSeries().numFactory().zero();
                for (int i = startIndex; i <= index; i++) {
                    sumOfMoneyFlowVolume = sumOfMoneyFlowVolume.plus(getMoneyFlowVolume(i));
                }
            }
            Num sumOfVolume = volumeIndicator.getValue(index);
            // 一个非有限运算符可以转换为有限商数（x / Infinity == 0）
            if (!Num.isFinite(sumOfMoneyFlowVolume) || !Num.isFinite(sumOfVolume)) {
                return NaN.NaN;
            }
            Num cmf = sumOfMoneyFlowVolume.dividedBy(sumOfVolume);
            return Num.isFinite(cmf) ? cmf : NaN.NaN;
        } catch (ArithmeticException unrepresentable) {
            // 活跃的 MathContext 不能表示中间结果或最终结果，例如在 RoundingMode 下为无限循环小数或四舍五入后的乘积或和。
            return NaN.NaN;
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        int clvUnstableBars = clvIndicator.getCountOfUnstableBars() + barCount - 1;
        return Math.max(volumeIndicator.getCountOfUnstableBars(), clvUnstableBars);
    }

    /**
     * @param index K 线索引
     * @return 第i 个周期/K 线的资金流量
     */
    private Num getMoneyFlowVolume(int index) {
        return clvIndicator.getValue(index).multipliedBy(getBarSeries().getBar(index).getVolume());
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }
}
