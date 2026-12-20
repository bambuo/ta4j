/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import static org.ta4j.core.num.NaN.NaN;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

/**
 * 计算艾略特波浪情景的失效价位。
 *
 * <p>
 * 价格一旦越过返回的价位，主要数浪方案就会失效。失效价位依据以下艾略特波浪规则确定。
 * <ul>
 * <li>第 2 浪的回撤不能越过第 1 浪起点</li>
 * <li>第 4 浪不能进入第 1 浪的价格区间（重叠规则）</li>
 * <li>第 3 浪不能是最短的推动子浪</li>
 * </ul>
 *
 * <p>
 * 该价位可用于设置止损或预警。通过 {@link InvalidationMode}
 * 选择仅采用主要情景、采用高置信度情景中距离最近的价位，或采用激进情景中距离最远的价位。
 *
 * @since 0.22.0
 */
public class ElliottInvalidationLevelIndicator extends CachedIndicator<Num> {

    private final ElliottScenarioIndicator scenarioIndicator;
    private final InvalidationMode mode;

    /**
     * 使用主要情景级别创建一个无效性指标。
     *
     * @param scenarioIndicator 场景数据来源
     * @since 0.22.0
     */
    public ElliottInvalidationLevelIndicator(final ElliottScenarioIndicator scenarioIndicator) {
        this(validatedConfig(scenarioIndicator, InvalidationMode.PRIMARY));
    }

    /**
     * 创建一个具有特定模式的无效化指标。
     *
     * @param scenarioIndicator 场景数据来源
     * @param mode              使用哪种无效化级别
     * @since 0.22.0
     */
    public ElliottInvalidationLevelIndicator(final ElliottScenarioIndicator scenarioIndicator,
            final InvalidationMode mode) {
        this(validatedConfig(scenarioIndicator, mode));
    }

    private ElliottInvalidationLevelIndicator(final Config config) {
        super(config.scenarioIndicator());
        this.scenarioIndicator = config.scenarioIndicator();
        this.mode = config.mode();
    }

    private static Config validatedConfig(final ElliottScenarioIndicator scenarioIndicator,
            final InvalidationMode mode) {
        final BarSeries series = requireSeries(scenarioIndicator);
        final ElliottScenarioIndicator validatedScenarioIndicator = Objects
                .requireNonNull(scenarioIndicator, "scenarioIndicator")
                .copy();
        final InvalidationMode validatedMode = Objects.requireNonNull(mode, "mode");
        return new Config(series, validatedScenarioIndicator, validatedMode);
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
        final ElliottScenarioSet scenarioSet = scenarioIndicator.getValue(index);

        return switch (mode) {
        case PRIMARY -> calculatePrimaryInvalidation(scenarioSet);
        case CONSERVATIVE -> calculateConservativeInvalidation(scenarioSet, index);
        case AGGRESSIVE -> calculateAggressiveInvalidation(scenarioSet, index);
        };
    }

    @Override
    public int getCountOfUnstableBars() {
        return scenarioIndicator.getCountOfUnstableBars();
    }

    private Num calculatePrimaryInvalidation(final ElliottScenarioSet scenarioSet) {
        return scenarioSet.base().map(ElliottScenario::invalidationPrice).orElse(NaN);
    }

    /**
     * 计算所有高置信度场景下的保守（最严格）无效等级。
     *
     * <p>
     * 无论是看涨还是看跌情景，都会分别进行组合（看涨：最高无效值；看跌：最低值），然后选择最接近 {@code index}
     * 收盘价的组合。当只有单一方向时，其组合将直接返回。
     *
     * @param scenarioSet 需要折叠的场景
     * @param index       K 线索引提供了收盘价的参考。
     * @return 最严格的无效级别，或者 NaN，当没有情景具有可用的无效级别时。
     * @since 0.24.2
     */
    Num calculateConservativeInvalidation(final ElliottScenarioSet scenarioSet, final int index) {
        final List<ElliottScenario> scenarios = scenarioSet.all();
        if (scenarios.isEmpty()) {
            return NaN;
        }

        final Num reference = getBarSeries().getBar(index).getClosePrice();
        return selectAcrossDirections(foldDirectionalInvalidations(scenarios, true, true),
                foldDirectionalInvalidations(scenarios, false, true), reference, false);
    }

