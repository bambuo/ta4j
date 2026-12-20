/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import java.util.Objects;

import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.indicators.helpers.PreviousValueIndicator;
import org.ta4j.core.num.Num;

/**
 * 一条规则，用于监控 {@link Indicator} 是否显示出特定的斜率。
 *
 * <p>
 * 当当前值 {@link Indicator indicator} 与其前一次（第n
 * 次）值之间的差值在指定的斜率范围内时，视为满足条件。该规则要求差值大于或等于 {@code minSlope}（如果已指定该值），且小于或等于
 * {@code maxSlope}（如果已指定）。它可以测试正向和负向的斜率。
 *
 * <p>
 * {@code nthPrevious} 参数允许与第n 个之前的值进行比较，而不是仅与紧接着之前的值进行比较（当 {@code nthPrevious}
 * 为 1 时，默认就是这种情况）。
 *
 * <p>
 * 此规则未使用 {@code tradingRecord}。
 */
public class InSlopeRule extends AbstractRule {

    /**
     * 用于计算斜率的参考指标（已序列化，以便重新构建）。
     */
    private final Indicator<Num> reference;

    /** 在计算斜率时，需要回溯多少根 K 线。 */
    private final int nthPrevious;

    /** 参考指标与其之前的值之间的最小斜率。 */
    private final Num minSlope;

    /** 参考指标与其之前的值之间的最大斜率。 */
    private final Num maxSlope;

    /**
     * 差异指标用于计算参考指标与其之前的值之间的斜率。该字段存储了计算出的差异，这对于确定斜率是否落在指定的范围内非常重要。
     */
    private final transient Indicator<Num> difference;

    /**
     * 构造方法。
     *
     * @param ref      参考指标
     * @param minSlope 参考值与之前指标之间的最小斜率
     */
    public InSlopeRule(Indicator<Num> ref, Num minSlope) {
        this(validateConfig(ref, 1, minSlope, NaN));
    }

    /**
     * 构造方法。
     *
     * @param ref      参考指标
     * @param minSlope 参考值与前一个指标之间的最小斜率
     * @param maxSlope 参考值与之前指标之间的最大斜率
     */
    public InSlopeRule(Indicator<Num> ref, Num minSlope, Num maxSlope) {
        this(validateConfig(ref, 1, minSlope, maxSlope));
    }

    /**
     * 根据提供的字符串形式的参考指标和斜率范围，创建一个 InSlopeRule。
     *
     * @param ref      参考指标
     * @param minSlope 参考值与之前指标值之间的最小斜率，以字符串形式呈现
     * @param maxSlope 参考值与之前指标值之间的最大斜率，以字符串形式呈现
     */
    public InSlopeRule(Indicator<Num> ref, String minSlope, String maxSlope) {
        this(validateConfig(ref, 1, parseSlope(ref, minSlope), parseSlope(ref, maxSlope)));
    }

    /**
     * 构造方法。
     *
     * @param ref         参考指标
     * @param nthPrevious 定义了前n 个指标
     * @param maxSlope    参考值与之前指标之间的最大斜率
     */
    public InSlopeRule(Indicator<Num> ref, int nthPrevious, Num maxSlope) {
        this(validateConfig(ref, nthPrevious, NaN, maxSlope));
    }

    /**
     * 构造方法。
     *
     * @param ref         参考指标
     * @param nthPrevious 定义了前n 个指标
     * @param minSlope    参考值与前一个指标之间的最小斜率
     * @param maxSlope    参考值与之前指标之间的最大斜率
     */
    public InSlopeRule(Indicator<Num> ref, int nthPrevious, Num minSlope, Num maxSlope) {
        this(validateConfig(ref, nthPrevious, minSlope, maxSlope));
    }

    private InSlopeRule(ValidatedConfig config) {
        this.reference = config.reference();
        this.nthPrevious = config.nthPrevious();
        this.minSlope = config.minSlope();
        this.maxSlope = config.maxSlope();
        this.difference = BinaryOperationIndicator.difference(reference,
                new PreviousValueIndicator(reference, nthPrevious));
    }

    /** 此规则未使用 {@code tradingRecord}。 */
    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        final Num val = difference.getValue(index);
        final boolean minSlopeSatisfied = minSlope.isNaN() || val.isGreaterThanOrEqual(minSlope);
        final boolean maxSlopeSatisfied = maxSlope.isNaN() || val.isLessThanOrEqual(maxSlope);
        final boolean isNaN = minSlope.isNaN() && maxSlope.isNaN();

        final boolean satisfied = minSlopeSatisfied && maxSlopeSatisfied && !isNaN;
        if (isTraceEnabled()) {
            int previousIndex = index - nthPrevious;
            Num currentValue = reference.getValue(index);
            Num previousValue = previousIndex < 0 ? NaN : reference.getValue(previousIndex);
            traceIsSatisfied(index, satisfied,
                    traceContext("currentValue", currentValue, "previousIndex", previousIndex, "previousValue",
                            previousValue, "slope", val, "minSlope", minSlope, "maxSlope", maxSlope, "nthPrevious",
                            nthPrevious, "reason", reason(satisfied, isNaN, minSlopeSatisfied, maxSlopeSatisfied)));
        }
        return satisfied;
    }

    private static String reason(boolean satisfied, boolean isNaN, boolean minSlopeSatisfied,
            boolean maxSlopeSatisfied) {
        if (isNaN) {
            return "noSlopeBounds";
        }
        if (satisfied) {
            return "withinSlopeRange";
        }
        if (!minSlopeSatisfied) {
            return "belowMinSlope";
        }
        if (!maxSlopeSatisfied) {
            return "aboveMaxSlope";
        }
        return "outsideSlopeRange";
    }

    private static Num parseSlope(Indicator<Num> ref, String slope) {
        if (slope == null) {
            return NaN;
        }
        return ref.getBarSeries().numFactory().numOf(slope);
    }

    private static Num normalizeSlope(Num slope) {
        return slope == null ? NaN : slope;
    }

    private static ValidatedConfig validateConfig(Indicator<Num> ref, int nthPrevious, Num minSlope, Num maxSlope) {
        Indicator<Num> validatedReference = Objects.requireNonNull(ref, "ref");
        if (nthPrevious < 1) {
            throw new IllegalArgumentException("nthPrevious must be >= 1");
        }
        return new ValidatedConfig(validatedReference, nthPrevious, normalizeSlope(minSlope), normalizeSlope(maxSlope));
    }

    private record ValidatedConfig(Indicator<Num> reference, int nthPrevious, Num minSlope, Num maxSlope) {
    }
}
