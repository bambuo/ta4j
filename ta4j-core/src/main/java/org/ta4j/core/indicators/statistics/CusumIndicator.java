/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 单边、加权的累积和（CUSUM）统计指标。
 *
 * <p>
 * CUSUM 能够检测被监控的值偏离目标均值 {@code targetMean} 的情况。在每个可寻址索引 {@code t} 处，它会累计差额。
 *
 * <pre>
 * S_t = max(0, S_{t-1} + clip(mu0 - X_t - k, +-clipFactor * sigmaHat_{t-1}))
 * </pre>
 *
 * 其中，{@code mu0} 代表 {@code targetMean}，{@code k} 代表 {@code allowance}，而
 * {@code S} 则在第一个可寻址的 K 线上以 {@code max(0, mu0 - X_begin - k)}
 * 为起始值进行初始化。原始增量经过对指数平滑法平均绝对偏差的修匀处理。
 *
 * <pre>
 * sigmaHat_t = scaleDecay * sigmaHat_{t-1} + (1 - scaleDecay) * |mu0 - X_t - k|
 * </pre>
 *
 * 因此，孤立的异常值不会主导累计统计数据；只有持续偏离目标的情况才会引起 {@code S} 的警报。
 * 当之前的偏差比例为零时（迄今为止所有原始增量都完全为零），舍入界限也为零：第一个非零偏差会被完全抑制，其原始幅度会恢复到
 * {@code sigmaHat}，因此单个异常值不会在完美符合目标后的运行中对统计数据产生显著影响。
 *
 * <p>
 * 原始 {@code outlierClipFactor} 和 {@code scaleDecay} 参数与其工厂校准后的算术值分别保留。
 * 一个粗糙的工厂可能会将如 {@code 0.9999} 这样的在范围内衰减值四舍五入至其边界
 * {@code 1}，而一个极端的剪切因子可能会下溢至零或溢出至一个非有限值。
 * 即使偏差比例更新低于下限，也会完全保留这些更新，直到应用裁剪因子为止，从而允许一个可表示的完成边界得以保留。
 * 保留原始参数可以避免算术运算以及描述符/JSON 格式的数据往返传输。
 *
 * <p>
 * 当源指标从链的种子原点开始升温时，其值为 {@code NaN}。非有限输入会延续之前的 CUSUM 值（在第一个可寻址的 K
 * 线中初始化为零），并且不会改变偏差比例，因此数据中的差异既不会触发也不会重置该统计指标。
 *
 * 如果派生偏差、偏差比例或累积 CUSUM 超出数值表示范围（即 {@code DoubleNum}
 * 系列在极端值之间跳跃），则超出部分将以活跃工厂能够表示的最大有限幅度进行饱和处理（对于以双精度和十进制为基础的工厂，为双精度浮点数的工厂，则采用浮点数的最大幅度），而不是显示无穷大。因此，复合的
 * kill 开关仍然会对极端情况作出反应，而窗口化限制永远不会因非有限范围而失效。
 * 原始有限目标均值和允许值与当前值以精确的十进制空间进行合并，之后仅进行一次缩小。 即使两个参数各自都超过了活跃工厂的允许范围（例如
 * {@code (1e400 + 1e308) - 0 - 1e400 = 1e308}），这种差异仍然可以被保留。
 *
 * <p>
 * 一个实时实例在保留头部的淘汰过程中继续其统计和偏差比例的计算，包括在每个追加操作中读取一根 K 线窗口的数据。
 * 一个新的实例，或者一个没有缓存的前驱的被废弃的链，从第一个保留的 K 线开始。
 * 四舍五入的刻度以及任何精确的向下舍入余数共享一个有限的缓存条目和一个无效生命周期。
 * 在并发的修剪或终端栏编辑操作将统计数据与其偏差刻度分离时，读取序列化监控-在缓存锁获取后重试。
 *
 * <p>
 * 典型的用法是在权益曲线或收益率流上设置一个统计控制限制开关：例如，构建 CUSUM，从 {@code Returns} 开始，当
 * {@code NumericIndicator.of(cusum).isGreaterThan(H)} 达到时停止交易，其中 {@code H}
 * 是从波动率监控器如 {@code NumericIndicator.of(ewmaVariance).sqrt().multipliedBy(h)}
 * 中得出的，而 {@code h} 大约在四到五之间。
 *
 * @since 0.24.2
 */