    /**
     * 计算所有情景下的最宽无效区间。
     *
     * <p>
     * 无论是看涨还是看跌情景，都分别进行折叠处理（看涨：最低无效值；看跌：最高值），然后选择距离收盘价 {@code index}
     * 最远的那部分数值。当只有单一方向时，其折叠后的数值直接返回。
     *
     * @param scenarioSet 需要折叠的场景
     * @param index       K 线索引提供了收盘价的参考。
     * @return 最宽的无效区间，或者在没有可用无效区间的情况下，为 NaN。
     * @since 0.24.2
     */
    Num calculateAggressiveInvalidation(final ElliottScenarioSet scenarioSet, final int index) {
        final List<ElliottScenario> scenarios = scenarioSet.all();
        if (scenarios.isEmpty()) {
            return NaN;
        }

        final Num reference = getBarSeries().getBar(index).getClosePrice();
        return selectAcrossDirections(foldDirectionalInvalidations(scenarios, true, false),
                foldDirectionalInvalidations(scenarios, false, false), reference, true);
    }

    /**
     * 将情景的无效级别向一个方向折叠
     *
     * <p>
     * 对于保守型交易策略，返回的级别是该方向的最紧止损点（看涨：最高的无效值，看跌：最低值）；对于激进型交易策略，则是最宽的止损点（看涨：最低值，看跌：最高值）。保守型交易策略还需要高置信度的情况。没有已知方向或具有
     * NaN 无效值的情形将被忽略。
     *
     * @param scenarios        需要折叠的场景
     * @param bullishDirection {@code true} 代表看涨情景的无效化，{@code false} 代表看跌情景的无效化
     * @param conservative     {@code true} 代表保守的（最严格的）折叠策略，{@code false}
     *                         代表激进的（最宽的）折叠策略。
     * @return 折叠无效级别，或在没有匹配场景时称为 {@code null}。
     * @since 0.24.2
     */
    static Num foldDirectionalInvalidations(final List<ElliottScenario> scenarios, final boolean bullishDirection,
            final boolean conservative) {
        Num folded = null;
        for (final ElliottScenario scenario : scenarios) {
            if (conservative && !scenario.isHighConfidence()) {
                continue;
            }
            if (!scenario.hasKnownDirection() || scenario.isBullish() != bullishDirection) {
                continue;
            }
            final Num invalidation = scenario.invalidationPrice();
            if (Num.isNaNOrNull(invalidation)) {
                continue;
            }

            final boolean takeMax = bullishDirection == conservative;
            folded = folded == null ? invalidation : takeMax ? folded.max(invalidation) : folded.min(invalidation);
        }
        return folded;
    }

    /**
     * 根据与价格参考的距离，选择两个方向无效级别中的一个。
     *
     * <p>
     * 当两个级别都存在时，距离参考点最近的级别会被选为最紧密的选择，而距离参考点最远的级别则会被选为最宽松的选择。如果距离相等，或者参考点无法使用（即
     * NaN/空值），则会被选为看涨级别，以实现确定性行为。
     *
     * @param bullish      看涨情景的失效价位，可能为 {@code null}
     * @param bearish      看跌情景的失效价位，可能为 {@code null}
     * @param reference    用于衡量距离的价格指标
     * @param preferWidest {@code true} 倾向于选择最远的水平，{@code false} 则选择最近的水平。
     * @return 选定的级别，或者当两个级别均为 {@code null} 时，为 NaN
     * @since 0.24.2
     */
    static Num selectAcrossDirections(final Num bullish, final Num bearish, final Num reference,
            final boolean preferWidest) {
        return selectDirectionalAcrossDirections(bullish, bearish, reference, preferWidest).level();
    }

    /**
     * 选择两个方向无效级别中的一个，并报告该级别是从哪一侧倒下的。
     *
     * <p>
     * 选择遵循与 {@link #selectAcrossDirections} 相同的规则；返回的数据让
     * {@link #distanceToInvalidation} 保持原始方向的符号约定，因此，一个交叉边界会报告一个负距离，而不是通过相反的方向重新读取。
     *
     * @param bullish      看涨情景的失效价位，可能为 {@code null}
     * @param bearish      看跌情景的失效价位，可能为 {@code null}
     * @param reference    用于衡量距离的价格指标
     * @param preferWidest {@code true} 倾向于选择最远的水平，{@code false} 则选择最近的水平。
     * @return 选定的水平线及其起始侧；当两个水平线都位于 {@code null} 时，该水平线被标记为 NaN，且侧边默认为看涨
     * @since 0.24.2
     */
    static DirectionalSelection selectDirectionalAcrossDirections(final Num bullish, final Num bearish,
            final Num reference, final boolean preferWidest) {
        if (bullish == null && bearish == null) {
            return new DirectionalSelection(NaN, true);
        }
        if (bullish == null) {
            return new DirectionalSelection(bearish, false);
        }
        if (bearish == null) {
            return new DirectionalSelection(bullish, true);
        }
        if (Num.isNaNOrNull(reference)) {
            return new DirectionalSelection(bullish, true);
        }

        final Num bullishDistance = bullish.minus(reference).abs();
        final Num bearishDistance = bearish.minus(reference).abs();
        final boolean takeBearish = preferWidest ? bearishDistance.isGreaterThan(bullishDistance)
                : bullishDistance.isGreaterThan(bearishDistance);
        return takeBearish ? new DirectionalSelection(bearish, false) : new DirectionalSelection(bullish, true);
    }

