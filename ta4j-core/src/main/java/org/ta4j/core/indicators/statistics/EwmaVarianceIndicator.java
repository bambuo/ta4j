/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Objects;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 指数加权移动方差（EWMA 方差）。
 *
 * <p>
 * 该工具会跟踪被监控指标的当前波动情况。
 *
 * <pre>
 * sigma^2_t = decayFactor * sigma^2_{t-1} + (1 - decayFactor) * (X_t - mu_{t-1})^2
 * </pre>
 *
 * 其中，{@code mu} 是一个 EWMA 平均递归，适用于相同的 {@code barCount}
 * 以及相同的衰减系数（因此两条路径始终具有相同的衰减权重），而递归的起始值则基于种子窗口的总体方差来确定。
 * 种子值是通过补偿窗口均值和每项缩放的平方偏差计算得出的，因此，即使其简单的平方和会导致数字表示溢出（例如，一个窗口的 población
 * 方差虽然可以表示，但包含的一根 K 线的大小足以使其平方值溢出），该种子值仍然会给出一个有限的值。
 * 当前一个状态为非有限状态时，种子也会重新锚定递归过程：当只有方差部分已经崩溃时，它会在以前一个索引处保留的 EWMA
 * 均值为中心的种子窗口上重新锚定，因此发布的均值和方差仍然描述同一个估计值。
 *
 * <p>
 * 在预热期，该值的值为 {@code NaN}，随着温度升高，变为
 * {@code getCountOfUnstableBars() = indicator.getCountOfUnstableBars() + barCount - 1}。当输入值非有限或发生极端变化，其衍生偏差超出数字表示范围时，结果将变为
 * {@code NaN}。 在 {@code barCount > 1} 状态下，滚动种子窗口中仍然包含缺口 K 线，因此该值会保持为
 * {@code NaN}，直到缺口完全离开种子窗口，而不是在下一个有限时间窗口中恢复。 加权平方偏差
 * {@code (1 - decayFactor) * deviation^2}
 * 是通过将偏差因子乘以补充权重后，再进行乘积运算来累加得到的。因此，即使偏差的平方超过一定范围，仍然会产生一个有限的加权贡献。
 * 一个自身总体方差为非有限的种子窗口会发布
 * {@code NaN}，而不是一个非有限的种子，因此组合式杀机在有限窗口可用之前不会打开。较小的衰减因子对波动率的变化反应更快，但会导致更嘈杂的估计结果。
 *
 * <p>
 * 一个实时实例在保留的头部淘汰过程中继续保留其缓存的前身，包括在每个追加操作中一根 K 线窗口中出现的单根 K 线种子。
 * 一个新的实例，或者一个其前驱被无效的链，从保留的头部开始，并从这个种子起源处开始计数。 种子或恢复数据在 {@code NaN}
 * 状态下保持不变，直到完整的种子窗口及其源数据预热过程完成；缓存中的不稳定前代数据无法替代缺失的种子数据。
 * 保留的缓存值描述的是历史数据，而不是仅针对当前窗口时段新构建的估计值。 在修剪或终端栏编辑过程中，需要考虑到括号中的移除次数、K
 * 线历史数据的修订和重试情况，以及计算速度的快慢。
 *
 * <p>
 * 结合 {@link CusumIndicator}，这构成了统计控制限制杀伤开关的波动率部分，例如，控制限制
 * {@code H = NumericIndicator.of(ewmaVariance).sqrt().multipliedBy(h)} 与
 * {@code h} 在四到五之间。
 *
 * @since 0.24.2
 */
