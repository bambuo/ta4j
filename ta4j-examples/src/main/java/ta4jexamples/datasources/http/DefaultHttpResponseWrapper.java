/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources.http;

import java.net.http.HttpResponse;

/**
 * 将 {@link HttpResponseWrapper} 的默认实现委托给 {@link HttpResponse}。
 *
 * @param <T> 响应体类型
 */
public class DefaultHttpResponseWrapper<T> implements HttpResponseWrapper<T> {

    private final HttpResponse<T> httpResponse;

    /**
     * 为指定的 HttpResponse 创建一个新的包装层。
     *
     * @param httpResponse HttpResponse 到结束
     */
    public DefaultHttpResponseWrapper(HttpResponse<T> httpResponse) {
        this(new ResponseConfig<>(validatedHttpResponse(httpResponse)));
    }

    private DefaultHttpResponseWrapper(ResponseConfig<T> config) {
        this.httpResponse = config.httpResponse();
    }

    private static <T> HttpResponse<T> validatedHttpResponse(HttpResponse<T> httpResponse) {
        if (httpResponse == null) {
            throw new IllegalArgumentException("HttpResponse cannot be null");
        }
        return httpResponse;
    }

    private record ResponseConfig<T>(HttpResponse<T> httpResponse) {
    }

    @Override
    public int statusCode() {
        return httpResponse.statusCode();
    }

    @Override
    public T body() {
        return httpResponse.body();
    }
}
