/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.utils;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 为兼容性垫片发出运行时弃用通知。
 *
 * <p>
 * 每个被弃用的类型仅会在每个类加载器中被记录一次，以避免日志信息过多。
 *
 * @since 0.22.3
 */
public final class DeprecationNotifier {

    private static final Logger LOG = LoggerFactory.getLogger(DeprecationNotifier.class);
    private static final Set<String> EMITTED_TYPES = ConcurrentHashMap.newKeySet();

    private DeprecationNotifier() {
    }

    /**
     * 为已废弃的兼容类型发出一次性警告
     *
     * <p>
     * 如果 {@code removalVersion} 为空或无法填充，则警告提示表示删除计划已制定，但尚未确定具体在哪个版本中进行。
     *
     * @param deprecatedType  正在实例化的过时类型
     * @param replacementType 则进行完全匹配替换类型名称
     * @param removalVersion  目标移除版本，或者在未计划的情况下为 null/空白
     * @since 0.22.3
     */
    public static void warnOnce(Class<?> deprecatedType, String replacementType, String removalVersion) {
        Objects.requireNonNull(deprecatedType, "deprecatedType");
        Objects.requireNonNull(replacementType, "replacementType");
        if (replacementType.isBlank()) {
            throw new IllegalArgumentException("replacementType must not be blank");
        }

        String deprecatedTypeName = deprecatedType.getName();
        if (!EMITTED_TYPES.add(deprecatedTypeName)) {
            return;
        }

        Deprecated deprecatedMetadata = deprecatedType.getAnnotation(Deprecated.class);
        String sinceVersion = deprecatedMetadata == null || deprecatedMetadata.since().isBlank() ? "an earlier release"
                : deprecatedMetadata.since();
        String normalizedRemovalVersion = removalVersion == null ? "" : removalVersion.trim();
        if (normalizedRemovalVersion.isBlank()) {
            LOG.warn(
                    "{} is deprecated and will be removed at some point in the future. As these things go, that point will come sooner than you think, so start migrating now. Consider yourself fairly warned! Use {} instead.",
                    deprecatedTypeName, replacementType);
            return;
        }
        LOG.warn("{} is deprecated since {} and is scheduled for removal in {}. Use {} instead.", deprecatedTypeName,
                sinceVersion, normalizedRemovalVersion, replacementType);
    }

    /**
     * 发出一次性的警告，提示某个已弃用类型的版本没有预定的移除计划。
     *
     * @param deprecatedType  正在实例化的过时类型
     * @param replacementType 则进行完全匹配替换类型名称
     * @since 0.22.3
     */
    public static void warnOnce(Class<?> deprecatedType, String replacementType) {
        warnOnce(deprecatedType, replacementType, null);
    }

    /**
     * 清除一次性类型发射缓存
     *
     * <p>
     * 在相同的 JVM 中，当多个测试类验证弃用警告输出时，用于测试隔离。
     *
     * @since 0.22.3
     */
    public static void resetForTests() {
        EMITTED_TYPES.clear();
    }
}
