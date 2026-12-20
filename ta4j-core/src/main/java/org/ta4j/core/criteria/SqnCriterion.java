/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.helpers.StandardDeviationCriterion;
import org.ta4j.core.criteria.pnl.NetProfitLossCriterion;
import org.ta4j.core.num.Num;

/**
 * SQN（“系统质量数”）分析指标。
 *
 * @see <a href=
 *      "https://indextrader.com.au/van-tharps-sqn/">https://indextrader.com.au/van-tharps-sqn/</a>
 */
public class SqnCriterion extends AbstractAnalysisCriterion {

    private final AnalysisCriterion criterion;
    private final StandardDeviationCriterion standardDeviationCriterion;
    private final NumberOfPositionsCriterion numberOfPositionsCriterion = new NumberOfPositionsCriterion();

    /**
     * 在 SQN 公式中，当交易数量超过 100 笔时，用于 {@code √(numberOfPositions)} 部分的数值。如果此数值为
     * {@code null}，则改用由 {@link #numberOfPositionsCriterion} 计算出的持仓数量。
     */
    private final Integer nPositions;

    /**
     * 构造方法，{@code criterion} = {@link NetProfitLossCriterion}。
     */
    public SqnCriterion() {
        this(new NetProfitLossCriterion());
    }

    /**
     * 构造方法。
     *
     * @param criterion 分析指标（例如 NetProfitLossCriterion 或 ExpectancyCriterion）
     */
    public SqnCriterion(AnalysisCriterion criterion) {
        this(criterion, null);
    }

    /**
     * 构造方法。
     *
     * @param criterion  分析指标（例如 NetProfitLossCriterion 或 ExpectancyCriterion）
     * @param nPositions {@link #nPositions}（可选）
     */
    public SqnCriterion(AnalysisCriterion criterion, Integer nPositions) {
        this.criterion = criterion;
        this.nPositions = nPositions;
        this.standardDeviationCriterion = new StandardDeviationCriterion(criterion);
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        Num stdDevPnl = standardDeviationCriterion.calculate(series, position);
        if (stdDevPnl.isZero()) {
            return series.numFactory().zero();
        }
        // SQN = (PnL 的平均值 / StdDev(PnL)) * SquareRoot(NumberOfTrades)
        Num numberOfPositions = numberOfPositionsCriterion.calculate(series, position);
        Num pnl = criterion.calculate(series, position);
        Num avgPnl = pnl.dividedBy(numberOfPositions);
        return avgPnl.dividedBy(stdDevPnl).multipliedBy(numberOfPositions.sqrt());
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        if (tradingRecord.getContainedPositions(series).isEmpty()) {
            return series.numFactory().zero();
        }
        Num stdDevPnl = standardDeviationCriterion.calculate(series, tradingRecord);
        if (stdDevPnl.isZero()) {
            return series.numFactory().zero();
        }

        Num numberOfPositions = numberOfPositionsCriterion.calculate(series, tradingRecord);
        Num pnl = criterion.calculate(series, tradingRecord);
        Num avgPnl = pnl.dividedBy(numberOfPositions);
        if (nPositions != null && numberOfPositions.isGreaterThan(series.numFactory().hundred())) {
            numberOfPositions = series.numFactory().numOf(nPositions);
        }
        // SQN = (PnL 的平均值 / StdDev(PnL)) * SquareRoot(NumberOfTrades)
        return avgPnl.dividedBy(stdDevPnl).multipliedBy(numberOfPositions.sqrt());
    }

    /** 分析指标值越高越好。 */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }

}
