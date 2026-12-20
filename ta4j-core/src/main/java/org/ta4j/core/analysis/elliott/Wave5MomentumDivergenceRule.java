/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.Num;

/**
 * 当第五波价格极端与第三波动量读数出现偏差时，会添加软性动量证据。
 */
final class Wave5MomentumDivergenceRule implements RelationshipRule {

    /**
     * 动量指标是系列级别的；工厂的设定取决于被评估的系列，因此一个运行实例可以研究多个序列，而无需默默地读取一个系列的动量值与另一个系列的枢轴点进行比较。
     */
    private final Function<BarSeries, Indicator<Num>> momentumFactory;

    /**
     * 同时保留的系列的上限；研究针对每个参与者评估一个或几个系列。
     */
    private static final int MAX_CACHED_SERIES = 4;

    /**
     * 有边界的
     * LRU，而非普通的映射：每个有边界的指标都会强烈引用其自身的系列，因此弱键永远不会被收集，而无边界的映射则会在运行者的一生中保留每一个被研究的系列。
     */
    private final Map<SeriesKey, Indicator<Num>> boundMomentum = Collections
            .synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<SeriesKey, Indicator<Num>> eldest) {
                    return size() > MAX_CACHED_SERIES;
                }
            });

    Wave5MomentumDivergenceRule(final Indicator<Num> momentum) {
        Objects.requireNonNull(momentum, "momentum");
        final BarSeries boundSeries = momentum.getBarSeries();
        // 固定指标必须绑定到恰好一个系列中。将其交给评估另一个系列的执行者，会导致该资产的 pivots 被分割。
        // 关注第一个资产的动量值；选择快速失败。
        this.momentumFactory = series -> {
            // AbstractIndicator 仅提供其底层序列的只读视图，因此比较方式应为“展开视图”，而非直接对比。
            // 参考文献；与不同系列绑定的指标仍然无法使用。
            if (!IndicatorUtils.isSameSeries(series, boundSeries)) {
                throw new IllegalArgumentException(
                        "fixed momentum indicator is bound to a different series; use the factory constructor");
            }
            return momentum;
        };
    }

    Wave5MomentumDivergenceRule(final Function<BarSeries, Indicator<Num>> momentumFactory) {
        this.momentumFactory = Objects.requireNonNull(momentumFactory, "momentumFactory");
    }

    @Override
    public String id() {
        return "wave5-divergence";
    }

    @Override
    public RuleEvidence evaluate(final TopologyCandidate candidate) {
        return RuleEvidence.unavailable(id(), "momentum rule requires the evaluated series binding");
    }

    @Override
    public RuleEvidence evaluate(final TopologyCandidate candidate, final BarSeries series) {
        // 在针对任何特定序列的工作之前，需要确定其适用性。因此，如果语法中不存在或没有相关的序列绑定，则无法失败——这条规则从未出现过例外情况（例如，一个固定动量指标被绑定到另一个序列，而候选指标的值为
        // CORRECTIVE_3）。
        if (!isApplicable(candidate)) {
            return RuleEvidence.notApplicable(id(), "wave 5 divergence applies only to five-wave grammars");
        }
        if (series == null) {
            return RuleEvidence.unavailable(id(), "momentum rule requires the evaluated series binding");
        }
        final Indicator<Num> momentum = boundMomentum.computeIfAbsent(new SeriesKey(series),
                key -> momentumFactory.apply(key.series()));
        // 一个工厂返回与另一个系列相关联的指标时
        // 将外部动量值插入到该序列的转折点中；失败时快速退出。
        if (!IndicatorUtils.isSameSeries(momentum.getBarSeries(), series)) {
            throw new IllegalArgumentException("momentum factory returned an indicator bound to a different series");
        }

        // Pivot 5 是指第五浪的终点；Pivot 4 是指第四浪的低谷/高点。
        final int wave3Index = candidate.pivots().get(3).pivotIndex();
        final int wave5Index = candidate.pivots().get(5).pivotIndex();
        if (!isAvailableIndex(momentum, wave3Index) || !isAvailableIndex(momentum, wave5Index)) {
            return RuleEvidence.unavailable(id(), "momentum is unavailable at one or more wave endpoints");
        }
        final Num wave3Momentum;
        final Num wave5Momentum;
        try {
            wave3Momentum = momentum.getValue(wave3Index);
            wave5Momentum = momentum.getValue(wave5Index);
        } catch (IndexOutOfBoundsException exception) {
            return RuleEvidence.unavailable(id(), "momentum is missing at one or more wave endpoints");
        }
        // isFinite 而不是 isNaNOrNull：一个无限的 DoubleNum 端点在 NaN 检查中存活下来，但随后会制造出一个分歧
        // 得分为 1 或结果为无穷大/无穷大 = NaN，则终止尝试
        // 证据构建
        if (!Num.isFinite(wave3Momentum) || !Num.isFinite(wave5Momentum)) {
            return RuleEvidence.unavailable(id(), "momentum is missing or non-finite at one or more wave endpoints");
        }

        final Num wave3MomentumValue = wave3Momentum;
        final Num wave5MomentumValue = wave5Momentum;
        final Num wave3Price = candidate.pivots().get(3).price();
        final Num wave5Price = candidate.pivots().get(5).price();
        final List<String> observations = new ArrayList<>(
                List.of("wave 3 momentum=" + wave3MomentumValue, "wave 5 momentum=" + wave5MomentumValue,
                        "wave 3 end price=" + wave3Price, "wave 5 end price=" + wave5Price));
        // 差异谓词及其幅度比例均保持在 Num 范围内
        // 领域；请参见下方的得分分支。
        final boolean divergence = candidate.direction() == WaveDirection.BULLISH
                ? wave5Price.isGreaterThan(wave3Price) && wave5MomentumValue.isLessThan(wave3MomentumValue)
                : wave5Price.isLessThan(wave3Price) && wave5MomentumValue.isGreaterThan(wave3MomentumValue);
        if (!divergence) {
            observations.add("aligned");
            // 规则前提是“分离”；对齐则是一个失败的前提，永远不可能通过，因此+wave5-分离度量是指五个波候选者实际分离的频率。
            return RuleEvidence.fail(id(), observations, "price and momentum are aligned");
        }

        // 发散量级的算术运算仍然存在于活跃的 Num 域中，因此超过双范围的 DecimalNum 级差异不会缩到 NaN 级。
        // 终止研究；只有有限的最终得分才会缩小到双位数。
        final Num momentumMagnitude = wave3MomentumValue.abs();
        final Num magnitudeDifference = wave3MomentumValue.minus(wave5MomentumValue).abs();
        final double score;
        if (momentumMagnitude.isZero()) {
            score = 1.0d;
        } else if (magnitudeDifference.isGreaterThan(momentumMagnitude)) {
            score = 1.0d;
        } else {
            score = magnitudeDifference.dividedBy(momentumMagnitude).doubleValue();
        }
        return RuleEvidence.scored(id(), score, observations, "price and momentum diverge at wave 5");
    }

    private boolean isAvailableIndex(final Indicator<Num> momentum, final int index) {
        final BarSeries series = momentum.getBarSeries();
        // 指标不稳定 K 线从序列开始计数；将其转换为绝对 K 线索引，以便正确处理子序列窗口。
        // 这个和会变得很长：接近整数 MAX_VALUE 时，int 类型的 sum 会返回负数，使得预热区域看起来稳定，并允许 false wave-5
        // 的证据得以通过。溢出必须确保 floor 永远无法达到，永远不可用。
        final long unstableFloor = (long) series.getBeginIndex() + momentum.getCountOfUnstableBars();
        return index >= unstableFloor && index >= series.getBeginIndex() && index <= series.getEndIndex();
    }

    private boolean isApplicable(final TopologyCandidate candidate) {
        return candidate.grammar() == TopologyGrammar.MOTIVE_5 || candidate.grammar() == TopologyGrammar.CYCLE_5_3;
    }

    private record SeriesKey(BarSeries series) {

        @Override
        public boolean equals(final Object other) {
            return other instanceof SeriesKey key && key.series == series;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(series);
        }
    }
}
