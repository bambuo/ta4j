/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.LowestValueIndicator;
import org.ta4j.core.indicators.helpers.RunningTotalIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * Choppiness Index (CHOP)，用于区分横向市场与方向性趋势。
 *
 * <pre>
 * CHOP = log(sum(ATR(1), n) / (highestHigh(n) - lowestLow(n))) / log(n)
 * </pre>
 *
 * <p>
 * 这个双参数构造方法返回的是常规百分比值，通常按照 {@code 0-100} 刻度进行读取。如果需要表示等效的十进制比例，请使用
 * {@link ReturnRepresentation#DECIMAL}。对于这种有界振荡器来说，对数和乘法表示方式并不适用，因此被排除在外。
 *
 * <p>
 * 为了与任意历史比例兼容，传统的整数比例构造方法仍然可用。
 *
 * @see <a href=
 *      "https://www.tradingview.com/wiki/Choppiness_Index_(CHOP)">https://www.tradingview.com/wiki/Choppiness_Index_(CHOP)</a>
 */
public final class ChopIndicator extends CachedIndicator<Num> {

    private final int ciTimeFrame;
    private final ReturnRepresentation returnRepresentation;
    private final Integer scaleTo;
    private final transient HighestValueIndicator hvi;
    private final transient LowestValueIndicator lvi;
    private final transient RunningTotalIndicator atrSumIndicator;
    private final transient Num logTimeFrame;

    /**
     * 构造方法使用传统的百分比输出方式。
     *
     * @param barSeries   K 线序列
     * @param ciTimeFrame 滚动观察次数
     * @since 0.23.1
     */
    public ChopIndicator(BarSeries barSeries, int ciTimeFrame) {
        this(barSeries, ciTimeFrame, ReturnRepresentation.PERCENTAGE);
    }

    /**
     * 构造方法使用明确的十进制或百分比表示方式。
     *
     * @param barSeries            K 线序列
     * @param ciTimeFrame          滚动观察次数，至少两次
     * @param returnRepresentation 输出表示；可以是 {@link ReturnRepresentation#DECIMAL} 或
     *                             {@link ReturnRepresentation#PERCENTAGE}
     * @since 0.23.1
     */
    public ChopIndicator(BarSeries barSeries, int ciTimeFrame, ReturnRepresentation returnRepresentation) {
        this(validatedConfig(barSeries, ciTimeFrame, returnRepresentation, null));
    }

    /**
     * Legacy 构造方法使用了任意的输出比例。
     *
     * @param barSeries   K 线序列
     * @param ciTimeFrame 滚动观察次数，至少两次
     * @param scaleTo     传统输出比例
     * @deprecated 使用 {@link #ChopIndicator(BarSeries, int, ReturnRepresentation)} 与
     *             {@link ReturnRepresentation#DECIMAL} 或
     *             {@link ReturnRepresentation#PERCENTAGE}
     */
    @Deprecated(since = "0.23.1")
    public ChopIndicator(BarSeries barSeries, int ciTimeFrame, int scaleTo) {
        this(validatedConfig(barSeries, ciTimeFrame, null, scaleTo));
    }

    private ChopIndicator(Config config) {
        super(config.barSeries());
        this.ciTimeFrame = config.ciTimeFrame();
        this.returnRepresentation = config.returnRepresentation();
        this.scaleTo = config.scaleTo();
        ATRIndicator atrIndicator = new ATRIndicator(config.barSeries(), 1);
        this.atrSumIndicator = new RunningTotalIndicator(atrIndicator, ciTimeFrame);
        this.hvi = new HighestValueIndicator(new HighPriceIndicator(config.barSeries()), ciTimeFrame);
        this.lvi = new LowestValueIndicator(new LowPriceIndicator(config.barSeries()), ciTimeFrame);
        this.logTimeFrame = getBarSeries().numFactory().numOf(ciTimeFrame).log();
    }

    @Override
    public Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num atrSum = atrSumIndicator.getValue(index);
        Num range = hvi.getValue(index).minus(lvi.getValue(index));
        if (!Num.isFinite(atrSum) || !Num.isFinite(range) || !range.isPositive()) {
            return NaN.NaN;
        }
        try {
            Num normalized = atrSum.dividedBy(range).log().dividedBy(logTimeFrame);
            if (!Num.isFinite(normalized)) {
                return NaN.NaN;
            }
            if (returnRepresentation != null) {
                Num represented = returnRepresentation.toRepresentationFromRateOfReturn(normalized);
                return Num.isFinite(represented) ? represented : NaN.NaN;
            }
            Num scaled = normalized.multipliedBy(getBarSeries().numFactory().numOf(scaleTo));
            return Num.isFinite(scaled) ? scaled : NaN.NaN;
        } catch (ArithmeticException exception) {
            return NaN.NaN;
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        int atrUnstableBars = atrSumIndicator.getCountOfUnstableBars();
        int highLowUnstableBars = Math.max(hvi.getCountOfUnstableBars(), lvi.getCountOfUnstableBars());
        return Math.max(atrUnstableBars, highLowUnstableBars);
    }

    private static Config validatedConfig(BarSeries barSeries, int ciTimeFrame,
            ReturnRepresentation returnRepresentation, Integer scaleTo) {
        BarSeries validatedSeries = Objects.requireNonNull(barSeries, "barSeries must not be null");
        if (ciTimeFrame < 2) {
            throw new IllegalArgumentException("ciTimeFrame must be >= 2");
        }
        if (scaleTo == null && returnRepresentation != ReturnRepresentation.DECIMAL
                && returnRepresentation != ReturnRepresentation.PERCENTAGE) {
            throw new IllegalArgumentException("returnRepresentation must be DECIMAL or PERCENTAGE");
        }
        return new Config(validatedSeries, ciTimeFrame, returnRepresentation, scaleTo);
    }

    private record Config(BarSeries barSeries, int ciTimeFrame, ReturnRepresentation returnRepresentation,
            Integer scaleTo) {
    }
}
