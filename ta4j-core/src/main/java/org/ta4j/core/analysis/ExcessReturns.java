/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.util.ConcurrentModificationException;
import java.time.Instant;
import java.util.Objects;

import org.ta4j.core.TradingRecord;
import org.ta4j.core.BarSeries;
import org.ta4j.core.utils.BarSeriesUtils;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 计算样本指数对之间的复合超额收益率。
 *
 * <p>
 * 对于每一对采样数据，超额收益率是通过将各指数之间的每根 K
 * 线上的超额增长因子进行复利计算而得到的。这确保了在采样窗口内，市场内外的不同市场板块能够按比例地得到贡献。
 *
 * <p>
 * {@link CashReturnPolicy}
 * 定义了与无风险基准相比，权益不变的区间的处理方式，使得平坦区间可以保持中立，或者导致相对于现金的业绩表现不佳。
 *
 * @since 0.22.2
 */
public final class ExcessReturns {

    /**
     * 描述了在计算超额收益率时，如何对待平值股票区间。
     *
     * @since 0.22.2
     */
    public enum CashReturnPolicy {
        /**
         * 在市场之外，通过处理权益不变的情形来规避风险，因此这些时段不会带来超额收益率或表现不佳的情况。
         */
        CASH_EARNS_RISK_FREE,
        /**
         * 在市场之外，这种策略对平坦性价股的处理方式为零收益，因此在这些时期，其表现会低于无风险基准。
         */
        CASH_EARNS_ZERO
    }

    private final Num annualRiskFreeRate;
    private final CashReturnPolicy cashReturnPolicy;
    private final BarSeries series;
    private final InvestedInterval investedInterval;
    private final CashFlow cashFlow;
    private final BarWindowSnapshot bars;

    /**
     * 在放弃一个不断驱逐被分析窗口的系列之前，先尝试捕获。
     */
    private static final int MAX_CAPTURE_ATTEMPTS = 8;

