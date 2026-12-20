/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.criteria.pnl.GrossReturnCriterion;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.NumFactory;

/**
 * 过程能力指数（Cpk）。
 * <p>
 * 衡量 {@link TradingRecord}
 * 中逐笔持仓的收益率与规格限的符合程度。只统计已平仓头寸，计算毛收益增长因子的均值和总体标准差，按下式求值。
 *
 * <pre>
 * Cpk = min((mu - LSL) / 3sigma, (USL - mu) / 3sigma)
 * </pre>
 *
 * 若只指定单侧规格限，则只计算相应一侧。收益率集中在规格区间中心且方差较小时得分高，均值偏向边界或波动超出规格限时得分低。
 * 数值越高越好（{@link #betterThan(Num, Num)} 使用 {@code isGreaterThan} 比较）。
 * 构造时固定使用增长因子（{@link ReturnRepresentation#MULTIPLICATIVE}），此后修改全局
 * {@link ReturnRepresentationPolicy} 不影响得分。
 * <p>
 * 交易记录为空或增长因子的方差为零时返回 {@code zero()}。没有变动时无法判断过程能力，故取中性值。
 * 计算总体标准差前，先将各离差除以最大绝对离差。若所有收益率均有限，仅在累加求均值时发生溢出，则改用更高精度的十进制数重新计算整个过程，只将最终可表示的
 * Cpk 转回原数值类型。 在应用有限精度的 {@link MathContext}
 * 前，先精确完成中心化收益率的加减，以保留数值极大的多空收益率相互抵消后留下的微小均值。常规计算采用 Neumaier 补偿求和，降低记录顺序对结果的影响。
 * 增长因子的绝对值若非有限，则改用十进制计算。若规格限超出当前数值范围（如 {@code DoubleNum} 序列的下限为 -1e400），
 * 或转换到数值工厂所用精度时改变了原始规格限（如精度为 2 时，0.944 变成
 * 0.94），则以十进制计算均值与规格限之间的距离，除以完整的三倍标准差后再转换一次。
 * 此时十进制工厂仍使用配置的有限精度，确保可表示的结果保持有限。即使规格限仅略微超出表示范围或舍入边界，也能保留应有的正值。
 * <p>
 * 不限精度的 {@code DecimalNum} 序列按
 * {@code (sum - n * LSL) / (3 * sqrt(n * sumOfSquares - sum^2))} 精确计算下限一侧的
 * Cpk，上限一侧对称计算。 这样无需将归一化均值等中间结果表示为有限小数。增长因子为 [1, 3]、下限为 -1 时得分恰好为 1。 若 Cpk
 * 不能表示为有限小数（如 2/3 或无理数平方根）、任一增长因子不能表示为有限小数，或精确操作数的位数跨度超过 10,000 位，则返回
 * {@code NaN}。
 *
 * @since 0.24.2
 */
public class ProcessCapabilityCriterion extends AbstractAnalysisCriterion {

    /**
     * 多空收益率相互抵消时保留的位数，既能精确处理实际比例，也能限制极端指数差带来的计算开销。
     */
    private static final int CANCELLATION_PRECISION = 10_000;

    private static final int EXACT_DIGIT_LIMIT = 10_000;

    // 将平方和商值缩放到整数范围内。
    private static final long EXACT_SCALE_LIMIT = Integer.MAX_VALUE / 4;

    private static final BigDecimal THREE = BigDecimal.valueOf(3);

    private final BigDecimal lsl;
    private final BigDecimal usl;
    private final GrossReturnCriterion grossReturnCriterion = new GrossReturnCriterion(
            ReturnRepresentation.MULTIPLICATIVE);

    /**
     * 适用于单边、较低规格限值的构造方法。
     *
     * @param lsl 较低的标准限值；不能为空，且必须是有限值
     * @since 0.24.2
     */
    public ProcessCapabilityCriterion(Number lsl) {
        this(new Limits(decimalValue(lsl, "lsl"), null));
    }

