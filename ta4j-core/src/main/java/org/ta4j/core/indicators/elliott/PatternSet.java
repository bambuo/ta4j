/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * 配置启用的艾略特波浪模式。
 *
 * <p>
 * 使用此工具可以将 {@link ElliottScenarioGenerator} 或 {@link ElliottWaveAnalysisRunner}
 * 限制在某些特定类型的模式中（例如，仅限脉冲式分析）。
 *
 * @since 0.22.2
 */
public final class PatternSet {

    private final EnumSet<ScenarioType> enabledTypes;

    private PatternSet(final EnumSet<ScenarioType> enabledTypes) {
        this.enabledTypes = EnumSet.copyOf(enabledTypes);
    }

    /**
     * 启用所有情景类型
     *
     * @return 启用所有模式后设置的模式
     * @since 0.22.2
     */
    public static PatternSet all() {
        return new PatternSet(EnumSet.allOf(ScenarioType.class));
    }

    /**
     * 仅启用指定的场景类型。
     *
     * @param types 启用的场景类型
     * @return 模式设置
     * @since 0.22.2
     */
    public static PatternSet of(final ScenarioType... types) {
        Objects.requireNonNull(types, "types");
        EnumSet<ScenarioType> set = EnumSet.noneOf(ScenarioType.class);
        for (ScenarioType type : types) {
            if (type != null) {
                set.add(type);
            }
        }
        return new PatternSet(set);
    }

    /**
     * 启用除指定类型之外的所有模式。
     *
     * @param types 要禁用的情景类型
     * @return 模式设置
     * @since 0.22.2
     */
    public static PatternSet without(final ScenarioType... types) {
        PatternSet set = all();
        if (types != null) {
            for (ScenarioType type : types) {
                if (type != null) {
                    set.enabledTypes.remove(type);
                }
            }
        }
        return new PatternSet(set.enabledTypes);
    }

    /**
     * @param type 情景类型
     * @return 如果启用此模式类型，则标记为 {@code true}
     * @since 0.22.2
     */
    public boolean allows(final ScenarioType type) {
        if (type == null) {
            return false;
        }
        return enabledTypes.contains(type);
    }

    /**
     * @return 启用的类型的不可变视图
     * @since 0.22.2
     */
    public Set<ScenarioType> enabledTypes() {
        return Set.copyOf(enabledTypes);
    }
}
