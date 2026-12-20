/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting;

import java.util.Objects;

import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.PriceChannel;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 为图表叠加层处理通道边界值，在 {@link PriceChannel} 可用时，提取选定的线条。
 *
 * <p>
 * 当包裹指标输出 {@link Num} 值时，该指标会原封不动地传递这些值。当包裹指标输出 {@link PriceChannel}
 * 值时，它会提取已配置的边界（上限、下限或中位数）。
 * </p>
 *
 * @since 0.22.0
 */
public final class ChannelBoundaryIndicator extends CachedIndicator<Num> {

    private final PriceChannel.Boundary boundary;
    private final Indicator<?> indicator;
    private final String label;

    /**
     * 构建通道边界指标。
     *
     * @param indicator 提供边界值或通道的指标
     * @param boundary  用于提取或标记的边界
     * @throws IllegalArgumentException 如果指标没有附加到 K 线序列上
     * @throws NullPointerException     如果指标或边界为空
     */
    public ChannelBoundaryIndicator(Indicator<?> indicator, PriceChannel.Boundary boundary) {
        this(indicator, boundary, null);
    }

    /**
     * 构建一个带有自定义标签的通道边界指标。
     *
     * @param indicator 提供边界值或通道的指标
     * @param boundary  用于提取或标记的边界
     * @param label     在图例中标示的标签（如果为空则使用默认标签）
     * @throws IllegalArgumentException 如果指标没有附加到 K 线序列上
     * @throws NullPointerException     如果指标或边界为空
     */
    public ChannelBoundaryIndicator(Indicator<?> indicator, PriceChannel.Boundary boundary, String label) {
        super(requireSeries(indicator));
        this.indicator = indicator;
        this.boundary = Objects.requireNonNull(boundary, "Boundary cannot be null");
        this.label = resolveLabel(label, indicator, boundary);
    }

    /**
     * 返回该指标配置的边界角色。
     *
     * @return 通道边界角色
     */
    public PriceChannel.Boundary boundary() {
        return boundary;
    }

    @Override
    protected Num calculate(int index) {
        Object value = indicator.getValue(index);
        if (value == null) {
            return NaN.NaN;
        }
        if (value instanceof Num num) {
            return num;
        }
        if (value instanceof PriceChannel channel) {
            return switch (boundary) {
            case UPPER -> channel.upper();
            case LOWER -> channel.lower();
            case MEDIAN -> channel.median();
            };
        }
        throw new IllegalStateException("ChannelBoundaryIndicator expects Num or PriceChannel values, but received "
                + value.getClass().getName());
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars();
    }

    @Override
    public String toString() {
        return label;
    }

    private static BarSeries requireSeries(Indicator<?> indicator) {
        Objects.requireNonNull(indicator, "Indicator cannot be null");
        BarSeries series = indicator.getBarSeries();
        if (series == null) {
            throw new IllegalArgumentException("Indicator " + indicator + " is not attached to a BarSeries");
        }
        return series;
    }

    private static String resolveLabel(String label, Indicator<?> indicator, PriceChannel.Boundary boundary) {
        if (label != null && !label.isBlank()) {
            return label;
        }
        String baseLabel = indicator.toString();
        String boundaryLabel = boundary.label();
        if (baseLabel == null || baseLabel.isBlank()) {
            return boundaryLabel;
        }
        return baseLabel + " (" + boundaryLabel + ")";
    }
}
