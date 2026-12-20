/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.ReturnIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 数值型源指标的对数收益率。
 * <p>
 * 对于源值 {@code x}，本指标返回
 * {@code log(x[i] / x[i - barCount])}。在预热期内，或比值的分子、分母中任一项非正或无效时，结果未定义。
 *
 * @since 0.22.9
 */
public final class LogReturnIndicator extends CachedIndicator<Num> implements ReturnIndicator {

    private final Indicator<Num> indicator;
    private final int barCount;

    /**
     * 构造方法使用收盘价和单根 K 线。
     *
     * @param series K 线序列
     * @since 0.22.9
     */
    public LogReturnIndicator(BarSeries series) {
        this(config(new ClosePriceIndicator(Objects.requireNonNull(series, "series must not be null")), 1));
    }

    /**
     * 构造方法使用单根 K 线作为返回值。
     *
     * @param indicator 来源指标
     * @since 0.22.9
     */
    public LogReturnIndicator(Indicator<Num> indicator) {
        this(config(indicator, 1));
    }

    /**
     * 构造方法。
     *
     * @param indicator 来源指标
     * @param barCount  当前源值与之前源值之间的差距
     * @since 0.22.9
     */
    public LogReturnIndicator(Indicator<Num> indicator, int barCount) {
        this(config(indicator, barCount));
    }

    private LogReturnIndicator(Config config) {
        super(config.indicator());
        this.indicator = config.indicator();
        this.barCount = config.barCount();
    }

    /**
     * 返回配置的回顾距离
     *
     * @return K 线数量
     * @since 0.22.9
     */
    public int getBarCount() {
        return barCount;
    }

    /**
     * 返回用于计算对数收益率的源指标。
     *
     * @return 来源指标
     * @since 0.22.9
     */
    public Indicator<Num> getSourceIndicator() {
        return indicator;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.9
     */
    @Override
    public ReturnRepresentation getReturnRepresentation() {
        return ReturnRepresentation.LOG;
    }

    @Override
    protected Num calculate(int index) {
        Num current = indicator.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num previous = indicator.getValue(index - barCount);
        if (!Num.isFinite(current) || !Num.isFinite(previous) || !current.isPositive() || !previous.isPositive()) {
            return NaN.NaN;
        }
        Num result = current.dividedBy(previous).log();
        if (!Num.isFinite(result)) {
            return NaN.NaN;
        }
        return result;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.9
     */
    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + barCount;
    }

    private static Config config(Indicator<Num> indicator, int barCount) {
        if (barCount < 1) {
            throw new IllegalArgumentException("barCount must be >= 1");
        }
        return new Config(Objects.requireNonNull(indicator, "indicator must not be null"), barCount);
    }

    private record Config(Indicator<Num> indicator, int barCount) {
    }
}
