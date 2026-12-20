/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import java.time.temporal.ChronoUnit;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 分析指标用于衡量在市场中花费的时间比例，以配置的 {@link ReturnRepresentation} 格式呈现。
 *
 * <p>
 * 该分析指标将持仓期间与整个交易周期所覆盖的时间进行比较，并以百分比形式表示。这有助于用户了解资本利用率和风险敞口。
 *
 * <p>
 * <b>收益率表示方式：</b> 此分析指标默认采用
 * {@link ReturnRepresentation#DECIMAL}（比率通常表示为小数形式），但您可以通过构造方法进行覆盖。计算得出的比率（代表持仓时间的百分比）会被转换为配置的表示格式。
 *
 * <p>
 * <b>使用示例：</b>
 *
 * <pre>{@code
 * // 默认使用 DECIMAL 表示形式
 * var inPosition = new InPositionPercentageCriterion();
 * // 结果：0.5 表示策略有 50% 的时间处于持仓状态
 *
 * // PERCENTAGE 表示形式
 * var inPositionPercentage = new InPositionPercentageCriterion(ReturnRepresentation.PERCENTAGE);
 * // 结果：50.0 表示策略有 50% 的时间处于持仓状态
 *
 * // 乘法表示法
 * var inPositionMultiplicative = new InPositionPercentageCriterion(ReturnRepresentation.MULTIPLICATIVE);
 * // 结果为 1.5，表示策略有 50% 的时间处于持仓状态（1 + 0.5 = 1.5）
 * }</pre>
 *
 * <p>
 * <b>比例格式示例：</b> 0.5 的比例（50%的时间处于持仓状态）可以表示为：
 * <ul>
 * <li><b>DECIMAL</b>: 0.5（50%的时间）
 * <li><b>PERCENTAGE</b>: 50.0 (50%的时间)
 * <li><b>MULTIPLICATIVE</b>: 1.5 (1 + 0.5 = 1.5)
 * </ul>
 *
 * @see ReturnRepresentation
 * @see ReturnRepresentationPolicy
 * @since 0.19
 */
public class InPositionPercentageCriterion extends AbstractAnalysisCriterion {

    private final ReturnRepresentation returnRepresentation;

    /**
     * 默认使用 {@link ReturnRepresentation#DECIMAL} 作为构造方法（百分比通常表示为小数形式）。
     * <p>
     * 比率输出将以十进制格式呈现（例如，0.5 表示处于持仓状态的时间占 50%）。使用其他构造方法可以指定不同的表示形式。
     */
    public InPositionPercentageCriterion() {
        this(ReturnRepresentation.DECIMAL);
    }

    /**
     * 使用指定的收益率表示方式构造实例。
     * <p>
     * 使用此构造方法来指定比率输出的格式。该比率表示策略处于持仓状态的时间百分比。有关比率以不同格式表示的示例，请参阅类的 javadoc 文档。
     *
     * @param returnRepresentation 用于输出比率的收益率表示方式（例如，{@link ReturnRepresentation#DECIMAL}、{@link ReturnRepresentation#PERCENTAGE}、{@link ReturnRepresentation#MULTIPLICATIVE}）
     */
    public InPositionPercentageCriterion(ReturnRepresentation returnRepresentation) {
        this.returnRepresentation = returnRepresentation;
    }

    /**
     * 计算单笔持仓的持有时长占整个序列时长的比例。
     *
     * @param series   提供交易期间的 K 线序列
     * @param position 需要评估的持仓
     * @return 该标准所涵盖的系列持续时间的百分比
     */
    @Override
    public Num calculate(BarSeries series, Position position) {
        var numFactory = series.numFactory();
        if (series.isEmpty()) {
            return numFactory.zero();
        }
        int beginIndex = series.getBeginIndex();
        int endIndex = series.getEndIndex();
        var totalDuration = durationBetween(series, beginIndex, endIndex);
        if (totalDuration == 0) {
            return numFactory.zero();
        }
        var positionDuration = positionDuration(series, position, beginIndex, endIndex);
        // 计算作为收益率比率的比率（以 0 为基础）
        var ratio = numFactory.numOf(positionDuration).dividedBy(numFactory.numOf(totalDuration));
        // 将比例转换为配置的表示形式。
        return returnRepresentation.toRepresentationFromRateOfReturn(ratio);
    }

    /**
     * 计算该策略在交易记录中所有未平仓头寸中保持持仓的时间长度，相对于记录的逻辑窗口：记录的具体开始和结束时间被限制在序列范围内。在窗口结束之后平仓的持仓仍然处于开放状态，不计入计算范围内；而窗口开始之前的时间则不被计算在内。
     *
     * @param series        提供交易期间的 K 线序列
     * @param tradingRecord 包含待评估持仓信息的交易记录
     * @return 以配置的收益率表示方式格式显示，记录的位置所覆盖的逻辑窗口的百分比
     */
    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        var numFactory = series.numFactory();
        if (series.isEmpty()) {
            return numFactory.zero();
        }
        int beginIndex = tradingRecord.getStartIndex(series);
        int endIndex = tradingRecord.getEndIndex(series);
        if (endIndex < beginIndex || tradingRecord.getPositionCount() == 0) {
            return numFactory.zero();
        }
        var totalDuration = durationBetween(series, beginIndex, endIndex);
        if (totalDuration == 0) {
            return numFactory.zero();
        }
        var positionDuration = tradingRecord.getPositions()
                .stream()
                .filter(p -> p != null && p.isClosed() && p.getExit().getIndex() <= endIndex)
                .mapToLong(p -> positionDuration(series, p, beginIndex, endIndex))
                .sum();
        // 计算作为收益率比率的比率（以 0 为基础）
        var ratio = numFactory.numOf(positionDuration).dividedBy(numFactory.numOf(totalDuration));
        // 将比例转换为配置的表示形式。
        return returnRepresentation.toRepresentationFromRateOfReturn(ratio);
    }

    @Override
    public java.util.Optional<ReturnRepresentation> getReturnRepresentation() {
        return java.util.Optional.of(returnRepresentation);
    }

    /**
     * 表示第一个百分比是否优于第二个百分比。
     *
     * @param criterionValue1 需要比较的第一个值
     * @param criterionValue2 需要比较的第二个值
     * @return {@code true} 当第一个值较低时（市场中的时间较短）
     */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isLessThan(criterionValue2);
    }

    private static long durationBetween(BarSeries series, int beginIndex, int endIndex) {
        return ChronoUnit.NANOS.between(series.getBar(beginIndex).getBeginTime(), series.getBar(endIndex).getEndTime());
    }

    /**
     * 返回该位置在 {@code [beginIndex, endIndex]} 内所覆盖的时间。 通过 {@code endIndex} 平仓了某个持仓。
     */
    private static long positionDuration(BarSeries series, Position position, int beginIndex, int endIndex) {
        if (position == null || position.isNew() || position.getEntry() == null) {
            return 0L;
        }
        int entryIndex = Math.max(position.getEntry().getIndex(), beginIndex);
        int exitIndex = position.isClosed() ? Math.min(position.getExit().getIndex(), endIndex) : endIndex;
        if (exitIndex < entryIndex) {
            return 0L;
        }
        return durationBetween(series, entryIndex, exitIndex);
    }
}
