/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis.elliottwave.backtest;

import java.time.format.DateTimeFormatter;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.elliott.ElliottDegree;
import org.ta4j.core.indicators.elliott.ElliottSwingCompressor;
import org.ta4j.core.indicators.elliott.ElliottTrendBias;
import org.ta4j.core.indicators.elliott.ElliottTrendBiasIndicator;
import org.ta4j.core.indicators.elliott.ElliottWaveFacade;
import org.ta4j.core.num.Num;

import ta4jexamples.datasources.CsvFileBarSeriesDataSource;
import ta4jexamples.datasources.JsonFileBarSeriesDataSource;

/**
 * 回测和滚动前推测试，利用固定化的数据集进行艾略特波浪趋势偏好预测。
 *
 * <p>
 * 该演示评估了从艾略特波浪理论得出的趋势偏差是否能够正确地预测固定预测时间范围内的价格走势。它会对多个金融工具进行全历史回测以及滚动前推的评估。
 *
 * @since 0.22.2
 */
public class ElliottWaveTrendBacktest {

    private static final Logger LOG = LogManager.getLogger(ElliottWaveTrendBacktest.class);

    private static final double DEFAULT_FIB_TOLERANCE = 0.25;
    private static final int DEFAULT_LOOKAHEAD_BARS = 20;
    private static final double DEFAULT_MIN_STRENGTH = 0.20;
    private static final int DEFAULT_WALK_FORWARD_WINDOW = 180;
    private static final int DEFAULT_WALK_FORWARD_STEP = 60;

    /**
     * 运行趋势偏差回测和滚动前推评估演示。
     *
     * @param args 命令行参数（未使用）
     */
    public static void main(String[] args) {
        List<DatasetSpec> datasets = List.of(
                DatasetSpec.json("Coinbase-ETH-USD-PT1D-20160517_20251028.json", "ETH-USD PT1D (Coinbase)",
                        ElliottDegree.PRIMARY),
                DatasetSpec.csv("AAPL-PT1D-20130102_20131231.csv", "AAPL PT1D (Yahoo)", ElliottDegree.MINOR));

        for (DatasetSpec dataset : datasets) {
            BarSeries series = dataset.loadSeries();
            if (series == null || series.isEmpty()) {
                LOG.warn("Dataset {} could not be loaded or is empty.", dataset.label());
                continue;
            }

            LOG.info("=== Elliott Trend Bias Backtest: {} ===", dataset.label());
            LOG.info("Bars: {} | Range: {}", series.getBarCount(), describeRange(series));

            ElliottWaveFacade facade = buildFacade(series, dataset.degree());
            ElliottTrendBiasIndicator trendBiasIndicator = facade.trendBias();

            TrendAccuracy backtest = evaluateWindow(series, trendBiasIndicator, series.getBeginIndex(),
                    series.getEndIndex(), DEFAULT_LOOKAHEAD_BARS, DEFAULT_MIN_STRENGTH);
            logAccuracy("Backtest", backtest, DEFAULT_LOOKAHEAD_BARS, DEFAULT_MIN_STRENGTH);

            runWalkForward(series, trendBiasIndicator, DEFAULT_LOOKAHEAD_BARS, DEFAULT_MIN_STRENGTH,
                    DEFAULT_WALK_FORWARD_WINDOW, DEFAULT_WALK_FORWARD_STEP);
        }
    }

    /**
     * 构建具有之字形波动和压缩特性的艾略特波浪面。
     *
     * @param series 要分析的 K 线序列
     * @param degree 要使用的艾略特波浪度
     * @return 配置艾略特波浪面板
     */
    private static ElliottWaveFacade buildFacade(BarSeries series, ElliottDegree degree) {
        ElliottSwingCompressor compressor = new ElliottSwingCompressor(series);
        return ElliottWaveFacade.zigZag(series, degree, Optional.of(series.numFactory().numOf(DEFAULT_FIB_TOLERANCE)),
                Optional.of(compressor));
    }

