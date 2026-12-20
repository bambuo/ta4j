/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static org.ta4j.core.num.NaN.NaN;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 计算基于斐波那契数列的艾略特波形态的价格预测。
 *
 * <p>
 * 根据当前波动阶段，返回主要目标价格。该预测使用标准的斐波那契关系：
 * <ul>
 * <li>第三阶段的目标：将第一阶段的长度延长 1.618 倍，从第二阶段终点开始计算。</li>
 * <li>第 5 浪目标：从第 4 浪终点起，延伸第 1 浪长度的 1.0 倍</li>
 * <li>C 波目标：从B 波的终点开始，A 等于C</li>
 * </ul>
 *
 * <p>
 * 在需要从主要情景中得出可操作的价格目标时，使用此指标。对于多个目标选项，请调用 {@link #allTargets(int)} 或使用
 * {@link ElliottScenarioComparator#commonTargetRange(java.util.Collection)}。
 *
 * @since 0.22.0
 */
public class ElliottProjectionIndicator extends CachedIndicator<Num> {

    private final ElliottScenarioIndicator scenarioIndicator;

    /**
     * 根据情景指标，创建一种预测指标。
     *
     * @param scenarioIndicator 场景数据来源
     * @since 0.22.0
     */
    public ElliottProjectionIndicator(final ElliottScenarioIndicator scenarioIndicator) {
        this(validatedConfig(scenarioIndicator));
    }

    private ElliottProjectionIndicator(final Config config) {
        super(config.scenarioIndicator());
        this.scenarioIndicator = config.scenarioIndicator();
    }

    private static Config validatedConfig(final ElliottScenarioIndicator scenarioIndicator) {
        final ElliottScenarioIndicator ownedScenarioIndicator = Objects
                .requireNonNull(scenarioIndicator, "scenarioIndicator")
                .copy();
        return new Config(requireSeries(ownedScenarioIndicator), ownedScenarioIndicator);
    }

    private static BarSeries requireSeries(final ElliottScenarioIndicator scenarioIndicator) {
        final BarSeries series = Objects.requireNonNull(scenarioIndicator, "scenarioIndicator").getBarSeries();
        if (series == null) {
            throw new IllegalArgumentException("Scenario indicator must expose a backing series");
        }
        return series;
    }

    @Override
    protected Num calculate(final int index) {
        return scenarioIndicator.primaryScenario(index)
                .map(ElliottScenario::primaryTarget)
                .filter(Num::isValid)
                .orElse(NaN);
    }

    @Override
    public int getCountOfUnstableBars() {
        return scenarioIndicator.getCountOfUnstableBars();
    }

    /**
     * 获取主要情景下的所有斐波那契目标点。
     *
     * @param index K 线索引
     * @return 所有基于斐波那契的目标列表
     * @since 0.22.0
     */
    public List<Num> allTargets(final int index) {
        return scenarioIndicator.primaryScenario(index).map(ElliottScenario::fibonacciTargets).orElse(List.of());
    }

    /**
     * 计算给定波段序列和阶段的预测目标。
     *
     * @param swings 波段序列
     * @param phase  当前艾略特阶段
     * @return 基于斐波那契的目标列表
     * @since 0.22.0
     */
    public List<Num> calculateTargets(final List<ElliottSwing> swings, final ElliottPhase phase) {
        if (swings == null || swings.isEmpty() || phase == null) {
            return List.of();
        }

        final NumFactory factory = getBarSeries().numFactory();

        if (phase.isImpulse()) {
            return calculateImpulseTargets(swings, phase, factory);
        } else if (phase.isCorrective()) {
            return calculateCorrectiveTargets(swings, phase, factory);
        }

        return List.of();
    }

    private List<Num> calculateImpulseTargets(final List<ElliottSwing> swings, final ElliottPhase phase,
            final NumFactory factory) {
        final List<Num> targets = new ArrayList<>();

        if (swings.isEmpty()) {
            return targets;
        }

        final ElliottSwing wave1 = swings.get(0);
        final Num wave1Amp = wave1.amplitude();
        final boolean bullish = wave1.isRising();

        // 第三波预测（从第二波结束处开始）
        if (phase == ElliottPhase.WAVE2 && swings.size() >= 2) {
            final Num wave2End = swings.get(1).toPrice();

            // 1.618 扩展（最常见）
            targets.add(projectFromBase(wave2End, wave1Amp, factory.numOf(1.618), bullish));
            // 2.618 扩展（扩展波 3）
            targets.add(projectFromBase(wave2End, wave1Amp, factory.numOf(2.618), bullish));
            // 1.0 扩展（最小值）
            targets.add(projectFromBase(wave2End, wave1Amp, factory.numOf(1.0), bullish));
        }

        // 第五波预测（从第四波末端开始）
        if (phase == ElliottPhase.WAVE4 && swings.size() >= 4) {
            final Num wave4End = swings.get(3).toPrice();

            // 1.0 扩展（与第 1 波的等价性）
            targets.add(projectFromBase(wave4End, wave1Amp, factory.numOf(1.0), bullish));
            // 0.618 扩展（截断的波 5）
            targets.add(projectFromBase(wave4End, wave1Amp, factory.numOf(0.618), bullish));
            // 1.618 扩展（扩展波 5）
            targets.add(projectFromBase(wave4End, wave1Amp, factory.numOf(1.618), bullish));
        }

        return targets;
    }

    private List<Num> calculateCorrectiveTargets(final List<ElliottSwing> swings, final ElliottPhase phase,
            final NumFactory factory) {
        final List<Num> targets = new ArrayList<>();

        if (swings.isEmpty()) {
            return targets;
        }

        final ElliottSwing waveA = swings.get(0);
        final Num waveAAmp = waveA.amplitude();
        // 修正方向与A 波相反
        final boolean cDown = waveA.isRising();

        // C 波的预测（从B 波结束开始）
        if (phase == ElliottPhase.CORRECTIVE_B && swings.size() >= 2) {
            final Num waveBEnd = swings.get(1).toPrice();

            // A = C 相等（最常见）
            targets.add(projectFromBase(waveBEnd, waveAAmp, factory.numOf(1.0), !cDown));
            // 1.618 倍扩展
            targets.add(projectFromBase(waveBEnd, waveAAmp, factory.numOf(1.618), !cDown));
            // 0.618 扩展（截断的C 曲线）
            targets.add(projectFromBase(waveBEnd, waveAAmp, factory.numOf(0.618), !cDown));
        }

        return targets;
    }

    private Num projectFromBase(final Num base, final Num amplitude, final Num multiplier, final boolean additive) {
        final Num projection = amplitude.multipliedBy(multiplier);
        return additive ? base.plus(projection) : base.minus(projection);
    }

    ElliottProjectionIndicator copy() {
        return new ElliottProjectionIndicator(new Config(getBarSeries(), scenarioIndicator.copy()));
    }

    private record Config(BarSeries series, ElliottScenarioIndicator scenarioIndicator) {
    }
}
