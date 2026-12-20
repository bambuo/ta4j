/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources.http;

/**
 * 围绕 {@link java.net.http.HttpResponse} 的包装，以便通过模拟测试更方便地进行测试。
 * <p>
 * 这个包装器提供了一个简单的接口，用于 HTTP 响应操作，可以在单元测试中轻松地进行模拟，从而无需直接模拟最终的
 * {@link java.net.http.HttpResponse} 类。
 *
 * @param <T> 响应体类型
 */
public interface HttpResponseWrapper<T> {

    /**
     * 返回此响应的状态代码。
     *
     * @return 状态代码
     */
    int statusCode();

    /**
     * 返回此响应的主体内容。
     *
     * @return 响应主体
     */
    T body();
}
