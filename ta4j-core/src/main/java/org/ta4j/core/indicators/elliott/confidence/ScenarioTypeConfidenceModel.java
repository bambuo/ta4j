/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott.confidence;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.indicators.elliott.ElliottChannel;
import org.ta4j.core.indicators.elliott.ElliottFibonacciValidator;
import org.ta4j.core.indicators.elliott.ElliottPhase;
import org.ta4j.core.indicators.elliott.ElliottSwing;
import org.ta4j.core.indicators.elliott.ScenarioType;
import org.ta4j.core.num.NumFactory;

/**
 * 通过 {@link ScenarioType} 选择轮廓的置信度模型。
 *
 * <p>
 * 当需要用不同的权重系数来评分不同的模式类型（冲动型与修正型）时，可以使用此模型。这是
 * {@link org.ta4j.core.indicators.elliott.ElliottWaveAnalysisRunner} 和
 * {@link org.ta4j.core.indicators.elliott.ElliottScenarioGenerator} 辅助工具默认的模型。
 *
 * @since 0.22.2
 */
public final class ScenarioTypeConfidenceModel implements ConfidenceModel {

    private final NumFactory numFactory;
    private final ElliottFibonacciValidator validator;
    private final ConfidenceProfile defaultProfile;
    private final Map<ScenarioType, ConfidenceProfile> profileOverrides;

    private ScenarioTypeConfidenceModel(final NumFactory numFactory, final ConfidenceProfile defaultProfile,
            final Map<ScenarioType, ConfidenceProfile> profileOverrides) {
        this.numFactory = Objects.requireNonNull(numFactory, "numFactory");
        this.validator = new ElliottFibonacciValidator(numFactory);
        this.defaultProfile = Objects.requireNonNull(defaultProfile, "defaultProfile");
        this.profileOverrides = Map.copyOf(profileOverrides);
    }

    @Override
    public ElliottConfidenceBreakdown score(final List<ElliottSwing> swings, final ElliottPhase phase,
            final ElliottChannel channel, final ScenarioType scenarioType) {
        ScenarioType resolvedType = scenarioType == null ? ScenarioType.UNKNOWN : scenarioType;
        ConfidenceProfile profile = profileOverrides.getOrDefault(resolvedType, defaultProfile);
        List<ElliottSwing> safeSwings = swings == null ? List.of() : swings;
        ElliottPhase safePhase = phase == null ? ElliottPhase.NONE : phase;
        ElliottConfidenceContext context = new ElliottConfidenceContext(safeSwings, safePhase, channel, validator,
                numFactory);
        return profile.score(context);
    }

    /**
     * 为一种具有场景类型意识的模型创建构建器。
     *
     * @param numFactory 数值工厂
     * @return 构建器
     * @since 0.22.2
     */
    public static Builder builder(final NumFactory numFactory) {
        return new Builder(numFactory);
    }

    /**
     * {@link ScenarioTypeConfidenceModel} 的构建器
     *
     * @since 0.22.2
     */
    public static final class Builder {

        private final NumFactory numFactory;
        private ConfidenceProfile defaultProfile;
        private final Map<ScenarioType, ConfidenceProfile> overrides = new EnumMap<>(ScenarioType.class);

        private Builder(final NumFactory numFactory) {
            this.numFactory = Objects.requireNonNull(numFactory, "numFactory");
        }

        /**
         * 设置默认配置文件。
         *
         * @param profile 默认配置文件
         * @return 构建器
         * @since 0.22.2
         */
        public Builder defaultProfile(final ConfidenceProfile profile) {
            this.defaultProfile = profile;
            return this;
        }

        /**
         * 针对特定场景类型覆盖档案
         *
         * @param type    情景类型
         * @param profile 配置文件覆盖
         * @return 构建器
         * @since 0.22.2
         */
        public Builder overrideProfile(final ScenarioType type, final ConfidenceProfile profile) {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(profile, "profile");
            overrides.put(type, profile);
            return this;
        }

        /**
         * 构建模型
         *
         * @return 置信度模型
         * @since 0.22.2
         */
        public ScenarioTypeConfidenceModel build() {
            if (defaultProfile == null) {
                throw new IllegalStateException("defaultProfile must be provided");
            }
            return new ScenarioTypeConfidenceModel(numFactory, defaultProfile, overrides);
        }
    }
}
