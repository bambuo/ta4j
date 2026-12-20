/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.renko;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * “检测衰竭走势”是指价格在任一方向上连续出现配置数量的 Renko 砖块。
 *
 * <p>
 * Renko 交易员通常会寻找三个或更多同方向的砖块，以确认趋势，然后再预测潜在的反转（参见<a href=
 * "https://www.investopedia.com/terms/r/renkochart.asp">Investopedia</a>）。当看涨或看跌的砖块达到或超过设定的计数时，该指标会发出
 * {@code true} 信号。
 *
 * @since 0.19
 */
public class RenkoXIndicator extends CachedIndicator<Boolean> {

    private final RenkoCounter counter;
    private final int brickCount;

    /**
     * 创建一个指标，用于检测连续三个高开低走的交易日（Renko“X”形态）。
     *
     * @param priceIndicator 用于构建砖块的价格序列
     * @param pointSize      以价格单位表示的砖块大小
     *
     * @since 0.19
     */
    public RenkoXIndicator(Indicator<Num> priceIndicator, double pointSize) {
        this(validatedConfig(priceIndicator, pointSize, 3));
    }

    /**
     * 创建一个指标，该指标要求在任一方向上连续出现指定数量的阳线或阴线后才进行信号发出。
     *
     * @param priceIndicator 用于构建砖块的价格序列
     * @param pointSize      以价格单位表示的砖块大小
     * @param brickCount     发出信号所需的砖块数量。
     *
     * @since 0.19
     */
    public RenkoXIndicator(Indicator<Num> priceIndicator, double pointSize, int brickCount) {
        this(validatedConfig(priceIndicator, pointSize, brickCount));
    }

    private RenkoXIndicator(Config config) {
        super(config.priceIndicator());
        this.brickCount = config.brickCount();
        this.counter = config.counter();
    }

    private static Config validatedConfig(Indicator<Num> priceIndicator, double pointSize, int brickCount) {
        Indicator<Num> validatedPriceIndicator = Objects.requireNonNull(priceIndicator,
                "priceIndicator must not be null");
        NumFactory numFactory = validatedPriceIndicator.getBarSeries().numFactory();
        Num resolvedPointSize = numFactory.numOf(pointSize);
        if (resolvedPointSize.isLessThanOrEqual(numFactory.zero())) {
            throw new IllegalArgumentException("pointSize must be strictly positive");
        }
        if (brickCount < 1) {
            throw new IllegalArgumentException("brickCount must be at least 1");
        }
        return new Config(validatedPriceIndicator,
                new RenkoCounter(validatedPriceIndicator,
                        index -> readNonTransient(validatedPriceIndicator::getValue, index), resolvedPointSize),
                brickCount);
    }

    @Override
    protected Boolean calculate(int index) {
        RenkoCounter.RenkoState state;
        try {
            state = counter.stateAt(index);
        } catch (TransientValueException transientRead) {
            markResultTransient();
            return false;
        }
        return Math.max(state.getConsecutiveUp(), state.getConsecutiveDown()) >= brickCount;
    }

    @Override
    public int getCountOfUnstableBars() {
        return 1;
    }

    private record Config(Indicator<Num> priceIndicator, RenkoCounter counter, int brickCount) {
    }
}
