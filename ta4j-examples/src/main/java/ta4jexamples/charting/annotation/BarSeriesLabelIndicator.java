/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.annotation;

import static org.ta4j.core.num.NaN.NaN;

import java.awt.Color;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 该指标叠加层会显示稀疏的 K 线标签和索引标签，用于图表注释。
 *
 * <p>
 * 主要的 {@link #getValue(int)} 输出在标记的索引处返回标签Y 值（通常是价格），而在其他位置则使用
 * {@code NaN}。图表渲染器还可以使用 {@link #labels()} 在标记的索引处添加文本注释。
 */
public class BarSeriesLabelIndicator extends CachedIndicator<Num> {

    public enum LabelPlacement {
        ABOVE, BELOW, CENTER
    }

    public record BarLabel(int barIndex, Num yValue, String text, LabelPlacement placement, Color color,
            double fontScale) {

        public BarLabel(int barIndex, Num yValue, String text, LabelPlacement placement) {
            this(barIndex, yValue, text, placement, null, 1.0);
        }

        public BarLabel(int barIndex, Num yValue, String text, LabelPlacement placement, Color color) {
            this(barIndex, yValue, text, placement, color, 1.0);
        }

        public BarLabel {
            if (barIndex < 0) {
                throw new IllegalArgumentException("barIndex must be non-negative");
            }
            Objects.requireNonNull(yValue, "yValue");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(placement, "placement");
            if (!Double.isFinite(fontScale) || fontScale <= 0.0) {
                throw new IllegalArgumentException("fontScale must be positive and finite");
            }
        }
    }

    private final Map<Integer, BarLabel> labelsByIndex;
    private final List<BarLabel> labels;

    public BarSeriesLabelIndicator(final BarSeries series, final List<BarLabel> labels) {
        super(Objects.requireNonNull(series, "series"));
        Objects.requireNonNull(labels, "labels");
        this.labels = labels.stream()
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingInt(BarLabel::barIndex))
                .collect(Collectors.toUnmodifiableList());
        this.labelsByIndex = this.labels.stream()
                .collect(Collectors.toUnmodifiableMap(BarLabel::barIndex, label -> label, (left, right) -> {
                    // 保留最后一个（右侧）的数值，用于重复的指数计算。
                    return right;
                }));
    }

    @Override
    protected Num calculate(final int index) {
        final BarLabel label = labelsByIndex.get(index);
        return label != null ? label.yValue() : NaN;
    }

    @Override
    public int getCountOfUnstableBars() {
        return 0;
    }

    /**
     * @return 有序且不可更改的标签列表
     */
    public List<BarLabel> labels() {
        return List.copyOf(this.labels);
    }
}
