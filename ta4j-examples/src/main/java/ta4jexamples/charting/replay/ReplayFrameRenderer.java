/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.replay;

import java.io.IOException;
import java.io.OutputStream;

import org.jfree.chart.ChartUtils;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.plot.CombinedDomainXYPlot;
import org.jfree.chart.plot.Plot;
import org.jfree.chart.plot.XYPlot;

import ta4jexamples.charting.builder.ChartBuilder.ChartStage;
import ta4jexamples.charting.replay.ReplayChartModel.Layer;
import ta4jexamples.charting.workflow.ChartWorkflow;

/**
 * 在现有的 {@link ChartWorkflow} 处绘制一个 {@link ReplayChartModel}，使得重放看起来像其他 ta4j
 * 示例图表一样，并使用 JPEG 格式 writer 将导出图像编码，该工作流的图表存储方式就是如此。
 */
final class ReplayFrameRenderer {

    /** 默认的导出宽度以像素为单位。 */
    static final int EXPORT_WIDTH = 1600;
    /** 默认的导出高度，以像素为单位。 */
    static final int EXPORT_HEIGHT = 900;

    private ReplayFrameRenderer() {
    }

    /**
     * 构建图表；价格轴被固定在由可见窗口计算出的边界上，因此相同的时间周期会显示相同的轴。
     *
     * @param workflow 图表工作流
     * @param model    模型
     * @return 图表
     */
    static JFreeChart chart(final ChartWorkflow workflow, final ReplayChartModel model) {
        ChartStage stage = workflow.builder().withTitle(model.title()).withSeries(model.series());
        for (final Layer layer : model.layers()) {
            if (layer.labels().isEmpty()) {
                continue;
            }
            if (layer.line() != null) {
                stage = stage.withIndicatorOverlay(layer.line())
                        .withLineColor(layer.color())
                        .withLineWidth(layer.width())
                        .withConnectAcrossNaN(true)
                        .withOpacity(0.85f)
                        .withLabel(layer.name());
            }
            stage = stage.withIndicatorOverlay(layer.indicator())
                    .withLineColor(layer.color())
                    .withLineWidth(layer.width())
                    .withOpacity(1.0f)
                    .withLabel(layer.line() == null ? layer.name() : layer.name() + " points");
        }
        final JFreeChart chart = stage.toChart();
        priceAxis(chart.getPlot()).setRange(model.axisLow(), model.axisHigh());
        return chart;
    }

    private static NumberAxis priceAxis(final Plot plot) {
        final XYPlot xy = plot instanceof CombinedDomainXYPlot combined ? (XYPlot) combined.getSubplots().getFirst()
                : (XYPlot) plot;
        return (NumberAxis) xy.getRangeAxis();
    }

    /**
     * 将图表直接编码为仅开放的导出流。
     *
     * @param chart  图表
     * @param output 目标流
     * @throws IOException 如果图表无法编码
     */
    static void jpeg(final JFreeChart chart, final OutputStream output) throws IOException {
        ChartUtils.writeChartAsJPEG(output, chart, EXPORT_WIDTH, EXPORT_HEIGHT);
    }
}
