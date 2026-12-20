/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.serialization;

/**
 * 在指标序列化或反序列化失败时抛出未检查异常。
 *
 * <p>
 * 此异常会捕获在序列化过程中出现的底层错误，例如反射失败、类加载问题、实例化问题或 JSON
 * 解析错误。它为调用者提供了一个统一的异常类型，以便处理序列化失败的问题。
 *
 * @since 0.19
 */
public class IndicatorSerializationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * 构造一个新的异常，包含指定的详细消息。
     *
     * @param message 详细信息
     */
    public IndicatorSerializationException(String message) {
        super(message);
    }

    /**
     * 构造一个新的异常，包含指定的详细消息和原因。
     *
     * @param message 详细信息
     * @param cause   原因（稍后通过 {@link #getCause()} 方法检索）
     */
    public IndicatorSerializationException(String message, Throwable cause) {
        super(message, cause);
    }
}
