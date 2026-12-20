/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.drawdown;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.SplittableRandom;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.CashFlow;
import org.ta4j.core.analysis.EquityCurveMode;
import org.ta4j.core.analysis.OpenPositionHandling;
import org.ta4j.core.criteria.AbstractEquityCurveSettingsCriterion;
import org.ta4j.core.criteria.Statistics;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 通过随机重新排序过去的交易，并将它们的资产路径拼接在一起，来估计最大回撤的范围。
 * <p>
 * 指标值取自模拟的减仓分布（默认为第 95 百分位）。
 *
 * <p>
 * <b>未平仓头寸：</b> 在使用 {@link EquityCurveMode#MARK_TO_MARKET}
 * 时，{@link OpenPositionHandling}
 * 的设置决定了未平仓头寸是否会影响模拟的回撤幅度。{@link EquityCurveMode#REALIZED} 无论要求如何处理，都会忽略未平仓头寸。
 *
 * <pre>{@code
 * MonteCarloMaximumDrawdownCriterion markToMarket = new MonteCarloMaximumDrawdownCriterion(
 *         EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET);
 * MonteCarloMaximumDrawdownCriterion ignoreOpen = new MonteCarloMaximumDrawdownCriterion(
 *         EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.IGNORE);
 * }</pre>
 *
 * @since 0.19
 */
public class MonteCarloMaximumDrawdownCriterion extends AbstractEquityCurveSettingsCriterion {

    private final int iterations;
    private final Integer pathBlocks;
    private final Supplier<RandomGenerator> randomSupplier;
    private final Statistics statistics;
    private final MaximumDrawdownCriterion maximumDrawdownCriterion;

    /**
     * 默认构造方法返回第 95 百分位数。
     *
     * @since 0.19
     */
    public MonteCarloMaximumDrawdownCriterion() {
        this(10_000, null, () -> new SplittableRandom(42L), Statistics.P95, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 默认构造方法根据给定的权益曲线模式返回第 95 百分位数。
     *
     * @param equityCurveMode 用于回撤模拟的权益曲线模式
     * @since 0.22.2
     */
    public MonteCarloMaximumDrawdownCriterion(EquityCurveMode equityCurveMode) {
        this(10_000, null, () -> new SplittableRandom(42L), Statistics.P95, equityCurveMode,
                OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 默认构造方法使用给定的持仓处理方式，返回第 95 百分位数。
     *
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public MonteCarloMaximumDrawdownCriterion(OpenPositionHandling openPositionHandling) {
        this(10_000, null, () -> new SplittableRandom(42L), Statistics.P95, EquityCurveMode.MARK_TO_MARKET,
                openPositionHandling);
    }

    /**
     * 构造方法。
     *
     * @param iterations 需要运行的随机模拟次数
     * @param pathBlocks 在每条模拟路径中包含的交易数量（{@code null} = 使用样本中的交易数量）
     * @param seed       可复现性的随机种子
     * @param statistics 要返回的模拟回撤的摘要统计信息
     * @since 0.19
     */
    public MonteCarloMaximumDrawdownCriterion(int iterations, Integer pathBlocks, long seed, Statistics statistics) {
        this(iterations, pathBlocks, () -> new SplittableRandom(seed), statistics, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 构造方法。
     *
     * @param iterations      需要运行的随机模拟次数
     * @param pathBlocks      在每条模拟路径中包含的交易数量（{@code null} = 使用样本中的交易数量）
     * @param seed            可复现性的随机种子
     * @param statistics      要返回的模拟回撤的摘要统计信息
     * @param equityCurveMode 用于回撤模拟的权益曲线模式
     * @since 0.22.2
     */
    public MonteCarloMaximumDrawdownCriterion(int iterations, Integer pathBlocks, long seed, Statistics statistics,
            EquityCurveMode equityCurveMode) {
        this(iterations, pathBlocks, () -> new SplittableRandom(seed), statistics, equityCurveMode,
                OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 构造方法。
     *
     * @param iterations           需要运行的随机模拟次数
     * @param pathBlocks           在每条模拟路径中包含的交易数量（{@code null} = 使用样本中的交易数量）
     * @param seed                 可复现性的随机种子
     * @param statistics           要返回的模拟回撤的摘要统计信息
     * @param equityCurveMode      用于回撤模拟的权益曲线模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public MonteCarloMaximumDrawdownCriterion(int iterations, Integer pathBlocks, long seed, Statistics statistics,
            EquityCurveMode equityCurveMode, OpenPositionHandling openPositionHandling) {
        this(iterations, pathBlocks, () -> new SplittableRandom(seed), statistics, equityCurveMode,
                openPositionHandling);
    }

    /**
     * 构造方法，可用于提供一个自定义的随机数生成器。
     *
     * @param iterations     需要运行的随机模拟次数
     * @param pathBlocks     在每条模拟路径中包含的交易数量（{@code null} = 使用样本中的交易数量）
     * @param randomSupplier 用于模拟的随机生成器的提供者。
     * @param statistics     要返回的模拟回撤的摘要统计信息
     * @since 0.19
     */
    public MonteCarloMaximumDrawdownCriterion(int iterations, Integer pathBlocks,
            Supplier<RandomGenerator> randomSupplier, Statistics statistics) {
        this(iterations, pathBlocks, randomSupplier, statistics, EquityCurveMode.MARK_TO_MARKET,
                OpenPositionHandling.MARK_TO_MARKET);
    }

    /**
     * 构造方法，可用于提供一个自定义的随机数生成器。
     *
     * @param iterations           需要运行的随机模拟次数
     * @param pathBlocks           在每条模拟路径中包含的交易数量（{@code null} = 使用样本中的交易数量）
     * @param randomSupplier       用于模拟的随机生成器的提供者。
     * @param statistics           要返回的模拟回撤的摘要统计信息
     * @param equityCurveMode      用于回撤模拟的权益曲线模式
     * @param openPositionHandling 未平仓头寸的处理方式
     * @since 0.22.2
     */
    public MonteCarloMaximumDrawdownCriterion(int iterations, Integer pathBlocks,
            Supplier<RandomGenerator> randomSupplier, Statistics statistics, EquityCurveMode equityCurveMode,
            OpenPositionHandling openPositionHandling) {
        super(equityCurveMode, openPositionHandling);
        this.iterations = iterations;
        this.pathBlocks = pathBlocks;
        this.randomSupplier = randomSupplier;
        this.statistics = statistics;
        this.maximumDrawdownCriterion = new MaximumDrawdownCriterion(this.equityCurveMode, this.openPositionHandling);
    }

    /**
     * 返回配置的模拟决策路径数量。
     *
     * @return 模拟次数
     * @since 0.29.1
     */
    public int getIterations() {
        return iterations;
    }

    /**
     * 返回每条路径中配置的采样交易块数量。
     *
     * @return 块计数，或者当每条路径使用观察到的交易计数时为空值
     * @since 0.29.1
     */
    public OptionalInt getPathBlocks() {
        return pathBlocks == null ? OptionalInt.empty() : OptionalInt.of(pathBlocks);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.19
     */
    @Override
    public Num calculate(BarSeries series, Position position) {
        if (position == null || !position.isClosed()) {
            return series.numFactory().zero();
        }
        return maximumDrawdownCriterion.calculate(series, position);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.19
     */
    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        List<List<Num>> blocks = buildBlocks(series, tradingRecord);
        if (blocks.size() < 3) {
            return maximumDrawdownCriterion.calculate(series, tradingRecord);
        }
        int blocksPerPath = pathBlocks != null ? pathBlocks : blocks.size();
        RandomGenerator random = randomSupplier.get();
        Num[] maxDrawdowns = new Num[iterations];
        NumFactory numFactory = series.numFactory();
        Num one = numFactory.one();
        for (int iteration = 0; iteration < iterations; iteration++) {
            Num equity = one;
            Num peak = one;
            Num maxDrawdown = numFactory.zero();
            for (int blockIndex = 0; blockIndex < blocksPerPath; blockIndex++) {
                List<Num> block = blocks.get(random.nextInt(blocks.size()));
                for (Num relativeReturn : block) {
                    equity = equity.multipliedBy(one.plus(relativeReturn));
                    if (equity.isGreaterThan(peak)) {
                        peak = equity;
                    } else {
                        Num drawdown = peak.minus(equity).dividedBy(peak);
                        if (drawdown.isGreaterThan(maxDrawdown)) {
                            maxDrawdown = drawdown;
                        }
                    }
                }
            }
            maxDrawdowns[iteration] = maxDrawdown;
        }
        return statistics.calculate(numFactory, maxDrawdowns);
    }

    private List<List<Num>> buildBlocks(BarSeries series, TradingRecord record) {
        List<List<Num>> blocks = new ArrayList<>();
        CashFlow cashFlow = new CashFlow(series, record, equityCurveMode, openPositionHandling);
        Num one = series.numFactory().one();
        for (Position position : record.getContainedPositions(series)) {
            if (!position.isClosed()) {
                continue;
            }
            // 区块仅覆盖现金流捕获的窗口：在收益出现之前修剪出的 K 线，以及之后从未被计价的 K 线。
            int blockStart = Math.max(position.getEntry().getIndex(), cashFlow.getBeginIndex());
            int blockEnd = Math.min(position.getExit().getIndex(), cashFlow.getEndIndex());
            if (blockEnd < blockStart) {
                continue;
            }
            List<Num> block = new ArrayList<>();
            // 窗口的基线包括从已清理的持仓中获得的损益，但不包括第一个时段内的损益：这一结果与其他区块的收益率类似。
            Num previousEquity = blockStart == cashFlow.getBeginIndex() ? cashFlow.getBaselineValue()
                    : cashFlow.getValue(blockStart - 1);
            for (long cursor = blockStart; cursor <= blockEnd; cursor++) {
                int i = (int) cursor;
                Num currentEquity = cashFlow.getValue(i);
                block.add(currentEquity.dividedBy(previousEquity).minus(one));
                previousEquity = currentEquity;
            }
            if (!block.isEmpty()) {
                blocks.add(block);
            }
        }
        return blocks;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.19
     */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isLessThan(criterionValue2);
    }

}
