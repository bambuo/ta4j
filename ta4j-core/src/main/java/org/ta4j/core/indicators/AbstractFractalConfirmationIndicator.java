/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.indicators.helpers.LowestValueIndicator;
import org.ta4j.core.num.Num;

/**
 * 基于确认模式的分形指标具有共享的基础。
 * <p>
 * 具体实现仅提供了方向性比较语义（{@link FractalDetectionHelper.Direction#HIGH} 或
 * {@link FractalDetectionHelper.Direction#LOW}）；这个基类将以下内容进行了集中处理：
 * <ul>
 * <li>窗口验证</li>
 * <li>预热/不稳定 K 线处理</li>
 * <li>确认-K 线评估（无提前查看偏差）</li>
 * <li>通过 {@link #getConfirmedFractalIndex(int)} 进行枢轴索引映射</li>
 * </ul>
 */
abstract class AbstractFractalConfirmationIndicator extends CachedIndicator<Boolean> {

    private final Indicator<Num> indicator;
    private final int precedingBars;
    private final int followingBars;
    private final transient int unstableBars;
    private transient volatile Windows windows;

    /**
     * 构造方法。
     *
     * @param indicator     源价格指标
     * @param precedingBars 在转折点之前必须被主导的 K 线
     * @param followingBars 在转折点之后必须占优的 K 线。
     * @throws IllegalArgumentException 如果 {@code indicator} 等于
     *                                  {@code null}、{@code precedingBars < 1} 或
     *                                  {@code followingBars < 1}，
     */
    protected AbstractFractalConfirmationIndicator(Indicator<Num> indicator, int precedingBars, int followingBars) {
        this(validatedConfig(indicator, precedingBars, followingBars));
    }

    private AbstractFractalConfirmationIndicator(Config config) {
        super(config.indicator());
        this.indicator = config.indicator();
        this.precedingBars = config.precedingBars();
        this.followingBars = config.followingBars();
        this.unstableBars = config.unstableBars();
    }

    private static Config validatedConfig(Indicator<Num> indicator, int precedingBars, int followingBars) {
        Indicator<Num> validatedIndicator = IndicatorUtils.requireIndicator(indicator, "indicator");
        if (precedingBars < 1) {
            throw new IllegalArgumentException("precedingBars must be greater than 0");
        }
        if (followingBars < 1) {
            throw new IllegalArgumentException("followingBars must be greater than 0");
        }
        int unstableBars = validatedIndicator.getCountOfUnstableBars() + precedingBars + followingBars;
        return new Config(validatedIndicator, precedingBars, followingBars, unstableBars);
    }

    @Override
    protected final Boolean calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return Boolean.FALSE;
        }
        long windowLength = (long) precedingBars + followingBars + 1;
        if (windowLength > Integer.MAX_VALUE) {
            return FractalDetectionHelper.isConfirmedFractal(indicator, getBarSeries(), index - followingBars,
                    precedingBars, followingBars, index, 0, direction());
        }
        int candidateIndex = index - followingBars;
        if ((long) candidateIndex - precedingBars < getBarSeries().getBeginIndex()) {
            return Boolean.FALSE;
        }
        FractalDetectionHelper.Direction direction = direction();
        if (direction == null) {
            return Boolean.FALSE;
        }
        Windows active = windows(direction, (int) windowLength);
        if (!active.nonFinite().getValue(index).isZero()) {
            return Boolean.FALSE;
        }
        Num candidate = indicator.getValue(candidateIndex);
        return direction.isCandidateDominant(candidate, active.preceding().getValue(candidateIndex - 1))
                && direction.isCandidateDominant(candidate, active.following().getValue(index));
    }

    private Windows windows(FractalDetectionHelper.Direction direction, int windowLength) {
        Windows current = windows;
        if (current != null && current.direction() == direction) {
            return current;
        }
        synchronized (this) {
            current = windows;
            if (current == null || current.direction() != direction) {
                Indicator<Num> nonFinite = new CachedIndicator<Num>(indicator) {
                    @Override
                    protected Num calculate(int index) {
                        var factory = getBarSeries().numFactory();
                        return Num.isFinite(indicator.getValue(index)) ? factory.zero() : factory.one();
                    }

                    @Override
                    public int getCountOfUnstableBars() {
                        return indicator.getCountOfUnstableBars();
                    }
                };
                Indicator<Num> preceding = direction == FractalDetectionHelper.Direction.HIGH
                        ? new HighestValueIndicator(indicator, precedingBars)
                        : new LowestValueIndicator(indicator, precedingBars);
                Indicator<Num> following = direction == FractalDetectionHelper.Direction.HIGH
                        ? new HighestValueIndicator(indicator, followingBars)
                        : new LowestValueIndicator(indicator, followingBars);
                current = new Windows(direction, preceding, following,
                        new HighestValueIndicator(nonFinite, windowLength));
                windows = current;
            }
        }
        return current;
    }

    private record Windows(FractalDetectionHelper.Direction direction, Indicator<Num> preceding,
            Indicator<Num> following, Indicator<Num> nonFinite) {
    }

    /**
     * 返回在 {@code index} 处确认的枢轴索引。
     *
     * @param index 当前 K 线索引
     * @return 确认的分裂点枢轴点指数，或在 {@code index} 处没有确认出现时，称为 {@code -1}
     */
    public int getConfirmedFractalIndex(int index) {
        return Boolean.TRUE.equals(getValue(index)) ? index - followingBars : -1;
    }

    /**
     * @return 用于分形比较的源指标
     */
    public Indicator<Num> getPriceIndicator() {
        return indicator;
    }

    @Override
    public final int getCountOfUnstableBars() {
        return unstableBars;
    }

    /**
     * 返回用于确认的方向性支配规则。
     *
     * @return 分形方向
     */
    protected abstract FractalDetectionHelper.Direction direction();

    private record Config(Indicator<Num> indicator, int precedingBars, int followingBars, int unstableBars) {
    }
}
