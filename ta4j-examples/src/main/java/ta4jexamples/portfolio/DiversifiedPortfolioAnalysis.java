/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.portfolio;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.ta4j.core.BarSeries;
import org.ta4j.core.analysis.WeightedValue;
import org.ta4j.core.num.Num;
import org.ta4j.core.portfolio.MinimumVarianceOptimizer;
import org.ta4j.core.portfolio.PortfolioAllocation;
import org.ta4j.core.portfolio.PortfolioCorrelations;
import org.ta4j.core.portfolio.PortfolioCorrelations.CorrelationMatrix;
import org.ta4j.core.portfolio.PortfolioSeries;

import ta4jexamples.datasources.YahooFinanceHttpBarSeriesDataSource;
import ta4jexamples.datasources.YahooFinanceHttpBarSeriesDataSource.YahooFinanceInterval;

/**
 * 从调整后的年度市场数据中生成一份完整的匿名投资组合分析报告。
 *
 * <p>
 * 该报告包含注释的价格和收益热力图、完全关联树状图、等权重分配和最小方差分配、CSV 表格、HTML 格式，以及用于可选的外部 AI 分析的提示。
 * </p>
 *
 * @since 0.25.1
 */
public final class DiversifiedPortfolioAnalysis {

    private static final List<String> TICKERS = List.of("QQQ", "VWO", "COIN", "FBTC", "IBIT", "ETHW", "RES", "XOM",
            "DOC", "NKE", "ARKK", "TLT");

    private DiversifiedPortfolioAnalysis() {
    }

    public static void main(String[] args) throws IOException {
        Arguments arguments = Arguments.parse(args);
        PortfolioSeries series = loadAdjustedYearToDateSeries();
        PortfolioCorrelations correlations = new PortfolioCorrelations(series);
        CorrelationMatrix priceMatrix = correlations.getPriceMatrix();
        CorrelationMatrix returnMatrix = correlations.getSimpleReturnMatrix();

        List<WeightedValue<String>> equalInputs = new ArrayList<>(series.getAssets().size());
        for (String asset : series.getAssets()) {
            equalInputs.add(new WeightedValue<>(asset, series.numFactory().one()));
        }
        PortfolioAllocation equalWeight = new PortfolioAllocation(equalInputs);
        // Ledoit-Wolf 收缩法是一种默认的协方差估计方法；它避免了由于年度数据集中导致分配过度集中的问题。
        PortfolioAllocation minimumVariance = new MinimumVarianceOptimizer(series).optimize();
        double maximumAssetWeight = 0.25;
        PortfolioAllocation cappedMinimumVariance = new MinimumVarianceOptimizer(series, maximumAssetWeight).optimize();

        PortfolioAnalysisReport.write(arguments.outputDirectory(), series, priceMatrix, returnMatrix, equalWeight,
                minimumVariance, cappedMinimumVariance, maximumAssetWeight, arguments.aiAnalysisFile());
        printSummary(arguments.outputDirectory(), series, minimumVariance, cappedMinimumVariance, maximumAssetWeight);
    }

    private static PortfolioSeries loadAdjustedYearToDateSeries() {
        Instant end = Instant.now();
        Instant start = LocalDate.of(Year.now(ZoneOffset.UTC).getValue(), 1, 1)
                .atStartOfDay()
                .toInstant(ZoneOffset.UTC);
        YahooFinanceHttpBarSeriesDataSource dataSource = new YahooFinanceHttpBarSeriesDataSource(true);
        List<BarSeries> assetSeries = new ArrayList<>(TICKERS.size());
        for (String ticker : TICKERS) {
            BarSeries rawSeries = dataSource.loadAdjustedSeriesInstance(ticker, YahooFinanceInterval.DAY_1, start, end);
            if (rawSeries == null || rawSeries.isEmpty()) {
                throw new IllegalStateException("No adjusted Yahoo Finance data returned for " + ticker);
            }
            assetSeries.add(PortfolioCorrelationAnalysis.normalizeDailySeries(ticker, rawSeries));
        }
        return new PortfolioSeries(assetSeries);
    }

    private static void printSummary(Path outputDirectory, PortfolioSeries series, PortfolioAllocation minimumVariance,
            PortfolioAllocation cappedMinimumVariance, double maximumAssetWeight) {
        System.out.printf("Portfolio report generated in %s%n", outputDirectory.toAbsolutePath());
        System.out.printf("Common adjusted daily bars: %d%n", series.getBarCount());
        System.out.println("Uncapped minimum-variance allocation:");
        printAllocation(series, minimumVariance);
        System.out.printf(Locale.ROOT, "Recommended %.2f%%-capped allocation:%n", maximumAssetWeight * 100.0);
        printAllocation(series, cappedMinimumVariance);
    }

    private static void printAllocation(PortfolioSeries series, PortfolioAllocation allocation) {
        for (String asset : series.getAssets()) {
            Num weight = allocation.getTargetWeight(asset);
            if (weight.isPositive()) {
                System.out.printf(Locale.ROOT, "  %-5s %6.2f%%%n", asset, weight.doubleValue() * 100.0);
            }
        }
    }

    record Arguments(Path outputDirectory, Path aiAnalysisFile) {

        static Arguments parse(String[] args) {
            Path outputDirectory = Path.of("target", "portfolio-analysis");
            Path aiAnalysisFile = null;
            for (String argument : args) {
                if (argument.startsWith("--output=")) {
                    outputDirectory = Path.of(argument.substring("--output=".length()));
                } else if (argument.startsWith("--ai-analysis=")) {
                    aiAnalysisFile = Path.of(argument.substring("--ai-analysis=".length()));
                } else {
                    throw new IllegalArgumentException("Unknown argument: " + argument);
                }
            }
            return new Arguments(outputDirectory, aiAnalysisFile);
        }
    }
}
