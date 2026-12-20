/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.num.Num;

/**
 * 百分比价格振荡器（PPO）指标（也称为“MACD 百分比价格振荡器（MACD-PPO）”）。
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/p/ppo.asp">https://www.investopedia.com/terms/p/ppo.asp</a>
 */
public class PPOIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final transient EMAIndicator shortTermEma;
    private final transient EMAIndicator longTermEma;

    /**
     * 使用以下默认参数构造指标：
     *
     * <ul>
     * <li>{@code shortBarCount} = 12
     * <li>{@code longBarCount} = 26
     * </ul>
     *
     * @param indicator 指标
     */
    public PPOIndicator(Indicator<Num> indicator) {
        this(validatedConfig(indicator, 12, 26));
    }

    /**
     * 构造方法。
     *
     * @param indicator     指标
     * @param shortBarCount 短期时间周期
     * @param longBarCount  长期框架
     */
    public PPOIndicator(Indicator<Num> indicator, int shortBarCount, int longBarCount) {
        this(validatedConfig(indicator, shortBarCount, longBarCount));
    }

    private PPOIndicator(Config config) {
        super(config.shortTermEma(), config.longTermEma());
        this.indicator = config.indicator();
        this.shortTermEma = config.shortTermEma();
        this.longTermEma = config.longTermEma();
    }

    private static Config validatedConfig(Indicator<Num> indicator, int shortBarCount, int longBarCount) {
        Indicator<Num> validatedIndicator = Objects.requireNonNull(indicator, "indicator must not be null");
        if (shortBarCount > longBarCount) {
            throw new IllegalArgumentException("Long term barCount must be greater than short term barCount");
        }
        EMAIndicator shortTermEma = new EMAIndicator(validatedIndicator, shortBarCount);
        EMAIndicator longTermEma = new EMAIndicator(validatedIndicator, longBarCount);
        return new Config(validatedIndicator, shortTermEma, longTermEma);
    }

    @Override
    protected Num calculate(int index) {
        Num shortEmaValue = shortTermEma.getValue(index);
        Num longEmaValue = longTermEma.getValue(index);
        return shortEmaValue.minus(longEmaValue)
                .dividedBy(longEmaValue)
                .multipliedBy(getBarSeries().numFactory().hundred());
    }

    @Override
    public int getCountOfUnstableBars() {
        int emaUnstableBars = Math.max(shortTermEma.getCountOfUnstableBars(), longTermEma.getCountOfUnstableBars());
        return indicator.getCountOfUnstableBars() + emaUnstableBars;
    }

    private record Config(Indicator<Num> indicator, EMAIndicator shortTermEma, EMAIndicator longTermEma) {
    }
}