    /**
     * 一个折叠无效的等级，以及其被折叠的边界。
     *
     * @param level   选定的无效等级
     * @param bullish {@code true} 当该水平线来自上涨趋势时
     * @since 0.24.2
     */
    record DirectionalSelection(Num level, boolean bullish) {
    }

    /**
     * 检查给定价格是否会使主要情景无效。
     *
     * @param index K 线索引
     * @param price 价格测试
     * @return {@code true} 如果价格无法验证主要情景；如果不存在主要情景或者其方向未知，则返回 {@code false}
     * @since 0.22.0
     */
    public boolean isInvalidated(final int index, final Num price) {
        final Optional<ElliottScenario> primary = scenarioIndicator.primaryScenario(index);
        return primary.filter(ElliottScenario::hasKnownDirection)
                .map(scenario -> scenario.isInvalidatedBy(price))
                .orElse(false);
    }

    /**
     * 获取当前价格与无效水平之间的距离。
     *
     * @param index        K 线索引
     * @param currentPrice 当前价格
     * @return 失效距离（正值表示仍然有效）；如果不存在主要情景或其主要方向未知，则返回 NaN
     * @since 0.22.0
     */
    public Num distanceToInvalidation(final int index, final Num currentPrice) {
        final Num invalidation = getValue(index);
        if (Num.isNaNOrNull(invalidation) || Num.isNaNOrNull(currentPrice)) {
            return NaN;
        }

        final Optional<ElliottScenario> primary = scenarioIndicator.primaryScenario(index);
        if (primary.isEmpty() || !primary.get().hasKnownDirection()) {
            return NaN;
        }

        // 主模式遵循主场景的方向。折叠模式则遵循所选层级折叠时的方向，因此交叉边界会报告负距离，而不是将符号翻转到相反的一侧。
        final boolean bullish = mode == InvalidationMode.PRIMARY ? primary.get().isBullish()
                : selectedSideBullish(index);

        // 对于看涨行情，距离为当前值减去无效值（如果大于当前值则结果为正值）
        // 对于看跌情况，距离 = 无效值 - 当前值（如果低于无效值，则为正数）
        if (bullish) {
            return currentPrice.minus(invalidation);
        } else {
            return invalidation.minus(currentPrice);
        }
    }

    /**
     * 确定在非主要模式下，导致 {@code index} 处无效性的那一方，使用与级别选择相同的收盘价参考。
     *
     * @param index K 线索引
     * @return {@code true} 当所选级别来自看涨形态时
     */
    private boolean selectedSideBullish(final int index) {
        final List<ElliottScenario> scenarios = scenarioIndicator.getValue(index).all();
        final boolean conservative = mode == InvalidationMode.CONSERVATIVE;
        final Num reference = getBarSeries().getBar(index).getClosePrice();
        return selectDirectionalAcrossDirections(foldDirectionalInvalidations(scenarios, true, conservative),
                foldDirectionalInvalidations(scenarios, false, conservative), reference, !conservative).bullish();
    }

    /**
     * 用于选择使用哪个无效级别的模式
     *
     * @since 0.22.0
     */
    public enum InvalidationMode {
        /**
         * 使用主要情景的无效化级别。
         */
        PRIMARY,

        /**
         * 在高置信度场景下，采用最保守的无效化策略。
         */
        CONSERVATIVE,

        /**
         * 使用最激进的无效化策略——价格必须使所有情景都无效。
         */
        AGGRESSIVE
    }

    ElliottInvalidationLevelIndicator copy() {
        return new ElliottInvalidationLevelIndicator(new Config(getBarSeries(), scenarioIndicator.copy(), mode));
    }

    private record Config(BarSeries series, ElliottScenarioIndicator scenarioIndicator, InvalidationMode mode) {
    }
}
