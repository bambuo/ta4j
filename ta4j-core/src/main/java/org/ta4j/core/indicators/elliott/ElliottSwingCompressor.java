/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 用于后处理波段序列的实用功能。
 *
 * <p>
 * 该压缩器会移除或合并不符合最小振幅或最小 K 线长度限制的波动。在计数波浪或生成场景时，尤其是在波浪检测存在噪声或高频的情况下，使用此功能可以减少噪声。
 *
 * <p>
 * 在基于阈值的过滤之后，具有相同方向的相邻波动会被合并为一次主要的波动。这样可以保留在后续的艾略特序列生成过程中预期的交替枢轴点，同时过滤掉那些较小的逆趋势波动。
 *
 * <p>
 * 这个类别不会自行检测波动；它是基于 {@link ElliottSwingIndicator} 或
 * {@link org.ta4j.core.analysis.elliott.swing.SwingDetector} 的输出来运作的。
 *
 * @since 0.22.0
 */
public class ElliottSwingCompressor {

    private final Num minimumAmplitude;
    private final int minimumLength;

    /**
     * 该工具会创建一个不进行过滤的压缩器（即保留所有波动）。
     *
     * @since 0.22.0
     */
    public ElliottSwingCompressor() {
        this(new Config(null, 0));
    }

    /**
     * 创建一个具有绝对价格和 K 线长度阈值的压缩器。
     * <p>
     * 这是用于创建具有明确阈值的压缩器的主要构造方法。摆动必须同时满足最小振幅（绝对价格差异）和最小 K 线长度的要求。
     *
     * @param minimumAmplitude 波段必须达到这个绝对价格 Delta 才能被保留（可以设置 {@code null} 来禁用振幅过滤）
     * @param minimumBars      波段幅度必须至少涵盖这么多根 K 线才能被保留。
     * @since 0.22.0
     */
    public ElliottSwingCompressor(final Num minimumAmplitude, final int minimumBars) {
        this(validatedConfig(minimumAmplitude, minimumBars));
    }

    private ElliottSwingCompressor(final Config config) {
        this.minimumAmplitude = config.minimumAmplitude();
        this.minimumLength = config.minimumLength();
    }

    private static Config validatedConfig(final Num minimumAmplitude, final int minimumBars) {
        if (minimumBars < 0) {
            throw new IllegalArgumentException("minimumBars must be non-negative");
        }
        return new Config(minimumAmplitude, minimumBars);
    }

    /**
     * 使用价格指标对相对价格进行过滤，创建压缩器。
     * <p>
     * 这个便捷构造方法创建了一个压缩器，该压缩器根据当前价格与指标中结束索引处的价格百分比来过滤波动。振幅阈值计算为指标系列中结束索引处的价格百分比，使其能够与资产的价格水平相适应。
     *
     * @param indicator  用于确定当前价格环境的价格指标
     * @param percentage 当前价格占 {@link ReturnRepresentation#DECIMAL decimal
     *                   format}中最低振幅阈值的百分比（例如，1%对应 0.01，0.5%对应 0.005）
     * @param minBars    一个波段趋势必须跨越的最小 K 线数，用于保留数据
     * @since 0.22.0
     */
    public ElliottSwingCompressor(final Indicator<Num> indicator, final double percentage, final int minBars) {
        this(validatedConfig(indicator, percentage, minBars));
    }

    private static Config validatedConfig(final Indicator<Num> indicator, final double percentage, final int minBars) {
        final Indicator<Num> validatedIndicator = Objects.requireNonNull(indicator, "indicator cannot be null");
        if (percentage <= 0.0 || percentage > 1.0) {
            throw new IllegalArgumentException("percentage must be in range (0.0, 1.0]");
        }
        if (minBars < 0) {
            throw new IllegalArgumentException("minBars must be non-negative");
        }
        BarSeries series = validatedIndicator.getBarSeries();
        if (series.isEmpty()) {
            throw new IllegalArgumentException("series cannot be empty");
        }
        int endIndex = series.getEndIndex();
        Num currentPrice = validatedIndicator.getValue(endIndex);
        Num minimumAmplitude = currentPrice.multipliedBy(series.numFactory().numOf(percentage));
        return new Config(minimumAmplitude, minBars);
    }

