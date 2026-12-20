/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.aggregator;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.Bar;
import org.ta4j.core.bars.TimeBarBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 将各个数据条合并成 Renko 砖形图表。
 *
 * <p>
 * 砖块是根据收盘价波动生成的，使用可配置的 {@code boxSize} 来表示。反转趋势需要
 * {@code reversalAmount * boxSize} 的变化。源 K 线必须连续且间距均匀。当多个砖块来自同一源 K
 * 线时，会为第一个产生的砖块附上累计的成交量/数量/成交量，并为同一源 K 线下的其他砖块将这些累计值设置为零。
 *
 * <p>
 * 使用：
 *
 * <pre>{@code
 * BarAggregator renkoAggregator = new RenkoBarAggregator(2.0, 2);
 * List<Bar> renkoBars = renkoAggregator.aggregate(sourceBars);
 * }</pre>
 *
 * @since 0.22.4
 */
public class RenkoBarAggregator implements BarAggregator {

    private enum Direction {
        NONE, UP, DOWN
    }

    private final Number boxSize;
    private final int reversalAmount;

    /**
     * 创建一个具有双砖反转功能的 Renko 聚合器。
     *
     * @param boxSize 由一根 K 线所代表的价格变动
     * @throws NullPointerException     如果 {@code boxSize} 等于 {@code null}
     * @throws IllegalArgumentException 如果 {@code boxSize} 不是有限的正数
     *
     * @since 0.22.4
     */
    public RenkoBarAggregator(Number boxSize) {
        this(validatedConfig(boxSize, 2));
    }

    /**
     * 创建 Renko 聚合器。
     *
     * @param boxSize        由一根 K 线所代表的价格变动
     * @param reversalAmount 反转所需的箱子数量
     * @throws NullPointerException     如果 {@code boxSize} 等于 {@code null}
     * @throws IllegalArgumentException 如果 {@code boxSize} 不是有限的正数，或者如果
     *                                  {@code reversalAmount <= 0}
     *
     * @since 0.22.4
     */
    public RenkoBarAggregator(Number boxSize, int reversalAmount) {
        this(validatedConfig(boxSize, reversalAmount));
    }

    private RenkoBarAggregator(Config config) {
        this.boxSize = config.boxSize();
        this.reversalAmount = config.reversalAmount();
    }

    private static Config validatedConfig(Number boxSize, int reversalAmount) {
        Number validatedBoxSize = BarAggregator.requirePositiveFiniteNumber(boxSize, "boxSize");
        if (reversalAmount <= 0) {
            throw new IllegalArgumentException("reversalAmount must be greater than zero.");
        }
        return new Config(validatedBoxSize, reversalAmount);
    }

