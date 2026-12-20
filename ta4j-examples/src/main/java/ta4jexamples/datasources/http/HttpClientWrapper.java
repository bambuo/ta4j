/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources.http;

import java.io.IOException;
import java.net.http.HttpRequest;

/**
 * 围绕 {@link java.net.http.HttpClient} 的包装，以便通过模拟测试更方便地进行测试。
 * <p>
 * 这个包装器提供了一个简单的接口，用于 HTTP 操作，可以在单元测试中轻松地进行模拟，从而无需直接模拟最终的
 * {@link java.net.http.HttpClient} 类。
 */
public interface HttpClientWrapper {

    /**
     * 使用此客户端发送给定的请求，在必要时进行阻塞以获取响应。
     *
     * @param <T>     响应体类型
     * @param request 请求
     * @param handler 响应体处理器
     * @return 响应包装器
     * @throws IOException          如果在发送或接收时发生I/O 错误
     * @throws InterruptedException 如果操作被中断
     */
    <T> HttpResponseWrapper<T> send(HttpRequest request, java.net.http.HttpResponse.BodyHandler<T> handler)
            throws IOException, InterruptedException;
}
