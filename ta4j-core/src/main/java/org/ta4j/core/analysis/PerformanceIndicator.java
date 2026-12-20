/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 共享合约用于从交易记录中衍生出性能指标。
 *
 * @since 0.22.2
 */
public interface PerformanceIndicator extends Indicator<Num> {

    /**
     * 返回影响未平仓头寸处理方式的权益曲线模式。
     *
     * @return 资产曲线模式。
     * @since 0.22.2
     */
    EquityCurveMode getEquityCurveMode();

    /**
     * 返回该曲线所描述的分析窗口的第一个绝对索引。 在曲线出现时捕捉到它们，无论之后对序列进行何种修改，都能返回该索引的值；默认情况下，是指序列当前的开始索引。
     *
     * @return 分析窗口的第一个索引
     * @since 0.25.1
     */
    default int getBeginIndex() {
        return getBarSeries().getBeginIndex();
    }

    /**
     * 返回该曲线所描述的分析窗口的最后一个绝对索引： 交易记录的逻辑结束或要求的最终索引。在此索引之后不再有价格记录；如果某个仓位在此时仍然开放，则会在该 K
     * 线结束时被标记（或者根据仓位处理规则被忽略），而不是在后续平仓时体现。在此索引之后的数值仅保留最终值。如果窗口为空，则结束于
     * {@link #getBeginIndex()} 以下。默认情况下，该索引为系列当前的结束索引。
     *
     * @return 分析窗口的最后一个指数
     * @since 0.25.1
     */
    default int getEndIndex() {
        return getBarSeries().getEndIndex();
    }

    /**
     * 返回进入其窗口时的曲线值，即刚好在 {@link #getBeginIndex()} 的第一个时间槽之前。
     * 除非窗口包含之前已平仓头寸的实现结果（从滚动序列中筛选出的历史数据），否则该曲线的值为中性值。
     * 在开始索引处或之后的位置，包括第一个位置，会保留窗口内实现的结果。因此，窗口的返回值或抽成是从这个数值来测量的，而不是从第一个位置开始。
     * <p>
     * 默认值为零，即加法曲线的中立值；具有其他中立值的曲线会覆盖该值。
     *
     * @return 进入窗口的值
     * @since 0.25.1
     */
    default Num getBaselineValue() {
        return getBarSeries().numFactory().zero();
    }

    /**
     * 计算单个持仓的指标值。
     *
     * @param position   持仓
     * @param finalIndex 计算未平仓头寸价值时采用的截止索引
     * @since 0.22.2
     */
    void calculatePosition(Position position, int finalIndex);

    /**
     * 根据提供的交易记录计算指标值。
     *
     * @param tradingRecord        交易记录
     * @param finalIndex           计算未平仓头寸价值时采用的截止索引
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    default void calculate(TradingRecord tradingRecord, int finalIndex, OpenPositionHandling openPositionHandling) {
        Objects.requireNonNull(tradingRecord);
        Objects.requireNonNull(openPositionHandling);
        OpenPositionHandling effectiveOpenPositionHandling = getEffectiveOpenPositionHandling(openPositionHandling);
        List<Position> positions = AnalysisPositionSupport.positionsForAnalysis(tradingRecord, finalIndex,
                effectiveOpenPositionHandling, getEquityCurveMode());
        positions.forEach(position -> calculatePosition(position, finalIndex));
    }

    /**
     * 从权益曲线模式中推导出未平仓头寸的处理方式，以防止仅实现曲线将未实现P&amp;L 引入到计算中。
     *
     * <p>
     * 当仅实现权益曲线时，我们强制使用
     * {@link OpenPositionHandling#IGNORE}，而不考虑调用者的偏好。对于所有其他模式，我们遵循所请求的处理方式，因此调用者可以选择采用市价计价的策略。
     * </p>
     *
     * @param openPositionHandling 对未未平仓头寸的要求处理
     * @return 与权益曲线模式相协调的有效处理
     */
    private OpenPositionHandling getEffectiveOpenPositionHandling(OpenPositionHandling openPositionHandling) {
        return getEquityCurveMode() == EquityCurveMode.REALIZED ? OpenPositionHandling.IGNORE : openPositionHandling;
    }

    /**
     * 确定要考虑的有效最终索引。
     *
     * @param position   持仓
     * @param finalIndex 计算未平仓头寸现金流时采用的截止索引
     * @param maxIndex   最大有效索引
     * @since 0.22.2
     */
    default int determineEndIndex(Position position, int finalIndex, int maxIndex) {
        int idx = finalIndex;
        // 在平仓后，无需进一步累积。
        if (position.getExit() != null) {
            idx = Math.min(position.getExit().getIndex(), finalIndex);
        }
        // 最多累积到资产数据的最大索引
        if (idx > maxIndex) {
            idx = maxIndex;
        }
        return idx;
    }

    /**
     * 调整（中间）价格以包含交易成本。
     *
     * @param rawPrice    毛资产价格。
     * @param holdingCost 每期的持仓成本份额
     * @param isLongTrade 如果开仓交易类型为买入，则返回 true
     * @since 0.22.2
     */
    default Num addCost(Num rawPrice, Num holdingCost, boolean isLongTrade) {
        if (isLongTrade) {
            return rawPrice.minus(holdingCost);
        } else {
            return rawPrice.plus(holdingCost);
        }
    }

    /**
     * 计算给定持仓每个周期的平均持仓成本。
     *
     * @param position   持仓
     * @param endIndex   计算未平仓头寸现金流时采用的截止索引
     * @param numFactory {@link Num} 工厂
     * @return 每个周期的平均持仓成本，如果没有经过任何周期，则为零
     * @since 0.22.2
     */
    default Num averageHoldingCostPerPeriod(Position position, int endIndex, NumFactory numFactory) {
        int periods = Math.max(0, endIndex - position.getEntry().getIndex());
        if (periods == 0) {
            return numFactory.zero();
        }
        Num holdingCost = AnalysisPositionSupport.holdingCostThrough(position, endIndex);
        return holdingCost.dividedBy(numFactory.numOf(periods));
    }

    /**
     * 为给定结束索引处的持仓确定平仓价。
     *
     * @param position 持仓
     * @param endIndex 计算未平仓头寸价值时采用的截止索引
     * @param series   K 线序列
     * @return 如果结束索引中存在平仓价，则以该价格为平仓价；否则以 K 线结束
     * @since 0.22.2
     */
    default Num resolveExitPrice(Position position, int endIndex, BarSeries series) {
        Trade exit = position.getExit();
        if (exit != null && exit.getIndex() <= endIndex) {
            return exit.getNetPrice();
        }
        return series.getBar(endIndex).getClosePrice();
    }

    /**
     * 使用提供的填充值，将列表填充到指定结束索引位置为止。
     *
     * @param values   列表填充
     * @param endIndex 最后一个必需的索引
     * @param padValue 填充时要添加的值
     * @since 0.22.2
     */
    default void padToEndIndex(List<Num> values, int endIndex, Num padValue) {
        if (endIndex >= values.size()) {
            padToSize(values, endIndex + 1, padValue);
        }
    }

    /**
     * 使用提供的填充值将列表填充到所需大小。
     *
     * @param values       列表填充
     * @param requiredSize 所需的列表大小
     * @param padValue     填充时要添加的值
     * @since 0.22.2
     */
    default void padToSize(List<Num> values, int requiredSize, Num padValue) {
        if (requiredSize > values.size()) {
            values.addAll(Collections.nCopies(requiredSize - values.size(), padValue));
        }
    }

}
