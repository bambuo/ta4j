/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.rules;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.CrossedDownIndicatorRule;
import org.ta4j.core.rules.CrossedUpIndicatorRule;
import org.ta4j.core.rules.named.NamedRule;

import java.util.Objects;

/**
 * 针对 SMA 或 EMA 的命名收盘价交叉规则
 *
 * <p>
 * 标签遵循 {@code ClosePriceCrossedMovingAverageRule_<UP|DOWN>_<SMA|EMA>_<period>}。
 * </p>
 *
 * @since 0.29.1
 */
public final class ClosePriceCrossedMovingAverageRule extends NamedRule {

    static {
        registerImplementation(ClosePriceCrossedMovingAverageRule.class);
    }

    private final ClosePriceIndicator closePriceIndicator;
    private final int period;
    private final AverageType averageType;
    private final CrossDirection direction;
    private transient Indicator<Num> movingAverageIndicator;
    private transient Rule delegateRule;

    /**
     * 从易于重建的组件中创建交叉规则。
     *
     * @param closePriceIndicator 关闭价格指标
     * @param period              移动平均期数
     * @param averageType         平均家庭
     * @param direction           交叉方向
     * @since 0.29.1
     */
    public ClosePriceCrossedMovingAverageRule(ClosePriceIndicator closePriceIndicator, int period,
            AverageType averageType, CrossDirection direction) {
        super(ClosePriceCrossedMovingAverageRule.class, labelParameters(Objects.requireNonNull(direction, "direction"),
                Objects.requireNonNull(averageType, "averageType"), validatePeriod(period)));
        this.closePriceIndicator = Objects.requireNonNull(closePriceIndicator, "closePriceIndicator");
        this.period = validatePeriod(period);
        this.averageType = averageType;
        this.direction = direction;
    }

    /**
     * 从强类型参数中创建交叉规则。
     *
     * @param series      支撑 K 线序列
     * @param averageType 平均家庭
     * @param direction   交叉方向
     * @param period      移动平均期数
     * @since 0.29.1
     */
    public ClosePriceCrossedMovingAverageRule(BarSeries series, AverageType averageType, CrossDirection direction,
            int period) {
        this(new ClosePriceIndicator(Objects.requireNonNull(series, "series")), period, averageType, direction);
    }

    /**
     * 从简洁的标签参数中重构规则。
     *
     * @param series 支撑 K 线序列
     * @param params 简洁标签参数
     * @since 0.29.1
     */
    public ClosePriceCrossedMovingAverageRule(BarSeries series, String... params) {
        this(series, parseAverageType(params), parseDirection(params), parsePeriod(params));
    }

    /**
     * 测试在给定指数时是否发生了配置的交叉点。
     *
     * @param index         K 线索引
     * @param tradingRecord 交易记录上下文
     * @return {@code true} 当交叉条件满足时
     * @since 0.29.1
     */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        return evaluateDelegate(getDelegateRule(), index, tradingRecord);
    }

    private Rule getDelegateRule() {
        if (delegateRule == null) {
            Indicator<Num> movingAverage = getMovingAverageIndicator();
            delegateRule = direction == CrossDirection.UP
                    ? new CrossedUpIndicatorRule(closePriceIndicator, movingAverage)
                    : new CrossedDownIndicatorRule(closePriceIndicator, movingAverage);
        }
        return delegateRule;
    }

    private Indicator<Num> getMovingAverageIndicator() {
        if (movingAverageIndicator == null) {
            movingAverageIndicator = averageType == AverageType.EMA ? new EMAIndicator(closePriceIndicator, period)
                    : new SMAIndicator(closePriceIndicator, period);
        }
        return movingAverageIndicator;
    }

    private static String[] labelParameters(CrossDirection direction, AverageType averageType, int period) {
        return new String[] { direction.name(), averageType.name(), String.valueOf(period) };
    }

    private static AverageType parseAverageType(String... params) {
        validateParams(params);
        try {
            return AverageType.valueOf(params[1]);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("ClosePriceCrossedMovingAverageRule average type must be SMA or EMA.",
                    ex);
        }
    }

    private static CrossDirection parseDirection(String... params) {
        validateParams(params);
        try {
            return CrossDirection.valueOf(params[0]);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("ClosePriceCrossedMovingAverageRule direction must be UP or DOWN.", ex);
        }
    }

    private static int parsePeriod(String... params) {
        validateParams(params);
        try {
            int period = Integer.parseInt(params[2]);
            return validatePeriod(period);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("ClosePriceCrossedMovingAverageRule period must be an integer.", ex);
        }
    }

    private static int validatePeriod(int period) {
        if (period <= 0) {
            throw new IllegalArgumentException("ClosePriceCrossedMovingAverageRule period must be greater than zero.");
        }
        return period;
    }

    private static void validateParams(String... params) {
        if (params == null || params.length != 3) {
            throw new IllegalArgumentException(
                    "ClosePriceCrossedMovingAverageRule expects [direction, averageType, period].");
        }
    }

    /**
     * 用于交叉分析的移动平均线家族。
     *
     * @since 0.29.1
     */
    public enum AverageType {
        SMA, EMA
    }

    /**
     * 用于交叉测试的方向
     *
     * @since 0.29.1
     */
    public enum CrossDirection {
        UP, DOWN
    }
}
