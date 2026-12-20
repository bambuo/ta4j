/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import java.util.ConcurrentModificationException;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.CashFlow;
import org.ta4j.core.analysis.EquityCurveMode;
import org.ta4j.core.analysis.OpenPositionHandling;
import org.ta4j.core.criteria.drawdown.Drawdown;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;
import org.ta4j.core.utils.BarSeriesUtils;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * 计算 Calmar 比率。
 *
 * <p>
 * <b>定义.</b> Calmar 比率定义为：
 *
 * <pre>
 * Calmar = annualizedReturn / maximumDrawdown
 * </pre>
 *
 * 年化收益率是通过评估时间段内的复合年增长率来计算的。
 *
 * <p>
 * <b>实施细节。</b> 此分析指标重用了现有的分析工具。
 * <ul>
 * <li>{@link CashFlow}
 * 重复使用现有的复合股票曲线，并从进入评估窗口的股票价格（{@link CashFlow#getBaselineValue()}）到最终股票价格期间，在窗口开始和结束的时期内，按年化方式计算复合增长率。</li>
 * <li>{@link Drawdown} 用于在同一曲线上计算分母</li>
 * </ul>
 *
 * <p>
 * <b>未平仓头寸：</b> 使用 {@link EquityCurveMode#MARK_TO_MARKET}
 * 时，{@link OpenPositionHandling}
 * 设置决定了未平仓头寸是否同时带来收益和亏损。{@link EquityCurveMode#REALIZED} 无论要求如何处理，都会忽略未平仓头寸。
 *
 * <p>
 * 如果最大回撤为零，此实现直接将年化收益率返回，以避免除以零的情况。
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/c/calmarratio.asp">https://www.investopedia.com/terms/c/calmarratio.asp</a>
 * @since 0.22.5
 */
public class CalmarRatioCriterion extends AbstractEquityCurveSettingsCriterion {

    /**
     * 在放弃一个系列之前，进行了分析，该系列不断驱逐窗口。
     */
    private static final int MAX_ATTEMPTS = 8;

    private final ReturnRepresentation returnRepresentation;

    /**
     * 默认使用 {@link EquityCurveMode#MARK_TO_MARKET} 作为构建器。
     *
     * @since 0.22.5
     */
    public CalmarRatioCriterion() {
        this(ReturnRepresentation.DECIMAL, EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 以明确的比例表示返回值。
     *
     * @param returnRepresentation 最终分析指标值采用的收益率表示方式
     * @since 0.22.5
     */
    public CalmarRatioCriterion(ReturnRepresentation returnRepresentation) {
        this(returnRepresentation, EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 使用特定股票曲线计算模式的构造方法。
     *
     * @param equityCurveMode 要使用的权益曲线模式
     * @since 0.22.5
     */
    public CalmarRatioCriterion(EquityCurveMode equityCurveMode) {
        this(ReturnRepresentation.DECIMAL, equityCurveMode, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 构造方法使用提供的开仓处理方式。
     *
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.5
     */
    public CalmarRatioCriterion(OpenPositionHandling openPositionHandling) {
        this(ReturnRepresentation.DECIMAL, EquityCurveMode.MARK_TO_MARKET, openPositionHandling);
    }

    /**
     * 以明确的比例表示返回值。
     *
     * @param returnRepresentation 最终分析指标值采用的收益率表示方式
     * @param equityCurveMode      要使用的权益曲线模式
     * @since 0.22.5
     */
    public CalmarRatioCriterion(ReturnRepresentation returnRepresentation, EquityCurveMode equityCurveMode) {
        this(returnRepresentation, equityCurveMode, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 构造方法使用特定的权益曲线和持仓处理。
     *
     * @param equityCurveMode      要使用的权益曲线模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.5
     */
    public CalmarRatioCriterion(EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling) {
        this(ReturnRepresentation.DECIMAL, equityCurveMode, openPositionHandling);
    }

    /**
     * Constructor 使用明确的比率收益率表示方式和持仓设置。
     *
     * @param returnRepresentation 最终分析指标值采用的收益率表示方式
     * @param equityCurveMode      要使用的权益曲线模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.5
     */
    public CalmarRatioCriterion(ReturnRepresentation returnRepresentation, EquityCurveMode equityCurveMode,
            OpenPositionHandling openPositionHandling) {
        super(equityCurveMode, openPositionHandling);
        this.returnRepresentation = Objects.requireNonNull(returnRepresentation, "returnRepresentation");
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        NumFactory numFactory = series.numFactory();
        if (position == null || position.getEntry() == null) {
            return numFactory.zero();
        }
        return calculate(series, new BaseTradingRecord(position));
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        if (tradingRecord == null) {
            return series.numFactory().zero();
        }
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            Num value = calculateTradingRecord(series, tradingRecord);
            if (value != null) {
                return value;
            }
        }
        throw new ConcurrentModificationException("Bar series '" + series.getName()
                + "' evicted or changed the analysis window during each of " + MAX_ATTEMPTS + " attempts");
    }

    @Override
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        return Optional.of(returnRepresentation);
    }

    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }

    /**
     * 在现金流的任一端点的 K 线被清算或在不同时间被处理之后，返回该比率，即 {@code null}。
     */
    private Num calculateTradingRecord(BarSeries series, TradingRecord tradingRecord) {
        NumFactory numFactory = series.numFactory();
        Num zero = numFactory.zero();
        // K 线的时间间隔在曲线图绘制之前就已经被记录下来，之后可以通过曲线图进行验证：年度化处理后，从数据序列中无法获取其他信息。
        EndTimes endTimes = series.withReadLock(() -> EndTimes.capture(series));
        CashFlow cashFlow = new CashFlow(series, tradingRecord, equityCurveMode, openPositionHandling);
        Integer explicitStartIndex = tradingRecord.getStartIndex();
        int beginIndex = explicitStartIndex == null ? cashFlow.getBeginIndex()
                : Math.max(explicitStartIndex, cashFlow.getBeginIndex());
        int endIndex = cashFlow.getEndIndex();
        if (endIndex <= beginIndex) {
            return zero;
        }

        Num annualizedReturn = annualizedReturn(series, cashFlow, endTimes, beginIndex, endIndex);
        if (annualizedReturn == null) {
            return null;
        }
        Num maximumDrawdown = Drawdown.amount(series, tradingRecord, cashFlow);
        if (maximumDrawdown.isZero()) {
            return toRepresentation(annualizedReturn);
        }
        return toRepresentation(annualizedReturn.dividedBy(maximumDrawdown));
    }

    private Num annualizedReturn(BarSeries series, CashFlow cashFlow, EndTimes endTimes, int beginIndex, int endIndex) {
        Num one = series.numFactory().one();
        // 如果数据序列仍然保留这些时间，则仅会使用这些时间。
        // 曲线的末端；由于被捕获后，某根 K 线被替换或移除，因此分析结果可能会与曲线不符，所以需要重新进行分析。
        Num years = series
                .withReadLock(() -> endTimes.isCurrentAt(series, beginIndex) && endTimes.isCurrentAt(series, endIndex)
                        ? BarSeriesUtils.deltaYears(endTimes.at(beginIndex), endTimes.at(endIndex), series.numFactory())
                        : null);
        if (years == null) {
            return null;
        }
        if (years.isZero()) {
            return series.numFactory().zero();
        }
        // 复合增长率从股票进入窗口时开始计算：首次出现的 K 线所实现的结果（即窗口前的持仓）属于该窗口。
        Num startValue = beginIndex == cashFlow.getBeginIndex() ? cashFlow.getBaselineValue()
                : cashFlow.getValue(beginIndex - 1);
        if (startValue.isNaN() || startValue.isZero()) {
            return NaN.NaN;
        }

        Num endValue = cashFlow.getValue(endIndex);
        if (endValue.isNaN()) {
            return NaN.NaN;
        }

        Num totalReturn = endValue.dividedBy(startValue);
        return totalReturn.pow(one.dividedBy(years)).minus(one);
    }

    private Num toRepresentation(Num value) {
        if (value.isNaN()) {
            return NaN.NaN;
        }
        return returnRepresentation.toRepresentationFromRateOfReturn(value);
    }

    /**
     * 在开始分析时，保留 K 线的结束时间。
     *
     * @param beginIndex 首次捕获时间的索引
     * @param times      捕获的结束时间
     */
    private record EndTimes(int beginIndex, Instant[] times) {

        /** 捕获保留 K 线的结束时间；在系列读取范围内运行。 */
        static EndTimes capture(BarSeries series) {
            if (series.isEmpty()) {
                return new EndTimes(0, new Instant[0]);
            }
            int beginIndex = series.getBeginIndex();
            Instant[] times = new Instant[series.getEndIndex() - beginIndex + 1];
            for (int offset = 0; offset < times.length; offset++) {
                times[offset] = series.getBar(beginIndex + offset).getEndTime();
            }
            return new EndTimes(beginIndex, times);
        }

        Instant at(int index) {
            return times[index - beginIndex];
        }

        /**
         * @return 是否捕获到 {@code index}，以及该系列是否仍然保留它，且结束时间相同；运行在系列读取范围内
         */
        boolean isCurrentAt(BarSeries series, int index) {
            return index >= beginIndex && index - beginIndex < times.length && index >= series.getBeginIndex()
                    && index <= series.getEndIndex() && at(index).equals(series.getBar(index).getEndTime());
        }
    }
}
