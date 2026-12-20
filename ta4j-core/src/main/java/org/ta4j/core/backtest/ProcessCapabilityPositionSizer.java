/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import java.util.Objects;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;

import org.ta4j.core.Indicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 当持仓量化的阻尼功能统计指标接近或超过控制限值时，会减弱持仓。
 *
 * <p>
 * 在开仓索引处，指标计算给定能力指标（例如
 * {@link org.ta4j.core.indicators.statistics.CusumIndicator CUSUM}统计指标），并给出结果。
 *
 * <pre>
 * amount = baseAmount / (1 + max(0, statistic / controlLimit))
 * </pre>
 *
 * 当统计值为零时，{@code baseAmount} 为完整值；在 {@code controlLimit}
 * 时，统计值仅为其一半；而当超过限制时，该值趋近于零，因此持仓规模会合理下降，而不是出现硬性限制。
 * 当标准化统计数值超出数字表示范围时，缩放器会在上下文工厂中重新计算比例，以表示其量级。之后，缩放器会返回上下文工厂中的 epsilon 和
 * {@code baseAmount} 中较小的一个值，确保数值保持正值，且不会超过配置的数值。这样，回测就不会因无效的大小而中断。
 *
 * <p>
 * 如果在开仓索引时该统计数据不是有限的（例如，指标仍处于预热期时），则仓位计算器会回退到 {@code baseAmount}。
 * 在强制转换过程中，一个在自身工厂中有限但超出回测上下文 {@link NumFactory} 范围的统计数据（例如，一个
 * {@code DecimalNum} 统计量的数值为 1e400，在 {@code DoubleNum}
 * 上下文中强制转换）遵循相同的溢出规则：正溢出会饱和到下溢值——即上下文工厂的 epsilon 与 {@code baseAmount}
 * 中的较小值——而负溢出则会导致失败并返回 {@code baseAmount}。 一个非正的统计数据在分割之前会返回完整的
 * {@code baseAmount}，因此，在强制过程中会归零的控制限无法将完全安全的统计数据转换为 epsilon 回退值。
 * 能力指标必须绑定到与正在回测相同的 K 线序列上；开仓索引将据此进行评估，而无需进行进一步的检查。 在回测上下文中，所有算术运算都遵循
 * {@link NumFactory} 规范：能力统计和规模参数会被转换为上下文工厂的精确配置，而不是通过实现类进行匹配。因此，混合工厂和混合精度
 * {@code DecimalNum} 组合在规模调整时能够保持一致的结果。
 * 标准化的比率将上下文工厂中的强制操作数进行划分，使得目标精度决定商的值；在强制操作数会导致比率损坏（在更狭窄的上下文中，可能表现为下溢或饱和）时，除法操作会回退到指标工厂，而该工厂的比率则保持精确性。
 * 配置的基础金额和控制限制会无损地保留下来（以它们的确切数值为准，而不是能力工厂的四舍五入版本），并在调整尺寸时通过上下文工厂进行转换。因此，能力工厂永远不会不可逆地四舍五入配置的金额或限制。
 * 一个由 {@code BigDecimal} 支持的上下文通过其 {@code BigDecimal}
 * 代理接收统计数据和基础金额，并保留超过双精度范围后的尾数位数和大小（例如，{@code 1e400} 统计数据的尺寸与精确衰减后的
 * {@code baseAmount / (1 + 1e400)} 相当）；双精度溢出 epsilon 的向下取整仅在上下文本身无法表示该比例时适用。
 * 回测过程中，管理者通过 {@link Num#doubleValue()}
 * 来验证返回的金额。因此，任何无法通过原始双精度数进行四舍五入的金额——例如，超出双精度数范围的 {@code BigDecimal} 支持的金额，如
 * {@code 1e400}——都会以双精度数范围内上下文工厂能够表示的最大有限精度值 {@code Double.MAX_VALUE}
 * 来饱和。对于以十进制为基础的工厂来说，这种数值会略低于实际值，因为它们会在双精度数范围内进行四舍五入；而对于更窄范围的工厂来说，这种数值则相当于浮点数的上限。而这种情况并不会导致验证过程被中断。
 *
 * <p>
 * 在不限精度的 {@code DecimalNum} 上下文中，使用等价的
 * {@code baseAmount * controlLimit / (controlLimit + statistic)} 计算仓位。若数量为有限小数且
 * {@code controlLimit + statistic} 不超过 10,000 位，则结果精确（基数为 100、上限为 3、统计量为 1
 * 时，仓位恰为 75）。否则按 {@link MathContext#DECIMAL128} 舍入商。
 *
 * @since 0.24.2
 */
public final class ProcessCapabilityPositionSizer implements PositionSizer {

    private static final int EXACT_DIGIT_LIMIT = 10_000;
    private static final int NEGLIGIBLE_EXPONENT_GAP = 40;

    private final Indicator<Num> capabilityIndicator;
    private final Num baseAmount;
    private final BigDecimal rawBaseAmount;
    private final BigDecimal rawControlLimit;

    /**
     * 构造方法。
     *
     * @param capabilityIndicator 需要监控的过程能力统计指标；不能为空，并且必须绑定到
     *                            {@link org.ta4j.core.BarSeries}。
     * @param baseAmount          当统计指标为零时的持仓量； 必须大于 0 且为有限值。配置的值在回测过程中会无损保留并通过
     *                            {@link NumFactory}
     *                            在尺寸调整时进行强制转换，因此能力工厂的精度不会使其不可逆地四舍五入（例如，精度为 1
     *                            的能力工厂会将 1.2345 四舍五入为 1）。
     * @param controlLimit        统计控制限值必须大于 0 且为有限值。配置的值像 {@code baseAmount}
     *                            一样可以无损保留，并在尺寸调整时通过上下文工厂进行转换，因此能力工厂的精度或范围永远不会拒绝它（例如，精度为
     *                            1 的能力工厂会将 3.14159 缩放到 3，而 1e400 这样的限值可以由
     *                            DecimalNum 上下文表示，但无法由 DoubleNum 能力表示）
     * @since 0.24.2
     */
    public ProcessCapabilityPositionSizer(Indicator<Num> capabilityIndicator, Number baseAmount, Number controlLimit) {
        this.capabilityIndicator = Objects.requireNonNull(capabilityIndicator, "capabilityIndicator must not be null");
        this.rawBaseAmount = requirePositiveFiniteRaw(baseAmount, "baseAmount");
        this.baseAmount = capabilityIndicator.getBarSeries().numFactory().numOf(this.rawBaseAmount);
        this.rawControlLimit = requirePositiveFiniteRaw(controlLimit, "controlLimit");
    }

    @Override
    public Num amount(PositionSizer.Context context) {
        NumFactory factory = context.numFactory();
        Num statistic = capabilityIndicator.getValue(context.entryIndex());
        Num baseAmountValue = coerceBaseAmountToContextFactory(factory);
        if (baseAmountValue.isZero()) {
            // 构造方法保证 baseAmount 是正数，因此强制转换为零时只会产生正的下溢：会饱和到上下文的 epsilon 值，而不是返回零并终止验证过程。
            baseAmountValue = factory.epsilon();
        }
        if (!Num.isFinite(statistic) || !statistic.isPositive()) {
            // 一个非正统计值意味着一个绝对安全的流程：在完整的基准量下的规模。这个符号在指标本身的工厂中会被解读，而一个微小正值则不会导致结果为负。
            return capToDoubleRange(factory, baseAmountValue);
        }
        if (factory.one() instanceof DecimalNum decimalOne && decimalOne.getMathContext().getPrecision() == 0) {
            return floorOrCapRecoveredQuotient(factory, baseAmountValue,
                    unlimitedDampedQuotient(baseAmountValue.bigDecimalValue(), statistic.bigDecimalValue()));
        }
        // 在上下文工厂中标准化，以便计算结果为指定的精度：如果使用的指标工厂在上下文看到之前就不可逆地四舍五入了比例（在精度为 10 的上下文中，精度为 1
        // 的统计值 1，控制限为 3，则结果应为 100 到 75，而不是 76.923）。
        // 强制操作数优先仍可能导致比例错误：两者都可能在下溢至零，或者在更狭窄的上下文中出现饱和现象，而此时它们的
        // 来源比率保持精确（统计数据 == controlLimit == 1e-400）
        // 必须以基础金额的一半来计算尺寸，而不是全额金额。因此，这些情况下需要从无损耗的原始形式重新计算比例，而不是将能力工厂的四舍五入后的数值进行除法运算。
        Num statisticValue = coerceToContextFactory(factory, statistic);
        Num controlLimitValue = coerceControlLimitToContextFactory(factory);
        boolean bigDecimalContext = factory.one().getDelegate() instanceof BigDecimal;
        boolean operandsCoercedLosslessly = bigDecimalContext || (Num.isFinite(statisticValue)
                && !statisticValue.isZero() && Num.isFinite(controlLimitValue) && !controlLimitValue.isZero()
                && Double.isFinite(statistic.doubleValue()) && Double.isFinite(rawControlLimit.doubleValue()));
        Num standardized;
        if (operandsCoercedLosslessly) {
            standardized = statisticValue.dividedBy(controlLimitValue);
        } else {
            // 操作数的上下文强制处理是失真的（饱和或下溢的操作数会导致比例错误）：先在 DECIMAL128
            // 精度下对无失真的原始形式进行划分，然后通过上下文工厂进行筛选。
            standardized = factory.numOf(statistic.bigDecimalValue().divide(rawControlLimit, MathContext.DECIMAL128));
        }
        if (!Num.isFinite(standardized)) {
            // 真正的比例超出了上下文工厂的限制；在缩小之前，先消除那些无意义的十进制形式。
            BigDecimal dampedQuotient = rawBaseAmount.divide(
                    BigDecimal.ONE.add(statistic.bigDecimalValue().divide(rawControlLimit, MathContext.DECIMAL128),
                            MathContext.DECIMAL128),
                    MathContext.DECIMAL128);
            return floorOrCapRecoveredQuotient(factory, baseAmountValue, dampedQuotient);
        }
        Num damped;
        if (!Num.isFinite(baseAmountValue) && Double.isFinite(rawBaseAmount.doubleValue())
                && Double.isFinite(standardized.doubleValue())) {
            // 一个有限的配置基础，在更窄的上下文工厂中溢出后，仍然可以在双倍空格中表示一个可表示的阻尼商。
            damped = factory.numOf(rawBaseAmount.doubleValue() / (1.0 + standardized.doubleValue()));
        } else if (!(factory.one().getDelegate() instanceof BigDecimal) && !Double.isFinite(rawBaseAmount.doubleValue())
                && Double.isFinite(standardized.doubleValue())) {
            // 在双背配置中，超出双范围的基础必须从其无损耗十进制形式中衰减，而不是通过饱和转换来衰减。
            BigDecimal dampedQuotient = rawBaseAmount.divide(
                    BigDecimal.ONE.add(standardized.bigDecimalValue(), MathContext.DECIMAL128), MathContext.DECIMAL128);
            return floorOrCapRecoveredQuotient(factory, baseAmountValue, dampedQuotient);
        } else {
            damped = baseAmountValue.dividedBy(factory.one().plus(standardized));
        }
        if (!Num.isFinite(damped)) {
            // 真正的衰减商超过了上下文工厂的范围：
            // 当强制的基数本身溢出时，在工厂中达到饱和状态
            // 上限；否则，规模在上下文 epsilon 下取整。
            return Num.isFinite(baseAmountValue) ? epsilonFloor(factory, baseAmountValue)
                    : saturationMagnitude(factory);
        }
        if (damped.isZero()) {
            return epsilonFloor(factory, baseAmountValue);
        }
        return capToDoubleRange(factory, damped);
    }

    // 统计数字/controlLimit 单独使用时可能无法终止（1/3），即使阻尼量足够，因此该限制被合并到了分子中。
    // 操作数在相同的十进制指数上进行比较，因此极端的数量级不会超出 BigDecimal 的 int 类型所能表示的范围。
    private BigDecimal unlimitedDampedQuotient(BigDecimal base, BigDecimal statistic) {
        if (exactSumDigits(rawControlLimit, statistic) <= EXACT_DIGIT_LIMIT) {
            try {
                long commonScale = Math.max(rawControlLimit.scale(), statistic.scale());
                BigInteger limit = alignedUnscaled(rawControlLimit, commonScale);
                BigDecimal numerator = base.multiply(new BigDecimal(limit));
                BigDecimal denominator = new BigDecimal(limit.add(alignedUnscaled(statistic, commonScale)));
                try {
                    return numerator.divide(denominator);
                } catch (ArithmeticException nonTerminating) {
                    return numerator.divide(denominator, MathContext.DECIMAL128);
                }
            } catch (ArithmeticException scaleOverflow) {
                // 整数溢出并不表示数值的大小；在有限的有效范围内进行计算更为合理。
            }
        }
        return roundedDampedAmount(base, statistic);
    }

    // Mantissas 和长指数会限制中间值的范围；只有最终数值必须符合 BigDecimal 的 int 范围。
    private BigDecimal roundedDampedAmount(BigDecimal base, BigDecimal statistic) {
        long limitExponent = exponent(rawControlLimit);
        long statisticExponent = exponent(statistic);
        BigDecimal ratio;
        long ratioExponent = 0;
        if (limitExponent - statisticExponent > NEGLIGIBLE_EXPONENT_GAP) {
            ratio = BigDecimal.ONE;
        } else if (statisticExponent - limitExponent > NEGLIGIBLE_EXPONENT_GAP) {
            ratio = mantissa(rawControlLimit).divide(mantissa(statistic), MathContext.DECIMAL128);
            ratioExponent = limitExponent - statisticExponent;
        } else {
            long shift = Math.max(limitExponent, statisticExponent);
            BigDecimal limit = mantissa(rawControlLimit).scaleByPowerOfTen((int) (limitExponent - shift));
            BigDecimal stat = mantissa(statistic).scaleByPowerOfTen((int) (statisticExponent - shift));
            ratio = limit.divide(limit.add(stat), MathContext.DECIMAL128);
        }
        BigDecimal product = mantissa(base).multiply(ratio, MathContext.DECIMAL128).stripTrailingZeros();
        long scale = product.scale() - (exponent(base) + ratioExponent);
        if (scale > Integer.MAX_VALUE) {
            return BigDecimal.ZERO;
        }
        if (scale < Integer.MIN_VALUE) {
            return base;
        }
        return new BigDecimal(product.unscaledValue(), (int) scale);
    }

    private static BigDecimal mantissa(BigDecimal value) {
        return new BigDecimal(value.unscaledValue(), value.precision());
    }

    private static long exponent(BigDecimal value) {
        return (long) value.precision() - value.scale();
    }

    private static BigInteger alignedUnscaled(BigDecimal value, long commonScale) {
        return value.unscaledValue().multiply(BigInteger.TEN.pow(Math.toIntExact(commonScale - value.scale())));
    }

    private static long exactSumDigits(BigDecimal first, BigDecimal second) {
        long mostSignificant = Math.max((long) first.precision() - first.scale(),
                (long) second.precision() - second.scale());
        long leastSignificant = Math.min(-(long) first.scale(), -(long) second.scale());
        return mostSignificant - leastSignificant + 1;
    }

    private static Num coerceToContextFactory(NumFactory factory, Num value) {
        if (value.getNumFactory() == factory) {
            return value;
        }
        if (factory.one().getDelegate() instanceof BigDecimal) {
            // BigDecimal 支持的目标：通过 BigDecimal 进行转换，保留小数部分
            // 数字和数值大小会被保留；在双精度数范围之外的有限值（例如 1e400）在通过原始双精度数类型传递时不会进行四舍五入。
            return factory.numOf(value.bigDecimalValue());
        }
        double doubleValue = value.doubleValue();
        // 一个有限源值，其双精度表示溢出时，会饱和到双精度能表示的最大数值，同时对于支持双精度类型的目标，会保持强制后的数值为有限值。
        return factory.numOf(Double.isFinite(doubleValue) ? doubleValue : Double.MAX_VALUE);
    }

    /**
     * 将配置的基础金额纳入回测上下文的 {@link NumFactory}
     * 中。该构造方法已在能力工厂中进行了验证，其精度可能与上下文的精度不同：此处转换的是无损失原始快照，因此上下文工厂的精确配置会直接四舍五入配置的值，而不是使用已经四舍五入的副本。
     */
    private Num coerceBaseAmountToContextFactory(NumFactory factory) {
        // 构造方法会确保配置的金额以十进制形式表示，且为正数和有限数值，但基于原生的能力工厂仍然可以
        // 超出范围的数值处理（例如 DoubleNumFactory.numOf（新值：BigDecimal("1e400")））
        // 因此，快速路径也需要一个有限的值，否则就会通往饱和路径。
        if (factory == baseAmount.getNumFactory() && Num.isFinite(baseAmount)) {
            return baseAmount;
        }
        if (factory.one().getDelegate() instanceof BigDecimal) {
            // BigDecimal 支持的目标：通过 BigDecimal 进行转换，保留小数部分
            // 数字和数值大小会被保留；在双精度数范围之外的有限值（例如 1e400）在通过原始双精度数类型传递时不会进行四舍五入。
            return factory.numOf(rawBaseAmount);
        }
        double doubleValue = rawBaseAmount.doubleValue();
        // 一个有限配置的值，其双精度表示溢出时，会饱和到双精度能表示的最大数值，同时使强制值对于双精度支持的目标仍然是有限的。
        return factory.numOf(Double.isFinite(doubleValue) ? doubleValue : Double.MAX_VALUE);
    }

    /**
     * 将配置的控制限幅从无损失原始快照中转换为上下文的 {@link NumFactory}，同时反映
     * {@link #coerceBaseAmountToContextFactory(NumFactory)}。
     */
    private Num coerceControlLimitToContextFactory(NumFactory factory) {
        if (factory.one().getDelegate() instanceof BigDecimal) {
            return factory.numOf(rawControlLimit);
        }
        double doubleValue = rawControlLimit.doubleValue();
        return factory.numOf(Double.isFinite(doubleValue) ? doubleValue : Double.MAX_VALUE);
    }

    private static BigDecimal requirePositiveFiniteRaw(Number value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        BigDecimal raw;
        if (value instanceof BigDecimal) {
            raw = (BigDecimal) value;
        } else if (value instanceof BigInteger) {
            raw = new BigDecimal((BigInteger) value);
        } else if (value instanceof Byte || value instanceof Short || value instanceof Integer
                || value instanceof Long) {
            // 整型类型可以直接进行转换，因此不会因 doubleValue()函数中的四舍五入而损失精度（Long.MAX_VALUE 会向上取整 1 ulp）。
            raw = BigDecimal.valueOf(value.longValue());
        } else {
            double doubleValue = value.doubleValue();
            if (!Double.isFinite(doubleValue)) {
                throw new IllegalArgumentException(name + " must be finite");
            }
            raw = BigDecimal.valueOf(doubleValue);
        }
        if (raw.signum() <= 0) {
            throw new IllegalArgumentException(name + " must be > 0");
        }
        return raw;
    }

    /**
     * 在原始双精度浮点数的范围内，上下文工厂能够表示的最大幅度，通过 {@link Num#doubleValue()} 进行回测验证。 当工厂的
     * {@code Double.MAX_VALUE}
     * 本身超过那个范围时（即一个以浮点数表示的工厂，或者一个具有较少有效位数的十进制上下文，少于最短双精度表示的有效位数），这些数值会被二分，以恢复最接近的最高上下文值，其
     * {@code doubleValue()} 仍然是一个有限值，而不是一个保守的固定 {@code Double.MAX_VALUE}。
     */
    private static Num saturationMagnitude(NumFactory factory) {
        Num ceiling = factory.numOf(Double.MAX_VALUE);
        if (Double.isFinite(ceiling.doubleValue())) {
            return ceiling;
        }
        double low = 1.0;
        double high = Double.MAX_VALUE;
        Num highestFinite = factory.one();
        while (Math.nextDown(high) > low) {
            double mid = low / 2.0 + high / 2.0;
            Num candidate = factory.numOf(mid);
            if (Double.isFinite(candidate.doubleValue())) {
                highestFinite = candidate;
                low = mid;
            } else {
                high = mid;
            }
        }
        return highestFinite;
    }

    /**
     * 一个正的十进制商仍然可以将上下文工厂的下溢值设置为零； 在上下文 epsilon 的情况下，将其值设为零，而不是返回零。
     */
    private static Num floorOrCapRecoveredQuotient(NumFactory factory, Num baseAmountValue, BigDecimal dampedQuotient) {
        Num recovered = factory.numOf(dampedQuotient);
        if (recovered.isZero()) {
            return epsilonFloor(factory, baseAmountValue);
        }
        return capToDoubleRange(factory, recovered);
    }

    private static Num capToDoubleRange(NumFactory factory, Num amount) {
        return Double.isFinite(amount.doubleValue()) ? amount : saturationMagnitude(factory);
    }

    /**
     * 上下文 epsilon 由强制的底数范围所限定。当底数超出上下文工厂的范围，导致数值变为非有限值时，工厂的上限会起作用，从而使下限保持有限，同时
     * {@link PositionSizer} 契约得以维持。
     */
    private static Num epsilonFloor(NumFactory factory, Num baseAmountValue) {
        return factory.epsilon().min(Num.isFinite(baseAmountValue) ? baseAmountValue : saturationMagnitude(factory));
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " baseAmount: " + rawBaseAmount + " controlLimit: " + rawControlLimit;
    }
}