public class EwmaVarianceIndicator extends RecursiveCachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;
    private final double decayFactor;
    private final transient SharedMeanIndicator meanIndicator;
    private final transient Num decay;
    private final transient Num oneMinusDecay;
    private final transient BigDecimal exactOneMinusDecay;
    private transient int chainStartIndex;

    /**
     * 创建一个接近价格的 EWMA 方差指标
     *
     * @param series      K 线序列
     * @param barCount    种子窗口长度；必须大于等于 1
     * @param decayFactor EWMA 衰减因子；必须介于(0, 1)之间
     * @since 0.24.2
     */
    public EwmaVarianceIndicator(BarSeries series, int barCount, double decayFactor) {
        this(validateParameters(closePrice(series), barCount, decayFactor));
    }

    private static ClosePriceIndicator closePrice(BarSeries series) {
        return new ClosePriceIndicator(Objects.requireNonNull(series, "series must not be null"));
    }

    /**
     * 构造方法。
     *
     * @param indicator   被监控的变异指标
     * @param barCount    种子窗口长度；必须大于等于 1
     * @param decayFactor EWMA 衰减因子；必须介于(0, 1)之间
     * @since 0.24.2
     */
    public EwmaVarianceIndicator(Indicator<Num> indicator, int barCount, double decayFactor) {
        this(validateParameters(indicator, barCount, decayFactor));
    }

    private EwmaVarianceIndicator(Parameters parameters) {
        super(parameters.indicator());

        this.indicator = parameters.indicator();
        this.barCount = parameters.barCount();
        this.decayFactor = parameters.decayFactor();
        // 在工厂缩小之前，保留更新补位为原始双精度数表示的确切 BigDecimal
        // 差值：在原始双精度数中计算该差值会生成二进制数据，而从四舍五入的衰减值中推导该差值时，如果衰减值四舍五入为
        // 1，则差值可能为零。通常，精确恢复会从其应用的补位中获取相应的第一个权重。如果
        // 不过，补数本身会四舍五入为 1，同时保留正的原始衰减值，并从最初保留的权重中计算出精确的补数，因此凸性更新过程中的两侧都不会消失。
        BigDecimal rawDecay = BigDecimal.valueOf(decayFactor);
        NumFactory factory = indicator.getBarSeries().numFactory();
        this.oneMinusDecay = factory.numOf(BigDecimal.ONE.subtract(rawDecay));
        if (this.oneMinusDecay.isEqual(factory.one())) {
            this.decay = factory.numOf(rawDecay);
            BigDecimal exactDecay = this.decay.isZero() ? rawDecay : ExactDecimalArithmetic.exactValueOf(this.decay);
            this.exactOneMinusDecay = BigDecimal.ONE.subtract(exactDecay, ExactDecimalArithmetic.RECOVERY_CONTEXT);
        } else {
            this.decay = factory.one().minus(this.oneMinusDecay);
            this.exactOneMinusDecay = ExactDecimalArithmetic.exactValueOf(this.oneMinusDecay);
        }
        this.meanIndicator = new SharedMeanIndicator(this, indicator, barCount, decay, oneMinusDecay,
                exactOneMinusDecay);
    }

    private static Parameters validateParameters(Indicator<Num> indicator, int barCount, double decayFactor) {
        Objects.requireNonNull(indicator, "indicator must not be null");
        if (indicator.getBarSeries() == null) {
            throw new IllegalArgumentException("indicator must be bound to a BarSeries");
        }
        if (barCount < 1) {
            throw new IllegalArgumentException("barCount must be >= 1");
        }
        if (Double.isNaN(decayFactor) || decayFactor <= 0 || decayFactor >= 1) {
            throw new IllegalArgumentException("decayFactor must be in (0, 1)");
        }

        int unstableBars = indicator.getCountOfUnstableBars();
        if (barCount - 1 > Integer.MAX_VALUE - unstableBars) {
            throw new IllegalArgumentException("barCount must not overflow the unstable-bar count");
        }
        return new Parameters(indicator, barCount, decayFactor);
    }

    private record Parameters(Indicator<Num> indicator, int barCount, double decayFactor) {
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * 通过完整的递归缓存读取来序列化保留头检查，这样在缓存写锁之前，指标监控总是会被获取。
     * 递归读取能够安全地重新进入监控器。再次读取方差和均值数据，直到没有保留头部的移除或 K
     * 线历史的修改（如终端条编辑）将它们分开，因此返回的值始终是从相同输入计算出的方差和均值。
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
            // 在 K 线离开数据源之前的两个时刻都进行了推进。否则，仅进行方差分析的读者会在能量值为一的时刻留下一个平均值为该值的 K 线。
            Num value = super.getValue(index);
            meanIndicator.readValue(index);
            if (series.getRemovedBarsCount() == removedBarsCount
                    && series.getBarHistoryRevision() == barHistoryRevision) {
                return value;
            }
        }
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
        Num previousVariance = index == beginIndex ? getCachedValueOrNull(index - 1) : getValue(index - 1);
        boolean seed = previousVariance == null;
        if (seed) {
            chainStartIndex = index;
            previousVariance = NaN.NaN;
        }
        if (index < (long) chainStartIndex + getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num current = indicator.getValue(index);
        if (!Num.isFinite(current)) {
            return NaN.NaN;
        }
        if (seed) {
            return rollingWindowVariance(index);
        }
        Num previousMean = meanIndicator.previousValue(index, beginIndex);
        if (previousMean == null) {
            previousMean = NaN.NaN;
        }
        if (!Num.isFinite(previousVariance)) {
            if (!Num.isFinite(previousMean)) {
                // 递归的两条腿都折叠了：重新锚定在种子窗口的滚动总体方差上。
                Num seedVariance = rollingWindowVariance(index);
                return Num.isFinite(seedVariance) ? seedVariance : NaN.NaN;
            }
            // 只有方差部分出现了坍塌。将其重新固定在种子窗口上，测量围绕前一个索引处保留的 EWMA
            // 平均值（此次递归计算偏离的级别），因此公布的均值和方差仍然描述同一个估计值。滚动总体方差将围绕该窗口进行测量。
            // 平均值与保留的平均值相矛盾（一个由等长的 K 线组成的窗口，其得分的变异为零，而保留的平均值仍然与每个窗口的 K 线存在差异）。
            Num recoveredVariance = windowVarianceAround(index, previousMean);
            return Num.isFinite(recoveredVariance) ? recoveredVariance : NaN.NaN;
        }
        Num deviation = current.minus(previousMean);
        // 在完成计算之前，将偏差因子乘以补码权重：偏差乘以偏差可能会导致溢出，即使加权贡献值 oneMinusDecay * 偏差^2 能够表示（当偏差接近
        // sqrt(MAX)且衰减接近 1 时），因此这种乘法顺序可以确保 EWMA 方差保持有限。
        // 可供控制限制消费者使用。
        Num weightedSquaredDeviation = deviation.multipliedBy(deviation.multipliedBy(oneMinusDecay));
        Num decayedPreviousVariance = previousVariance.multipliedBy(decay);
        Num updatedVariance = decayedPreviousVariance.plus(weightedSquaredDeviation);
        boolean decayedPreviousNeedsExactRecovery = !previousVariance.isZero()
                && ExactDecimalArithmetic.isSubnormalMagnitude(decayedPreviousVariance);
        if ((ExactDecimalArithmetic.requiresExactRecovery(updatedVariance, weightedSquaredDeviation)
                || decayedPreviousNeedsExactRecovery) && Num.isFinite(deviation)) {
            // 非负积和即使在有效的基本网格上也可能出现舍入误差：非零的次正常量级乘积会导致高达半个次正常量级的小数点误差，这可能会使正常量级的结果偏离一个网格的小数点位置。精确的零前缀没有需要恢复的項，因此保持不变。
            // 在快速路径上。重新组合最终产品，无需进行中间四舍五入操作，并且一次完成。偏差必须……
            // 因为 BigDecimal 会拒绝非有限转换，所以结果如下，在这种情况发生之前，已经会排除非有限的偏差。
            updatedVariance = ExactDecimalArithmetic.exactWeightedSum(getBarSeries().numFactory(),
                    ExactDecimalArithmetic.exactValueOf(previousVariance),
                    ExactDecimalArithmetic.exactValueOf(deviation).pow(2, ExactDecimalArithmetic.RECOVERY_CONTEXT),
                    exactOneMinusDecay);
        }
        return Num.isFinite(deviation) && Num.isFinite(updatedVariance) ? updatedVariance : NaN.NaN;
    }

    private Num windowVarianceAround(int index, Num center) {
        if ((long) index - getBarSeries().getBeginIndex() + 1 < (long) barCount + indicator.getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        int windowBegin = Math.max(index - barCount + 1, getBarSeries().getBeginIndex());
        NumFactory factory = getBarSeries().numFactory();
        Num barCountNum = factory.numOf(barCount);
        // 在相同的比例尺度下累加平方偏差，使得每个单项数值不会超出或低于该范围：每个 K 线贡献的值为（偏差/比例）^2，每个数值最多为
        // 1，而总体方差则等于比例^2 * 平方和/K 线数量。比例会始终保持每个商数处于可表示的范围，而累计和则通过比例进行重新缩放。
        // 每当出现较大的偏差时，就采用旧到新的比例。将求和后的商除以窗口大小，可以使每个因子都处于表示范围内：共享比例可以防止求和项出现下溢现象（尽管每项商四舍五入为零，但平均偏差为
        // 2^-537，甚至可达 2^-1074 的亚正常水平），并且进行乘法运算。
        // 两个尺度因子之间的归一化求和避免了将尺度作为中间结果进行平方运算，因为即使平均方差是有限的，这种平方运算仍可能导致溢出（例如，尺度为 1.9e154
        // 时，DoubleNum 的结果平方为 3.5e308，而方差为 1.7e308 是可以表示的）。
        Num scale = factory.zero();
        Num sumOfSquares = factory.zero();
        for (long windowIndex = windowBegin; windowIndex <= (long) index; windowIndex++) {
            Num deviation = indicator.getValue((int) windowIndex).minus(center);
            Num magnitude = deviation.abs();
            if (magnitude.isZero()) {
                continue;
            }
            if (scale.isLessThan(magnitude)) {
                // 迄今为止的最大偏差：在采用新比例之前，将原始运行总和缩放到新比例。新旧比例的比值最多为 1，因此重新缩放后的总和不会超过该范围。
                Num ratio = scale.dividedBy(magnitude);
                sumOfSquares = factory.one().plus(sumOfSquares.multipliedBy(ratio.multipliedBy(ratio)));
                scale = magnitude;
            } else {
                Num ratio = magnitude.dividedBy(scale);
                sumOfSquares = sumOfSquares.plus(ratio.multipliedBy(ratio));
            }
        }
        Num normalizedSum = sumOfSquares.dividedBy(barCountNum);
        return scale.multipliedBy(normalizedSum).multipliedBy(scale);
    }

    /**
     * 种子窗口 {@code [index - barCount + 1, index]} 的群体方差，围绕补偿窗口均值测量，并在一个共享尺度下累积。
     * 直接求平方和会先对每根 K 线的值求平方，即使最终方差可表示也可能溢出（含 {@code 2e154} 的窗口在 {@code DoubleNum}
     * 下求平方得到 {@code 4e308}，而总体方差 {@code 8e308/9} 有限）。先逐项相除又可能让每一项都下溢（偏差为
     * {@code 2^-537} 时，平方的均值为次正规数
     * {@code 2^-1074}）。因此均值采用补偿求和，离差平方按统一尺度累加后再除以窗口大小。将归一化后的和放在两个尺度因子之间相乘，避免直接计算会溢出的尺度平方。
     */
    private Num rollingWindowVariance(int index) {
        Num scaledMean = windowMean(indicator, barCount, index);
        if (!Num.isFinite(scaledMean)) {
            return NaN.NaN;
        }
        return windowVarianceAround(index, scaledMean);
    }

    /**
     * 窗口 {@code [index - barCount + 1, index]} 的平均值，经过补偿后的累加（Neumaier 方法）。
     * 当那条快速路径溢出时，有限的窗口值会被转换为精确的十进制形式进行求和，并在均值缩小之前进行除法运算。
     * 这保留了那些在最大绝对缩放下会趋于零的可表示取消残差，例如，在符号相反的 {@code Double.MAX_VALUE} 对之后的一个小尾端 K 线。
     * 非有限 K 线发布 {@code NaN}。
     */
    private static Num windowMean(Indicator<Num> source, int windowBarCount, int index) {
        BarSeries series = source.getBarSeries();
        if ((long) index - series.getBeginIndex() + 1 < (long) windowBarCount + source.getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        int windowBegin = Math.max(index - windowBarCount + 1, series.getBeginIndex());
        NumFactory factory = series.numFactory();
        int windowLength = index - windowBegin + 1;
        Num[] windowValues = new Num[windowLength];
        for (long windowIndex = windowBegin; windowIndex <= (long) index; windowIndex++) {
            Num value = source.getValue((int) windowIndex);
            if (!Num.isFinite(value)) {
                return NaN.NaN;
            }
            windowValues[(int) (windowIndex - windowBegin)] = value;
        }
        Num mean = compensatedSum(windowValues, factory).dividedBy(factory.numOf(windowLength));
        if (Num.isFinite(mean)) {
            return mean;
        }
        // 精确窗口均值是可以表示的（其范围由最大的绝对 K
        // 线值界定），因此非有限补偿和是一个求和伪象。在除法之前先对精确操作数进行展开，并且仅缩小完整的均值：将每一项除以最大的绝对值，可以避免无法表示的残差。
        // 由相反符号的取消而向左移动。
        BigDecimal exactSum = BigDecimal.ZERO;
        for (Num value : windowValues) {
            exactSum = exactSum.add(ExactDecimalArithmetic.exactValueOf(value),
                    ExactDecimalArithmetic.RECOVERY_CONTEXT);
        }
        BigDecimal exactMean = exactSum.divide(BigDecimal.valueOf(windowLength), MathContext.DECIMAL128);
        return factory.numOf(exactMean);
    }

    /**
     * Neumaier 补偿求和：每一步都会将前一步的四舍五入后的余数带入下一步，因此即使大量相反符号的值在简单的累积过程中相互抵消，总和仍然保持稳定。
     */
    private static Num compensatedSum(Num[] values, NumFactory factory) {
        Num sum = factory.zero();
        Num compensation = factory.zero();
        for (Num value : values) {
            Num next = sum.plus(value);
            if (sum.abs().isGreaterThanOrEqual(value.abs())) {
                compensation = compensation.plus(sum.minus(next).plus(value));
            } else {
                compensation = compensation.plus(value.minus(next).plus(sum));
            }
            sum = next;
        }
        return sum.plus(compensation);
    }

    /**
     * 返回 EWMA 均值估计器，该方差是围绕该估计器计算得出的。
     *
     * <p>
     * 估计器采用相同的递归方式，{@link #getValue(int)}
     * 的偏差相同，因此通过这一单一估计器来计算均值和方差，能够保持两种矩的一致性。该参考值在头部淘汰过程中保持稳定，并且可以被调用者保留。无论是读取哪种矩，都会在消耗完源历史数据之前推进两种递归过程。
     *
     * <p>
     * 这个访问器是公开的，而不是包级私有的，因为 {@code org.ta4j.core.indicators.forecast}
     * 中的预测状态指标会在各个包之间共享它：从这个共享的估计器中获取均值和方差，可以确保一个状态的两个矩保持一致。
     *
     * @return 共享的 EWMA 均值估计器
     * @since 0.24.2
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "the mean estimator is the shared recursion this "
            + "variance deviates from; the stable shared estimator is the accessor's contract")
    public Indicator<Num> getMeanIndicator() {
        return meanIndicator;
    }

    /**
     * EWMA 平均递归算法，采用与父算法相同的衰减补数。
     *
     * <p>
     * {@code EWMAIndicator}
     * 的补数来源于原始双精度数（{@code 1d - decayFactor}），后者会引入二进制四舍五入的误差。在粗略的工厂处理中，衰减值被四舍五入为
     * 1，导致权重降为零；这种递归过程会采用父级的确切补数 BigDecimal，因此公布的均值和方差与具有相同衰减权重的同一估计值存在偏差。 种子机制与
     * EWMA 合约类似：在预热期之后，以及当前一个状态为非有限值时，都会采用窗口均值。
     */
    private static final class SharedMeanIndicator extends RecursiveCachedIndicator<Num> {

        private final EwmaVarianceIndicator owner;
        private final Indicator<Num> indicator;
        private final int barCount;
        private final Num decay;
        private final Num oneMinusDecay;
        private final BigDecimal exactOneMinusDecay;
        private transient int chainStartIndex;

        private SharedMeanIndicator(EwmaVarianceIndicator owner, Indicator<Num> indicator, int barCount, Num decay,
                Num oneMinusDecay, BigDecimal exactOneMinusDecay) {
            super(indicator);
            this.owner = owner;
            this.indicator = indicator;
            this.barCount = barCount;
            this.decay = decay;
            this.oneMinusDecay = oneMinusDecay;
            this.exactOneMinusDecay = exactOneMinusDecay;
        }

        @Override
        public Num getValue(int index) {
            // 使用与变量读取相同的所有者优先锁定顺序。内部递归直接读取平均值，无需重新进入所有者。
            synchronized (owner) {
                owner.getValue(index);
                return readValue(index);
            }
        }

        private synchronized Num readValue(int index) {
            for (int attempt = 0;; attempt++) {
                if (seriesChangeRetriesExhausted(attempt)) {
                    return NaN.NaN;
                }
                int beginIndex = getBarSeries().getBeginIndex();
                Num value = super.getValue(index);
                if (getBarSeries().getBeginIndex() == beginIndex) {
                    return value;
                }
            }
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

        private Num previousValue(int index, int beginIndex) {
            if (index == beginIndex) {
                synchronizeCacheWithSeries(getBarSeries());
                return getCachedValueOrNull(index - 1);
            }
            return readValue(index - 1);
        }

        private Num calculateRetained(int index, int beginIndex) {
            if (beginIndex < 0) {
                return NaN.NaN;
            }
            if (index < beginIndex) {
                return readValue(beginIndex);
            }
            Num previousMean = previousValue(index, beginIndex);
            if (previousMean == null) {
                chainStartIndex = index;
                previousMean = NaN.NaN;
            }
            if (index < (long) chainStartIndex + getCountOfUnstableBars()) {
                return NaN.NaN;
            }
            Num current = indicator.getValue(index);
            if (!Num.isFinite(current)) {
                return NaN.NaN;
            }
            if (!Num.isFinite(previousMean)) {
                // 非有限前导：基于窗口均值，采用优雅恢复 EWMA 指标，因此一个糟糕的 K 线不会污染均值递归过程。
                return windowMean(indicator, barCount, index);
            }
            // 该更新是凸组合衰减 * previousMean + (1 - 衰减) * 当前值，以差值形式计算为 previousMean + (1 - 衰减) *
            // (当前值 - previousMean)，而原始差值是有限的：在组合之前对差值进行加权，可以保留同符号的子正态对（在衰减为 0.5
            // 时，源代码如下：Double.MIN_VALUE），以避免两个凸值都发生四舍五入。
            // 尽管它们的确切总和可以表示，但将它们归零。
            // 极端情况的有限 K
            // 线会超出原始差异的范围，而低幅度的结果或有限的差异可能会导致活跃的原生网格中出现舍入错误。这两种情况最终都会回归到同一个精确组合后的凸加和。
            Num delta = current.minus(previousMean);
            if (!Num.isFinite(delta)) {
                return combinedMean(previousMean, current);
            }
            Num weightedDelta = delta.multipliedBy(oneMinusDecay);
            Num updated = previousMean.plus(weightedDelta);
            if (ExactDecimalArithmetic.requiresExactRecovery(updated, weightedDelta)) {
                return combinedMean(previousMean, current);
            }
            return updated;
        }

        private Num combinedMean(Num previousMean, Num current) {
            if (!Num.isFinite(previousMean) || !Num.isFinite(current)) {
                // 非有限数值（NaNK 线）在凸函数中进行传播
                // 形式；以下的具体恢复需要有限的 BigDecimal 展开。
                return previousMean.multipliedBy(decay).plus(current.multipliedBy(oneMinusDecay));
            }
            // 运算数的精确展开不会进行中间四舍五入，并且一次只能合并一次。精确的第二个权重通常如此。
            // 反映了应用的 Delta 权重；当该权重四舍五入为 1 时，它会保留调用者提供的第一个正值权重。DecimalNum 操作数可能超出 double
            // 类型的取值范围，因此转换过程不能通过 doubleValue()方法进行。
            return ExactDecimalArithmetic.exactWeightedSum(getBarSeries().numFactory(),
                    ExactDecimalArithmetic.exactValueOf(previousMean), ExactDecimalArithmetic.exactValueOf(current),
                    exactOneMinusDecay);
        }

        @Override
        public int getCountOfUnstableBars() {
            return indicator.getCountOfUnstableBars() + barCount - 1;
        }
    }

    @Override
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + barCount - 1;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount + " decayFactor: " + decayFactor;
    }
}
