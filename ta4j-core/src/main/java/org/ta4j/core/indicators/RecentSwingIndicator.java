/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

import java.util.List;

/**
 * 用于识别最近确认的最大波段拐点（即最高点或最低点）的指标界面。
 * <p>
 * 波段拐点是指一个价格点，其价格高于或低于周围的价格点。不同的实现方式可能会使用不同的算法来识别波段拐点（例如，基于分形的窗口检测、ZigZag
 * 模式检测、有界突出度、斜率变化或检测器共识）。
 * <p>
 * 实现方式应在类名中明确说明它们是通过检测波段高点还是波段低点来进行判断的（例如，{@code RecentFractalSwingHighIndicator}、{@code RecentFractalSwingLowIndicator}）。对于成对的工厂，应使用
 * {@link RecentSwingIndicators} 作为通用默认配置。
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/s/swinghigh.asp">Investopedia: Swing
 *      High</a>
 * @see <a href=
 *      "https://www.investopedia.com/terms/s/swinglow.asp">Investopedia: Swing
 *      Low</a>
 * @see RecentSwingIndicators
 * @since 0.20
 */
public interface RecentSwingIndicator extends Indicator<Num> {

    /**
     * 返回最新的已确认 Swing 点的索引，该点可以通过截至 {@code index} 的数据进行评估。
     *
     * @param index 当前评估指数
     * @return 如果尚未确认，则取最近一次波段拐点的索引或 {@code -1}
     */
    int getLatestSwingIndex(int index);

    /**
     * 返回最新 Swing 点被确认时的索引。
     *
     * <p>
     * 对于需要将候选对象定位在 K 线右侧的方法，确认指数可能会晚于波段拐点本身。无法显示确认时间的实现方式会返回 {@code -1}。
     *
     * @param index 当前评估指数
     * @return 针对最新可用的波动，或 {@code -1} 的确认指数
     * @since 0.23.1
     */
    default int getLatestSwingConfirmationIndex(int index) {
        return -1;
    }

    /**
     * 返回可从中 {@code index} 为止的数据中发现的已确认的交易点索引。返回列表中仅包含位于或早于给定索引的交易点。
     *
     * @param index 要评估的最大指数（包括该指数）
     * @return 按时间顺序排列的不可变波段拐点索引列表，所有这些索引的值都小于或等于 {@code index}。
     * @since 0.20
     */
    List<Integer> getSwingPointIndexesUpTo(int index);

    /**
     * 返回在可获得的 {@code index} 数据范围内发现的、且不在 {@code fromIndex} 之前的已确认的交易点索引。
     *
     * <p>
     * 等于 {@link #getSwingPointIndexesUpTo(int)}，但不包含 {@code fromIndex}
     * 之前的波动。只需要最近一个窗口数据的调用者会偏好这种方法：这样的实现可以返回该窗口数据，而无需复制之前的每一个波动。默认实现会过滤掉
     * {@link #getSwingPointIndexesUpTo(int)}。
     *
     * @param fromIndex 最小振幅指数（包含）
     * @param index     要评估的最大指数（包括该指数）
     * @return 按时间顺序排列的不可更改的 Swing 点索引列表，所有这些索引都位于 {@code fromIndex} 和 {@code index}
     *         之间；当 {@code fromIndex} 大于 {@code index} 时，该列表为空
     * @since 0.31.2
     */
    default List<Integer> getSwingPointIndexesBetween(int fromIndex, int index) {
        final List<Integer> swingPointIndexes = getSwingPointIndexesUpTo(index);
        int first = 0;
        while (first < swingPointIndexes.size() && swingPointIndexes.get(first) < fromIndex) {
            first++;
        }
        return List.copyOf(swingPointIndexes.subList(first, swingPointIndexes.size()));
    }

    /**
     * 返回当前 K 线序列数据可发现的所有已确认的波段拐点索引。
     *
     * @return 按时间顺序记录的 Swing 点索引列表。
     * @since 0.20
     */
    default List<Integer> getSwingPointIndexes() {
        if (getBarSeries() == null) {
            return List.of();
        }
        return getSwingPointIndexesUpTo(getBarSeries().getEndIndex());
    }

    /**
     * 返回此波段指标用于获取波段拐点索引处价格值的基础价格指标。
     *
     * @return 提供在 Swing 点指数处的值的价格指标。
     */
    Indicator<Num> getPriceIndicator();
}
