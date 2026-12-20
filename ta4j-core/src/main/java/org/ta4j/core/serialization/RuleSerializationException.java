/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.serialization;

/**
 * 当规则序列化或反序列化失败或不被支持时，将抛出未检查异常。
 *
 * <p>
 * 当尝试序列化或反序列化一个不支持序列化的规则时，会抛出此异常。它为调用者提供了一个统一的异常类型，以便处理序列化失败的问题，并提供了关于哪些规则需要支持序列化功能的指导。
 *
 * <p>
 * 在尝试序列化规则之前，要检查该规则是否支持序列化，可以使用
 * {@link RuleSerialization#isSerializationSupported(org.ta4j.core.Rule)}。
 *
 * @since 0.19
 */
public class RuleSerializationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * 构造一个新的异常，包含指定的详细消息。
     *
     * @param message 详细信息
     */
    public RuleSerializationException(String message) {
        super(message);
    }

    /**
     * 构造一个新的异常，包含指定的详细消息和原因。
     *
     * @param message 详细信息
     * @param cause   原因（稍后通过 {@link #getCause()} 方法检索）
     */
    public RuleSerializationException(String message, Throwable cause) {
        super(message, cause);
    }
}
