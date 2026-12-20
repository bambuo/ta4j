/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.replay;

import java.awt.Color;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

import ta4jexamples.charting.annotation.BarSeriesLabelIndicator;
import ta4jexamples.charting.annotation.BarSeriesLabelIndicator.BarLabel;
import ta4jexamples.charting.annotation.BarSeriesLabelIndicator.LabelPlacement;
import ta4jexamples.charting.replay.ReplayArtifact.PriceBar;
import ta4jexamples.charting.replay.ReplayFrame.Candidate;
import ta4jexamples.charting.replay.ReplayFrame.Pivot;
import ta4jexamples.charting.replay.ReplayFrame.Point;

/**
 * 可绘制的 {@link ReplayFrame} 图表：一根 K 线序列，在光标位置及每个绘制元素上方增加一个注释层。
 *
 * <p>
 * 该系列仅包含 {@code windowStart..cursor} 的 K 线，因此没有层可以引用后续的 K 线。层标签的索引是相对于窗口的；添加
 * {@link #windowStart()} 可以得到源 K 线的索引。
 *
 * @param title       图表标题
 * @param series      可见的 K 线，窗口索引 0 为源 K 线 {@code windowStart}
 * @param windowStart 窗口 K 线的第 0 个来源索引
 * @param layers      按绘制顺序叠加的图层
 * @param axisLow     可见价格轴的下限
 * @param axisHigh    可见价格轴的上限
 */
record ReplayChartModel(String title, BarSeries series, int windowStart, List<Layer> layers, double axisLow,
        double axisHigh) {

    private static final Color[] PALETTE = { new Color(0xFF9800), new Color(0x4CAF50), new Color(0xE91E63),
            new Color(0x03A9F4), new Color(0x9C27B0), new Color(0xCDDC39), new Color(0x795548), new Color(0x00BCD4) };
    private static final Color PIVOT_COLOR = new Color(0xB0BEC5);
    private static final Color CONFIRMATION_COLOR = new Color(0xFFEB3B);

    /**
     * 一个叠加层。
     *
     * @param name      图例文本
     * @param color     线条和标签颜色
     * @param width     线宽
     * @param line      以连接的多段线形式在标记过的 K 线上绘制的指标，或者仅用标记层的 {@code null}
     * @param indicator 带有值和标签的指标
     * @param candidate 候选项顺序编号（{@code -1}，用于非候选项层次）
     */
    record Layer(String name, Color color, float width, Indicator<Num> line, BarSeriesLabelIndicator indicator,
            int candidate) {

        /**
         * @return 带有相对于窗口的索引的标签
         */
        List<BarLabel> labels() {
            return indicator.labels();
        }
    }

    /**
     * 只有标注的 K 线上存在数值；连接非 NaN 的数值会绘制出穿过记录点的多段线，除此之外没有其他内容。
     */
    private static final class PointLine extends CachedIndicator<Num> {

        private final java.util.Map<Integer, Num> values = new java.util.HashMap<>();

        PointLine(final BarSeries series, final List<BarLabel> labels) {
            super(series);
            labels.forEach(label -> values.put(label.barIndex(), label.yValue()));
        }

        @Override
        protected Num calculate(final int index) {
            final Num value = values.get(index);
            return value == null ? NaN.NaN : value;
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    ReplayChartModel {
        layers = List.copyOf(layers);
    }

    /**
     * 根据数据帧和数据集中的 K 线构建模型。
     *
     * @param frame 框架
     * @param bars  所有保留的 K 线；仅读取 {@code windowStart..cursor}
     * @return 模型
     */
    static ReplayChartModel of(final ReplayFrame frame, final List<PriceBar> bars) {
        final BarSeries series = ReplayArtifact.series(bars, frame.comparisonKey(), frame.windowStart(),
                frame.cursor());
        final int offset = frame.windowStart();
        final List<Layer> layers = new ArrayList<>();
        final List<BarLabel> pivotLabels = new ArrayList<>();
        final List<BarLabel> confirmationLabels = new ArrayList<>();
        for (final Pivot pivot : frame.pivots()) {
            if (pivot.inWindow()) {
                pivotLabels.add(new BarLabel(pivot.index() - offset, num(series, pivot.price()),
                        ("HIGH".equals(pivot.type()) ? "H" : "L") + pivot.index(),
                        "HIGH".equals(pivot.type()) ? LabelPlacement.ABOVE : LabelPlacement.BELOW, PIVOT_COLOR));
            }
            if (pivot.confirmationIndex() >= offset) {
                final PriceBar confirmationBar = bars.get(pivot.confirmationIndex());
                confirmationLabels.add(new BarLabel(pivot.confirmationIndex() - offset,
                        num(series, confirmationBar.close()), "c" + pivot.index(), LabelPlacement.CENTER,
                        pivot.newlyConfirmed() ? Color.WHITE : CONFIRMATION_COLOR));
            }
        }
        layers.add(new Layer("Confirmed pivots", PIVOT_COLOR, 1.0f, new PointLine(series, pivotLabels),
                new BarSeriesLabelIndicator(series, pivotLabels), -1));
        layers.add(new Layer("Confirmation bars (cN = pivot N confirmed)", CONFIRMATION_COLOR, 0.5f, null,
                new BarSeriesLabelIndicator(series, confirmationLabels), -1));
        for (final Candidate candidate : frame.candidates()) {
            if (!candidate.overlayed()) {
                continue;
            }
            final List<BarLabel> labels = new ArrayList<>();
            final Color color = PALETTE[candidate.ordinal() % PALETTE.length];
            for (final Point point : candidate.placement()) {
                if (point.inWindow()) {
                    labels.add(new BarLabel(point.index() - offset, num(series, point.price()),
                            "#" + (candidate.ordinal() + 1) + (candidate.selected() ? "*" : ""),
                            "HIGH".equals(point.type()) ? LabelPlacement.ABOVE : LabelPlacement.BELOW, color));
                }
            }
            layers.add(new Layer(
                    "#" + (candidate.ordinal() + 1) + " " + shortKey(candidate.candidateKey()) + " "
                            + candidate.direction(),
                    color, candidate.selected() ? 3.0f : 1.6f, new PointLine(series, labels),
                    new BarSeriesLabelIndicator(series, labels), candidate.ordinal()));
        }
        final BarLabel asOf = new BarLabel(frame.cursor() - offset, series.getLastBar().getHighPrice(),
                "as-of " + frame.cursor(), LabelPlacement.ABOVE, Color.WHITE);
        layers.add(new Layer("As-of bar", Color.WHITE, 0.5f, null, new BarSeriesLabelIndicator(series, List.of(asOf)),
                -1));
        final double low = new BigDecimal(frame.axis().low()).doubleValue();
        final double high = new BigDecimal(frame.axis().high()).doubleValue();
        final double margin = Math.max((high - low) * 0.04, Math.ulp(high) * 8);
        return new ReplayChartModel(title(frame), series, offset, layers, low - margin, high + margin);
    }

    private static String title(final ReplayFrame frame) {
        return frame.comparisonKey() + " | bar " + frame.cursor() + " " + frame.asOfTime() + " | " + frame.status()
                + (frame.direction().isEmpty() ? "" : " " + frame.direction()) + " | " + frame.candidates().size()
                + " candidate(s)" + (frame.truncated() > 0 ? ", " + frame.truncated() + " not drawn" : "");
    }

    private static String shortKey(final String key) {
        return key.length() > 8 ? key.substring(0, 8) : key;
    }

    private static Num num(final BarSeries series, final String value) {
        return series.numFactory().numOf(value);
    }
}
