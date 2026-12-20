/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources;

import org.ta4j.core.BarSeries;

import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;

/**
 * 用于加载 BarSeries 的数据源之间的通用接口，该接口基于业务领域概念（股票代码、间隔、日期范围）。
 * <p>
 * 该接口抽象了实现细节（文件、API、数据库），使用户能够使用交易领域的基本概念。基于文件的实现将搜索符合 ticker/interval/date
 * range 分析指标的文件，而基于 API 的实现则将从远程源获取数据。
 * <p>
 * <strong>领域驱动的使用：</strong>
 *
 * <pre>
 * // 所有数据源都基于业务概念进行运作
 * BarSeriesDataSource yahoo = new YahooFinanceHttpBarSeriesDataSource(true);
 * BarSeriesDataSource csv = new CsvFileBarSeriesDataSource();
 * BarSeriesDataSource json = new JsonFileBarSeriesDataSource();
 *
 * // 相同接口，不同实现
 * BarSeries aapl = yahoo.loadSeries("AAPL", Duration.ofDays(1), Instant.parse("2023-01-01T00:00:00Z"),
 *         Instant.parse("2023-12-31T23:59:59Z"));
 *
 * BarSeries btc = csv.loadSeries("BTC-USD", Duration.ofDays(1), Instant.parse("2023-01-01T00:00:00Z"),
 *         Instant.parse("2023-12-31T23:59:59Z"));
 * </pre>
 * <p>
 * <strong>直接源加载：</strong>
 * <p>
 * 在您已知确切的源标识符（如文件名、URL 等）的情况下，请使用 {@link #loadSeries(String)}：
 *
 * <pre>
 * // 直接文件加载（绕过搜索逻辑）
 * BarSeries series = csv.loadSeries("AAPL-PT1D-20130102_20131231.csv");
 * </pre>
 * <p>
 * <strong>实施行为：</strong>
 * <ul>
 * <li><strong>基于文件的来源</strong> (CsvFileBarSeriesDataSource,
 * JsonFileBarSeriesDataSource, BitStampCsvTradesFileBarSeriesDataSource)：
 * 在类路径或配置目录中搜索与 ticker/interval/date range 模式匹配的文件。具体的文件名模式取决于实现方式。</li>
 * <li><strong>基于 API 的源代码 </strong> (YahooFinanceHttpBarSeriesDataSource): 从
 * API 中获取数据。如果启用了缓存功能，将首先检查符合条件的缓存文件。</li>
 * </ul>
 *
 * @since 0.20
 */
public interface BarSeriesDataSource {

    /**
     * 使用业务领域概念加载 BarSeries。
     * <p>
     * 这是加载数据的主要方法。实现方式会根据各自的能力对参数进行解释：
     * <ul>
     * <li><strong>基于文件的来源</strong>：搜索与
     * ticker、时间间隔和日期范围相匹配的文件。搜索模式因实现而异（例如，“{ticker}_bars_from_{startDate}_{endDate}.csv”）。</li>
     * <li><strong>基于 API 的源</strong>：从指定的股票代码、间隔时间和日期范围内，从 API
     * 获取数据。如果启用了缓存，可能会先检查缓存。</li>
     * </ul>
     *
     * @param ticker   股票代码或标识符（例如，“AAPL”、“BTC-USD”、“MSFT”）
     * @param interval K 线间隔（例如，对于每日 K 线，Duration.ofDays(1)；对于每小时 K
     *                 线，Duration.ofHours(1)）
     * @param start    数据范围的起始日期/时间（包含范围）
     * @param end      数据范围的结束日期/时间（包含在内）
     * @return 包含已加载数据的 BarSeries，或者如果没有找到匹配的数据或加载失败，则返回 null。
     * @throws IllegalArgumentException 如果任何参数无效（例如，股票代码为空、时间间隔为负、开始时间在结束时间之后）
     */
    BarSeries loadSeries(String ticker, Duration interval, Instant start, Instant end);

    /**
     * 从已知的来源标识符直接加载一个 BarSeries。
     * <p>
     * 这种方法绕过了搜索/获取逻辑，直接从指定源加载数据。当您知道确切的源标识符（例如，文件名、URL、资源名称）时，可以使用此方式。
     * <p>
     * 对于基于文件的来源，这通常是一个文件名或资源路径。对于基于 API 的来源，这可能是一个缓存的文件路径或直接 API 端点。
     *
     * @param source 源标识符（文件名、资源名称、URL 等）
     * @return 一个包含已加载数据的 BarSeries，如果加载失败，则为空
     * @throws IllegalArgumentException 如果源参数无效或不受支持
     */
    BarSeries loadSeries(String source);

    /**
     * 从 InputStream 中加载一个 BarSeries。
     * <p>
     * 此方法为可选项——不支持 InputStream 加载的实现应该会抛出 {@link UnsupportedOperationException} 错误。
     * <p>
     * 调用者在该方法返回后负责关闭 InputStream。实现不应在完全消耗该流之前关闭它。
     *
     * @param inputStream 包含数据的输入流
     * @return 一个包含已加载数据的 BarSeries，如果加载失败，则为空
     * @throws UnsupportedOperationException 如果此数据源不支持 InputStream 加载
     * @throws IllegalArgumentException      如果 inputStream 为空或无效
     */
    default BarSeries loadSeries(InputStream inputStream) {
        throw new UnsupportedOperationException(
                "InputStream loading not supported by " + this.getClass().getSimpleName());
    }

    /**
     * 返回此数据源的源名称。该名称用于构建文件搜索模式、缓存文件名以及其他与数据源相关的标识符。
     * <p>
     * 例如，Yahoo Finance 数据源会返回“YahooFinance”，该值将用于构建缓存文件名，如“YahooFinance-AAPL-1d-…”。
     * <p>
     * 不使用源前缀的基于文件的源（例如，通用的 CSV 文件）应返回空字符串。
     *
     * @return 来源名称，如果未使用来源前缀则为空字符串。
     */
    default String getSourceName() {
        return "";
    }
}
