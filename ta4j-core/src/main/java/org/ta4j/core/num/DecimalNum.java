/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.num;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.Serial;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 任意精度的表示 {@link BigDecimal}。一个 {@code Num} 由具有任意 {@link MathContext}（精度和舍入模式）的
 * {@code BigDecimal} 组成。
 *
 * <p>
 * 它使用的精度可达 {@value #DEFAULT_PRECISION} 位小数。
 *
 * @see BigDecimal
 * @see MathContext
 * @see RoundingMode
 * @see Num
 */
public final class DecimalNum implements Num {

    static final int DEFAULT_PRECISION = 16;
    private static final long serialVersionUID = 1L;
    private static final Logger log = LoggerFactory.getLogger(DecimalNum.class);
    private static final RoundingMode DEFAULT_ROUNDING_MODE = RoundingMode.HALF_UP;
    /**
     * 额外数字 {@link #pow(Num)} 的进位使其整数幂能够像精确值一样进行四舍五入处理。
     */
    private static final int POW_GUARD_DIGITS = 10;
    /**
     * 以十进制数字表示的最大精确幂次，用于表示一个具有无限精度的数。精确幂次的增长大约为 {@code digits(x) * n}
     * 位数字，因此一个紧凑的指数可以分配 GB 数。
     */
    static final long MAX_EXACT_POWER_DIGITS = 100_000L;
    private static final AtomicReference<MathContext> DEFAULT_MATH_CONTEXT = new AtomicReference<>(
            new MathContext(DEFAULT_PRECISION, DEFAULT_ROUNDING_MODE));

    private final MathContext mathContext;
    private final BigDecimal delegate;

    /**
     * 构造方法。
     *
     * <p>
     * 构建最精确的 {@code Num}，因为它能够将 {@code String} 转换为 {@code Num}，其精度至少为
     * {@link #DEFAULT_PRECISION}； 仅字符串参数能够准确表示数值。
     *
     * @param val Num 值的字符串表示
     * @deprecated 这个构造方法会将更高的精度传递到整体计算中。建议使用 {@link DecimalNum(String,
     *             MathContext)} 代替。{@link DecimalNumFactory#numOf(String)} 也会这样做。
     */
    @Deprecated(since = "0.18", forRemoval = true)
    private DecimalNum(final String val) {
        this.delegate = new BigDecimal(val);
        final var defaultContext = getDefaultMathContext();
        final int defaultPrecision = defaultContext.getPrecision();
        final int precision = Math.max(this.delegate.precision(), defaultPrecision);
        this.mathContext = precision == defaultPrecision ? defaultContext
                : new MathContext(precision, defaultContext.getRoundingMode());
    }

    /**
     * 构造方法。
     *
     * <p>
     * 它构建的 {@code Num} 比从 {@code double} 得到的更精确，因为它可以将 {@code String} 转换为
     * {@code Num}，精度达到 {@code precision}；只有字符串参数能够准确表示一个数值。
     *
     * @param val         Num 值的字符串表示
     * @param mathContext Num 值的精度
     */
    private DecimalNum(final String val, final MathContext mathContext) {
        this.mathContext = mathContext;
        this.delegate = new BigDecimal(val, mathContext);
    }

    private DecimalNum(final int val, final MathContext mathContext) {
        this.mathContext = mathContext;
        this.delegate = BigDecimal.valueOf(val);
    }

    private DecimalNum(final long val, final MathContext mathContext) {
        this.mathContext = mathContext;
        this.delegate = BigDecimal.valueOf(val);
    }

    private DecimalNum(final short val, final MathContext mathContext) {
        this.mathContext = mathContext;
        this.delegate = new BigDecimal(val, mathContext);
    }

    private DecimalNum(final float val, final MathContext mathContext) {
        this.mathContext = mathContext;
        this.delegate = BigDecimal.valueOf(val);
    }

    private DecimalNum(final double val, final MathContext mathContext) {
        this.mathContext = mathContext;
        this.delegate = BigDecimal.valueOf(val);
    }

    private DecimalNum(final BigDecimal val, final MathContext mathContext) {
        this.mathContext = mathContext;
        this.delegate = Objects.requireNonNull(val);
    }

    /**
     * 返回给定 {@code String} 的 {@code Num} 版本
     *
     * <p>
     * 构建最精确的 {@code Num}，因为它可以将 {@code String} 转换为 {@code Num}，精度达到
     * {@link #DEFAULT_PRECISION}；只有字符串参数能够准确表示一个数值。
     *
     * @param val 数值
     * @return 精度为 {@link #DEFAULT_PRECISION} 的 {@code Num}
     * @throws NumberFormatException 如果 {@code val} 等于 {@code "NaN"}
     */
    public static DecimalNum valueOf(final String val) {
        if (val.equalsIgnoreCase("NAN")) {
            throw new NumberFormatException();
        }
        return new DecimalNum(val);
    }

    /**
     * 返回给定 {@code String} 的 {@code Num} 版本，精度为 {@code precision}。
     *
     * @param val         数值
     * @param mathContext 以高精度输出。
     * @return 精度为 {@code precision} 的 {@code Num}
     * @throws NumberFormatException 如果 {@code val} 等于 {@code "NaN"}
     */
    public static DecimalNum valueOf(final String val, final MathContext mathContext) {
        if (val.equalsIgnoreCase("NAN")) {
            throw new NumberFormatException();
        }
        return new DecimalNum(val, mathContext);
    }

    /**
     * 返回给定 {@code Number} 的 {@code Num} 版本
     *
     * <p>
     * 返回最精确的 {@code Num} 值，因为它首先将 {@code val} 转换为 {@code String}，然后再转换为
     * {@code Num}，其精度为 {@link #DEFAULT_PRECISION}；只有字符串参数才能准确表示数值。
     *
     * @param val 数值
     * @return 精度为 {@link #DEFAULT_PRECISION} 的 {@code Num}
     * @throws NumberFormatException 如果 {@code val} 等于 {@code "NaN"}
     */
    public static DecimalNum valueOf(final Number val) {
        return valueOf(val.toString());
    }

    /**
     * 返回给定 {@code DoubleNum} 的 {@code DecimalNum} 版本
     *
     * <p>
     * 返回最精确的 {@code Num} 值，因为它首先将 {@code val} 转换为 {@code String}，然后再转换为
     * {@code Num}，其精度为 {@link #DEFAULT_PRECISION}；只有字符串参数才能准确表示数值。
     *
     * @param val 数值
     * @return 精度为 {@link #DEFAULT_PRECISION} 的 {@code Num}
     * @throws NumberFormatException 如果 {@code val} 等于 {@code "NaN"}
     */
    public static DecimalNum valueOf(final Num val) {
        return valueOf(val.bigDecimalValue());
    }

    /**
     * 返回在未指定精度时使用的默认 {@link MathContext}。
     *
     * @return 默认数学上下文。
     */
    public static MathContext getDefaultMathContext() {
        return DEFAULT_MATH_CONTEXT.get();
    }

    /**
     * 当未指定精度时，返回使用的默认精度。
     *
     * @return 默认精度
     */
    public static int getDefaultPrecision() {
        return getDefaultMathContext().getPrecision();
    }

    /**
     * 配置 {@link DecimalNum} 所使用的默认 {@link MathContext}。
     *
     * @param mathContext 新的默认数学计算上下文
     * @throws NullPointerException     如果 {@code mathContext} 等于 {@code null}
     * @throws IllegalArgumentException 如果 {@code mathContext#getPrecision()} 不为正
     * @since 0.19
     */
    public static void configureDefaultMathContext(final MathContext mathContext) {
        Objects.requireNonNull(mathContext, "mathContext");
        if (mathContext.getPrecision() <= 0) {
            throw new IllegalArgumentException("Precision must be greater than zero");
        }
        DEFAULT_MATH_CONTEXT.set(mathContext);
    }

    /**
     * 在保留当前四舍五入模式的同时，配置默认的精度。
     *
     * @param precision 新的默认精度（> 0）
     * @since 0.19
     */
    public static void configureDefaultPrecision(final int precision) {
        final var current = getDefaultMathContext();
        configureDefaultMathContext(new MathContext(precision, current.getRoundingMode()));
    }

    /**
     * 将默认精度和四舍五入模式重置为库的默认值。
     *
     * @since 0.19
     */
    public static void resetDefaultPrecision() {
        DEFAULT_MATH_CONTEXT.set(new MathContext(DEFAULT_PRECISION, DEFAULT_ROUNDING_MODE));
    }

    /**
     * 返回给定 {@code int} 的 {@code Num} 版本
     *
     * @param val 数值
     * @return {@code Num}
     */
    public static DecimalNum valueOf(final int val, final MathContext mathContext) {
        return new DecimalNum(val, mathContext);
    }

    /**
     * 返回给定 {@code long} 的 {@code Num} 版本
     *
     * @param val 数值
     * @return {@code Num}
     */
    public static DecimalNum valueOf(final long val, final MathContext mathContext) {
        return new DecimalNum(val, mathContext);
    }

    /**
     * 返回给定 {@code short} 的 {@code Num} 版本
     *
     * @param val 数值
     * @return {@code Num}
     */
    public static DecimalNum valueOf(final short val, final MathContext mathContext) {
        return new DecimalNum(val, mathContext);
    }

    /**
     * 返回给定 {@code float} 的 {@code Num} 版本
     *
     * <p>
     * <b>警告：</b> 返回的 {@code Num} 可能存在不准确之处。
     *
     * @param val 数值
     * @return {@code Num} 的值等于或近似等于 {@code val} 的值。
     * @throws NumberFormatException 如果 {@code val} 等于 {@code Float.NaN}
     */
    public static DecimalNum valueOf(final float val, final MathContext mathContext) {
        if (Float.isNaN(val)) {
            throw new NumberFormatException();
        }
        return new DecimalNum(val, mathContext);
    }

    /**
     * 返回给定 {@code double} 的 {@code Num} 版本
     *
     * <p>
     * <b>警告：</b> 返回的 {@code Num} 可能存在不准确之处。
     *
     * @param val 数值
     * @return {@code Num} 的值等于或近似等于 {@code val} 的值。
     * @throws NumberFormatException 如果 {@code val} 等于 {@code Double.NaN}
     */
    public static DecimalNum valueOf(final double val, final MathContext mathContext) {
        if (Double.isNaN(val)) {
            throw new NumberFormatException();
        }
        return new DecimalNum(val, mathContext);
    }

    /**
     * 返回给定 {@code BigDecimal} 的 {@code Num} 版本，精度为 {@code precision}。
     *
     * @param val         数值
     * @param mathContext 精确度
     * @return {@code Num}
     */
    public static DecimalNum valueOf(final BigDecimal val, final MathContext mathContext) {
        return new DecimalNum(val, mathContext);
    }

    /**
     * 如果常量之间存在具有精度为 0 的操作，以及与其他数字的运算，我们需要保留更高的精度。
     * <p>
     * 如果我们不提供设定上限的数学上下文，BigDecimal 会选择“无穷大”精度，这可能过于复杂了。
     *
     * @param first  十进制数字
     * @param second 十进制数字
     * @return 具有更高精度的数学上下文
     */
    private static MathContext chooseMathContextWithGreaterPrecision(final DecimalNum first, final DecimalNum second) {
        final var firstMathContext = first.getMathContext();
        final var secondMathContext = second.getMathContext();
        return firstMathContext.getPrecision() > secondMathContext.getPrecision() ? firstMathContext
                : secondMathContext;
    }

    /**
     * 返回基础 {@link BigDecimal} 代表。
     *
     * @return BigDecimal 本实例的委托实例
     */
    @Override
    public BigDecimal getDelegate() {
        return this.delegate;
    }

    @Override
    public NumFactory getNumFactory() {
        return DecimalNumFactory.getInstance(this.mathContext.getPrecision());
    }

    @Override
    public String getName() {
        return this.getClass().getSimpleName();
    }

    /**
     * 返回基础资产 {@link MathContext} 和 mathContext 的详细信息。
     *
     * @return 此实例的 MathContext
     */
    public MathContext getMathContext() {
        return this.mathContext;
    }

    @Override
    public BigDecimal bigDecimalValue() {
        return this.delegate;
    }

    @Override
    public Num plus(final Num augend) {
        if (augend.isNaN()) {
            return NaN;
        }
        final var decimalNum = (DecimalNum) augend;
        final var sumContext = chooseMathContextWithGreaterPrecision(decimalNum, this);
        final var result = this.delegate.add(decimalNum.delegate, sumContext);
        return new DecimalNum(result, sumContext);
    }

    /**
     * 返回一个 {@code Num}，其值为 {@code (this - augend)}，并根据上下文设置进行四舍五入。
     *
     * @see BigDecimal#subtract(java.math.BigDecimal, java.math.MathContext)
     */
    @Override
    public Num minus(final Num subtrahend) {
        if (subtrahend.isNaN()) {
            return NaN;
        }
        final var decimalNum = (DecimalNum) subtrahend;
        final var subContext = chooseMathContextWithGreaterPrecision(decimalNum, this);
        final var result = this.delegate.subtract(decimalNum.delegate, subContext);
        return new DecimalNum(result, subContext);
    }

    /**
     * 返回一个 {@code Num}，其值为 {@code this * multiplicand}，并根据上下文设置进行四舍五入。
     *
     * @see BigDecimal#multiply(java.math.BigDecimal, java.math.MathContext)
     */
    @Override
    public Num multipliedBy(final Num multiplicand) {
        if (multiplicand.isNaN()) {
            return NaN;
        }
        final var decimalNum = (DecimalNum) multiplicand;
        final var multiplicationContext = chooseMathContextWithGreaterPrecision(decimalNum, this);
        final var result = this.delegate.multiply(decimalNum.delegate, multiplicationContext);
        return new DecimalNum(result, multiplicationContext);
    }

    /**
     * 返回一个 {@code Num}，其值为 {@code (this / divisor)}，并根据上下文设置进行四舍五入。
     *
     * @see BigDecimal#divide(java.math.BigDecimal, java.math.MathContext)
     */
    @Override
    public Num dividedBy(final Num divisor) {
        if (divisor.isNaN() || divisor.isZero()) {
            return NaN;
        }
        final var decimalNum = (DecimalNum) divisor;
        final var divisionMathContext = chooseMathContextWithGreaterPrecision(decimalNum, this);
        final var result = this.delegate.divide(decimalNum.delegate, divisionMathContext);
        return new DecimalNum(result, divisionMathContext);
    }

    /**
     * 返回一个 {@code Num}，其值为 {@code (this % divisor)}，并根据上下文设置进行四舍五入。
     *
     * @see BigDecimal#remainder(java.math.BigDecimal, java.math.MathContext)
     */
    @Override
    public Num remainder(final Num divisor) {
        if (divisor.isNaN() || divisor.isZero()) {
            return NaN;
        }
        final var decimalNum = (DecimalNum) divisor;
        final var moduloContext = chooseMathContextWithGreaterPrecision(decimalNum, this);
        final var result = this.delegate.remainder(decimalNum.delegate, moduloContext);
        return new DecimalNum(result, moduloContext);
    }

    @Override
    public Num floor() {
        return new DecimalNum(this.delegate.setScale(0, RoundingMode.FLOOR), this.mathContext);
    }

    @Override
    public Num ceil() {
        return new DecimalNum(this.delegate.setScale(0, RoundingMode.CEILING), this.mathContext);
    }

    /**
     * @see BigDecimal#pow(int, java.math.MathContext)
     */
    @Override
    public Num pow(final int n) {
        if (this.isZero() && n < 0) {
            return NaN;
        }
        try {
            if (this.mathContext.getPrecision() == 0) {
                return new DecimalNum(exactPow(n), this.mathContext);
            }
            return new DecimalNum(this.delegate.pow(n, this.mathContext), this.mathContext);
        } catch (ArithmeticException e) {
            return NaN;
        }
    }

    /**
     * 计算 {@code this^n} 的精度无限：正幂在 {@link #MAX_EXACT_POWER_DIGITS} 位小数后保持精确，负幂则四舍五入到
     * {@link #DEFAULT_PRECISION} 位，因为 {@code 1/x^k} 不需要终止。
     */
    private BigDecimal exactPow(final int n) {
        if (n < 0) {
            return this.delegate.pow(n, new MathContext(DEFAULT_PRECISION, this.mathContext.getRoundingMode()));
        }
        if (n > 1 && (long) this.delegate.precision() * n > MAX_EXACT_POWER_DIGITS) {
            throw new ArithmeticException("Exact power would exceed " + MAX_EXACT_POWER_DIGITS
                    + " digits; use a finite MathContext precision");
        }
        return this.delegate.pow(n);
    }

    /**
     * 返回一个 {@code Num}，其值为 {@code √(this)}，其中 {@code precision} =
     * {@link #DEFAULT_PRECISION}。
     *
     * @see DecimalNum#sqrt(MathContext)
     */
    @Override
    public Num sqrt() {
        return sqrt(this.mathContext);
    }

    @Override
    public Num sqrt(final MathContext precisionContext) {
        log.trace("delegate {}", this.delegate);
        final int comparedToZero = this.delegate.compareTo(BigDecimal.ZERO);
        switch (comparedToZero) {
        case -1:
            return NaN;
        case 0:
            return DecimalNumFactory.getInstance().zero();
        }

        // BigDecimal.sqrt 在不证明根的情况下，无法实现无限精度
        // 终止，对于大型非平方数来说是无限制的工作；请使用 DEFAULT_PRECISION，就像之前一样。
        final MathContext workingContext = precisionContext.getPrecision() == 0
                ? new MathContext(DEFAULT_PRECISION, precisionContext.getRoundingMode())
                : precisionContext;
        return DecimalNum.valueOf(this.delegate.sqrt(workingContext), precisionContext);
    }

    @Override
    public Num log() {
        // Algorithm: http://functions.wolfram.com/ElementaryFunctions/Log/10/
        // https://stackoverflow.com/a/6169691/6444586
        final Num logx;
        if (isNegativeOrZero()) {
            return NaN;
        }

        if (this.delegate.equals(BigDecimal.ONE)) {
            logx = DecimalNum.valueOf(BigDecimal.ZERO, this.mathContext);
        } else {
            final long ITER = 1000;
            final BigDecimal x = this.delegate.subtract(BigDecimal.ONE);
            BigDecimal ret = new BigDecimal(ITER + 1);
            for (long i = ITER; i >= 0; i--) {
                BigDecimal N = new BigDecimal(i / 2 + 1).pow(2);
                N = N.multiply(x, this.mathContext);
                ret = N.divide(ret, this.mathContext);

                N = new BigDecimal(i + 1);
                ret = ret.add(N, this.mathContext);

            }
            ret = x.divide(ret, this.mathContext);

            logx = DecimalNum.valueOf(ret, this.mathContext);
        }
        return logx;
    }

    @Override
    public Num exp() {
        BigDecimal term = BigDecimal.ONE;
        BigDecimal sum = BigDecimal.ONE;
        final BigDecimal exponent = this.delegate;

        int i = 1;
        while (term.signum() != 0) {
            term = term.multiply(exponent, this.mathContext).divide(BigDecimal.valueOf(i), this.mathContext);
            final BigDecimal next = sum.add(term, this.mathContext);
            if (next.compareTo(sum) == 0) {
                break;
            }
            sum = next;
            i++;
        }

        return DecimalNum.valueOf(sum, this.mathContext);
    }

    @Override
    public Num abs() {
        return new DecimalNum(this.delegate.abs(), this.mathContext);
    }

    @Override
    public Num negate() {
        return new DecimalNum(this.delegate.negate(), this.mathContext);
    }

    @Override
    public boolean isZero() {
        return this.delegate.signum() == 0;
    }

    @Override
    public boolean isPositive() {
        return this.delegate.signum() > 0;
    }

    @Override
    public boolean isPositiveOrZero() {
        return this.delegate.signum() >= 0;
    }

    @Override
    public boolean isNegative() {
        return this.delegate.signum() < 0;
    }

    @Override
    public boolean isNegativeOrZero() {
        return this.delegate.signum() <= 0;
    }

    @Override
    public boolean isEqual(final Num other) {
        return !other.isNaN() && compareTo(other) == 0;
    }

    /**
     * 检查此值与另一个值是否匹配，精度要求很高。
     *
     * @param other     另一个值，不为空
     * @param precision 整数精度
     * @return 如果此值与指定值精确到一定的精度，则返回“true”，否则返回“false”。
     */
    public boolean matches(final Num other, final int precision) {
        final Num otherNum = DecimalNum.valueOf(other.toString(), this.mathContext);
        final Num thisNum = DecimalNum.valueOf(this.toString(), this.mathContext);
        if (thisNum.toString().equals(otherNum.toString())) {
            return true;
        }
        if (log.isDebugEnabled()) {
            log.debug("{} from {} does not match", thisNum, this);
            log.debug("{} from {} to precision {}", otherNum, other, precision);
        }
        return false;
    }

    /**
     * 检查该值是否在与偏移量相关的范围内与另一个值相匹配。
     *
     * @param other 另一个值，不为空
     * @param delta {@link Num} 偏移量
     * @return 如果这与指定值之间的偏差符合，则返回 true；否则返回 false。
     */
    public boolean matches(final Num other, final Num delta) {
        final Num result = this.minus(other);
        if (!result.isGreaterThan(delta)) {
            return true;
        }
        if (log.isDebugEnabled()) {
            log.debug("{} does not match", this);
            log.debug("{} within offset {}", other, delta);
        }
        return false;
    }

    @Override
    public boolean isGreaterThan(final Num other) {
        return !other.isNaN() && compareTo(other) > 0;
    }

    @Override
    public boolean isGreaterThanOrEqual(final Num other) {
        return !other.isNaN() && compareTo(other) > -1;
    }

    @Override
    public boolean isLessThan(final Num other) {
        return !other.isNaN() && compareTo(other) < 0;
    }

    @Override
    public boolean isLessThanOrEqual(final Num other) {
        return !other.isNaN() && this.delegate.compareTo(((DecimalNum) other).delegate) < 1;
    }

    /**
     * @return {@code Num} 的值等于 {@code Num} 和 {@code other} 中较小的一个。如果它们相等，则根据
     *         {@link #compareTo(Num) compareTo}方法的定义，返回 {@code this}。
     */
    @Override
    public Num min(final Num other) {
        return other.isNaN() ? NaN : (compareTo(other) <= 0 ? this : other);
    }

    /**
     * @return {@code Num} 的值等于 {@code Num} 和 {@code other} 中较大的一个。如果它们相等，则根据
     *         {@link #compareTo(Num) compareTo}方法的定义，返回 {@code this}。
     */
    @Override
    public Num max(final Num other) {
        return other.isNaN() ? NaN : (compareTo(other) >= 0 ? this : other);
    }

    @Override
    public int hashCode() {
        try {
            return this.delegate.stripTrailingZeros().hashCode();
        } catch (ArithmeticException scaleOverflow) {
            // 剥离后的刻度会低于 Integer.MIN_VALUE，因此没有相等的值
            // 有一个可表示的简化形式；对标准化部分进行哈希处理。
            final BigDecimal strippedUnscaled = new BigDecimal(this.delegate.unscaledValue()).stripTrailingZeros();
            final long scale = (long) this.delegate.scale() + strippedUnscaled.scale();
            return 31 * strippedUnscaled.unscaledValue().hashCode() + Long.hashCode(scale);
        }
    }

    /**
     * <b>警告：</b> 如果 {@code this} 和 {@code obj} 都为 {@link NaN#NaN}，则此方法返回
     * {@code true}。
     *
     * @return 如果 {@code this} 对象与 {@code obj} 参数相同，则结果为 {@link #compareTo(Num)
     *         compareTo}方法定义的 true；否则结果为 false。
     */
    @Override
    public boolean equals(final Object obj) {
        if (!(obj instanceof DecimalNum)) {
            return false;
        }
        return this.delegate.compareTo(((DecimalNum) obj).delegate) == 0;
    }

    @Override
    public int compareTo(final Num other) {
        return other.isNaN() ? 0 : this.delegate.compareTo(((DecimalNum) other).delegate);
    }

    @Override
    public String toString() {
        return this.delegate.toString();
    }

    /**
     * 返回一个 {@code Num}，其值为<code>(this<sup>n</sup>)</code>。
     *
     * <p>
     * 如果 {@code n} 等于 {@link NaN} 或无穷大（包括原始值），或者计算幂时产生未定义或无穷大的值（例如取负数的分数幂或除以零），则返回
     * {@link NaN#NaN}。
     *
     * @param n 将这个 {@code Num} 提升的力量
     * @return <code>this<sup>n</sup></code>，若值无效、为无穷大或超出
     *         {@link BigDecimal#pow(int, MathContext)} 的限制，则返回 {@link NaN#NaN}
     */
    @Override
    public Num pow(final Num n) {
        if (!Num.isFinite(n)) {
            return NaN;
        }
        if (this.isZero() && n.isNegative()) {
            return NaN;
        }

        try {
            return powFinite(n instanceof DecimalNum dn ? dn : DecimalNum.valueOf(n));
        } catch (ArithmeticException e) {
            return NaN;
        }
    }

    private Num powFinite(final DecimalNum decimalN) {

        // 没有 BigDecimal.pow(BigDecimal)。我们可以做：
        // double Math.pow(double delegate.doubleValue(), double n) 但是这可能会超出三个双精度数的任何一位。
        // 改为执行：
        // x^(a+b) = x^a * x^b
        // 位置：
        // n = a+b
        // 是一个整数（确保不会超出 int 的范围）
        // 剩余部分 0 <= b < 1
        // So:
        // x^a 使用 DecimalNum ((DecimalNum) x).pow(int a) 不会超出 Num x^b 使用 double
        // Math.pow(double x, double b) 不会超出 double，因为 b
        // < 1.
        // As suggested: https://stackoverflow.com/a/3590314

        // 得到n = a+b，精度与n 相同。
        final BigDecimal aplusb = decimalN.delegate;
        // 得到余数 0 <= b < 1，但精度不如双精度数
        final BigDecimal b = aplusb.remainder(BigDecimal.ONE);
        // bDouble 精度降低
        final double bDouble = b.doubleValue();
        // 获取整数a
        final BigDecimal a = aplusb.subtract(b);
        // 将 a 转换为 int 时，超出范围导致失败
        final int aInt = a.intValueExact();
        // 负底的小数幂是未定义的；在 x^a 之前检测出来，因为 BigDecimal 会拒绝处理负整数部分，且精度不受限制
        if (this.delegate.signum() < 0 && b.signum() != 0) {
            return NaN;
        }
        // 在工作精度加上保护位数的情况下，精确幂次的增长方式为数字(x)乘以a 个数字，这会阻止大指数的出现，并且结果无论如何都会被四舍五入到
        // mathContext。
        final int precision = this.mathContext.getPrecision();
        final BigDecimal xpowa;
        if (precision == 0) {
            // 无限精度：精确的正幂值有大小限制，负幂值则四舍五入到 DEFAULT_PRECISION（1/x^k 可能不会终止）。
            xpowa = exactPow(aInt);
        } else {
            xpowa = this.delegate.pow(aInt,
                    new MathContext(precision + POW_GUARD_DIGITS, this.mathContext.getRoundingMode()));
        }
        // 使用 double 进行幂运算(double, double)
        final double xpowb = Math.pow(this.delegate.doubleValue(), bDouble);
        if (!Double.isFinite(xpowb)) {
            return NaN;
        }
        // 使用 PrecisionNum.multiply(PrecisionNum)
        final BigDecimal result = xpowa.multiply(BigDecimal.valueOf(xpowb));
        return new DecimalNum(result.toString(), this.mathContext);
    }

    @Serial
    private void readObject(final ObjectInputStream stream) throws IOException, ClassNotFoundException {
        stream.defaultReadObject();
        if (this.delegate == null) {
            throw new InvalidObjectException("Delegate BigDecimal must not be null");
        }
        if (this.mathContext == null) {
            throw new InvalidObjectException("MathContext must not be null");
        }
    }

    @Serial
    private void readObjectNoData() throws InvalidObjectException {
        throw new InvalidObjectException("DecimalNum class data is required");
    }

}
