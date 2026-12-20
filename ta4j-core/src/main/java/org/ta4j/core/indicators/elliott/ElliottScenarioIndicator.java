/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 该指标为每根 K 线生成一组排序的艾略特波浪情景。
 *
 * <p>
 * 与返回单一确定性阶段的 {@link ElliottPhaseIndicator} 不同，该指标生成多个备选解释，这些解释按照置信度进行排序。
 *
 * <p>
 * 在你需要对模糊性进行推理或对每根 K 线中的多个可能的波动次数进行排名时，可以使用这个指标。它是 {@link ElliottWaveFacade} 和
 * {@link ElliottTrendBiasIndicator} 的核心组成部分。
 *
 * @since 0.22.0
 */
public class ElliottScenarioIndicator extends CachedIndicator<ElliottScenarioSet> {

    private static final int SCENARIO_SWING_WINDOW = 5;

    private final ElliottSwingIndicator swingIndicator;
    private final ElliottChannelIndicator channelIndicator;
    private final ElliottScenarioGenerator generator;
    private final transient ElliottDegree degree;

    /**
     * 创建一个具有默认设置的场景指标。
     *
     * @param swingIndicator 波段数据的来源
     * @since 0.22.0
     */
    public ElliottScenarioIndicator(final ElliottSwingIndicator swingIndicator) {
        this(defaultConfig(swingIndicator));
    }

    /**
     * 创建一个具有自定义通道指标的场景指标。
     *
     * @param swingIndicator   波段数据的来源
     * @param channelIndicator 汇合评分的通道
     * @since 0.22.0
     */
    public ElliottScenarioIndicator(final ElliottSwingIndicator swingIndicator,
            final ElliottChannelIndicator channelIndicator) {
        this(defaultConfig(swingIndicator, channelIndicator));
    }

    /**
     * 使用自定义生成器创建场景指标
     *
     * @param swingIndicator   波段数据的来源
     * @param channelIndicator 汇合评分的通道
     * @param generator        情景生成器
     * @since 0.22.0
     */
    public ElliottScenarioIndicator(final ElliottSwingIndicator swingIndicator,
            final ElliottChannelIndicator channelIndicator, final ElliottScenarioGenerator generator) {
        this(validatedConfig(swingIndicator, channelIndicator, generator));
    }

    private ElliottScenarioIndicator(final Config config) {
        super(config.swingIndicator(), config.channelIndicator());
        this.swingIndicator = config.swingIndicator();
        this.channelIndicator = config.channelIndicator();
        this.generator = config.generator();
        this.degree = config.degree();
    }

    private static Config defaultConfig(final ElliottSwingIndicator swingIndicator) {
        final ElliottSwingIndicator ownedSwingIndicator = Objects.requireNonNull(swingIndicator, "swingIndicator")
                .copy();
        return defaultConfig(ownedSwingIndicator, new ElliottChannelIndicator(ownedSwingIndicator));
    }

    private static Config defaultConfig(final ElliottSwingIndicator swingIndicator,
            final ElliottChannelIndicator channelIndicator) {
        final BarSeries series = requireSeries(swingIndicator);
        return validatedConfig(swingIndicator, channelIndicator, new ElliottScenarioGenerator(series.numFactory()));
    }

    private static Config validatedConfig(final ElliottSwingIndicator swingIndicator,
            final ElliottChannelIndicator channelIndicator, final ElliottScenarioGenerator generator) {
        final BarSeries series = requireSeries(swingIndicator);
        final ElliottSwingIndicator validatedSwingIndicator = Objects.requireNonNull(swingIndicator, "swingIndicator")
                .copy();
        final ElliottChannelIndicator validatedChannelIndicator = Objects
                .requireNonNull(channelIndicator, "channelIndicator")
                .copy();
        final ElliottScenarioGenerator validatedGenerator = Objects.requireNonNull(generator, "generator").copy();
        return new Config(series, validatedSwingIndicator, validatedChannelIndicator, validatedGenerator,
                validatedSwingIndicator.getDegree());
    }