public class CusumIndicator extends RecursiveCachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final BigDecimal targetMean;
    private final BigDecimal allowance;
    private final BigDecimal outlierClipFactor;
    private final transient Num appliedOutlierClipFactor;
    private final transient boolean exactOutlierClipFactorArithmetic;
    private final BigDecimal scaleDecay;
    private final transient DeviationScaleIndicator deviationScale;
    private transient int chainStartIndex;

    /**
     * {@inheritDoc}
     *
     * <p>
     * 通过完整的递归缓存读取来序列化保留头检查，因此该指标的监控在递归缓存写入锁之前总是会被获取。 递归读取可以安全地重新进入监视器。
     * 再次读取统计数据和偏差比例数据，直到没有保留头部的移除或 K
     * 线历史的修改（如终端栏的编辑）将它们分开，因此返回的一个值总是与从相同输入计算出的统计数据和比例值配对。
     */
    @Override
    public synchronized Num getValue(int index) {
        BarSeries series = getBarSeries();
        for (int attempt = 0;; attempt++) {
            if (seriesChangeRetriesExhausted(attempt)) {
                return NaN.NaN;
            }
            int removedBarsCount = series.getRemovedBarsCount();
            long barHistoryRevision = series.getBarHistoryRevision();
            Num value = super.getValue(index);
            deviationScale.getValue(index);
            if (series.getRemovedBarsCount() == removedBarsCount
                    && series.getBarHistoryRevision() == barHistoryRevision) {
                return value;
            }
        }
    }

    /**
     * 创建一个关闭价格 CUSUM 指标，默认参数为 {@code outlierClipFactor = 3.0} 和
     * {@code scaleDecay = 0.94}。
     *
     * @param series     K 线序列
     * @param targetMean 受控过程均值 {@code mu0}；必须是有限的
     * @param allowance  可接受的偏差 {@code k} 必须大于等于 0
     * @since 0.24.2
     */
    public CusumIndicator(BarSeries series, Number targetMean, Number allowance) {
        this(validateParameters(closePrice(series), targetMean, allowance, 3.0, 0.94));
    }

    /**
     * 创建一个收盘价 CUSUM 指标。
     *
     * @param series            K 线序列
     * @param targetMean        受控过程均值 {@code mu0}；必须是有限的
     * @param allowance         可接受的偏差 {@code k} 必须大于等于 0
     * @param outlierClipFactor 加权因子；必须大于 0
     * @param scaleDecay        偏差比例的 EWMA 衰减；必须介于(0, 1)之间
     * @since 0.24.2
     */
    public CusumIndicator(BarSeries series, Number targetMean, Number allowance, Number outlierClipFactor,
            Number scaleDecay) {
        this(validateParameters(closePrice(series), targetMean, allowance, outlierClipFactor, scaleDecay));
    }

    private static ClosePriceIndicator closePrice(BarSeries series) {
        return new ClosePriceIndicator(Objects.requireNonNull(series, "series must not be null"));
    }

    /**
     * 构造方法使用默认参数 {@code outlierClipFactor = 3.0} 和 {@code scaleDecay = 0.94}。
     *
     * @param indicator  用于监测均值变化的指标
     * @param targetMean 受控过程均值 {@code mu0}
     * @param allowance  可接受的偏差 {@code k} 必须大于等于 0
     * @since 0.24.2
     */
    public CusumIndicator(Indicator<Num> indicator, Number targetMean, Number allowance) {
        this(validateParameters(indicator, targetMean, allowance, 3.0, 0.94));
    }

    /**
     * 构造方法。
     *
     * @param indicator         用于监测均值变化的指标
     * @param targetMean        受控过程均值 {@code mu0}；必须是有限的
     * @param allowance         可接受的偏差 {@code k} 必须大于等于 0
     * @param outlierClipFactor 加权因子；必须大于 0
     * @param scaleDecay        偏差比例的 EWMA 衰减；必须介于(0, 1)之间
     * @since 0.24.2
     */
    public CusumIndicator(Indicator<Num> indicator, Number targetMean, Number allowance, Number outlierClipFactor,
            Number scaleDecay) {
        this(validateParameters(indicator, targetMean, allowance, outlierClipFactor, scaleDecay));
    }

    private CusumIndicator(Parameters parameters) {
        super(parameters.indicator());

        this.indicator = parameters.indicator();
        this.targetMean = parameters.targetMean();
        this.allowance = parameters.allowance();
        this.outlierClipFactor = parameters.outlierClipFactor();
        this.appliedOutlierClipFactor = parameters.appliedOutlierClipFactor();
        this.exactOutlierClipFactorArithmetic = parameters.exactOutlierClipFactorArithmetic();
        this.scaleDecay = parameters.rawScaleDecay();
        this.deviationScale = new DeviationScaleIndicator(this.indicator, this.targetMean, this.allowance,
                parameters.oneMinusScaleDecay(), parameters.rawComplementScaleDecay());
    }

    private static Parameters validateParameters(Indicator<Num> indicator, Number targetMean, Number allowance,
            Number outlierClipFactor, Number scaleDecay) {
        Objects.requireNonNull(indicator, "indicator must not be null");
        if (indicator.getBarSeries() == null) {
            throw new IllegalArgumentException("indicator must be bound to a BarSeries");
        }
        NumFactory factory = indicator.getBarSeries().numFactory();
        BigDecimal validatedTargetMean = requireFiniteDecimal(targetMean, "targetMean");
        BigDecimal validatedAllowance = requireFiniteDecimal(allowance, "allowance");
        BigDecimal validatedOutlierClipFactor = requireFiniteDecimal(outlierClipFactor, "outlierClipFactor");
        ValidatedScaleDecay validatedScaleDecay = validateScaleDecay(scaleDecay, factory);
        if (validatedAllowance.signum() < 0) {
            throw new IllegalArgumentException("allowance must be >= 0");
        }
        if (validatedOutlierClipFactor.signum() <= 0) {
            throw new IllegalArgumentException("outlierClipFactor must be > 0");
        }
        Num appliedOutlierClipFactor = factory.numOf(validatedOutlierClipFactor);
        boolean exactOutlierClipFactorArithmetic = requiresExactFactorArithmetic(validatedOutlierClipFactor,
                appliedOutlierClipFactor, factory);
        return new Parameters(indicator, validatedTargetMean, validatedAllowance, validatedOutlierClipFactor,
                appliedOutlierClipFactor, exactOutlierClipFactorArithmetic, validatedScaleDecay.rawScaleDecay(),
                validatedScaleDecay.rawComplementScaleDecay(), validatedScaleDecay.oneMinusScaleDecay());
    }

    private static ValidatedScaleDecay validateScaleDecay(Number scaleDecay, NumFactory factory) {
        Objects.requireNonNull(scaleDecay, "scaleDecay must not be null");
        // 在值通过工厂处理之前，先对其进行验证：低精度的工厂可以将一个在有效范围内的数值（如 0.9999）四舍五入到其边界值 1，而将任意精度的
        // BigDecimal（如 1e-400）通过 doubleValue()函数处理后，该值会被缩放到零。
        // 用 BigDecimal 精确检查开区间 (0, 1)，并从原始值计算补数 1 - decay。
        // 若先用 double 相减，会引入二进制舍入误差（1d - 0.94 = 0.060000000000000005）。
        // 若先舍入衰减系数，当它被舍入为 1 时，补数就会变成零。
        // 这样即使精度较低，尺度更新仍然有效。精确恢复时从同一个值推导配套因子，避免分别乘以舍入后的权重。
        // 指标保留原始值，使描述符和 JSON 往返序列化时使用区间内的参数，避免写入舍入后的边界值。
        BigDecimal rawScaleDecay;
        if (scaleDecay instanceof BigDecimal decimalScaleDecay) {
            // 精确小数：仅通过精确的 BigDecimal 区间检查来限制精度。对 doubleValue() 的四舍五入操作会将 1e-400
            // 缩放到零，并将接近一的值如 0.999999999999999999999 舍入到一，这可能会导致超出范围的衰减被误判或不必要的拒绝。
            rawScaleDecay = decimalScaleDecay;
        } else {
            double narrowed = scaleDecay.doubleValue();
            if (!Double.isFinite(narrowed)) {
                throw new IllegalArgumentException("scaleDecay must be in (0, 1)");
            }
            rawScaleDecay = BigDecimal.valueOf(narrowed);
        }
        if (rawScaleDecay.compareTo(BigDecimal.ZERO) <= 0 || rawScaleDecay.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("scaleDecay must be in (0, 1)");
        }
        BigDecimal complement = BigDecimal.ONE.subtract(rawScaleDecay, ExactDecimalArithmetic.RECOVERY_CONTEXT);
        Num oneMinusScaleDecay = factory.numOf(complement);
        return new ValidatedScaleDecay(rawScaleDecay, complement, oneMinusScaleDecay);
    }

    private record ValidatedScaleDecay(BigDecimal rawScaleDecay, BigDecimal rawComplementScaleDecay,
            Num oneMinusScaleDecay) {
    }

    private record Parameters(Indicator<Num> indicator, BigDecimal targetMean, BigDecimal allowance,
            BigDecimal outlierClipFactor, Num appliedOutlierClipFactor, boolean exactOutlierClipFactorArithmetic,
            BigDecimal rawScaleDecay, BigDecimal rawComplementScaleDecay, Num oneMinusScaleDecay) {
    }

    @Override
    protected Num calculate(int index) {
        for (int attempt = 0;; attempt++) {
            if (seriesChangeRetriesExhausted(attempt)) {
                return NaN.NaN;
            }
            int beginIndex = getBarSeries().getBeginIndex();
            Num value = calculateRetained(index, beginIndex);
            if (getBarSeries().getBeginIndex() == beginIndex) {
                return value;
            }
        }
    }

    private Num calculateRetained(int index, int beginIndex) {
        if (beginIndex < 0) {
            return NaN.NaN;
        }
        if (index < beginIndex) {
            return getValue(beginIndex);
        }
        Num previous = index == beginIndex ? getCachedValueOrNull(index - 1) : getValue(index - 1);
        if (previous == null) {
            chainStartIndex = index;
            previous = getBarSeries().numFactory().zero();
        }
        if (index < (long) chainStartIndex + getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num current = indicator.getValue(index);
        if (!Num.isFinite(current)) {
            return Num.isFinite(previous) ? previous : getBarSeries().numFactory().zero();
        }
        Num deviation = exactDeviation(targetMean, current, allowance);
        ScaleState previousScale = deviationScale.previousState(index, beginIndex);
        if (previousScale != null && Num.isFinite(previousScale.value())) {
            Num bound = clippingBound(previousScale);
            deviation = deviation.max(bound.negate()).min(bound);
        }
        if (!Num.isFinite(previous)) {
            previous = getBarSeries().numFactory().zero();
        }
        Num updated = previous.plus(deviation);
        if (!Num.isFinite(updated)) {
            updated = saturationMagnitude(getBarSeries().numFactory());
        }
        return updated.max(getBarSeries().numFactory().zero());
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars();
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " targetMean: " + targetMean + " allowance: " + allowance;
    }

    private static BigDecimal requireFiniteDecimal(Number value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof java.math.BigInteger integer) {
            return new BigDecimal(integer);
        }
        if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) {
            return BigDecimal.valueOf(value.longValue());
        }
        double narrowed = value.doubleValue();
        if (!Double.isFinite(narrowed)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
        return BigDecimal.valueOf(narrowed);
    }

    private static boolean requiresExactFactorArithmetic(BigDecimal rawFactor, Num appliedFactor, NumFactory factory) {
        if (!Num.isFinite(appliedFactor) || !appliedFactor.isPositive()) {
            return true;
        }
        Num saturation = saturationMagnitude(factory);
        return appliedFactor.isEqual(saturation)
                && ExactDecimalArithmetic.exactValueOf(appliedFactor).compareTo(rawFactor) != 0;
    }

    /**
     * 将之前的偏差比例乘以保留的裁剪因子。通常的 {@link Num}
     * 乘法仍然作为快速路径。只有在比例更新出现下溢、因子转换下溢、溢出、饱和，或者完成的乘法结果出现溢出时，才会使用精确的十进制恢复方式；只有最终的结果才会被缩小或饱和。
     */
    private Num clippingBound(ScaleState previous) {
        Num previousScale = previous.value();
        BigDecimal exactScale = previous.exactUnderflow();
        if (exactScale == null && !exactOutlierClipFactorArithmetic) {
            Num bound = previousScale.multipliedBy(appliedOutlierClipFactor);
            if (Num.isFinite(bound)) {
                return bound;
            }
        }
        if (exactScale == null) {
            exactScale = ExactDecimalArithmetic.exactValueOf(previousScale);
        }
        BigDecimal exactBound = exactScale.multiply(outlierClipFactor, ExactDecimalArithmetic.RECOVERY_CONTEXT);
        NumFactory factory = getBarSeries().numFactory();
        Num narrowed = factory.numOf(exactBound);
        if (Num.isFinite(narrowed)) {
            return narrowed;
        }
        Num magnitude = saturationMagnitude(factory);
        return exactBound.signum() < 0 ? magnitude.negate() : magnitude;
    }

    /**
     * 活动工厂所能表示的最大有限幅度：对于以双精度和十进制为基础的工厂，其双精度上限；而当工厂的底层类型超过 {@code Double.MAX_VALUE}
     * 到无穷大时，则采用浮点数的上限。因此，对于所有类型的代理对象，都有相应的有限饱和度。
     */
    static Num saturationMagnitude(NumFactory factory) {
        Num doubleCeiling = factory.numOf(Double.MAX_VALUE);
        return Num.isFinite(doubleCeiling) ? doubleCeiling : factory.numOf(Float.MAX_VALUE);
    }

    /**
     * 从保留的原始参数和精确的有限源值中计算
     * {@code targetMean - current - allowance}，仅通过活跃的工厂来缩小最终偏差。这保留了不同超出范围的参数之间的抵消效果；只有真正无法表示的最终偏差才会被饱和。
     */
    static Num exactDeviation(BigDecimal targetMean, Num current, BigDecimal allowance) {
        BigDecimal exact = targetMean
                .subtract(ExactDecimalArithmetic.exactValueOf(current), ExactDecimalArithmetic.RECOVERY_CONTEXT)
                .subtract(allowance, ExactDecimalArithmetic.RECOVERY_CONTEXT);
        NumFactory factory = current.getNumFactory();
        Num narrowed = factory.numOf(exact);
        if (Num.isFinite(narrowed)) {
            return narrowed;
        }
        Num magnitude = saturationMagnitude(factory);
        return exact.signum() < 0 ? magnitude.negate() : magnitude;
    }

    private record ScaleState(Num value, BigDecimal exactUnderflow) {
        private ScaleState(Num value) {
            this(value, null);
        }
    }

    /**
     * 使用父级的确切补位更新权重，对原始 CUSUM 增量的绝对偏差进行指数平滑处理，得到 {@code mu0 - X_t - k}。
     * 遵循父级的非有限约定：缺口会携带之前的比例，并在第一个可寻址的 K 线上以零值开始。
     */
    private static final class DeviationScaleIndicator extends RecursiveCachedIndicator<ScaleState> {

        private final Indicator<Num> indicator;
        private final BigDecimal targetMean;
        private final BigDecimal allowance;
        private final Num oneMinusScaleDecay;
        private final BigDecimal rawComplementScaleDecay;
        private transient int chainStartIndex;

        private DeviationScaleIndicator(Indicator<Num> indicator, BigDecimal targetMean, BigDecimal allowance,
                Num oneMinusScaleDecay, BigDecimal rawComplementScaleDecay) {
            super(indicator);
            this.indicator = indicator;
            this.targetMean = targetMean;
            this.allowance = allowance;
            this.oneMinusScaleDecay = oneMinusScaleDecay;
            this.rawComplementScaleDecay = rawComplementScaleDecay;
        }

        @Override
        public int getCountOfUnstableBars() {
            return indicator.getCountOfUnstableBars();
        }

        @Override
        protected ScaleState calculate(int index) {
            for (int attempt = 0;; attempt++) {
                if (seriesChangeRetriesExhausted(attempt)) {
                    return new ScaleState(NaN.NaN);
                }
                int beginIndex = getBarSeries().getBeginIndex();
                ScaleState value = calculateRetained(index, beginIndex);
                if (getBarSeries().getBeginIndex() == beginIndex) {
                    return value;
                }
            }
        }

        private ScaleState previousState(int index, int beginIndex) {
            if (index == beginIndex) {
                synchronizeCacheWithSeries(getBarSeries());
                return getCachedValueOrNull(index - 1);
            }
            return getValue(index - 1);
        }

        private ScaleState calculateRetained(int index, int beginIndex) {
            if (beginIndex < 0) {
                return new ScaleState(NaN.NaN);
            }
            if (index < beginIndex) {
                return getValue(beginIndex);
            }
            ScaleState prior = previousState(index, beginIndex);
            if (prior == null) {
                chainStartIndex = index;
                prior = new ScaleState(NaN.NaN);
            }
            if (index < (long) chainStartIndex + getCountOfUnstableBars()) {
                return new ScaleState(NaN.NaN);
            }
            Num current = indicator.getValue(index);
            if (!Num.isFinite(current)) {
                return Num.isFinite(prior.value()) ? prior : new ScaleState(getBarSeries().numFactory().zero());
            }
            Num increment = CusumIndicator.exactDeviation(targetMean, current, allowance).abs();
            Num previous = prior.value();
            if (!Num.isFinite(previous)) {
                return new ScaleState(increment);
            }
            // 将保留相同条目中的精确残差，使其与四舍五入的值一致：
            // 缓存替换、后缀无效化以及淘汰机制都会同时产生影响。
            Num delta = increment.minus(previous);
            Num weightedDelta = delta.multipliedBy(oneMinusScaleDecay);
            Num updated = previous.plus(weightedDelta);
            BigDecimal exactPrevious = prior.exactUnderflow();
            if (exactPrevious != null || ExactDecimalArithmetic.requiresExactRecovery(updated, weightedDelta)) {
                return recoverExactUpdate(previous, exactPrevious, increment);
            }
            return new ScaleState(updated);
        }

        private ScaleState recoverExactUpdate(Num previous, BigDecimal exactPrevious, Num increment) {
            if (exactPrevious == null) {
                exactPrevious = ExactDecimalArithmetic.exactValueOf(previous);
            }
            BigDecimal updateWeight = appliedScaleWeight();
            MathContext context = ExactDecimalArithmetic.RECOVERY_CONTEXT;
            BigDecimal exactUpdated = exactPrevious.multiply(BigDecimal.ONE.subtract(updateWeight, context), context)
                    .add(ExactDecimalArithmetic.exactValueOf(increment).multiply(updateWeight, context), context);
            Num narrowed = getBarSeries().numFactory().numOf(exactUpdated);
            return new ScaleState(narrowed, narrowed.isZero() && exactUpdated.signum() != 0 ? exactUpdated : null);
        }

        /**
         * 精确的凸度权重与比例更新相关。 一个补充值如果使活动工厂的值降为零（在双网格上，{@code 1e-308} 中的 1 的衰减），则会将比例冻结在初始值。
         * 相反，如果衰减值低于活跃网格的阈值，则补数将四舍五入为 1，并会消除第一个操作数。 恢复机制在任一边界重新应用原始精确补充，因此两个凸值仍然有效。
         */
        private BigDecimal appliedScaleWeight() {
            if ((oneMinusScaleDecay.isZero() && rawComplementScaleDecay.signum() != 0)
                    || (oneMinusScaleDecay.isEqual(getBarSeries().numFactory().one())
                            && rawComplementScaleDecay.compareTo(BigDecimal.ONE) < 0)) {
                return rawComplementScaleDecay;
            }
            return ExactDecimalArithmetic.exactValueOf(oneMinusScaleDecay);
        }
    }
}
