/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources.http;

import ta4jexamples.datasources.BarSeriesDataSource;

/**
 * 基于 HTTP 的 BarSeries 数据源的标记接口。
 * <p>
 * 此接口扩展了 {@link BarSeriesDataSource}，用于识别通过 HTTP 获取数据的数据源。该接口的实现通常会使用
 * {@link HttpClientWrapper} 进行 HTTP 请求，并可能支持响应缓存。
 * <p>
 * 基于 HTTP 的数据源具有共同的功能，例如：
 * <ul>
 * <li>通过 {@link HttpClientWrapper} 处理 HTTP 请求</li>
 * <li>将响应缓存到磁盘上，以便后续请求时更快获取。</li>
 * <li>缓存验证与管理</li>
 * <li>针对大型数据请求的分页功能</li>
 * </ul>
 * <p>
 * 在共享实现方面，可以考虑扩展 {@link AbstractHttpBarSeriesDataSource}，它提供了通用的 HTTP 和缓存基础设施。
 *
 * @since 0.20
 */
public interface HttpBarSeriesDataSource extends BarSeriesDataSource {

    /**
     * 返回该数据源用于发起 HTTP 请求时使用的 HttpClientWrapper。
     *
     * @return HttpClientWrapper 实例
     */
    HttpClientWrapper getHttpClient();

    /**
     * 返回该数据源是否启用了响应缓存。
     *
     * @return 如果启用了缓存，则为“true”，否则为“false”
     */
    boolean isResponseCachingEnabled();
}
