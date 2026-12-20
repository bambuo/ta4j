/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources.http;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * 将 {@link HttpClientWrapper} 的默认实现委托给 {@link HttpClient}。
 */
public class DefaultHttpClientWrapper implements HttpClientWrapper {

    private final HttpClient httpClient;

    /**
     * 为指定的 HttpClient 创建一个新的包装层。
     *
     * @param httpClient HttpClient 到结束
     */
    public DefaultHttpClientWrapper(HttpClient httpClient) {
        this(new ClientConfig(validatedHttpClient(httpClient)));
    }

    /**
     * 使用默认的 HttpClient 创建新的封装层
     */
    public DefaultHttpClientWrapper() {
        this(new ClientConfig(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()));
    }

    private DefaultHttpClientWrapper(ClientConfig config) {
        this.httpClient = config.httpClient();
    }

    private static HttpClient validatedHttpClient(HttpClient httpClient) {
        if (httpClient == null) {
            throw new IllegalArgumentException("HttpClient cannot be null");
        }
        return httpClient;
    }

    private record ClientConfig(HttpClient httpClient) {
    }

    @Override
    public <T> HttpResponseWrapper<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler)
            throws IOException, InterruptedException {
        HttpResponse<T> response = httpClient.send(request, handler);
        return new DefaultHttpResponseWrapper<>(response);
    }
}