    /**
     * 在连续的 K 线窗口中评估了方向准确性。
     *
     * @param series             正在评估的 K 线序列
     * @param trendBiasIndicator 指标提供的趋势偏差值
     * @param startIndex         需要评估的第一个索引
     * @param endIndex           需要评估的最后一个索引
     * @param lookaheadBars      需要提前查看的 K 线
     * @param minStrength        最小偏差强度，包含以下内容：
     * @return 聚合准确率统计
     */
    private static TrendAccuracy evaluateWindow(BarSeries series, ElliottTrendBiasIndicator trendBiasIndicator,
            int startIndex, int endIndex, int lookaheadBars, double minStrength) {
        int effectiveStart = Math.max(startIndex, series.getBeginIndex());
        int effectiveEnd = Math.min(endIndex, series.getEndIndex());
        int unstableBars = trendBiasIndicator.getCountOfUnstableBars();
        effectiveStart = Math.max(effectiveStart, unstableBars);

        int lastEvaluationIndex = effectiveEnd - Math.max(1, lookaheadBars);
        if (lastEvaluationIndex < effectiveStart) {
            return TrendAccuracy.empty();
        }

        int totalPredictions = 0;
        int correctPredictions = 0;
        int bullishPredictions = 0;
        int bullishCorrect = 0;
        int bearishPredictions = 0;
        int bearishCorrect = 0;
        int skipped = 0;

        for (int i = effectiveStart; i <= lastEvaluationIndex; i++) {
            ElliottTrendBias bias = trendBiasIndicator.getValue(i);
            if (bias == null || bias.isUnknown() || bias.isNeutral()) {
                skipped++;
                continue;
            }

            double strength = bias.strength();
            if (Double.isNaN(strength) || strength < minStrength) {
                skipped++;
                continue;
            }

            Num currentClose = series.getBar(i).getClosePrice();
            Num futureClose = series.getBar(i + lookaheadBars).getClosePrice();
            if (Num.isNaNOrNull(currentClose) || Num.isNaNOrNull(futureClose)) {
                skipped++;
                continue;
            }

            boolean bullish = bias.isBullish();
            boolean correct = bullish ? futureClose.isGreaterThan(currentClose) : futureClose.isLessThan(currentClose);

            totalPredictions++;
            if (bullish) {
                bullishPredictions++;
                if (correct) {
                    bullishCorrect++;
                }
            } else {
                bearishPredictions++;
                if (correct) {
                    bearishCorrect++;
                }
            }
            if (correct) {
                correctPredictions++;
            }
        }

        return new TrendAccuracy(totalPredictions, correctPredictions, bullishPredictions, bullishCorrect,
                bearishPredictions, bearishCorrect, skipped);
    }

    /**
     * 在系列中执行滚动前推的评估。
     *
     * @param series             正在评估的 K 线序列
     * @param trendBiasIndicator 指标提供的趋势偏差值
     * @param lookaheadBars      需要提前查看的 K 线
     * @param minStrength        最小偏差强度，包含以下内容：
     * @param windowSize         以 K 线表示的滚动窗口大小
     * @param stepSize           K 线之间的窗口间隔大小
     */
    private static void runWalkForward(BarSeries series, ElliottTrendBiasIndicator trendBiasIndicator,
            int lookaheadBars, double minStrength, int windowSize, int stepSize) {
        int startIndex = Math.max(series.getBeginIndex(), trendBiasIndicator.getCountOfUnstableBars());
        int endIndex = series.getEndIndex();
        int availableBars = endIndex - startIndex + 1;
        if (availableBars <= 0) {
            LOG.info("Walk-forward skipped: insufficient bars after unstable period.");
            return;
        }

        int effectiveWindow = Math.min(windowSize, availableBars);
        int effectiveStep = Math.max(1, stepSize);

        LOG.info("Walk-forward windows: size={} bars, step={} bars", effectiveWindow, effectiveStep);

        for (int windowStart = startIndex; windowStart + effectiveWindow
                - 1 <= endIndex; windowStart += effectiveStep) {
            int windowEnd = windowStart + effectiveWindow - 1;
            TrendAccuracy accuracy = evaluateWindow(series, trendBiasIndicator, windowStart, windowEnd, lookaheadBars,
                    minStrength);
            String windowRange = describeRange(series, windowStart, windowEnd);
            LOG.info("Walk-forward {} -> {}", windowRange, formatAccuracy(accuracy, lookaheadBars, minStrength));
        }
    }

    /**
     * 日志摘要输出准确性。
     *
     * @param label         输出的标签
     * @param accuracy      聚合准确率统计
     * @param lookaheadBars 在 K 线中使用的 lookahead 窗口
     * @param minStrength   用于包含的最低偏差强度
     */
    private static void logAccuracy(String label, TrendAccuracy accuracy, int lookaheadBars, double minStrength) {
        LOG.info("{} -> {}", label, formatAccuracy(accuracy, lookaheadBars, minStrength));
    }

    /**
     * 将准确性统计信息格式化成一个简洁的摘要字符串。
     *
     * @param accuracy      聚合准确率统计
     * @param lookaheadBars 在 K 线中使用的 lookahead 窗口
     * @param minStrength   用于包含的最低偏差强度
     * @return 格式化摘要字符串
     */
    private static String formatAccuracy(TrendAccuracy accuracy, int lookaheadBars, double minStrength) {
        String overall = formatPercent(accuracy.accuracy());
        String bullish = formatPercent(accuracy.bullishAccuracy());
        String bearish = formatPercent(accuracy.bearishAccuracy());
        return String.format(
                "lookahead=%d bars | minStrength=%.2f | predictions=%d | accuracy=%s | bullish=%s | bearish=%s | skipped=%d",
                lookaheadBars, minStrength, accuracy.totalPredictions(), overall, bullish, bearish,
                accuracy.skippedPredictions());
    }