    private static BarSeries requireSeries(final ElliottSwingIndicator swingIndicator) {
        final BarSeries series = Objects.requireNonNull(swingIndicator, "swingIndicator").getBarSeries();
        if (series == null) {
            throw new IllegalArgumentException("Swing indicator must expose a backing series");
        }
        return series;
    }

    @Override
    protected ElliottScenarioSet calculate(final int index) {
        final List<ElliottSwing> swings = swingIndicator.getValue(index);
        if (swings.isEmpty()) {
            return ElliottScenarioSet.empty(index);
        }

        // 情景生成会检查主要的波段情况；确保窗口与最新的结构保持一致。
        final List<ElliottSwing> recentSwings = recentSwings(swings);
        if (recentSwings.isEmpty()) {
            return ElliottScenarioSet.empty(index);
        }

        final ElliottChannel channel = channelIndicator.getValue(index);
        return generator.generate(recentSwings, degree, channel, index);
    }

    private List<ElliottSwing> recentSwings(final List<ElliottSwing> swings) {
        if (swings.size() <= SCENARIO_SWING_WINDOW) {
            return swings;
        }
        return List.copyOf(swings.subList(swings.size() - SCENARIO_SWING_WINDOW, swings.size()));
    }

    @Override
    public int getCountOfUnstableBars() {
        return swingIndicator.getCountOfUnstableBars();
    }

    /**
     * 这是一种获取基础情况（最高置信度）场景的便捷方法。
     *
     * @param index K 线索引
     * @return 基础情况场景，或者如果没有场景存在则为空
     * @since 0.22.0
     */
    public Optional<ElliottScenario> primaryScenario(final int index) {
        return getValue(index).base();
    }

    /**
     * 获取替代情景的便捷方法（不包括基础情景）。
     *
     * @param index K 线索引
     * @return 按置信度排序的替代场景列表
     * @since 0.22.0
     */
    public List<ElliottScenario> alternatives(final int index) {
        return getValue(index).alternatives();
    }

    /**
     * 如果所有高置信度情景都一致，则获取共识阶段。
     *
     * @param index K 线索引
     * @return 共识阶段，或如果没有共识则设为 NONE
     * @since 0.22.0
     */
    public ElliottPhase consensus(final int index) {
        return getValue(index).consensus();
    }

    /**
     * 检查在给定索引处是否存在强烈共识
     *
     * @param index K 线索引
     * @return {@code true} 如果情景显示强烈的一致性
     * @since 0.22.0
     */
    public boolean hasStrongConsensus(final int index) {
        return getValue(index).hasStrongConsensus();
    }

    /**
     * 获取主要情景的置信度得分。
     *
     * @param index K 线索引
     * @return 置信度评分（0.0 - 1.0），如果无情景则设为 0.0。
     * @since 0.22.0
     */
    public Num primaryConfidence(final int index) {
        return primaryScenario(index).map(ElliottScenario::confidenceScore).orElse(getBarSeries().numFactory().zero());
    }

    /**
     * 计算主要情景与次要情景之间的差距。
     *
     * @param index K 线索引
     * @return 置信度分布
     * @since 0.22.0
     */
    public double confidenceSpread(final int index) {
        return getValue(index).confidenceSpread();
    }

    /**
     * @return 基础振幅指标
     * @since 0.22.0
     */
    public ElliottSwingIndicator getSwingIndicator() {
        return swingIndicator.copy();
    }

    /**
     * @return 底层通道指标
     * @since 0.22.0
     */
    public ElliottChannelIndicator getChannelIndicator() {
        return channelIndicator.copy();
    }

    ElliottScenarioIndicator copy() {
        return new ElliottScenarioIndicator(
                new Config(getBarSeries(), swingIndicator.copy(), channelIndicator.copy(), generator.copy(), degree));
    }

    private record Config(BarSeries series, ElliottSwingIndicator swingIndicator,
            ElliottChannelIndicator channelIndicator, ElliottScenarioGenerator generator, ElliottDegree degree) {
    }
}
