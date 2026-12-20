/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.display;

import org.apache.logging.log4j.LogManager;
import org.jfree.chart.JFreeChart;

import java.awt.Dimension;

/**
 * 显示适用于 {@link JFreeChart} 实例的策略。
 *
 * <p>
 * 实现部分负责向用户展示图表。默认实现是 {@link SwingChartDisplayer}，它使用 Swing
 * {@code ApplicationFrame} 来渲染图表。
 * </p>
 *
 * @since 0.19
 */
public interface ChartDisplayer {

    /**
     * 将提供的图表呈现给用户
     *
     * @param chart 用于显示的图表
     * @since 0.19
     */
    void display(JFreeChart chart);

    /**
     * 以自定义窗口标题将提供的图表呈现给用户。
     *
     * @param chart       用于显示的图表
     * @param windowTitle 窗口/框架的标题
     * @since 0.19
     */
    void display(JFreeChart chart, String windowTitle);

    /**
     * 以自定义的窗口标题和明确的优选显示尺寸，向用户展示提供的图表。
     *
     * <p>
     * 实现可能忽略首选大小，当他们无法遵守时。默认行为会记录该提示被忽略，然后将其委托给现有的标题感知重载，因此当前的实现仍然保持与源代码兼容。
     * </p>
     *
     * @param chart         用于显示的图表
     * @param windowTitle   窗口/框架的标题
     * @param preferredSize 首选显示尺寸
     * @since 0.22.7
     */
    default void display(JFreeChart chart, String windowTitle, Dimension preferredSize) {
        if (preferredSize != null) {
            LogManager.getLogger(ChartDisplayer.class)
                    .debug("Chart displayer {} ignored preferredSize {} because it does not override the size-aware display overload.",
                            getClass().getName(), preferredSize);
        }
        if (windowTitle != null && !windowTitle.trim().isEmpty()) {
            display(chart, windowTitle);
        } else {
            display(chart);
        }
    }
}
