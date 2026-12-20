/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.display;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jfree.data.time.TimeSeries;
import org.jfree.data.time.TimeSeriesCollection;
import org.jfree.data.xy.DefaultOHLCDataset;
import org.jfree.data.xy.XYDataset;
import org.jfree.data.xy.XYSeries;
import org.jfree.data.xy.XYSeriesCollection;

import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * 从图表数据集中提取格式化文本数据，以便在鼠标悬停时显示在工具提示中。
 * <p>
 * 这个类处理不同的数据集类型（OHLC、TimeSeries、XYSeries），并适当地格式化它们以便显示。它的设计使得可以独立于图表显示基础设施进行测试。
 *
 * @since 0.19
 */
public final class ChartDataExtractor {

    private static final Logger LOG = LogManager.getLogger(ChartDataExtractor.class);

    private static final String DATE_FORMAT = "yyyy-MM-dd HH:mm:ss";

    /**
     * 从图表数据集中提取格式化文本表示的数据，位于指定的序列和项目索引位置。
     *
     * @param dataset     要提取数据的数据集
     * @param seriesIndex 数据集内序列的索引
     * @param itemIndex   系列中项目的索引
     * @return 格式化文本字符串，如果提取失败或数据不可用时则输出空值
     */
    public String extractDataText(XYDataset dataset, int seriesIndex, int itemIndex) {
        if (dataset instanceof DefaultOHLCDataset ohlcDataset) {
            return extractOHLCData(ohlcDataset, seriesIndex, itemIndex);
        } else if (dataset instanceof TimeSeriesCollection timeSeriesCollection) {
            return extractTimeSeriesData(timeSeriesCollection, seriesIndex, itemIndex);
        } else if (dataset instanceof XYSeriesCollection xyCollection) {
            return extractXYSeriesData(xyCollection, seriesIndex, itemIndex);
        }
        return null;
    }

    private String extractOHLCData(DefaultOHLCDataset dataset, int seriesIndex, int itemIndex) {
        try {
            double xValue = dataset.getXValue(seriesIndex, itemIndex);
            double open = dataset.getOpenValue(seriesIndex, itemIndex);
            double high = dataset.getHighValue(seriesIndex, itemIndex);
            double low = dataset.getLowValue(seriesIndex, itemIndex);
            double close = dataset.getCloseValue(seriesIndex, itemIndex);
            double volume = dataset.getVolumeValue(seriesIndex, itemIndex);

            DecimalFormat priceFormat = new DecimalFormat("#,##0.00###");
            SimpleDateFormat dateFormat = new SimpleDateFormat(DATE_FORMAT);
            return String.format("Date: %s | O: %s | H: %s | L: %s | C: %s | V: %s",
                    dateFormat.format(new Date((long) xValue)), priceFormat.format(open), priceFormat.format(high),
                    priceFormat.format(low), priceFormat.format(close), priceFormat.format(volume));
        } catch (Exception ex) {
            LOG.debug("Error extracting OHLC data", ex);
            return null;
        }
    }

    private String extractTimeSeriesData(TimeSeriesCollection dataset, int seriesIndex, int itemIndex) {
        try {
            TimeSeries timeSeries = dataset.getSeries(seriesIndex);
            if (timeSeries != null && itemIndex < timeSeries.getItemCount()) {
                org.jfree.data.time.TimeSeriesDataItem dataItem = timeSeries.getDataItem(itemIndex);
                String seriesName = timeSeries.getKey().toString();
                String dateStr = dataItem.getPeriod().toString();
                double value = dataItem.getValue().doubleValue();
                DecimalFormat valueFormat = new DecimalFormat("#,##0.00###");
                return String.format("%s: %s | Value: %s", seriesName, dateStr, valueFormat.format(value));
            }
        } catch (Exception ex) {
            LOG.debug("Error extracting TimeSeries data", ex);
        }
        return null;
    }

    private String extractXYSeriesData(XYSeriesCollection dataset, int seriesIndex, int itemIndex) {
        try {
            XYSeries series = dataset.getSeries(seriesIndex);
            if (series != null && itemIndex < series.getItemCount()) {
                double x = series.getX(itemIndex).doubleValue();
                double y = series.getY(itemIndex).doubleValue();
                SimpleDateFormat dateFormat = new SimpleDateFormat(DATE_FORMAT);
                DecimalFormat valueFormat = new DecimalFormat("#,##0.00###");
                return String.format("Date: %s | Value: %s", dateFormat.format(new Date((long) x)),
                        valueFormat.format(y));
            }
        } catch (Exception ex) {
            LOG.debug("Error extracting indicator data", ex);
        }
        return null;
    }
}
