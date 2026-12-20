/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.portfolio;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.analysis.WeightedValue;
import org.ta4j.core.num.DecimalNumFactory;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 投资组合回测使用的静态目标权重，仅支持做多。
 * <p>
 * 权重表示各资产占投资组合总价值的比例，{@code 0.6} 表示 60%。权重之和可以小于 {@code 1}，余下部分作为现金的目标权重。
 * 为避免使用杠杆，权重之和不得超过 {@code 1}。未列入配置的 {@link PortfolioSeries}
 * 资产的目标权重为零，首次再平衡时将卖出这些资产。
 * </p>
 * <p>
 * 配置只保存目标数据，不决定回测采用的数值类型。权重以 {@code DecimalNum} 精确存储，
 * {@link PortfolioSeriesManager} 运行时使用 {@link PortfolioSeries} 的数值工厂进行转换。 若权重为
 * {@code Num}，可通过 {@code num.bigDecimalValue()} 或
 * {@link #PortfolioAllocation(List)} 传入。
 * </p>
 *
 * <pre>{@code
 * PortfolioAllocation sixtyForty = new PortfolioAllocation(Map.of("SPY", 0.6, "TLT", 0.4));
 * PortfolioAllocation equityAndCash = new PortfolioAllocation(Map.of("SPY", 0.6)); // 保留 40% 现金
 * }</pre>
 *
 * @since 0.25.1
 */
public final class PortfolioAllocation {

    private static final NumFactory NUM_FACTORY = DecimalNumFactory.getInstance();

    private final Map<String, Num> targetWeights;
    private final Num totalWeight;
    private final Num zero;
    private final Num one;

    /**
     * 根据直接给出的目标权重创建配置，例如 {@code Map.of("SPY", 0.6, "TLT", 0.3)}。
     * <p>
     * 按十进制表示精确转换各权重。运行回测时，再通过投资组合的数值工厂将其转换为相应的数值类型。
     * </p>
     *
     * @param targetWeights 以资产名称为键的目标权重，保留原有迭代顺序
     * @since 0.25.1
     */
    public PortfolioAllocation(Map<String, ? extends Number> targetWeights) {
        this(numWeights(targetWeights));
    }

    /**
     * 将相对权重归一化，使总和恰好等于 {@code 1}，生成满仓配置。
     *
     * @param weightedAssets 资产的相对权重，同一资产出现多次时将权重相加
     * @since 0.25.1
     */
    public PortfolioAllocation(List<WeightedValue<String>> weightedAssets) {
        this(normalizedTargetWeights(weightedAssets));
    }

    private PortfolioAllocation(LinkedHashMap<String, Num> targetWeights) {
        if (targetWeights.isEmpty()) {
            throw new IllegalArgumentException("targetWeights must not be empty");
        }

        Map<String, Num> normalizedWeights = new LinkedHashMap<>();
        Num normalizedTotalWeight = NUM_FACTORY.zero();
        for (Map.Entry<String, Num> entry : targetWeights.entrySet()) {
            String asset = requireAsset(entry.getKey());
            Num weight = normalizeWeight(asset, entry.getValue());
            normalizedWeights.put(asset, weight);
            normalizedTotalWeight = normalizedTotalWeight.plus(weight);
        }

        Num unitWeight = NUM_FACTORY.one();
        if (normalizedTotalWeight.isGreaterThan(unitWeight.plus(NUM_FACTORY.epsilon()))) {
            throw new IllegalArgumentException("sum of target weights must be <= 1 but was " + normalizedTotalWeight);
        }
        if (normalizedTotalWeight.isGreaterThan(unitWeight)) {
            // 吸收表示噪声，例如用双精度数学表示 0.1 + 0.2 + 0.7。
            for (Map.Entry<String, Num> entry : normalizedWeights.entrySet()) {
                entry.setValue(entry.getValue().dividedBy(normalizedTotalWeight));
            }
            normalizedTotalWeight = unitWeight;
        }

        this.targetWeights = Collections.unmodifiableMap(normalizedWeights);
        this.totalWeight = normalizedTotalWeight;
        this.zero = NUM_FACTORY.zero();
        this.one = unitWeight;
    }

    /**
     * @return 按配置顺序排列的目标权重
     * @since 0.25.1
     */
    public Map<String, Num> getTargetWeights() {
        return targetWeights;
    }

    /**
     * 返回指定资产的目标权重，未配置该资产时返回零。
     *
     * @param asset 资产名称
     * @return 目标权重，以占投资组合总价值的比例表示
     * @since 0.25.1
     */
    public Num getTargetWeight(String asset) {
        return targetWeights.getOrDefault(requireAsset(asset), zero);
    }

    /**
     * @return 所有资产的目标权重之和
     * @since 0.25.1
     */
    public Num getTotalWeight() {
        return totalWeight;
    }

    /**
     * @return 现金目标权重（{@code 1 - totalWeight}）
     * @since 0.25.1
     */
    public Num getCashWeight() {
        return one.minus(totalWeight);
    }

    /**
     * @return 列出各资产目标权重及现金权重的简要说明
     */
    @Override
    public String toString() {
        StringBuilder text = new StringBuilder("PortfolioAllocation{");
        for (Map.Entry<String, Num> entry : targetWeights.entrySet()) {
            text.append(entry.getKey()).append('=').append(entry.getValue()).append(", ");
        }
        return text.append("cash=").append(getCashWeight()).append('}').toString();
    }

    private static LinkedHashMap<String, Num> numWeights(Map<String, ? extends Number> targetWeights) {
        Objects.requireNonNull(targetWeights, "targetWeights");
        LinkedHashMap<String, Num> weights = new LinkedHashMap<>();
        for (Map.Entry<String, ? extends Number> entry : targetWeights.entrySet()) {
            String asset = requireAsset(entry.getKey());
            Number weight = Objects.requireNonNull(entry.getValue(), "weight for " + asset);
            try {
                // 十进制转换能够保留双精度范围之外的有限值。
                weights.put(asset, NUM_FACTORY.numOf(weight));
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("target weight must be finite for asset " + asset, exception);
            }
        }
        return weights;
    }

    private static LinkedHashMap<String, Num> normalizedTargetWeights(List<WeightedValue<String>> weightedAssets) {
        Objects.requireNonNull(weightedAssets, "weightedAssets");
        if (weightedAssets.isEmpty()) {
            throw new IllegalArgumentException("weightedAssets must not be empty");
        }

        List<WeightedValue<String>> validatedWeights = new ArrayList<>(weightedAssets.size());
        for (WeightedValue<String> weightedAsset : weightedAssets) {
            Objects.requireNonNull(weightedAsset, "weightedAssets must not contain null entries");
            String asset = requireAsset(weightedAsset.value());
            validatedWeights.add(new WeightedValue<>(asset, normalizeWeight(asset, weightedAsset.weight())));
        }
        LinkedHashMap<String, Num> normalizedWeights = new LinkedHashMap<>();
        for (WeightedValue<String> weightedAsset : WeightedValue.normalizeWeights(validatedWeights, NUM_FACTORY)) {
            normalizedWeights.merge(weightedAsset.value(), weightedAsset.weight(), Num::plus);
        }
        return normalizedWeights;
    }

    private static String requireAsset(String asset) {
        Objects.requireNonNull(asset, "asset");
        if (asset.isBlank()) {
            throw new IllegalArgumentException("asset must not be blank");
        }
        return asset;
    }

    private static Num normalizeWeight(String asset, Num weight) {
        Objects.requireNonNull(weight, "weight for " + asset);
        if (!Num.isFinite(weight)) {
            throw new IllegalArgumentException("target weight must be finite for asset " + asset);
        }
        if (weight.isNegative()) {
            throw new IllegalArgumentException("target weight must be >= 0 for asset " + asset);
        }
        return NUM_FACTORY.numOf(weight.bigDecimalValue());
    }
}
