/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.indicators.helpers.RunningTotalIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * Wilder 的移动平均线指标。
 *
 * Wilder 的移动平均线指标（Wilder 的平滑移动平均线）是由 Welles Wilder 开发的，并出现在他 1978
 * 年出版的《技术交易系统的新概念》一书中。
 *
 * WMA 由于其递归公式，能够“记住”过去的值，但初始化的 WMA 可能会显著地影响早期的值。
 * 随着时间的推移，这种偏差会逐渐减小，因为更多的数据被用于计算。 在有界序列中，保留的值能够抵抗头部波动的影响，并且一旦窗口中保留的 K 线数量超过
 * {@code barCount} 条，每个新增的 K 线都会继续沿用缓存的递归结果。 初始化是从递归开始的位置开始计算的：
 * 只有当没有缓存的前一个版本存在时（例如，一个全新的指标），它才会从保留的头部重新开始计算，并使用其第一个保留的值作为缺失历史的代理。请参阅该指标的测试案例，因为它会跳过初始数据，直到计算稳定下来。
 *
 * @see <a href=
 *      "https://www.tradingview.com/script/wXtQeoOg/#:~:text=Wilder%20did%20not%20use%20the,where%20K%20%3D1%2FN.">
 *      https://www.tradingview.com/script/wXtQeoOg/#:~:text=Wilder%20did%20not%20use%20the,where%20K%20%3D1%2FN.</a>
 */
public class WildersMAIndicator extends RecursiveCachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;
    private final transient RunningTotalIndicator sumPriceIndicator;
    /**
     * 实时递归的第一个索引：最后一次进行种子操作的保留头部，因为不存在缓存的前驱。初始化从这一位置开始计算，因此跨头部进行的递归不会重新初始化。
     */
    private volatile transient int chainStartIndex = getBarSeries().getBeginIndex();

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param barCount  Wilder 移动平均线时间周期
     */
    public WildersMAIndicator(Indicator<Num> indicator, int barCount) {
        super(indicator);
        this.indicator = indicator;
        this.barCount = barCount;
        this.sumPriceIndicator = new RunningTotalIndicator(indicator, barCount);
    }

    @Override
    protected Num calculate(int index) {
        while (true) {
            final int beginIndex = getBarSeries().getBeginIndex();
            if (beginIndex < 0) {
                // 空序列：没有可供种子或递归的 K 线。
                return NaN.NaN;
            }
            if (index < beginIndex) {
                // 此处映射的已移除索引为 CachedIndicator：使用第一个可用的 K
                // 线值（保留的递归值或种子值），无需重新为实时链设置种子。calculate(beginIndex) 没有找到前驱元素。
                return getValue(beginIndex);
            }
            Num value;
            if (index == beginIndex) {
                // 第一个被保留的 K 线中的种子位置。在有界序列中，被保留的值能够抵抗窗口起点前移，因此只有当没有缓存的前一个值存在时（例如新的指标），才会达到这个位置。
                chainStartIndex = beginIndex;
                value = indicator.getValue(index);
            } else {
                value = continueChain(index, beginIndex);
            }
            if (getBarSeries().getBeginIndex() == beginIndex) {
                return value;
            }
            // 在计算此值时，头部已经向前移动，因此其前一个数据、源数据或初始化数据可能来自现在已被移除的数据条。请重新尝试，使用新的头部数据。
        }
    }

    private Num continueChain(int index, int beginIndex) {
        NumFactory numFactory = getBarSeries().numFactory();
        Num one = numFactory.one();

        Num numBars = numFactory.numOf(barCount);
        Num k = one.dividedBy(numBars);

        // 首先解决前驱问题：如果前驱未被缓存，则递归会返回到保留的头部，并在那里重新初始化，同时更新链起始位置。
        Num previousWildersAverage = getValue(index - 1);
        final int chainStart = chainStartIndex;
        final long chainIndex = (long) index - chainStart;
        if (chainIndex < barCount && chainStart >= beginIndex) {
            // 模拟扩展的历史数据用于初始化，从链的种子位置开始计数。使用种子值作为“缺失”的早期数据的代理。
            Num simulatedValue = indicator.getValue(chainStart);

            // 初始化时使用模拟的简单移动平均线（SMA）
            Num sum = sumPriceIndicator.getValue(index);

            // 返回用于初始化的有效点的平均值
            Num simulatedSum = sum.plus(simulatedValue.multipliedBy(numFactory.numOf(barCount - chainIndex - 1)));
            return simulatedSum.dividedBy(numBars);
        }

        // 过去的初始化操作，或者一个初始化区间，其种子条带已经离开了窗口：继续从缓存中的前一个状态进行递归处理。
        Num currentPrice = indicator.getValue(index);
        return currentPrice.multipliedBy(k).plus(previousWildersAverage.multipliedBy(one.minus(k)));
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + (barCount * 2);
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

}
