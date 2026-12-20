/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis.elliottwave.support;

import java.io.InputStream;
import java.util.Objects;

import org.apache.logging.log4j.Logger;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.BarSeries;

import ta4jexamples.datasources.JsonFileBarSeriesDataSource;

/**
 * 用于从类路径 JSON 资源中加载骨化的艾略特波浪态演示系列的工具。
 *
 * @since 0.22.4
 */
public final class OssifiedElliottWaveSeriesLoader {

    /**
     * 实用类。
     */
    private OssifiedElliottWaveSeriesLoader() {
    }

    /**
     * 将一个固定的类路径数据集加载到具有调用方提供的显示名称的分离 {@link BarSeries} 中。
     *
     * @param resourceOwner 用于解析类路径资源的类
     * @param resource      classpath 资源路径
     * @param seriesName    分配给返回系列的名称
     * @param logger        用于诊断的日志器
     * @return 加载失败时，或称为 {@code null} 系列
     */
    public static BarSeries loadSeries(final Class<?> resourceOwner, final String resource, final String seriesName,
            final Logger logger) {
        Objects.requireNonNull(resourceOwner, "resourceOwner");
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(seriesName, "seriesName");
        Objects.requireNonNull(logger, "logger");

        String normalizedResource = resource.startsWith("/") ? resource : "/" + resource;
        try (InputStream stream = resourceOwner.getResourceAsStream(normalizedResource)) {
            if (stream == null) {
                logger.error("Missing resource: {}", resource);
                return null;
            }
            BarSeries loaded = JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries(stream);
            if (loaded == null) {
                logger.error("Failed to load resource: {}", resource);
                return null;
            }

            BarSeries series = new BaseBarSeriesBuilder().withName(seriesName).build();
            for (int i = 0; i < loaded.getBarCount(); i++) {
                series.addBar(loaded.getBar(i));
            }
            return series;
        } catch (Exception ex) {
            logger.error("Failed to load dataset from {}: {}", resource, ex.getMessage(), ex);
            return null;
        }
    }
}
