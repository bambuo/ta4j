/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.acceleration;

/**
 * 报告了本地通道故障：库加载、设备探测、块评估或格式错误的样本向量。核心将这些故障映射到提供者隔离和标量回退机制；消息总是以后端名称开头，因此隔离情况会保持可识别。
 *
 * @since 0.29.1
 */
final class NativeProviderException extends RuntimeException {

    NativeProviderException(String backend, Throwable cause) {
        super(backend + " native execution failed: " + cause.getClass().getSimpleName()
                + (cause.getMessage() == null || cause.getMessage().isBlank() ? "" : ": " + cause.getMessage()), cause);
    }

    NativeProviderException(String backend, String detail) {
        super(backend + " native execution failed: " + detail);
    }

    NativeProviderException(String detail) {
        super(detail);
    }
}
