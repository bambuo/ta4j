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
 * 能够检测出价格自上一个收盘点以来已下跌了配置数量的砖块的看跌 Renko 序列。
 *
 * <p>
 * 每当价格变动到配置好的点差时，就会生成一块 Renko 砖块。 根据<a href=
 * "https://www.investopedia.com/terms/r/renkochart.asp">Investopedia</a>，连续的下跌趋势砖块表明持续的下行压力。当连续下跌趋势砖块的数量达到或超过配置的阈值时，该指标会发出
 * {@code true} 信号。
 *
 * @since 0.19
 */
public class RenkoDownIndicator extends CachedIndicator<Boolean> {

    private final RenkoCounter counter;
    private final int brickCount;

    /**
     * 创建一个指标，在出现单个下跌的 Renko 砖形走势后发出信号。
     *
     * @param priceIndicator 用于构建砖块的价格序列
     * @param pointSize      以价格单位表示的砖块大小
     *
     * @since 0.19
     */
    public RenkoDownIndicator(Indicator<Num> priceIndicator, double pointSize) {
        this(validatedConfig(priceIndicator, pointSize, 1));
    }

    /**
     * 创建一个指标，该指标要求在出现连续多个下跌趋势信号后才会发出信号。
     *
     * @param priceIndicator 用于构建砖块的价格序列
     * @param pointSize      以价格单位表示的砖块大小
     * @param brickCount     发出信号所需的下跌砖块数量
     *
     * @since 0.19
     */
    public RenkoDownIndicator(Indicator<Num> priceIndicator, double pointSize, int brickCount) {
        this(validatedConfig(priceIndicator, pointSize, brickCount));
    }

    private RenkoDownIndicator(Config config) {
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
        try {
            return counter.stateAt(index).getConsecutiveDown() >= brickCount;
        } catch (TransientValueException transientRead) {
            markResultTransient();
            return false;
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        return 1;
    }

    private record Config(Indicator<Num> priceIndicator, RenkoCounter counter, int brickCount) {
    }
}
