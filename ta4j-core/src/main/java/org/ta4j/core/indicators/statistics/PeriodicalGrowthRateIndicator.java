/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import static org.ta4j.core.num.NaN.NaN;

import java.math.MathContext;
import java.math.RoundingMode;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.Num;

/**
 * 周期性增长率指标。
 *
 * <p>
 * 一般来说，“增长率”有助于比较股票或基金投资的平均收益率，并且可以用来比较业绩，例如比较股票与债券的历史收益率。
 *
 * <p>
 * 该指标具有以下特点：- 计算过程不依赖于时间周期。
 * 时间周期对应于某一时期内发生的交易事件数量。例如，对于美国交易日历中的日线图表，时间周期为“251”个交易日——这意味着时间周期内存在一个恒定值的阶梯函数。NaN
 * 值在时间周期小于该框架时不会计算，例如，如果时间周期为一年，那么在完整的一年到来之前不会计算任何值。NaN
 * 值则用于不完整的时间周期，例如，如果时间周期为一年，而你的时间序列包含 11.3 年的数据，那么在剩余的 0.3 年中不会计算任何值。方法
 * getTotalReturn 则计算相应时间周期内所有收益率的总额。 当 K 线被添加时，不完整的 timeframe
 * 值会被重新计算，包括当此指标被其他缓存指标使用时的情况。
 *
 * <p>
 * 在配置的舍入策略下无法表示的无限源值及结果将产生 {@code NaN}。在允许无限精度并可以进行舍入的情况下，重复的商将使用默认的十进制精度。
 *
 * <p>
 * 进一步阅读：
 *
 * <ul>
 * <li>关于“收益率”的很好总结： https://en.wikipedia.org/wiki/Rate_of_return 年度报告
 * <li>CAGR: http://www.investopedia.com/terms/a/annual-return.asp
 * <li>年化总收益率： http://www.investopedia.com/terms/a/annualized-total-return.asp
 * <li>年化收益与累计收益：
 * http://www.fool.com/knowledge-center/2015/11/03/annualized-return-vs-cumulative-return.aspx
 * </ul>
 */
public class PeriodicalGrowthRateIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;
    private final Num one;

    /**
     * 建筑商。例如，使用 barCount = 251 和“收盘”-K
     * 线来观察美国建筑商的年度表现（http://tradingsim.com/blog/trading-days-in-a-year/).）
     *
     * @param indicator 指标
     * @param barCount  计算周期
     * @throws IllegalArgumentException 如果 {@code barCount < 1}
     */
    public PeriodicalGrowthRateIndicator(Indicator<Num> indicator, int barCount) {
        super(validatedSource(indicator, barCount));
        this.indicator = indicator;
        this.barCount = barCount;
        this.one = getBarSeries().numFactory().one();
    }

    private static Indicator<Num> validatedSource(Indicator<Num> indicator, int barCount) {
        if (barCount < 1) {
            throw new IllegalArgumentException("barCount must be >= 1");
        }
        return indicator;
    }

    /**
     * 从方法'calculate'的计算结果中获取 TotalReturn。 对于 barCount = 一年内的交易天数（例如美国的 251
     * 天）以及“当日结束”的 K 线，您将得到“年化总收益率”。只有完整的 barCounts 才会被纳入计算。
     *
     * @return 年化总收益率，或者如果完整周期未定义或无法汇总，则表示为 {@code NaN}
     */
    public Num getTotalReturn() {

        Num totalProduct = one;
        int completeTimeFrames = (getBarSeries().getBarCount() / barCount);

        try {
            for (int i = 1; i < completeTimeFrames; i++) {
                Num currentReturn = getValue(i * barCount);
                if (!Num.isFinite(currentReturn)) {
                    return NaN;
                }
                Num factor = currentReturn.plus(one);
                Num product = totalProduct.multipliedBy(factor);
                if (!Num.isFinite(product) || (product.isZero() && !totalProduct.isZero() && !factor.isZero())) {
                    return NaN;
                }
                totalProduct = product;
            }
            Num result = totalProduct.pow(divide(one, getBarSeries().numFactory().numOf(completeTimeFrames)));
            return Num.isFinite(result) ? result : NaN;
        } catch (ArithmeticException ex) {
            return NaN;
        }
    }

    @Override
    protected Num calculate(int index) {
        // 即使此指数没有增长值，也继续保留源数据。
        Num currentValue = indicator.getValue(index);
        int completeTimeframes = indicator.getBarSeries().getBarCount() / barCount;
        // 这两个量度描述的是离散的 K 线，不得四舍五入，因为数值为 Num 类型。
        if (index < barCount) {
            return NaN;
        }
        if (index / barCount >= completeTimeframes) {
            // 添加 K 线可以补全这个时间周期，包括下游缓存中的内容。
            markResultTransient();
            return NaN;
        }

        Num movingValue = indicator.getValue(index - barCount);
        if (!Num.isFinite(currentValue) || !Num.isFinite(movingValue)) {
            return NaN;
        }
        try {
            Num movingSimpleReturn = divide(currentValue.minus(movingValue), movingValue);
            int partialTimeframe = index % barCount;
            Num exponent = partialTimeframe == 0 ? one
                    : divide(getBarSeries().numFactory().numOf(barCount),
                            getBarSeries().numFactory().numOf(partialTimeframe));
            Num result = one.plus(movingSimpleReturn).pow(exponent).minus(one);
            return Num.isFinite(result) ? result : NaN;
        } catch (ArithmeticException ex) {
            return NaN;
        }
    }

    private static Num divide(Num numerator, Num denominator) {
        try {
            return numerator.dividedBy(denominator);
        } catch (ArithmeticException ex) {
            if (numerator instanceof DecimalNum dividend && denominator instanceof DecimalNum divisor
                    && dividend.getMathContext().getPrecision() == 0 && divisor.getMathContext().getPrecision() == 0
                    && dividend.getMathContext().getRoundingMode() != RoundingMode.UNNECESSARY
                    && divisor.getMathContext().getRoundingMode() != RoundingMode.UNNECESSARY) {
                // 无限精度无法表示重复的商。与 DecimalNum 的其他超越运算类似，在必要时使用默认精度。
                MathContext context = new MathContext(DecimalNum.getDefaultMathContext().getPrecision(),
                        dividend.getMathContext().getRoundingMode());
                return DecimalNum.valueOf(dividend.getDelegate(), context)
                        .dividedBy(DecimalNum.valueOf(divisor.getDelegate(), context));
            }
            throw ex;
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + barCount;
    }
}
