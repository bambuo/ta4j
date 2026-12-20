/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.storage;

import org.jfree.chart.JFreeChart;
import org.ta4j.core.BarSeries;

import java.nio.file.Path;
import java.util.Optional;

/**
 * 用于持久化图表的策略。
 *
 * <p>
 * 实现方需负责将图表图像保存到存储系统中。 默认实现 {@link FileSystemChartStorage} 将图表保存为 JPEG
 * 文件，存储于文件系统中。
 * </p>
 *
 * @since 0.19
 */
public interface ChartStorage {

    /**
     * 如果操作成功，将保留提供的图表，并返回目标路径。
     *
     * @param chart      需要保存的图表
     * @param series     原始 K 线序列
     * @param chartTitle 描述性图表标题
     * @param width      目标图像宽度
     * @param height     目标图像高度
     * @return 持久化图像的可选路径
     * @since 0.19
     */
    Optional<Path> save(JFreeChart chart, BarSeries series, String chartTitle, int width, int height);

    /**
     * 创建一种不执行持久化的存储策略。
     *
     * @return 无操作的存储策略
     * @since 0.19
     */
    static ChartStorage noOp() {
        return (chart, series, chartTitle, width, height) -> Optional.empty();
    }
}
