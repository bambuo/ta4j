/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.stream.Stream;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.CashFlow;
import org.ta4j.core.analysis.EquityCurveMode;
import org.ta4j.core.analysis.ExcessReturns;
import org.ta4j.core.analysis.ExcessReturns.CashReturnPolicy;
import org.ta4j.core.analysis.OpenPositionHandling;
import org.ta4j.core.analysis.frequency.Sample;
import org.ta4j.core.analysis.frequency.SampleSummary;
import org.ta4j.core.analysis.frequency.SamplingFrequency;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 计算夏普比率。
 *
 * <p>
 * <b>定义：</b> 夏普比率定义为 {@code SR = μ / σ}，其中 {@code μ} 是超额收益的预期值，{@code σ}
 * 是超额收益的标准差。
 *
 * <p>
 * <b>这个分析指标所衡量的内容。</b> 该实现构建了一个由 {@link CashFlow} 权益曲线产生的<em>超额收益率的时间序列。</em>
 * 对于每一对采样数据
 * {@code (previousIndex, currentIndex)}，它会计算两个指数之间的每单位时间超额增长因子（因此，混合了市外交易的数据也能得到正确的处理），并将计算出的超额增长转化为超额收益率。
 * 然后，它使用样本标准差（{@code N - 1}）返回
 * {@code mean(excessReturn) / stdev(excessReturn)}。
 *
 * <p>
 * <b>收益的采样（聚合）。</b>{@link SamplingFrequency} 参数控制收益序列的构成方式：
 * <ul>
 * <li>{@link SamplingFrequency#BAR}：每根 K 线对应一个收益率，使用连续的 K 线索引。</li>
 * <li>{@link SamplingFrequency#SECOND}/{@link SamplingFrequency#MINUTE}/{@link SamplingFrequency#HOUR}/{@link SamplingFrequency#DAY}/{@link SamplingFrequency#WEEK}/{@link SamplingFrequency#MONTH}:
 * 在将 K 线 {@code endTime} 转换为 {@link #groupingZoneId} 后，计算两个时期端点之间的收益率值。时期边界遵循
 * {@code WEEK} 中规定的 ISO 周语义。</li>
 * <li>{@link SamplingFrequency#TRADE}：每个持仓间隔有一个收益率。仅当
 * {@link OpenPositionHandling#MARK_TO_MARKET} 生效时才会计入持仓；由于进入和平仓指标定义了样本边界，因此不使用
 * {@link #groupingZoneId}。</li>
 * </ul>
 * 对于基于时间的采样，第一个被采样的收益率会固定在序列开始的索引处，即使是在评估单个 {@link Position}
 * 时也是如此，因此第一个时期的收益率会从序列开始到第一个时期结束。交易采样则直接使用每个包含的持仓间隔。进入前的间隔则由
 * {@link CashReturnPolicy} 来处理。 {@link CashReturnPolicy#CASH_EARNS_RISK_FREE}
 * 在开仓前的股票持仓保持持平，而 {@link CashReturnPolicy#CASH_EARNS_ZERO} 则将开仓前的股票持仓视为表现不佳的现金。
 *
 * <p>
 * <b>无风险利率。</b>和 {@link #annualRiskFreeRate} 被解释为年化利率（例如，0.05 表示每年 5%），并根据 K
 * 线结束时间之间的时间差转换为每 K 线复合增长率。如果 {@code annualRiskFreeRate} 等于
 * {@code null}，则将其视为零。
 *
 * <p>
 * <b>现金收益率政策。</b>和 {@link CashReturnPolicy#CASH_EARNS_RISK_FREE}
 * 将权益不变的区间设定为基准中性（约零超额），而 {@link CashReturnPolicy#CASH_EARNS_ZERO}
 * 则将权益不变视为表现不佳的现金，并导致负超额收益率。
 *
 * <p>
 * <b>Annualization.</b> 当 {@link Annualization#PERIOD}
 * 时，返回的夏普比率是按采样周期计算的（无缩放）。当 {@link Annualization#ANNUALIZED} 时，每周期的夏普比率乘以
 * {@code sqrt(periodsPerYear)}，其中 {@code periodsPerYear}
 * 是根据观察到的时间差来估计的（正差的数量除以年差的总和）。
 *
 * <p>
 * <b>交易记录与持仓数据。</b> 的夏普比率要求将收益分布划分为多个时期。当数据跨越多根 K 线时，单个 {@link Position}
 * 仍然可以带来多个样本超额收益，因此 {@link #calculate(BarSeries, Position)}
 * 现在使用与交易记录相同的抽样逻辑来评估持仓数据。
 *
 * <p>
 * <b>未平仓头寸。</b> 当 {@link #openPositionHandling} 等于
 * {@link OpenPositionHandling#MARK_TO_MARKET} 时，当前未平仓头寸（如果有的话）会同时计入投资区间和现金流。 当
 * {@link OpenPositionHandling#IGNORE} 时，仅考虑已平仓头寸作为收益序列的组成部分，并统计持仓数量。 当
 * {@link #equityCurveMode} 等于 {@link EquityCurveMode#REALIZED} 时，无论
 * {@link #openPositionHandling} 如何，都会忽略未平仓头寸，因此中间的价格波动不会影响收益。
 *
 * @since 0.22.2
 *
 */
public class SharpeRatioCriterion extends AbstractAnalysisCriterion {

    private final SamplingFrequency samplingFrequency;
    private final Annualization annualization;
    private final CashReturnPolicy cashReturnPolicy;
    private final double annualRiskFreeRate;
    private final ZoneId groupingZoneId;
    private final EquityCurveMode equityCurveMode;
    private final OpenPositionHandling openPositionHandling;

    /**
     * 使用零无风险利率、每根 K 线采样、年度化缩放、UTC 分组以及
     * {@link CashReturnPolicy#CASH_EARNS_RISK_FREE}，创建一个夏普比率分析指标。
     *
     * @since 0.22.2
     */
    public SharpeRatioCriterion() {
        this(0, SamplingFrequency.BAR, Annualization.ANNUALIZED, ZoneOffset.UTC, CashReturnPolicy.CASH_EARNS_RISK_FREE,
                EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 创建一个夏普比率分析指标，该分析指标具有自定义的年度无风险利率、每根 K 线的采样、年度化缩放、UTC 分组以及
     * {@link CashReturnPolicy#CASH_EARNS_RISK_FREE} 特性。
     *
     * @param annualRiskFreeRate 年度无风险利率（例如，5%对应的无风险利率为 0.05%）
     * @since 0.22.2
     */
    public SharpeRatioCriterion(double annualRiskFreeRate) {
        this(annualRiskFreeRate, SamplingFrequency.BAR, Annualization.ANNUALIZED, ZoneOffset.UTC,
                CashReturnPolicy.CASH_EARNS_RISK_FREE, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 创建具有明确抽样、年度化处理和区域分组功能的夏普比率分析指标。
     *
     * @param annualRiskFreeRate 年度无风险利率（例如，5%对应的无风险利率为 0.05%）
     * @param samplingFrequency  采样粒度
     * @param annualization      年度化模式
     * @param groupingZoneId     用于解释 K 线结束时间的时间区
     * @since 0.22.2
     */
    public SharpeRatioCriterion(double annualRiskFreeRate, SamplingFrequency samplingFrequency,
            Annualization annualization, ZoneId groupingZoneId) {
        this(annualRiskFreeRate, samplingFrequency, annualization, groupingZoneId,
                CashReturnPolicy.CASH_EARNS_RISK_FREE, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 创建一个具有明确现金收益率处理的夏普比率分析指标。
     *
     * @param annualRiskFreeRate 年度无风险利率（例如，5%对应的无风险利率为 0.05%）
     * @param samplingFrequency  采样粒度
     * @param annualization      年度化模式
     * @param groupingZoneId     用于解释 K 线结束时间的时间区
     * @param cashReturnPolicy   关于平股间隔的政策
     * @since 0.22.2
     */
    public SharpeRatioCriterion(double annualRiskFreeRate, SamplingFrequency samplingFrequency,
            Annualization annualization, ZoneId groupingZoneId, CashReturnPolicy cashReturnPolicy) {
        this(annualRiskFreeRate, samplingFrequency, annualization, groupingZoneId, cashReturnPolicy,
                EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 创建一个具有明确现金收益率处理的夏普比率分析指标。
     *
     * @param annualRiskFreeRate   年度无风险利率（例如，5%对应的无风险利率为 0.05%）
     * @param samplingFrequency    采样粒度
     * @param annualization        年度化模式
     * @param groupingZoneId       用于解释 K 线结束时间的时间区
     * @param cashReturnPolicy     关于平股间隔的政策
     * @param openPositionHandling 如何处理未平仓头寸
     * @since 0.22.2
     */
    public SharpeRatioCriterion(double annualRiskFreeRate, SamplingFrequency samplingFrequency,
            Annualization annualization, ZoneId groupingZoneId, CashReturnPolicy cashReturnPolicy,
            OpenPositionHandling openPositionHandling) {
        this(annualRiskFreeRate, samplingFrequency, annualization, groupingZoneId, cashReturnPolicy,
                EquityCurveMode.MARK_TO_MARKET, openPositionHandling);
    }

    /**
     * 创建一个具有明确现金收益率处理的夏普比率分析指标。
     *
     * @param annualRiskFreeRate   年度无风险利率（例如，5%对应的无风险利率为 0.05%）
     * @param samplingFrequency    采样粒度
     * @param annualization        年度化模式
     * @param groupingZoneId       用于解释 K 线结束时间的时间区
     * @param cashReturnPolicy     关于平股间隔的政策
     * @param equityCurveMode      股票曲线计算模式
     * @param openPositionHandling 如何处理未平仓头寸
     * @since 0.22.2
     */
    public SharpeRatioCriterion(double annualRiskFreeRate, SamplingFrequency samplingFrequency,
            Annualization annualization, ZoneId groupingZoneId, CashReturnPolicy cashReturnPolicy,
            EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling) {
        this.annualRiskFreeRate = annualRiskFreeRate;
        this.annualization = Objects.requireNonNull(annualization, "annualization must not be null");
        this.groupingZoneId = Objects.requireNonNull(groupingZoneId, "groupingZoneId must not be null");
        this.cashReturnPolicy = Objects.requireNonNull(cashReturnPolicy, "cashReturnPolicy must not be null");
        this.equityCurveMode = Objects.requireNonNull(equityCurveMode, "equityCurveMode must not be null");
        this.openPositionHandling = Objects.requireNonNull(openPositionHandling,
                "openPositionHandling must not be null");
        this.samplingFrequency = Objects.requireNonNull(samplingFrequency, "samplingFrequency must not be null");
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        if (position == null || position.getEntry() == null) {
            return series.numFactory().zero();
        }

        return calculate(series, new BaseTradingRecord(position));
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        NumFactory numFactory = series.numFactory();
        Num zero = numFactory.zero();
        if (tradingRecord == null) {
            return zero;
        }

        OpenPositionHandling effectiveOpenPositionHandling = effectiveOpenPositionHandling();
        Num annualRiskFreeRateNum = numFactory.numOf(annualRiskFreeRate);
        ExcessReturns excessReturns = new ExcessReturns(series, annualRiskFreeRateNum, cashReturnPolicy, tradingRecord,
                equityCurveMode, effectiveOpenPositionHandling);
        Stream<Sample> samples = RatioSampleSupport.samples(series, tradingRecord, samplingFrequency, groupingZoneId,
                excessReturns, effectiveOpenPositionHandling);
        SampleSummary summary = SampleSummary.fromSamples(samples, numFactory);

        if (summary.count() < 2) {
            return zero;
        }

        Num stdev = summary.sampleVariance(numFactory).sqrt();
        if (stdev.isZero()) {
            return zero;
        }

        Num sharpePerPeriod = summary.mean().dividedBy(stdev);

        return annualization.apply(sharpePerPeriod, summary, numFactory);
    }

    private OpenPositionHandling effectiveOpenPositionHandling() {
        return equityCurveMode == EquityCurveMode.REALIZED ? OpenPositionHandling.IGNORE : openPositionHandling;
    }

    @Override
    public boolean betterThan(Num a, Num b) {
        return a.isGreaterThan(b);
    }

}
