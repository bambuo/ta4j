/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.bollinger;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.num.Num;

/**
 * 用于创建 3 条布林带指标的框架。使用收盘价的简单移动平均线作为中间带。根据需要，也可以创建 BB 带宽和%B 指标。
 *
 * <p>
 * 这个类会创建轻量级的“流畅”数值指标。这些对象不会被缓存，尽管它们可能会与已缓存的对象进行封装。总体而言，这种处理方式减少了缓存需求，可能还会提升性能。
 */
public class BollingerBandFacade {

    private final NumericIndicator price;
    private final NumericIndicator middle;
    private final NumericIndicator upper;
    private final NumericIndicator lower;

    /**
     * 基于一根 K 线序列的收盘价创建 BollingerBands 面板
     *
     * @param barSeries K 线序列
     * @param barCount  用于这些指标的周期数量
     * @param k         用于计算上下通道的乘数
     */
    public BollingerBandFacade(BarSeries barSeries, int barCount, Number k) {
        this.price = NumericIndicator.of(new ClosePriceIndicator(barSeries));
        this.middle = NumericIndicator.of(price.sma(barCount));
        final NumericIndicator stdev = price.stddev(barCount);
        this.upper = middle.plus(stdev.multipliedBy(k));
        this.lower = middle.minus(stdev.multipliedBy(k));
    }

    /**
     * 根据提供的指标创建 BollingerBands 界面
     *
     * @param indicator 指标
     * @param barCount  用于这些指标的周期数量
     * @param k         用于计算上下通道的乘数
     */
    public BollingerBandFacade(Indicator<Num> indicator, int barCount, Number k) {
        this.price = NumericIndicator.of(indicator);
        this.middle = NumericIndicator.of(price.sma(barCount));
        final NumericIndicator stdev = price.stddev(barCount);
        this.upper = middle.plus(stdev.multipliedBy(k));
        this.lower = middle.minus(stdev.multipliedBy(k));
    }

    /**
     * 流畅的 BB 中轨
     *
     * @return a NumericIndicator 围绕一个缓存的 SMA 指标，该指标以收盘价作为基准。
     */
    public NumericIndicator middle() {
        return middle;
    }

    /**
     * 流畅的 BB 上带
     *
     * @return 这是一个用于计算 BB 中间值与标准差倍数的和的对象。
     */
    public NumericIndicator upper() {
        return upper;
    }

    /**
     * 流畅的 BB 下轨
     *
     * @return 一个用于计算 BB 中间值与标准差倍数之间差异的对象。
     */
    public NumericIndicator lower() {
        return lower;
    }

    /**
     * 流畅的 BB 带宽指标
     *
     * @return 一个对象从 BB 的上限、下限和中位值计算 BB 带宽。
     */
    public NumericIndicator bandwidth() {
        return upper.minus(lower).dividedBy(middle).multipliedBy(100);
    }

    /**
     * 一个流畅的 %B 指标。
     *
     * @return 一个对象，用于根据收盘价、BB 上下界计算%B 值
     */
    public NumericIndicator percentB() {
        return price.minus(lower).dividedBy(upper.minus(lower));
    }

}
