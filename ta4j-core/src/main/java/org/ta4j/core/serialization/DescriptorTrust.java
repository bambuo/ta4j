/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.serialization;

import java.lang.reflect.Executable;
import java.lang.reflect.Modifier;
import java.util.function.Supplier;

/**
 * 为反射规则及策略重构设定信任边界。
 * <p>
 * 描述符默认不受信任。 不可信任的重构仅能解析 ta4j
 * 所提供的类型（{@value #CORE_PACKAGE_PREFIX}*），在加载类之前会进行名称检查，因此被拒绝的类永远不会被初始化。此外，该重构仅会推断公共构造方法，因此描述符无法通过私有构造方法来绕过公共构造方法的验证。
 * 通过 {@code fromTrusted*} 方法输入的可信重建，能够保留自定义类型和非公共构造方法的历史行为。
 * <p>
 * 信任决策仅限于当前调用，因此它涵盖了所有被重构的规则和策略组件，并在返回时结束。
 */
final class DescriptorTrust {

    /** 类型“untrusted descriptor”的包前缀可以命名。 */
    static final String CORE_PACKAGE_PREFIX = "org.ta4j.core.";

    private static final ScopedValue<Boolean> TRUSTED = ScopedValue.newInstance();

    private DescriptorTrust() {
    }

    /**
     * @return {@code true} 在 {@link #trusted(Supplier)} 内部运行时
     */
    static boolean isTrusted() {
        return TRUSTED.orElse(Boolean.FALSE);
    }

    /**
     * 运行 {@code action}，启用了可信重建功能。
     *
     * @param action 重建功能。
     * @param <T>    结果类型
     * @return 操作结果
     */
    static <T> T trusted(Supplier<T> action) {
        return ScopedValue.where(TRUSTED, Boolean.TRUE).call(action::get);
    }

    /**
     * 在当前信任级别下解析描述符类型。
     *
     * @param typeName         完全合格的或简单的类名称
     * @param expectedType     必需的超类型
     * @param fallbackPackages 按顺序排列的尝试过的包
     * @param <T>              必需的超类型
     * @return 当类型未知、类型错误或不允许用于不受信任的输入时，所解决的、未初始化的子类型，或 {@code null}
     */
    static <T> Class<? extends T> resolve(String typeName, Class<T> expectedType, String... fallbackPackages) {
        if (isTrusted()) {
            return ComponentDescriptor.resolveSubtype(typeName, expectedType, fallbackPackages);
        }
        if (typeName.indexOf('.') < 0) {
            // 简单名称仅在调用者的 ta4j 备用包中解析，绝不会在默认包中解析。
            Class<? extends T> resolved = null;
            for (int i = 0; resolved == null && i < fallbackPackages.length; i++) {
                resolved = ComponentDescriptor.resolveSubtype(fallbackPackages[i] + '.' + typeName, expectedType);
            }
            return resolved;
        }
        return typeName.startsWith(CORE_PACKAGE_PREFIX) ? ComponentDescriptor.resolveSubtype(typeName, expectedType)
                : null;
    }

    /**
     * 在当前信任级别下，是否可以由构造方法或工厂方法通过推断重构来使用。
     *
     * @param executable 候选构造方法或方法
     * @return 如果受信任，则 {@code true}；或者该可执行文件及其类为公共的。
     */
    static boolean mayInvoke(Executable executable) {
        if (isTrusted()) {
            return true;
        }
        Class<?> owner = executable.getDeclaringClass();
        return Modifier.isPublic(executable.getModifiers()) && Modifier.isPublic(owner.getModifiers());
    }

}