    /**
     * 用于双边规格的构造方法。
     *
     * @param lsl 较低的标准限值；不能为空，且必须是有限值
     * @param usl 上限值；可以为空，但必须是有限值，并且大于 {@code lsl}
     * @since 0.24.2
     */
    public ProcessCapabilityCriterion(Number lsl, Number usl) {
        this(new Limits(decimalValue(lsl, "lsl"), usl == null ? null : decimalValue(usl, "usl")));
    }

    private ProcessCapabilityCriterion(Limits limits) {
        super();
        this.lsl = limits.lsl();
        this.usl = limits.usl();
    }

    private record Limits(BigDecimal lsl, BigDecimal usl) {

        private Limits {
            Objects.requireNonNull(lsl, "lsl must not be null");
            if (usl != null && lsl.compareTo(usl) >= 0) {
                throw new IllegalArgumentException("lsl must be less than usl");
            }
        }
    }

    private static BigDecimal decimalValue(Number value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " must be finite", e);
        }
    }

    /**
     * 测试是否有非零的有限价格比率被活跃的数值生成器四舍五入到多头或空头的总收益率边界。
     *
     * @param series      源序列
     * @param position    已平仓头寸
     * @param grossReturn 工厂领域的总收益率。
     * @return 当需要小数恢复时，使用 {@code true}
     */
    private static boolean isUnderflowedGrossReturn(BarSeries series, Position position, Num grossReturn) {
        boolean roundedBoundary = position.getEntry().isBuy() ? grossReturn.isZero()
                : grossReturn.isEqual(series.numFactory().two());
        if (!roundedBoundary) {
            return false;
        }
        Num entryPrice = position.getEntry().getPricePerAsset(series);
        Num exitPrice = position.getExit().getPricePerAsset(series);
        return Num.isFinite(entryPrice) && Num.isFinite(exitPrice) && !entryPrice.isZero() && !exitPrice.isZero();
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        return series.numFactory().zero();
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        NumFactory factory = series.numFactory();
        if (factory.one() instanceof DecimalNum decimalOne && decimalOne.getMathContext().getPrecision() == 0) {
            return calculateExactCpk(series, tradingRecord, factory);
        }
        List<Num> values = new ArrayList<>();
        for (Position position : tradingRecord.getContainedPositions(series)) {
            if (!position.isClosed()) {
                continue;
            }
            Num grossReturn = grossReturnCriterion.calculate(series, position);
            if (!Num.isFinite(grossReturn) || isUnderflowedGrossReturn(series, position, grossReturn)) {
                // 一个有限的价格比率超出了或低于工厂的表示范围。需要从原始交易价格重新计算能力，结果以十进制形式表示：即使个别收益率不固定，最终的 Cpk 仍然可以表示。
                return calculateDecimalCpk(series, tradingRecord, factory);
            }
            values.add(grossReturn);
        }
        if (values.isEmpty()) {
            return factory.zero();
        }
        Num[] valueArray = values.toArray(new Num[0]);
        Num mean = compensatedSum(valueArray, factory).dividedBy(factory.numOf(valueArray.length));
        if (!Num.isFinite(mean)) {
            // 对最初在标准化 Num 域中平均得到的均值进行重新缩放，可以使相邻的、具有相同上限大小的返回值趋于一致。保持它们的原始小数分隔方式，同时通过均值、方差和
            // Cpk 来缩小差异，最终得到更精确的结果。
            return calculateDecimalCpk(series, tradingRecord, factory);
        }
        // 具有尺度意识的偏差处理：即使均值和每个值都是有限的，数值仍可能超出范围（即结果接近-MAX，而均值接近
        // MAX/2），因此偏差的计算首先基于最大数值，之后再重新缩放。缩放后的偏差始终保持在[-2, 2]范围内，因此平方总和被限制在 4 * n 以内。
        // 重新缩放的标准差不能超过偏差比例本身，只要比例保持固定，标准差就能保持有限。
        Num deviationScale = mean.abs();
        for (Num value : valueArray) {
            deviationScale = deviationScale.max(value.abs());
        }
        if (!Num.isFinite(deviationScale) || deviationScale.isZero()) {
            return factory.zero();
        }
        Num scaledMean = mean.dividedBy(deviationScale);
        for (int i = 0; i < valueArray.length; i++) {
            Num scaledDeviation = valueArray[i].dividedBy(deviationScale).minus(scaledMean);
            valueArray[i] = scaledDeviation.multipliedBy(scaledDeviation);
        }
        Num scaledSquaredSum = compensatedSum(valueArray, factory);
        if (scaledSquaredSum.isZero()) {
            // 相同的毛收益没有分散度可供测量。
            return factory.zero();
        }
        Num scaledSigma = scaledSquaredSum.dividedBy(factory.numOf(valueArray.length)).sqrt();
        Num threeScaledSigma = scaledSigma.multipliedBy(factory.numOf(3));
        // 能力比率在偏差归一化域中计算。
        // Cpk = (平均值 - 限制值) / (3 * 标准差)
        // = ((均值 - 限制) / deviationScale) / (3 * scaledSigma)，
        // 因此，无论是平均到极限的距离还是 3*标准差，都不会出现。当真实的 Cpk
        // 可以表示时，归一化后的数值不会溢出，比例也保持有限。同符号的操作数在缩放之前会进行相减操作，这种操作不会溢出，并且当它们接近时，结果非常精确。因此，极限仅存在于距离这里几
        // ulps 的地方。
        // 正值仍然具有其正向能力；相反符号的操作数在减法之前会被缩放，因为它们的原始距离可能会超过
        // MAX，尽管最终的结果是可以表示的（相反符号之间不可能出现抵消）。
        Num lslNum = factory.numOf(lsl);
        Num lowerCapability;
        if (!Num.isFinite(lslNum)) {
            // 该极限本身超过了工厂的表示范围（例如一个 DoubleNum 系列，其 LSL
            // 为-1e400）：原始的平均到极限的距离在缩小之前以十进制空间计算，然后将一个除以完整的 3 *
            // 西格玛分母，即可得到该能力值。将极限和平均值分别除以相同的比例，就能得到两个商的四舍五入值。
            // 极限仅略超出双范围，这可能会使正向能力降为零。
            MathContext recoveryContext = recoveryMathContext(factory);
            BigDecimal rawDistance = mean.bigDecimalValue().subtract(lsl, recoveryContext);
            lowerCapability = scaledDistance(rawDistance, deviationScale, threeScaledSigma, factory, recoveryContext);
        } else {
            Num lowerDistance = mean.minus(lslNum);
            if (lowerDistance.isZero() || lslNum.bigDecimalValue().compareTo(lsl) != 0) {
                // 缩小保留范围可以使其四舍五入到平均值，并消除可表示的差异（一个 2 位小数的保留范围 0.999，与平均值 1.0
                // 相比，差异会趋近于零）；或者将数值舍入到平均值附近，从而缩小差异（一个 2 位小数的保留范围 0.944，与平均值 1.0 相比，差异为 0.056 的
                // 0.004）。每当……
                // 工厂四舍五入的限值与保留的小数位数不同，这种差异在出现缩小之前，需要从无损失保留限值重新计算。
                MathContext recoveryContext = recoveryMathContext(factory);
                BigDecimal rawDistance = mean.bigDecimalValue().subtract(lsl, recoveryContext);
                lowerCapability = scaledDistance(rawDistance, deviationScale, threeScaledSigma, factory,
                        recoveryContext);
            } else if (Num.isFinite(lowerDistance)) {
                Num lowerRatio = lowerDistance.dividedBy(deviationScale);
                if (Num.isFinite(lowerRatio)) {
                    lowerCapability = lowerRatio.dividedBy(threeScaledSigma);
                } else {
                    // 尽管可以表示完整的比例，但中间距离/比例划分的溢出仍然发生了。这要求偏差比例小于 1，因此将一次除以比例 * 3 * 缩放后的 Sigma 乘积（最多为
                    // 3）不会导致溢出。
                    lowerCapability = lowerDistance.dividedBy(deviationScale.multipliedBy(threeScaledSigma));
                }
            } else {
                // 原始距离会溢出，因此在减法之前需要对操作数进行缩放（相反的符号无法相互抵消）。非有限的距离意味着平均值会超过双精度浮点数的舍入误差范围，大约达到
                // 1e292，因此偏差的缩放倍数非常大，而所有的缩放步骤都保持有限。
                lowerCapability = scaledMean.dividedBy(threeScaledSigma)
                        .minus(lslNum.dividedBy(deviationScale).dividedBy(threeScaledSigma));
            }
        }
        if (usl == null) {
            return lowerCapability;
        }
        Num uslNum = factory.numOf(usl);
        Num upperCapability;
        if (!Num.isFinite(uslNum)) {
            MathContext recoveryContext = recoveryMathContext(factory);
            BigDecimal rawDistance = usl.subtract(mean.bigDecimalValue(), recoveryContext);
            upperCapability = scaledDistance(rawDistance, deviationScale, threeScaledSigma, factory, recoveryContext);
        } else {
            Num upperDistance = uslNum.minus(mean);
            if (upperDistance.isZero() || uslNum.bigDecimalValue().compareTo(usl) != 0) {
                // 下限恢复镜像：工厂确定的下限应四舍五入到平均值或接近平均值，不得缩小或消除可表示的性能差距。
                MathContext recoveryContext = recoveryMathContext(factory);
                BigDecimal rawDistance = usl.subtract(mean.bigDecimalValue(), recoveryContext);
                upperCapability = scaledDistance(rawDistance, deviationScale, threeScaledSigma, factory,
                        recoveryContext);
            } else if (Num.isFinite(upperDistance)) {
                Num upperRatio = upperDistance.dividedBy(deviationScale);
                if (Num.isFinite(upperRatio)) {
                    upperCapability = upperRatio.dividedBy(threeScaledSigma);
                } else {
                    upperCapability = upperDistance.dividedBy(deviationScale.multipliedBy(threeScaledSigma));

                }
            } else {
                upperCapability = uslNum.dividedBy(deviationScale)
                        .dividedBy(threeScaledSigma)
                        .minus(scaledMean.dividedBy(threeScaledSigma));
            }
        }
        return lowerCapability.min(upperCapability);
    }

    /**
     * 当总收益或其总和超过当前 {@link Num} 表示时，Cpk 将完全以小数形式重新计算。
     *
     * <p>
     * 毛收益是交易价格的商。有限的非零价格可能会产生一个比率，该比率高于表示范围或低于其最小幅度，尽管最终结果仍然可以表示。同样的恢复过程在仅其总和超过表示范围时，能够保持有限收益之间的分离。
     * 混合的多头/空头收益共享一个中心，因此它们的较大比例项在有限精度均值和运算之前会完全抵消；
     * 所有“all-short”交易回弹都保持其二的中心位置。原始零价或非有限价位是真正退化的，因此该分析指标会保持其零分的行为特性。
     *
     * @param series        价格数值的来源——K 线序列
     * @param tradingRecord 交易记录，从其中的已平仓头寸获取价格
     * @param factory       该系列的数值生成器，仅用于最终筛选结果。
     * @return 从无损失的小数化毛收益计算出的能力
     */
    private Num calculateDecimalCpk(BarSeries series, TradingRecord tradingRecord, NumFactory factory) {
        MathContext context = recoveryMathContext(factory);
        boolean hasLongReturns = false;
        boolean hasShortReturns = false;
        List<Position> positions = tradingRecord.getContainedPositions(series);
        for (Position position : positions) {
            if (position.isClosed()) {
                hasLongReturns |= position.getEntry().isBuy();
                hasShortReturns |= !position.getEntry().isBuy();
            }
        }
        boolean mixedDirections = hasLongReturns && hasShortReturns;
        BigDecimal returnCenter = mixedDirections ? BigDecimal.ONE
                : hasShortReturns ? BigDecimal.valueOf(2) : BigDecimal.ZERO;
        BigDecimal shortReturnBase = BigDecimal.valueOf(2).subtract(returnCenter);
        // 在相反的比例之间进行取消时，需要的精度不仅仅局限于恢复精度，而是需要无限精确的精度：例如 1e-999999999 - 1
        // 这样的微小与单位比例的和，会展开到十亿位。
        MathContext cancellationContext = new MathContext(Math.max(context.getPrecision(), CANCELLATION_PRECISION),
                context.getRoundingMode());
        List<BigDecimal> returns = new ArrayList<>();
        for (Position position : positions) {
            if (!position.isClosed()) {
                continue;
            }
            Num entryPrice = position.getEntry().getPricePerAsset(series);
            Num exitPrice = position.getExit().getPricePerAsset(series);
            if (!Num.isFinite(entryPrice) || !Num.isFinite(exitPrice) || entryPrice.isZero()) {
                // 零开仓或无效价格使得总收益率真正无法确定，而不仅仅是无法量化。
                return factory.zero();
            }
            BigDecimal ratio = exitPrice.bigDecimalValue().divide(entryPrice.bigDecimalValue(), context);
            if (position.getEntry().isBuy()) {
                // 混合方向的收益有一个共同点：
                // 当 1 除以(2 减去 1)的结果相等时，这两个数值是绝对相反的关系，因此进行抵消后，基数保持不变。
                returns.add(returnCenter.signum() == 0 ? ratio : ratio.subtract(returnCenter, cancellationContext));
            } else {
                // 所有短回撤都集中在 2 点位置，保持比率低于工厂/上下文幅度，即-比率。混合回撤则集中在 1 点位置，产生 1 - 比率，而无需构建精度降低的 2 -
                // 比率中间区间。
                returns.add(shortReturnBase.subtract(ratio, cancellationContext));
            }
        }
        if (returns.isEmpty()) {
            return factory.zero();
        }
        BigDecimal centeredLsl = lsl.subtract(returnCenter, cancellationContext);
        BigDecimal centeredUsl = usl == null ? null : usl.subtract(returnCenter, cancellationContext);
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal value : returns) {
            // 在广泛的取消上下文中，对立的长短比例可以在有限的恢复上下文中对齐之前被取消，而剩余的数值则会被处理。
            // 同向恢复保持其现有的有限精度路径。
            sum = sum.add(value, mixedDirections ? cancellationContext : context);
        }
        BigDecimal mean = sum.divide(BigDecimal.valueOf(returns.size()), context);
        BigDecimal squaredSum = BigDecimal.ZERO;
        for (BigDecimal value : returns) {
            BigDecimal deviation = value.subtract(mean, mixedDirections ? cancellationContext : context);
            squaredSum = squaredSum.add(deviation.multiply(deviation, context), context);
        }
        BigDecimal threeSigma = squaredSum.divide(BigDecimal.valueOf(returns.size()), context)
                .sqrt(context)
                .multiply(BigDecimal.valueOf(3), context);
        if (threeSigma.signum() == 0) {
            return factory.zero();
        }
        BigDecimal lowerCapability = mean.subtract(centeredLsl, context).divide(threeSigma, context);
        if (centeredUsl == null) {
            return factory.numOf(lowerCapability);
        }
        BigDecimal upperCapability = centeredUsl.subtract(mean, context).divide(threeSigma, context);
        return factory.numOf(lowerCapability.min(upperCapability));
    }

    private Num calculateExactCpk(BarSeries series, TradingRecord tradingRecord, NumFactory factory) {
        List<BigDecimal> returns = new ArrayList<>();
        for (Position position : tradingRecord.getContainedPositions(series)) {
            if (!position.isClosed()) {
                continue;
            }
            Num entryPrice = position.getEntry().getPricePerAsset(series);
            Num exitPrice = position.getExit().getPricePerAsset(series);
            if (!Num.isFinite(entryPrice) || !Num.isFinite(exitPrice) || entryPrice.isZero()) {
                return factory.zero();
            }
            BigDecimal entry = entryPrice.bigDecimalValue();
            BigDecimal exit = exitPrice.bigDecimalValue();
            if (!withinExactBudget(List.of(entry, exit))) {
                return NaN.NaN;
            }
            BigDecimal ratio = exactQuotient(exit, entry);
            if (ratio == null) {
                return NaN.NaN;
            }
            returns.add(position.getEntry().isBuy() ? ratio : BigDecimal.TWO.subtract(ratio));
        }
        if (returns.isEmpty()) {
            return factory.zero();
        }
        List<BigDecimal> operands = new ArrayList<>(returns);
        operands.add(lsl);
        if (usl != null) {
            operands.add(usl);
        }
        if (!withinExactBudget(operands)) {
            return NaN.NaN;
        }
        BigDecimal count = BigDecimal.valueOf(returns.size());
        BigDecimal sum = BigDecimal.ZERO;
        BigDecimal sumOfSquares = BigDecimal.ZERO;
        for (BigDecimal value : returns) {
            sum = sum.add(value);
            sumOfSquares = sumOfSquares.add(value.multiply(value));
        }
        BigDecimal scaledVariance = count.multiply(sumOfSquares).subtract(sum.multiply(sum));
        if (scaledVariance.signum() == 0) {
            return factory.zero();
        }
        BigDecimal distance = sum.subtract(count.multiply(lsl));
        if (usl != null) {
            distance = distance.min(count.multiply(usl).subtract(sum));
        }
        if (distance.signum() == 0) {
            return factory.zero();
        }
        BigDecimal root = exactSqrt(scaledVariance);
        BigDecimal cpk = root == null ? null : exactQuotient(distance, root.multiply(THREE));
        return cpk == null ? NaN.NaN : factory.numOf(cpk);
    }

    private static boolean withinExactBudget(List<BigDecimal> operands) {
        long mostSignificant = Long.MIN_VALUE;
        long leastSignificant = Long.MAX_VALUE;
        for (BigDecimal operand : operands) {
            long scale = operand.scale();
            if (Math.abs(scale) > EXACT_SCALE_LIMIT) {
                return false;
            }
            mostSignificant = Math.max(mostSignificant, operand.precision() - scale);
            leastSignificant = Math.min(leastSignificant, -scale);
        }
        return mostSignificant - leastSignificant <= EXACT_DIGIT_LIMIT;
    }

    private static BigDecimal exactQuotient(BigDecimal dividend, BigDecimal divisor) {
        try {
            return dividend.divide(divisor);
        } catch (ArithmeticException nonTerminating) {
            return null;
        }
    }

    private static BigDecimal exactSqrt(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        BigInteger unscaled = stripped.unscaledValue();
        int scale = stripped.scale();
        if ((scale & 1) != 0) {
            unscaled = unscaled.multiply(BigInteger.TEN);
            scale++;
        }
        BigInteger root = unscaled.sqrt();
        return root.multiply(root).equals(unscaled) ? new BigDecimal(root, scale / 2) : null;
    }

    private static Num scaledDistance(BigDecimal rawDistance, Num deviationScale, Num threeScaledSigma,
            NumFactory factory, MathContext mathContext) {
        // 原始的小数距离在对比完整的 3*西格玛分母时会被缩小，而不是对极限/比例和均值/比例进行四舍五入。两个调用点都能无损地保留极限值。
        // 超出范围的限制，以及工厂设定的限制；均值和尺度项是有限的，而偏差尺度在这里是有限且非零的。
        // 操作数在十进制空间中连续存在：DecimalNum 表示可以超过双精度数的范围（1.1e400），而它们的
        // doubleValue()将会是无限的，这会导致 BigDecimal.valueOf 引发 NumberFormatException。
        BigDecimal rawDenominator = deviationScale.bigDecimalValue()
                .multiply(threeScaledSigma.bigDecimalValue(), mathContext);
        return factory.numOf(rawDistance.divide(rawDenominator, mathContext));
    }

    private static MathContext recoveryMathContext(NumFactory factory) {
        if (factory.one() instanceof DecimalNum decimalNum) {
            MathContext mathContext = decimalNum.getMathContext();
            if (mathContext.getPrecision() > 0) {
                return mathContext;
            }
        }
        return MathContext.DECIMAL128;
    }

    private static Num compensatedSum(Num[] values, NumFactory factory) {
        // 纽迈尔求和：每一步都包含前一步的四舍五入后的余数，因此即使那些绝对值很大的相反符号的值在简单的累加过程中会相互抵消，求和结果仍然具有稳定性。（总收益是乘法关系，通常为正，但价格可能会穿越零线，导致总收益为负。）
        // 收益率）。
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

    @Override
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        return Optional.of(ReturnRepresentation.MULTIPLICATIVE);
    }

    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " lsl: " + lsl + " usl: " + usl;
    }
}
