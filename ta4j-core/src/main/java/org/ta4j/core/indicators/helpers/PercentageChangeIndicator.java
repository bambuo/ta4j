/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 计算指标当前值与之前值之间的百分比变化。
 *
 * <p>
 * 该指标采用<strong>收益率和</strong>表示法（加法形式）。公式计算百分比变化如下：
 *
 * <pre>
 * PercentageChange = ((currentValue - previousValue) / previousValue) * 100
 * </pre>
 *
 * <p>
 * 这相当于：
 *
 * <pre>
 * PercentageChange = (currentValue / previousValue - 1) * 100
 * </pre>
 *
 * <p>
 * <strong>表示：</strong> 现有构建者的收益百分比，与全球收益表示政策无关。 接受 {@link ReturnRepresentation}
 * 构造方法的方法可以返回小数率、乘法因子或对数收益率。 从 100 变化到 110，分别对应的数值为 0.1、1.1 和 ln(1.1)，而不是 10。
 * 无法表示收益率的非有限源值或算术运算会产生 {@code NaN}，包括一个乘法因子，其数值会趋近于零。 一个无法表示的阈值比较将之前的通知作为基线。
 * 十进制对数使用配置的精度，或者当默认十进制精度不受限制时，则使用默认精度。 使用 {@link RoundingMode#UNNECESSARY}
 * 时，仅返回可以精确表示的对数。
 *
 * <p>
 * <strong>可选功能：</strong>
 * <ul>
 * <li><strong>之前的指标：</strong> 当指定 {@link #previousIndicator} 时，计算
 * {@link #indicator} 的当前值与 {@link #previousIndicator} 的之前值之间的百分比变化（在索引 - 1
 * 处）。这允许比较不同的指标，例如将当前开盘价与之前的收盘价进行比较。</li>
 * <li><strong>百分比阈值：</strong> 当 {@link #percentageThreshold}
 * 大于零时，指标会记录上一次超过阈值的时刻，并计算出从那时起的变化，而不是从前一个时间段来计算。阈值始终以百分比形式表示，无论输出形式如何。</li>
 * </ul>
 *
 * @since 0.20
 */
public class PercentageChangeIndicator extends CachedIndicator<Num> {

    private static final Indicator<?>[] NO_ADDITIONAL_SOURCES = new Indicator<?>[0];
    private static final int MAX_REPLAY_ATTEMPTS = 3;

    private final Indicator<Num> indicator;
    private final Indicator<Num> previousIndicator;
    private final Num percentageThreshold;
    private final ReturnRepresentation returnRepresentation;
    private final transient Object notificationLock = new Object();
    // 运行时的重放状态不是构造方法参数。
    private transient Num lastNotification;
    private transient long notificationVersion;
    private final transient NotificationReplay replay;

    /**
     * 构造方法用于计算与之前数值的百分比变化。
     *
     * @param indicator 要计算百分比变化，需要使用的指标如下：
     * @since 0.20
     */
    public PercentageChangeIndicator(Indicator<Num> indicator) {
        this(indicator, null, indicator.getBarSeries().numFactory().zero());
    }

    /**
     * 构建具有所需收益率表示方式的指标。
     *
     * @param indicator            将指标与其之前的值进行比较。
     * @param returnRepresentation 非空输出表示
     * @since 0.29.1
     */
    public PercentageChangeIndicator(Indicator<Num> indicator, ReturnRepresentation returnRepresentation) {
        this(indicator, null, indicator.getBarSeries().numFactory().zero(), returnRepresentation);
    }

    /**
     * 具有百分比阈值的构造方法。
     * <p>
     * 当 {@code percentageThreshold} 大于零时，该指标会追踪上次超过该阈值的时刻，并计算从该时刻开始的百分比变化。
     *
     * @param indicator           要计算百分比变化，需要使用的指标如下：
     * @param percentageThreshold 阈值百分比。如果大于零，则跟踪自上次超过该阈值以来的变化。如果为零，则从前一根 K 线开始计算。
     * @since 0.20
     */
    public PercentageChangeIndicator(Indicator<Num> indicator, Num percentageThreshold) {
        this(indicator, null, percentageThreshold);
    }

    /**
     * 具有百分比阈值的构造方法（数字过载）。
     *
     * @param indicator           要计算百分比变化，需要使用的指标如下：
     * @param percentageThreshold 阈值百分比。如果大于零，则跟踪自上次超过该阈值以来的变化。如果为零，则从前一根 K 线开始计算。
     * @since 0.20
     */
    public PercentageChangeIndicator(Indicator<Num> indicator, Number percentageThreshold) {
        this(indicator, null, indicator.getBarSeries().numFactory().numOf(percentageThreshold));
    }

    /**
     * 构建一个具有百分比阈值的指标，并生成相应的输出表示。
     *
     * @param indicator            要计算变化的指标
     * @param percentageThreshold  以百分点表示的阈值
     * @param returnRepresentation 非空输出表示
     * @since 0.29.1
     */
    public PercentageChangeIndicator(Indicator<Num> indicator, Num percentageThreshold,
            ReturnRepresentation returnRepresentation) {
        this(indicator, null, percentageThreshold, returnRepresentation);
    }

    /**
     * 构建一个具有数字百分比阈值的指标。
     *
     * @param indicator            要计算变化的指标
     * @param percentageThreshold  以百分点表示的阈值
     * @param returnRepresentation 非空输出表示
     * @since 0.29.1
     */
    public PercentageChangeIndicator(Indicator<Num> indicator, Number percentageThreshold,
            ReturnRepresentation returnRepresentation) {
        this(indicator, null, indicator.getBarSeries().numFactory().numOf(percentageThreshold), returnRepresentation);
    }

    /**
     * 带有可选前一期指标的构建器。
     * <p>
     * 计算当前 {@code indicator} 的值与前一个 {@code previousIndicator} 的值（在索引-1 处）之间的百分比变化。
     *
     * @param indicator         要计算百分比变化，需要使用的指标如下：
     * @param previousIndicator 用于前一个数值的指标（索引-1 处）。如果 {@code null}，则使用
     *                          {@code indicator} 的前一个数值。
     * @since 0.20
     */
    public PercentageChangeIndicator(Indicator<Num> indicator, Indicator<Num> previousIndicator) {
        this(indicator, previousIndicator, indicator.getBarSeries().numFactory().zero());
    }

    /**
     * 带有可选先前指标和百分比阈值的构造方法。
     * <p>
     * 当 {@code percentageThreshold} 大于零时，该指标会追踪上次超过该阈值的时刻，并计算从该时刻开始的百分比变化。
     *
     * @param indicator           要计算百分比变化，需要使用的指标如下：
     * @param previousIndicator   用于前一个数值的指标（索引-1 处）。如果 {@code null}，则使用
     *                            {@code indicator} 的前一个数值。
     * @param percentageThreshold 阈值百分比。如果大于零，则跟踪自上次超过该阈值以来的变化。如果为零，则从前一根 K 线开始计算。
     * @since 0.20
     */
    public PercentageChangeIndicator(Indicator<Num> indicator, Indicator<Num> previousIndicator,
            Num percentageThreshold) {
        this(indicator, previousIndicator, percentageThreshold, ReturnRepresentation.PERCENTAGE);
    }

    /**
     * 构造方法带有可选的之前指标和百分比阈值（数字重载）。
     *
     * @param indicator           要计算百分比变化，需要使用的指标如下：
     * @param previousIndicator   用于前一个数值的指标（索引-1 处）。如果 {@code null}，则使用
     *                            {@code indicator} 的前一个数值。
     * @param percentageThreshold 阈值百分比。如果大于零，则跟踪自上次超过该阈值以来的变化。如果为零，则从前一根 K 线开始计算。
     * @since 0.20
     */
    public PercentageChangeIndicator(Indicator<Num> indicator, Indicator<Num> previousIndicator,
            Number percentageThreshold) {
        this(indicator, previousIndicator, indicator.getBarSeries().numFactory().numOf(percentageThreshold));
    }

    /**
     * 构建一个指标，该指标具有可选的先前来源、百分比阈值以及输出表示形式。
     *
     * @param indicator            要计算变化的指标
     * @param previousIndicator    前一个值的来源，或者使用相同的指标时选择 null
     * @param percentageThreshold  以百分点表示的阈值
     * @param returnRepresentation 非空输出表示
     * @since 0.29.1
     */
    public PercentageChangeIndicator(Indicator<Num> indicator, Indicator<Num> previousIndicator,
            Num percentageThreshold, ReturnRepresentation returnRepresentation) {
        super(indicator, previousIndicator == null ? NO_ADDITIONAL_SOURCES : new Indicator<?>[] { previousIndicator });
        this.indicator = indicator;
        this.replay = new NotificationReplay(indicator);
        this.previousIndicator = previousIndicator;
        this.percentageThreshold = percentageThreshold;
        this.returnRepresentation = Objects.requireNonNull(returnRepresentation, "returnRepresentation");
    }

    /**
     * 构建一个具有可选先前来源和数值百分比阈值的指标。
     *
     * @param indicator            要计算变化的指标
     * @param previousIndicator    前一个值的来源，或者使用相同的指标时选择 null
     * @param percentageThreshold  以百分点表示的阈值
     * @param returnRepresentation 非空输出表示
     * @since 0.29.1
     */
    public PercentageChangeIndicator(Indicator<Num> indicator, Indicator<Num> previousIndicator,
            Number percentageThreshold, ReturnRepresentation returnRepresentation) {
        this(indicator, previousIndicator, indicator.getBarSeries().numFactory().numOf(percentageThreshold),
                returnRepresentation);
    }

    /**
     * 计算当前值与之前值之间在配置的收益率表示方式中的变化。
     *
     * @param index 当前 K 线索引
     * @return 所表示的收益率，如果值未定义，则表示为 NaN
     */
    @Override
    protected Num calculate(int index) {
        int beginIndex = getBarSeries().getBeginIndex();
        if (beginIndex > index) {
            return NaN;
        }

        Num currentValue = indicator.getValue(index);
        Indicator<Num> sourceForPrevious = previousIndicator != null ? previousIndicator : indicator;
        Num previousValue = null;
        if (percentageThreshold.isZero() && index > beginIndex) {
            previousValue = sourceForPrevious.getValue(index - 1);
        }

        // 在不稳定期间返回的 NaN
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        if (!Num.isFinite(currentValue) || currentValue.isZero()) {
            return NaN;
        }

        // 如果启用了阈值跟踪，请计算所有之前的值，以获得该索引的正确最后一个通知值。
        if (!percentageThreshold.isZero()) {
            for (int attempt = 0; attempt < MAX_REPLAY_ATTEMPTS; attempt++) {
                Num notification;
                long version;
                synchronized (notificationLock) {
                    notification = lastNotification;
                    version = notificationVersion;
                }
                try {
                    notification = replay.replay(notification, beginIndex, index, this::nextNotification);
                } catch (TransientValueException transientRead) {
                    markResultTransient();
                    return NaN;
                }
                if (publishNotification(notification, version)) {
                    if (notification == null) {
                        return NaN;
                    }
                    return calculateReturn(currentValue, notification, true);
                }
            }
            // 每次重放都应以不重叠的方式完成；不应缓存过时的结果。
            markResultTransient();
            return NaN;
        }

        // 简单案例：与之前的 K 线进行比较。

        if (previousValue == null) {
            previousValue = sourceForPrevious.getValue(index - 1);
        }

        if (!Num.isFinite(previousValue) || previousValue.isZero()) {
            return NaN;
        }

        return calculateReturn(currentValue, previousValue, false);
    }

    private Num calculateReturn(Num currentValue, Num baseline, boolean thresholdBased) {
        try {
            Num result = switch (returnRepresentation) {
            case PERCENTAGE -> thresholdBased ? fractionToPercentage(multiplicativeReturn(currentValue, baseline))
                    : calculateRateOfReturnPercentage(currentValue, baseline);
            case DECIMAL -> currentValue.minus(baseline).dividedBy(baseline);
            case MULTIPLICATIVE -> multiplicativeReturn(currentValue, baseline);
            case LOG -> calculateLogReturn(multiplicativeReturn(currentValue, baseline));
            };
            return Num.isFinite(result) ? result : NaN;
        } catch (ArithmeticException ex) {
            return NaN;
        }
    }

    private static Num multiplicativeReturn(Num value, Num baseline) {
        Num factor = value.dividedBy(baseline);
        return factor.isZero() ? NaN : factor;
    }

    private Num calculateLogReturn(Num ratio) {
        if (!(ratio instanceof DecimalNum decimal)) {
            return returnRepresentation.toRepresentationFromTotalReturn(ratio);
        }
        if (decimal.isNegativeOrZero()) {
            return NaN;
        }

        BigDecimal value = decimal.bigDecimalValue();
        MathContext context = decimal.getMathContext();
        if (value.compareTo(BigDecimal.ONE) == 0) {
            return DecimalNum.valueOf(BigDecimal.ZERO, context);
        }
        if (context.getRoundingMode() == RoundingMode.UNNECESSARY) {
            return NaN;
        }

        int precision = context.getPrecision() == 0 ? DecimalNum.getDefaultPrecision() : context.getPrecision();
        int reductionDigits = precision / 1000 + 1;
        MathContext working = new MathContext(Math.addExact(precision, 10 + reductionDigits), RoundingMode.HALF_EVEN);

        // 将 mantissa 的值调整至接近 1，这样即使比值远超出原始双精度数的范围，现有的固定精度 DecimalNum.log() 仍然能够收敛。
        long exponent = (long) value.precision() - value.scale() - 1;
        BigDecimal mantissa = new BigDecimal(value.unscaledValue(), value.precision() - 1);
        if (mantissa.compareTo(BigDecimal.valueOf(5)) >= 0) {
            mantissa = mantissa.movePointLeft(1);
            exponent++;
        }
        BigDecimal result = decimalLog(mantissa, working, reductionDigits);
        if (exponent != 0) {
            BigDecimal logTen = decimalLog(BigDecimal.TEN, working, reductionDigits);
            result = result.add(logTen.multiply(BigDecimal.valueOf(exponent), working), working);
        }
        MathContext resultContext = new MathContext(precision, context.getRoundingMode());
        return DecimalNum.valueOf(result.round(resultContext), context);
    }

    private static BigDecimal decimalLog(BigDecimal value, MathContext working, int reductionDigits) {
        if (value.compareTo(BigDecimal.ONE) == 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal multiplier = BigDecimal.ONE;
        if (working.getPrecision() > 300) {
            // 在非常高的精度下，进一步降低，以便固定深度能够持续。
            // 当分数收敛时，则取消 ln(sqrt(x)) = ln(x) / 2。额外的
            // 在减去根数后，有效数字仍能保持准确性。
            BigDecimal maxDistance = BigDecimal.ONE.scaleByPowerOfTen(-reductionDigits);
            while (value.subtract(BigDecimal.ONE).abs().compareTo(maxDistance) > 0) {
                value = value.sqrt(working);
                multiplier = multiplier.multiply(BigDecimal.valueOf(2));
            }
        }
        return DecimalNum.valueOf(value, working).log().bigDecimalValue().multiply(multiplier, working);
    }

    // 如果不存在其他重叠的回放，则本地存储并仅发布该状态。
    // 自他们的快照以来，重放已失败；失败的重放没有任何效果。
    private boolean publishNotification(Num notification, long version) {
        synchronized (notificationLock) {
            if (notificationVersion != version) {
                return false;
            }
            lastNotification = notification;
            notificationVersion++;
            return true;
        }
    }

    private Num nextNotification(Num notification, int index) {
        Num value = readNonTransient(indicator::getValue, index);
        if (!Num.isFinite(value) || value.isZero()) {
            return notification;
        }
        if (notification == null) {
            return value;
        }

        try {
            Num changePercentage = fractionToPercentage(multiplicativeReturn(value, notification));
            return Num.isFinite(changePercentage) && changePercentage.abs().isGreaterThanOrEqual(percentageThreshold)
                    ? value
                    : notification;
        } catch (ArithmeticException ex) {
            return notification;
        }
    }

    /**
     * 将变化比例转换为百分比变化。
     *
     * @param changeFraction 表示变化的分数（例如，10%的增长对应的分数是 1.1）
     * @return 百分比变化（例如，10.0 表示 10%的增长）
     */
    private Num fractionToPercentage(Num changeFraction) {
        final var hundred = getBarSeries().numFactory().hundred();
        return changeFraction.multipliedBy(hundred).minus(hundred);
    }

    /**
     * 以百分比形式计算收益率。
     *
     * @param currentValue  当前指标值
     * @param previousValue 之前指标值
     * @return 以百分比表示的收益率（例如，10.0 表示 10%的收益）
     */
    protected Num calculateRateOfReturnPercentage(Num currentValue, Num previousValue) {
        // 收益率：((当前值 - 之前的值) / 之前的值) * 100 相当于：(当前值 / 之前的值 - 1) * 100
        Num change = currentValue.minus(previousValue);
        Num changeFraction = change.dividedBy(previousValue);
        return changeFraction.multipliedBy(getBarSeries().numFactory().hundred());
    }

    /** @return {@code 1} */
    @Override
    public int getCountOfUnstableBars() {
        int indicatorUnstableBars = indicator.getCountOfUnstableBars();
        int previousUnstableBars = previousIndicator == null ? indicatorUnstableBars
                : previousIndicator.getCountOfUnstableBars();
        return Math.max(indicatorUnstableBars, previousUnstableBars + 1);
    }
}