    /**
     * 根据交易记录检测投资区间，创建一个具有超额收益率计算功能的工具。
     *
     * @param series             提供时间差和数值工厂的 K 线序列
     * @param annualRiskFreeRate 年度无风险利率（例如，5%对应的无风险利率为 0.05%）
     * @param cashReturnPolicy   关于平股间隔的政策
     * @param tradingRecord      用于检测投资时段的交易记录
     * @since 0.22.2
     */
    public ExcessReturns(BarSeries series, Num annualRiskFreeRate, CashReturnPolicy cashReturnPolicy,
            TradingRecord tradingRecord) {
        this(series, annualRiskFreeRate, cashReturnPolicy, tradingRecord, OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 根据交易记录检测投资区间，创建一个具有超额收益率计算功能的工具。
     *
     * @param series               提供时间差和数值工厂的 K 线序列
     * @param annualRiskFreeRate   年度无风险利率（例如，5%对应的无风险利率为 0.05%）
     * @param cashReturnPolicy     关于平股间隔的政策
     * @param tradingRecord        用于检测投资时段的交易记录
     * @param openPositionHandling 如何处理未平仓头寸
     * @since 0.22.2
     */
    public ExcessReturns(BarSeries series, Num annualRiskFreeRate, CashReturnPolicy cashReturnPolicy,
            TradingRecord tradingRecord, OpenPositionHandling openPositionHandling) {
        this(series, annualRiskFreeRate, cashReturnPolicy, tradingRecord, EquityCurveMode.MARK_TO_MARKET,
                openPositionHandling);
    }

    /**
     * 根据交易记录检测投资区间，创建一个具有超额收益率计算功能的工具。
     *
     * @param series               提供时间差和数值工厂的 K 线序列
     * @param annualRiskFreeRate   年度无风险利率（例如，5%对应的无风险利率为 0.05%）
     * @param cashReturnPolicy     关于平股间隔的政策
     * @param tradingRecord        用于检测投资时段的交易记录
     * @param equityCurveMode      现金流计算模式
     * @param openPositionHandling 如何处理未平仓头寸
     * @since 0.22.2
     */
    public ExcessReturns(BarSeries series, Num annualRiskFreeRate, CashReturnPolicy cashReturnPolicy,
            TradingRecord tradingRecord, EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling) {
        this.series = Objects.requireNonNull(series, "series cannot be null");
        this.annualRiskFreeRate = Objects.requireNonNull(annualRiskFreeRate, "annualRiskFreeRate cannot be null");
        this.cashReturnPolicy = Objects.requireNonNull(cashReturnPolicy, "cashReturnPolicy cannot be null");

        Objects.requireNonNull(tradingRecord, "tradingRecord cannot be null");
        Objects.requireNonNull(equityCurveMode, "equityCurveMode cannot be null");
        Objects.requireNonNull(openPositionHandling, "openPositionHandling cannot be null");

        OpenPositionHandling effectiveOpenPositionHandling = equityCurveMode == EquityCurveMode.REALIZED
                ? OpenPositionHandling.IGNORE
                : openPositionHandling;
        // K 线的时间间隔在曲线绘制之前就已经记录一次，之后保留的 K 线保持不变。因此，即使在实际数据系列中，账户权益和无风险增长也始终呈现相同的 K 线历史。
        for (int attempt = 0; attempt < MAX_CAPTURE_ATTEMPTS; attempt++) {
            BarWindowSnapshot snapshot = series
                    .withReadLock(() -> series.isEmpty() ? BarWindowSnapshot.capture(series, 0, -1)
                            : BarWindowSnapshot.capture(series, series.getBeginIndex(), series.getEndIndex()));
            InvestedInterval invested = new InvestedInterval(series, tradingRecord, effectiveOpenPositionHandling);
            CashFlow flow = new CashFlow(series, tradingRecord, equityCurveMode, effectiveOpenPositionHandling);
            if (snapshot.covers(flow.getBeginIndex(), flow.getEndIndex())
                    && series.withReadLock(() -> snapshot.isUnchangedIn(series))) {
                this.investedInterval = invested;
                this.cashFlow = flow;
                this.bars = snapshot;
                return;
            }
        }
        throw new ConcurrentModificationException(
                "Bar series '" + series.getName() + "' evicted or changed the analysis window during each of "
                        + MAX_CAPTURE_ATTEMPTS + " attempts; retry once retention is stable");
    }

    /**
     * 返回此计算器捕获的现金流窗口中包括的第一个索引。
     *
     * @return 捕获的开始索引
     * @since 0.25.1
     */
    public int getBeginIndex() {
        return cashFlow.getBeginIndex();
    }

    /**
     * 返回此计算器捕获的现金流窗口中包含的最后一个索引。
     *
     * @return 捕获的结束索引
     * @since 0.25.1
     */
    public int getEndIndex() {
        return cashFlow.getEndIndex();
    }

    /**
     * 返回与 K 线索引相对应的结束时间，或者返回未被记录的历史数据中的 {@code null}。
     *
     * @param index 绝对 K 线索引
     * @return 所捕获的结束时间，或者当索引未被捕获时的 {@code null}
     * @since 0.25.1
     */
    public Instant getCapturedEndTime(int index) {
        return bars.endTime(index);
    }

    /**
     * 使用配置的现金流计算复合超额收益率。
     *
     * @param previousIndex 起始索引
     * @param currentIndex  结束索引
     * @return 复合超额收益率
     * @since 0.22.2
     */
    public Num excessReturn(int previousIndex, int currentIndex) {
        NumFactory numFactory = series.numFactory();
        Num zero = numFactory.zero();
        Num one = numFactory.one();
        if (currentIndex <= previousIndex) {
            return zero;
        }

        Num excessGrowth = one;
        for (long cursor = (long) previousIndex + 1L; cursor <= currentIndex; cursor++) {
            int i = (int) cursor;
            Num previousEquity = cashFlow.getValue(i - 1);
            Num currentEquity = cashFlow.getValue(i);
            Num riskFreeGrowth = riskFreeGrowth(i - 1, i, one);
            boolean isFlat = currentEquity.isEqual(previousEquity);
            boolean isInvested = isInvested(i);
            if (cashReturnPolicy == CashReturnPolicy.CASH_EARNS_RISK_FREE && isFlat && !isInvested) {
                continue;
            }
            if (previousEquity.isZero()) {
                if (!currentEquity.isZero()) {
                    excessGrowth = zero;
                }
                continue;
            }

            if (riskFreeGrowth.isZero()) {
                excessGrowth = excessGrowth.multipliedBy(currentEquity.dividedBy(previousEquity));
                continue;
            }

            Num growth = currentEquity.dividedBy(previousEquity).dividedBy(riskFreeGrowth);
            excessGrowth = excessGrowth.multipliedBy(growth);
        }

        return excessGrowth.minus(one);
    }

    private Num riskFreeGrowth(int previousIndex, int currentIndex, Num one) {
        if (annualRiskFreeRate.isZero()) {
            // (1 + 0)^y = 1，对于每个y 值：跳过年份部分和幂运算。
            return one;
        }
        NumFactory numFactory = series.numFactory();
        Num zero = numFactory.zero();
        Num deltaYears = deltaYears(previousIndex, currentIndex, numFactory);
        if (deltaYears.isLessThanOrEqual(zero)) {
            return one;
        }
        return one.plus(annualRiskFreeRate).pow(deltaYears);
    }

    private boolean isInvested(int index) {
        return investedInterval.getValue(index);
    }

    /**
     * @return 两根已捕获 K 线的结束时间相差的年数。若任一 K 线未被捕获或时间未向前推进，则返回零
     */
    private Num deltaYears(int previousIndex, int currentIndex, NumFactory numFactory) {
        Instant previousEnd = bars.endTime(previousIndex);
        Instant currentEnd = bars.endTime(currentIndex);
        if (previousEnd == null || currentEnd == null) {
            return numFactory.zero();
        }
        return BarSeriesUtils.deltaYears(previousEnd, currentEnd, numFactory);
    }

}
