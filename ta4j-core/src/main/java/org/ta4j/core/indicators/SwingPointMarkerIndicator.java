/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 一种仅在波段拐点索引处返回价格值的指标，其他情况下为 NaN。这使得波段拐点可以在图表上以标记的形式显示出来。
 * <p>
 * 该指标通过遍历 K 线序列，并从提供的波段指标中收集所有已确认的波段拐点索引，来识别波段拐点。在每根 K
 * 线索引处，如果該索引是波段拐点，则返回其价格值；否则返回 NaN。
 * <p>
 * 这对于可视化目的非常有用，您可以在图表上突出显示波段拐点，而无需在它们之间绘制连接线。
 *
 * @see RecentSwingIndicator
 * @see <a href=
 *      "https://www.investopedia.com/terms/s/swinghigh.asp">Investopedia: Swing
 *      High</a>
 * @see <a href=
 *      "https://www.investopedia.com/terms/s/swinglow.asp">Investopedia: Swing
 *      Low</a>
 * @since 0.20
 */
public class SwingPointMarkerIndicator extends CachedIndicator<Num> {

    private final RecentSwingIndicator swingIndicator;
    private final Indicator<Num> priceIndicator;
    private final int unstableBars;

    /**
     * 构建一个 SwingPointMarkerIndicator，基于波段指标。
     * <p>
     * 该指标会动态查询波段指标，以确定每个索引是否为波段拐点，并仅在这些索引处返回价格值。价格指标是从波段指标自动推导出来的，以确保一致性。
     * <p>
     * 该指标会在新 K 线被添加到序列时，自动检测新的波段拐点。
     *
     * @param series         K 线序列（必须与 Swing Indicator 使用的系列匹配）
     * @param swingIndicator 用于识别波段拐点的波段指标（可以是波段高或波段低指标）
     * @throws IllegalArgumentException 如果序列与波动指标的序列不匹配
     * @since 0.20
     */
    public SwingPointMarkerIndicator(BarSeries series, RecentSwingIndicator swingIndicator) {
        this(validatedConfig(series, swingIndicator));
    }

    private SwingPointMarkerIndicator(Config config) {
        super(config.priceIndicator());
        this.swingIndicator = config.swingIndicator();
        this.priceIndicator = config.priceIndicator();
        this.unstableBars = config.unstableBars();
    }

    private static Config validatedConfig(BarSeries series, RecentSwingIndicator swingIndicator) {
        BarSeries validatedSeries = Objects.requireNonNull(series, "Series cannot be null");
        RecentSwingIndicator validatedSwingIndicator = Objects.requireNonNull(swingIndicator,
                "Swing indicator cannot be null");
        Indicator<Num> priceIndicator = Objects.requireNonNull(validatedSwingIndicator.getPriceIndicator(),
                "Swing indicator must provide a price indicator");
        BarSeries swingSeries = validatedSwingIndicator.getBarSeries();
        if (swingSeries == null || !swingSeries.equals(validatedSeries)) {
            throw new IllegalArgumentException("The swing indicator's series must match the provided series");
        }
        return new Config(validatedSwingIndicator, priceIndicator, validatedSwingIndicator.getCountOfUnstableBars());
    }

    @Override
    protected Num calculate(int index) {
        // 检查当前索引是否由索引确认为一个 Swing 点。
        // getLatestSwingIndex（索引）是不够的：它返回的是索引位置或之前的最新波段拐点，而不是判断索引本身是否是一个波段拐点。
        final List<Integer> swingPointIndexes = swingIndicator.getSwingPointIndexesBetween(index, index);
        if (swingPointIndexes.contains(index)) {
            return priceIndicator.getValue(index);
        }
        return NaN;
    }

    @Override
    public int getCountOfUnstableBars() {
        return unstableBars;
    }

    /**
     * 返回由该指标确定的波段拐点索引集合。
     * <p>
     * 该方法动态查询波段指标，以获取截至序列结束的所有当前已确认的波段拐点。
     *
     * @return 包含波段拐点指数的不可修改集合
     * @since 0.20
     */
    public Set<Integer> getSwingPointIndexes() {
        return Set.copyOf(swingIndicator.getSwingPointIndexes());
    }

    /**
     * 返回提供波段拐点索引的 Swing Indicator。
     *
     * @return 基础振幅指标
     * @since 0.20
     */
    public RecentSwingIndicator getSwingIndicator() {
        return swingIndicator;
    }

    /**
     * 返回用于获取波段拐点索引处数值的价格指标。
     *
     * @return 与波段指标相关的价格指标
     * @since 0.20
     */
    public Indicator<Num> getPriceIndicator() {
        return priceIndicator;
    }

    private record Config(RecentSwingIndicator swingIndicator, Indicator<Num> priceIndicator, int unstableBars) {
    }
}
