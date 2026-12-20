/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.storage;

import org.jfree.chart.ChartUtils;
import org.jfree.chart.JFreeChart;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;

import ta4jexamples.charting.ChartImageSize;

import java.nio.file.Files;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.Objects;

/**
 * 将图表以 JPEG 图像的形式保存到文件系统中
 *
 * <p>
 * 此存储实现将图表直接保存到可配置的根目录中。当提供图表标题（非空且不为空）时，该标题将用作文件名（经过清理并添加 .jpg
 * 扩展名）。否则，文件名将使用以下格式自动生成：
 * {@code <sanitized bar series name>_<start date>_to_<end date>_<current datetime>.jpg}.
 * K 线序列的起始和结束日期以纯日期形式呈现（不包括时间部分）。文件名经过清理处理，以确保与文件系统的兼容性。
 * </p>
 *
 * @since 0.19
 */
public final class FileSystemChartStorage implements ChartStorage {

    private static final Logger LOG = LogManager.getLogger(FileSystemChartStorage.class);

    private final Path rootDirectory;

    public FileSystemChartStorage(Path rootDirectory) {
        Objects.requireNonNull(rootDirectory, "Root directory must be provided");
        this.rootDirectory = rootDirectory;
    }

    @Override
    public Optional<Path> save(JFreeChart chart, BarSeries series, String chartTitle, int width, int height) {
        Objects.requireNonNull(chart, "Chart cannot be null");
        Objects.requireNonNull(series, "Series cannot be null");
        ChartImageSize.validate(width, height);

        Path targetPath = (chartTitle != null && !chartTitle.trim().isEmpty()) ? buildSavePath(series, chartTitle)
                : buildSavePath(series);
        try {
            Path parent = targetPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            ChartUtils.saveChartAsJPEG(targetPath.toFile(), chart, width, height);
            LOG.debug("Saved chart to {}", targetPath.toAbsolutePath());
            return Optional.of(targetPath.toAbsolutePath());
        } catch (IOException ex) {
            LOG.error("Failed to save chart {} to {}", chartTitle, targetPath, ex);
            return Optional.empty();
        }
    }

    private Path buildSavePath(BarSeries series) {
        String sanitizedSeriesName = sanitizePathComponent(series.getName());

        // 获取开始和结束日期（仅日期，无时间）
        String startDate = "unknown";
        String endDate = "unknown";
        if (!series.isEmpty()) {
            startDate = formatDateOnly(series.getFirstBar().getEndTime());
            endDate = formatDateOnly(series.getLastBar().getEndTime());
        }

        // 获取文件名的当前日期时间
        String currentDateTime = ZonedDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));

        // 构建文件名：<sanitized bar series name>_<start date>_到<end date>_<current
        // datetime>.jpg
        String filename = String.format("%s_%s_to_%s_%s.jpg", sanitizedSeriesName, startDate, endDate, currentDateTime);

        return rootDirectory.resolve(filename);
    }

    private Path buildSavePath(BarSeries series, String filename) {
        String sanitizedFilename = sanitizePathComponent(filename);
        return rootDirectory.resolve(sanitizedFilename + ".jpg");
    }

    private String formatDateOnly(Instant instant) {
        LocalDate date = instant.atZone(ZoneOffset.UTC).toLocalDate();
        return date.format(DateTimeFormatter.ISO_LOCAL_DATE);
    }

    private String sanitizePathComponent(String component) {
        if (component == null || component.trim().isEmpty()) {
            return "unknown";
        }

        return component.replace(":", "-")
                .replace("/", "_")
                .replace("\\", "_")
                .replace("?", "_")
                .replace("*", "_")
                .replace("<", "(")
                .replace(">", ")")
                .replace("|", "_")
                .replace("\"", "")
                .trim()
                .replaceAll("^\\.+|\\.+$", "")
                .replaceAll("\\s+", "_");
    }
}