    /**
     * 将 K 线汇总为 Renko 砖块。
     *
     * @param bars 按时间顺序排列的源 K 线
     * @return 雷肯砖
     * @throws NullPointerException     如果 {@code bars} 等于 {@code null}
     * @throws IllegalArgumentException 如果源区间分布不均匀或非连续，或者任何源 K 线具有空收盘价
     */
    @Override
    public List<Bar> aggregate(List<Bar> bars) {
        Objects.requireNonNull(bars, "bars");
        List<Bar> renkoBars = new ArrayList<>();
        if (bars.isEmpty()) {
            return renkoBars;
        }

        Duration sourcePeriod = requireEvenIntervals(bars);
        NumFactory numFactory = bars.getFirst().numFactory();
        Num resolvedBoxSize = numFactory.numOf(boxSize);
        Num reversalDistance = resolvedBoxSize.multipliedBy(numFactory.numOf(reversalAmount));
        Num zero = numFactory.zero();

        Num lastBrickClose = requireClosePrice(bars.getFirst(), 0);
        Direction direction = Direction.NONE;
        Num pendingVolume = zero;
        Num pendingAmount = zero;
        long pendingTrades = 0L;
        Instant nextBrickEndTime = bars.getFirst().getEndTime();

        for (int i = 0; i < bars.size(); i++) {
            Bar sourceBar = bars.get(i);
            Num closePrice = requireClosePrice(sourceBar, i);
            if (sourceBar.getVolume() != null) {
                pendingVolume = pendingVolume.plus(sourceBar.getVolume());
            }
            if (sourceBar.getAmount() != null) {
                pendingAmount = pendingAmount.plus(sourceBar.getAmount());
            }
            pendingTrades += sourceBar.getTrades();

            boolean emittedFromCurrentSourceBar = false;

            if (direction == Direction.UP || direction == Direction.NONE) {
                while (closePrice.isGreaterThanOrEqual(lastBrickClose.plus(resolvedBoxSize))) {
                    Num openPrice = lastBrickClose;
                    Num close = lastBrickClose.plus(resolvedBoxSize);
                    Instant brickEndTime = resolveBrickEndTime(sourceBar.getEndTime(), nextBrickEndTime);
                    Num brickVolume = emittedFromCurrentSourceBar ? zero : pendingVolume;
                    Num brickAmount = emittedFromCurrentSourceBar ? zero : pendingAmount;
                    long brickTrades = emittedFromCurrentSourceBar ? 0L : pendingTrades;
                    renkoBars.add(buildBrick(numFactory, sourcePeriod, brickEndTime, openPrice, close, brickVolume,
                            brickAmount, brickTrades));
                    lastBrickClose = close;
                    direction = Direction.UP;
                    nextBrickEndTime = brickEndTime.plus(sourcePeriod);
                    if (!emittedFromCurrentSourceBar) {
                        pendingVolume = zero;
                        pendingAmount = zero;
                        pendingTrades = 0L;
                        emittedFromCurrentSourceBar = true;
                    }
                }
            }

            if (direction == Direction.NONE) {
                while (closePrice.isLessThanOrEqual(lastBrickClose.minus(resolvedBoxSize))) {
                    Num openPrice = lastBrickClose;
                    Num close = lastBrickClose.minus(resolvedBoxSize);
                    Instant brickEndTime = resolveBrickEndTime(sourceBar.getEndTime(), nextBrickEndTime);
                    Num brickVolume = emittedFromCurrentSourceBar ? zero : pendingVolume;
                    Num brickAmount = emittedFromCurrentSourceBar ? zero : pendingAmount;
                    long brickTrades = emittedFromCurrentSourceBar ? 0L : pendingTrades;
                    renkoBars.add(buildBrick(numFactory, sourcePeriod, brickEndTime, openPrice, close, brickVolume,
                            brickAmount, brickTrades));
                    lastBrickClose = close;
                    direction = Direction.DOWN;
                    nextBrickEndTime = brickEndTime.plus(sourcePeriod);
                    if (!emittedFromCurrentSourceBar) {
                        pendingVolume = zero;
                        pendingAmount = zero;
                        pendingTrades = 0L;
                        emittedFromCurrentSourceBar = true;
                    }
                }
            }

            if (direction == Direction.UP && closePrice.isLessThanOrEqual(lastBrickClose.minus(reversalDistance))) {
                while (closePrice.isLessThanOrEqual(lastBrickClose.minus(resolvedBoxSize))) {
                    Num openPrice = lastBrickClose;
                    Num close = lastBrickClose.minus(resolvedBoxSize);
                    Instant brickEndTime = resolveBrickEndTime(sourceBar.getEndTime(), nextBrickEndTime);
                    Num brickVolume = emittedFromCurrentSourceBar ? zero : pendingVolume;
                    Num brickAmount = emittedFromCurrentSourceBar ? zero : pendingAmount;
                    long brickTrades = emittedFromCurrentSourceBar ? 0L : pendingTrades;
                    renkoBars.add(buildBrick(numFactory, sourcePeriod, brickEndTime, openPrice, close, brickVolume,
                            brickAmount, brickTrades));
                    lastBrickClose = close;
                    direction = Direction.DOWN;
                    nextBrickEndTime = brickEndTime.plus(sourcePeriod);
                    if (!emittedFromCurrentSourceBar) {
                        pendingVolume = zero;
                        pendingAmount = zero;
                        pendingTrades = 0L;
                        emittedFromCurrentSourceBar = true;
                    }
                }
            }

            if (direction == Direction.DOWN) {
                while (closePrice.isLessThanOrEqual(lastBrickClose.minus(resolvedBoxSize))) {
                    Num openPrice = lastBrickClose;
                    Num close = lastBrickClose.minus(resolvedBoxSize);
                    Instant brickEndTime = resolveBrickEndTime(sourceBar.getEndTime(), nextBrickEndTime);
                    Num brickVolume = emittedFromCurrentSourceBar ? zero : pendingVolume;
                    Num brickAmount = emittedFromCurrentSourceBar ? zero : pendingAmount;
                    long brickTrades = emittedFromCurrentSourceBar ? 0L : pendingTrades;
                    renkoBars.add(buildBrick(numFactory, sourcePeriod, brickEndTime, openPrice, close, brickVolume,
                            brickAmount, brickTrades));
                    lastBrickClose = close;
                    nextBrickEndTime = brickEndTime.plus(sourcePeriod);
                    if (!emittedFromCurrentSourceBar) {
                        pendingVolume = zero;
                        pendingAmount = zero;
                        pendingTrades = 0L;
                        emittedFromCurrentSourceBar = true;
                    }
                }
                if (closePrice.isGreaterThanOrEqual(lastBrickClose.plus(reversalDistance))) {
                    while (closePrice.isGreaterThanOrEqual(lastBrickClose.plus(resolvedBoxSize))) {
                        Num openPrice = lastBrickClose;
                        Num close = lastBrickClose.plus(resolvedBoxSize);
                        Instant brickEndTime = resolveBrickEndTime(sourceBar.getEndTime(), nextBrickEndTime);
                        Num brickVolume = emittedFromCurrentSourceBar ? zero : pendingVolume;
                        Num brickAmount = emittedFromCurrentSourceBar ? zero : pendingAmount;
                        long brickTrades = emittedFromCurrentSourceBar ? 0L : pendingTrades;
                        renkoBars.add(buildBrick(numFactory, sourcePeriod, brickEndTime, openPrice, close, brickVolume,
                                brickAmount, brickTrades));
                        lastBrickClose = close;
                        direction = Direction.UP;
                        nextBrickEndTime = brickEndTime.plus(sourcePeriod);
                        if (!emittedFromCurrentSourceBar) {
                            pendingVolume = zero;
                            pendingAmount = zero;
                            pendingTrades = 0L;
                            emittedFromCurrentSourceBar = true;
                        }
                    }
                }
            }
        }

        return renkoBars;
    }

    private static Num requireClosePrice(Bar bar, int index) {
        if (bar.getClosePrice() == null) {
            throw new IllegalArgumentException(String.format(
                    "RenkoBarAggregator requires close prices on all source bars. Missing at index %d.", index));
        }
        return bar.getClosePrice();
    }

    private static Bar buildBrick(NumFactory numFactory, Duration sourcePeriod, Instant endTime, Num openPrice,
            Num closePrice, Num volume, Num amount, long trades) {
        Num highPrice = openPrice.max(closePrice);
        Num lowPrice = openPrice.min(closePrice);
        return new TimeBarBuilder(numFactory).timePeriod(sourcePeriod)
                .endTime(endTime)
                .openPrice(openPrice)
                .highPrice(highPrice)
                .lowPrice(lowPrice)
                .closePrice(closePrice)
                .volume(volume)
                .amount(amount)
                .trades(trades)
                .build();
    }

    private static Instant resolveBrickEndTime(Instant sourceBarEndTime, Instant nextBrickEndTime) {
        return sourceBarEndTime.isAfter(nextBrickEndTime) ? sourceBarEndTime : nextBrickEndTime;
    }

    private record Config(Number boxSize, int reversalAmount) {
    }
}
