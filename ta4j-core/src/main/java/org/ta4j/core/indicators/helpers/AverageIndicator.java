/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.Num;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * 用于计算其他指标列表的平均值的指标
 */
public class AverageIndicator extends CachedIndicator<Num> {
    private final List<Indicator<Num>> indicators;
    private final int unstableBars;

    @SafeVarargs
    public AverageIndicator(Indicator<Num>... indicators) {
        this(validatedConfig(indicators));
    }

    public AverageIndicator(List<Indicator<Num>> indicators) {
        this(validatedConfig(indicators));
    }

    private AverageIndicator(Config config) {
        super(config.firstIndicator(),
                config.indicators().subList(1, config.indicators().size()).toArray(Indicator<?>[]::new));
        this.indicators = config.indicators();
        this.unstableBars = config.unstableBars();
    }

    /**
     * 验证给定的指标列表不为空或为空，并返回第一个指标。
     *
     * @param indicators 需要验证的指标列表
     * @return 列表中的第一个指标
     * @throws IllegalArgumentException 如果列表为 null 或为空
     */
    private static Indicator<Num> validateAndGetFirst(List<Indicator<Num>> indicators) {
        if (indicators == null || indicators.isEmpty()) {
            throw new IllegalArgumentException("At least one indicator must be provided");
        }
        return indicators.getFirst();
    }

    private static Config validatedConfig(Indicator<Num>[] indicators) {
        if (indicators == null) {
            throw new IllegalArgumentException("At least one indicator must be provided");
        }
        return validatedConfig(Arrays.asList(indicators));
    }

    private static Config validatedConfig(List<Indicator<Num>> indicators) {
        Indicator<Num> firstIndicator = validateAndGetFirst(indicators);
        if (indicators.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("indicator must not be null");
        }
        List<Indicator<Num>> indicatorSnapshot = List.copyOf(indicators);
        for (int i = 1; i < indicatorSnapshot.size(); i++) {
            IndicatorUtils.requireSameSeries(indicatorSnapshot.get(0), indicatorSnapshot.get(i));
        }
        int unstableBars = indicatorSnapshot.stream().mapToInt(Indicator::getCountOfUnstableBars).max().orElse(0);
        return new Config(firstIndicator, indicatorSnapshot, unstableBars);
    }

    @Override
    protected Num calculate(int index) {
        Num value = getBarSeries().numFactory().zero();

        for (Indicator<Num> indicator : indicators) {
            value = value.plus(indicator.getValue(index));
        }

        return value.dividedBy(getBarSeries().numFactory().numOf(indicators.size()));
    }

    @Override
    public int getCountOfUnstableBars() {
        return unstableBars;
    }

    private record Config(Indicator<Num> firstIndicator, List<Indicator<Num>> indicators, int unstableBars) {
    }
}