    /**
     * 创建一个基于相对价格过滤的压缩器（当前价格的 1%，至少 2 根 K 线）。
     * <p>
     * 这个便捷构造方法创建了一个压缩器，该压缩器根据当前价格的 1%以及 2
     * 个周期长度的阈值来过滤波段波动。这是艾略特波浪分析中的常见配置，可以过滤掉较小的价格波动和单个周期的异常波动，同时保留有意义的波段结构。
     * <p>
     * 振幅阈值的计算方法是取该系列结束时的收盘价的 1%，这样就能与资产的价格水平相匹配。 例如，对于 BTC 在$30,000
     * 的价格，阈值为$300；在$60,000 的价格，阈值为$600。
     *
     * @param series 用于确定当前价格背景的 K 线序列
     * @since 0.22.0
     */
    public ElliottSwingCompressor(final BarSeries series) {
        this(validatedConfig(series));
    }

    private static Config validatedConfig(final BarSeries series) {
        BarSeries validatedSeries = Objects.requireNonNull(series, "series cannot be null");
        if (validatedSeries.isEmpty()) {
            throw new IllegalArgumentException("series cannot be empty");
        }
        ClosePriceIndicator closePrice = new ClosePriceIndicator(validatedSeries);
        int endIndex = validatedSeries.getEndIndex();
        Num currentPrice = closePrice.getValue(endIndex);
        Num minimumAmplitude = currentPrice.multipliedBy(validatedSeries.numFactory().numOf(0.01));
        return new Config(minimumAmplitude, 2);
    }

    /**
     * 根据配置的阈值，过滤掉提供的波动。
     *
     * @param swings 原始波段序列
     * @return 不可修改的过滤视图
     * @since 0.22.0
     */
    public List<ElliottSwing> compress(final List<ElliottSwing> swings) {
        Objects.requireNonNull(swings, "swings cannot be null");
        if (swings.isEmpty()) {
            return List.of();
        }
        final List<ElliottSwing> filtered = new ArrayList<>(swings.size());
        for (final ElliottSwing swing : swings) {
            if (swing == null) {
                continue;
            }
            if (minimumAmplitude != null && swing.amplitude().isLessThan(minimumAmplitude)) {
                continue;
            }
            if (minimumLength > 0 && swing.length() < minimumLength) {
                continue;
            }
            filtered.add(swing);
        }
        if (filtered.isEmpty()) {
            return List.of();
        }
        return Collections.unmodifiableList(collapseAdjacentSameDirection(filtered));
    }

    private List<ElliottSwing> collapseAdjacentSameDirection(final List<ElliottSwing> swings) {
        if (swings.size() < 2) {
            return swings;
        }

        final List<ElliottSwing> collapsed = new ArrayList<>(swings.size());
        ElliottSwing current = swings.getFirst();
        for (int index = 1; index < swings.size(); index++) {
            final ElliottSwing candidate = swings.get(index);
            if (current.isRising() == candidate.isRising()) {
                current = mergeSameDirectionCluster(current, candidate);
                continue;
            }
            collapsed.add(current);
            current = candidate;
        }
        collapsed.add(current);
        return collapsed;
    }

    private ElliottSwing mergeSameDirectionCluster(final ElliottSwing current, final ElliottSwing candidate) {
        if (current.isRising()) {
            if (candidate.toPrice().isGreaterThan(current.toPrice())
                    || candidate.toPrice().isEqual(current.toPrice())) {
                return new ElliottSwing(current.fromIndex(), candidate.toIndex(), current.fromPrice(),
                        candidate.toPrice(), current.degree());
            }
            return current;
        }
        if (candidate.toPrice().isLessThan(current.toPrice()) || candidate.toPrice().isEqual(current.toPrice())) {
            return new ElliottSwing(current.fromIndex(), candidate.toIndex(), current.fromPrice(), candidate.toPrice(),
                    current.degree());
        }
        return current;
    }

    private record Config(Num minimumAmplitude, int minimumLength) {
    }
}