    /**
     * 将比率转换为百分比字符串
     *
     * @param value 比例值（0.0-1.0）
     * @return 格式化后的百分比字符串，或如果未定义则使用 {@code n/a}
     */
    private static String formatPercent(double value) {
        if (Double.isNaN(value)) {
            return "n/a";
        }
        return String.format("%.1f%%", value * 100.0);
    }

    /**
     * 描述了 ISO 日期格式下该系列的完整范围。
     *
     * @param series 用于描述的 K 线序列
     * @return 格式化日期范围字符串
     */
    private static String describeRange(BarSeries series) {
        return describeRange(series, series.getBeginIndex(), series.getEndIndex());
    }

    /**
     * 描述了 ISO 日期格式下的系列数据的一个子集。
     *
     * @param series     用于描述的 K 线序列
     * @param startIndex 起始 K 线索引
     * @param endIndex   结束 K 线索引
     * @return 格式化日期范围字符串
     */
    private static String describeRange(BarSeries series, int startIndex, int endIndex) {
        DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE;
        String start = series.getBar(startIndex).getEndTime().atZone(ZoneOffset.UTC).toLocalDate().format(formatter);
        String end = series.getBar(endIndex).getEndTime().atZone(ZoneOffset.UTC).toLocalDate().format(formatter);
        return start + " -> " + end;
    }

    /**
     * 用于回测输入的数据集元数据。
     *
     * @param resource   类路径资源标识符
     * @param label      日志记录输出标签
     * @param degree     艾略特波浪等级分析
     * @param sourceType 数据来源类型
     */
    private record DatasetSpec(String resource, String label, ElliottDegree degree, DataSourceType sourceType) {

        /**
         * 加载此数据集的 K 线序列。
         *
         * @return 已加载的系列，或如果不可用则使用 {@code null}
         */
        BarSeries loadSeries() {
            if (sourceType == DataSourceType.JSON) {
                return JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries(resource);
            }
            return new CsvFileBarSeriesDataSource().loadSeries(resource);
        }

        /**
         * 构建基于 JSON 的数据集规范
         *
         * @param resource 资源路径
         * @param label    日志标签
         * @param degree   艾略特波浪等级
         * @return 数据集规范
         */
        static DatasetSpec json(String resource, String label, ElliottDegree degree) {
            return new DatasetSpec(resource, label, degree, DataSourceType.JSON);
        }

        /**
         * 构建基于 CSV 的数据集规范。
         *
         * @param resource 资源路径
         * @param label    日志标签
         * @param degree   艾略特波浪等级
         * @return 数据集规范
         */
        static DatasetSpec csv(String resource, String label, ElliottDegree degree) {
            return new DatasetSpec(resource, label, degree, DataSourceType.CSV);
        }
    }

    private enum DataSourceType {
        JSON, CSV
    }

    /**
     * 聚合趋势偏差预测准确性指标。
     *
     * @param totalPredictions   总评估预测数
     * @param correctPredictions 总正确预测数
     * @param bullishPredictions 总看涨预测数
     * @param bullishCorrect     正确的看涨预测
     * @param bearishPredictions 总看跌预测数
     * @param bearishCorrect     正确的看跌预测
     * @param skippedPredictions 跳过的预测
     */
    private record TrendAccuracy(int totalPredictions, int correctPredictions, int bullishPredictions,
            int bullishCorrect, int bearishPredictions, int bearishCorrect, int skippedPredictions) {

        /**
         * @return 空精度指标
         */
        static TrendAccuracy empty() {
            return new TrendAccuracy(0, 0, 0, 0, 0, 0, 0);
        }

        /**
         * @return 整体准确率比率
         */
        double accuracy() {
            return ratio(correctPredictions, totalPredictions);
        }

        /**
         * @return 仅看涨的准确性比例
         */
        double bullishAccuracy() {
            return ratio(bullishCorrect, bullishPredictions);
        }

        /**
         * @return 仅看跌的准确性比例
         */
        double bearishAccuracy() {
            return ratio(bearishCorrect, bearishPredictions);
        }

        /**
         * 计算一个安全比例，当分母为零时返回 NaN。
         *
         * @param numerator   分子值
         * @param denominator 分母值
         * @return 比例或 NaN
         */
        private double ratio(int numerator, int denominator) {
            return denominator > 0 ? (double) numerator / denominator : Double.NaN;
        }
    }
}
