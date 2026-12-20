/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import org.ta4j.core.indicators.statistics.DynamicTimeWarpingDistanceIndicator.Config;
import org.ta4j.core.indicators.statistics.DynamicTimeWarpingDistanceIndicator.LocalDistance;
import org.ta4j.core.indicators.statistics.DynamicTimeWarpingDistanceIndicator.PathCostNormalization;
import org.ta4j.core.indicators.statistics.DynamicTimeWarpingDistanceIndicator.SequenceNormalization;
import org.ta4j.core.indicators.statistics.DynamicTimeWarpingDistanceIndicator.WarpingWindow;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@link DynamicTimeWarpingDistanceIndicator} 的二维动态规划核心。
 *
 * <p>
 * 计算两个等长有限序列之间的最小成本单调对齐问题。递归条件为
 * {@code D(i,j) = localCost(i,j) + min(D(i-1,j), D(i,j-1), D(i-1,j-1))}
 * 在配置的对齐区间内。仅保留成本与路径长度的前一行数据，因此内存占用为 {@code O(W)}，窗口大小为 {@code W}。
 * </p>
 *
 * <p>
 * 在成本相同的先决条件下，路径长度较短的路线会优先选择，因此路径长度归一化的距离并不依赖于扫描方向；在成本和长度都相同的路径中，会按照对角线、垂直、水平顺序进行确定性排序。
 * 路径长度与成本一起被追踪，因此路径长度的归一化是精确的。
 * 在路径长度归一化下，最佳路径的总量以缩放形式表示（{@code value * 2^scale}），因此超出可表示范围的总量（例如单个绝对差异为
 * {@code 2e308}，或两个平方成本为 {@code 1e308}
 * 的情况）仍然能够得出其精确平均值。而前序选择则将相同的运行平均值视为直接累积（{@code m + (c - m) / (l + 1)}），因此所选路径永远不会偏离参考形式。
 * </p>
 *
 * <p>
 * 复杂性与 Sakoe–Chiba 半径 {@code O(W * min(W, 2r + 1))} 相关，对于无约束的变形，{@code r} 和
 * {@code O(W^2)} 的复杂性也有所体现。
 * </p>
 */
final class DynamicTimeWarpingSupport {

    private DynamicTimeWarpingSupport() {
    }

    /**
     * 计算两个有限且长度相同的序列之间的扭曲距离。
     *
     * @param numFactory 产生该结果的工厂
     * @param first      第一个序列。
     * @param second     第二序列
     * @param config     进行了归一化、局部距离、区间和成本归一化
     * @return 当序列包含非有限值时，变形距离或 {@code NaN}
     *         的数值定义不明确（均值或方差溢出），带状区域内部不存在固定的对齐方式（例如，在原始算术中，平方局部成本会归零），或者结果不是有限的。
     */
    static Num distance(NumFactory numFactory, Num[] first, Num[] second, Config config) {
        int sampleCount = first.length;
        Num[] firstSequence = normalize(numFactory, first, config.normalization());
        Num[] secondSequence = normalize(numFactory, second, config.normalization());
        if (firstSequence == null || secondSequence == null) {
            return NaN.NaN;
        }

        Num[] previousCost = new Num[sampleCount];
        int[] previousLength = new int[sampleCount];
        Num[] currentCost = new Num[sampleCount];
        int[] currentLength = new int[sampleCount];
        // 路径长度归一化距离将每个单元格的最佳路径作为一个缩放后的总数（数值 * 2^缩放比例）：局部成本或总和可能超出基础原语的表示范围（例如
        // |1e308 - (-1e308)|，或者 1e308 的平方，而路径的均值保持有限，并且按 2
        // 的幂次进行缩放是精确的，因此派生的均值与直接累积的结果仅在最终舍入上有所不同。同样的比例总数值还用于驱动前驱选择：直接比较总数值（而不是四舍五入的连续均值）能够完全遵循规定的平局处理规则。
        // 从不允许低于正常值的舍入排序导致总和为零的情况。
        boolean byPathLength = config.pathCostNormalization() == PathCostNormalization.BY_PATH_LENGTH;
        Num[] previousMeanValue = byPathLength ? new Num[sampleCount] : null;
        int[] previousMeanScale = byPathLength ? new int[sampleCount] : null;
        Num[] currentMeanValue = byPathLength ? new Num[sampleCount] : null;
        int[] currentMeanScale = byPathLength ? new int[sampleCount] : null;
        // 溢出上限仅限制基于原语的累加器：
        // 双精度数和浮点数的取值范围是固定的二进制范围，而 DecimalNum（以及其他精确的 Num
        // 实现）可以原生表示任意大的数值。因此，将其减半只会给每个路径单元格带来可避免的舍入误差。上限与委托域相匹配：将 Double.MAX_VALUE
        // 转换为以浮点数表示的数值。
        // 数字会导致无限大，并默默地禁用该保护功能。
        Number delegate = numFactory.one().getDelegate();
        boolean overflowCapable = byPathLength && (delegate instanceof Double || delegate instanceof Float);
        Num maxValue = overflowCapable
                ? numFactory.numOf(delegate instanceof Float ? Float.MAX_VALUE : Double.MAX_VALUE)
                : null;
        // 在委托域中可表示的两次幂的最大值：对于 Float 类型为 2^127，对于 Double 类型为
        // 2^1023。在这两个界限上，两次幂的缩放是分块的，因此以 Float 为基础的累积永远不会达到 2^1023（Float 中的无穷大）或 2^128。
        int exponentLimit = delegate instanceof Float ? 127 : 1023;

        for (int i = 0; i < sampleCount; i++) {
            int columnMin = columnMin(i, config.warpingWindow(), sampleCount);
            int columnMax = columnMax(i, config.warpingWindow(), sampleCount);
            // 清除这一行可以读取（水平前驱在
            // columnMin-1）或写入的范围，因此后两行中的旧单元格永远不能被误认为是可达的前驱。每一行会清除其自身的一个区域，总的清除工作量为O(W *
            // 带宽)。
            for (int k = Math.max(0, columnMin - 1); k <= columnMax; k++) {
                currentCost[k] = null;
                currentLength[k] = 0;
                if (byPathLength) {
                    currentMeanValue[k] = null;
                    currentMeanScale[k] = 0;
                }
            }
            for (int j = columnMin; j <= columnMax; j++) {
                Num localCost;
                ScaledCost pathCost;
                if (byPathLength) {
                    // 按比例计算的成本是唯一的参考依据。
                    // 选择与结果；原始视图在无穷远处饱和（超出绝对差异或平方成本），仅反映缩放后的总数，因此未归一化的累加器保持一致性。
                    pathCost = scaledLocalCost(firstSequence[i], secondSequence[j], config.localDistance(), numFactory);
                    localCost = pathCost.scale() == 0 ? pathCost.value()
                            : pathCost.value().multipliedBy(pow2(pathCost.scale(), numFactory));
                } else {
                    localCost = localCost(firstSequence[i], secondSequence[j], config.localDistance());
                    pathCost = null;
                }

                // 胜负关系判罚顺序：先选择路径最短的方式，然后是对角线、垂直、水平方向。
                Num bestCost = null;
                Num bestMeanValue = null;
                int bestMeanScale = 0;
                int bestLength = 0;
                if (i > 0 && j > 0) {
                    // 未定义的对角线表示无法到达的单元格（超出范围或 NaN）：将 bestCost
                    // 留空可以保持下方的锚定分支处于控制状态，因此路径永远无法在内部单元格重新开始。
                    Num diagonalValue = byPathLength ? previousMeanValue[j - 1] : previousCost[j - 1];
                    if (diagonalValue != null && !diagonalValue.isNaN()) {
                        bestCost = previousCost[j - 1];
                        bestMeanValue = byPathLength ? previousMeanValue[j - 1] : null;
                        bestMeanScale = byPathLength ? previousMeanScale[j - 1] : 0;
                        bestLength = previousLength[j - 1];
                    }
                }
                if (byPathLength) {
                    // 按照精确缩放后的总价值 *
                    // 2^缩放比例对订单进行排序：直接比较总价值，这样可以遵循规定的平局处理规则（即总成本相同但路径更短的情况），而不是让运行平均值四舍五入的方式来决定总价值。尤其是对于路径成本较低的情况，这种处理方式会导致错误的选择。
                    // 总计以比例形式呈现，因此比较结果永远不会出现溢出情况。
                    Num vertical = previousMeanValue[j];
                    if (vertical != null && betterNormalized(vertical, previousMeanScale[j], previousLength[j],
                            bestMeanValue, bestMeanScale, bestLength, numFactory, exponentLimit)) {
                        bestCost = previousCost[j];
                        bestMeanValue = vertical;
                        bestMeanScale = previousMeanScale[j];
                        bestLength = previousLength[j];
                    }
                    if (j > 0) {
                        Num horizontal = currentMeanValue[j - 1];
                        if (horizontal != null
                                && betterNormalized(horizontal, currentMeanScale[j - 1], currentLength[j - 1],
                                        bestMeanValue, bestMeanScale, bestLength, numFactory, exponentLimit)) {
                            bestCost = currentCost[j - 1];
                            bestMeanValue = horizontal;
                            bestMeanScale = currentMeanScale[j - 1];
                            bestLength = currentLength[j - 1];
                        }
                    }
                } else {
                    Num vertical = previousCost[j];
                    if (vertical != null && better(vertical, previousLength[j], bestCost, bestLength)) {
                        bestCost = vertical;
                        bestLength = previousLength[j];
                    }
                    if (j > 0) {
                        Num horizontal = currentCost[j - 1];
                        if (horizontal != null && better(horizontal, currentLength[j - 1], bestCost, bestLength)) {
                            bestCost = horizontal;
                            bestLength = currentLength[j - 1];
                        }
                    }
                }
                if (bestCost == null) {
                    if (i == 0 && j == 0) {
                        // DTW 路径需要以某个起点开始：因为比对必须覆盖从第一个元素开始的两条序列，所以起点只能是起始位置。
                        bestCost = numFactory.zero();
                        bestLength = 0;
                    } else {
                        // 每个前置条件都超出了带宽范围或未定义。
                        // 在这里重新开始会创建一个跳过起始序列的路径，因此单元格将保持未定义状态。
                        currentCost[j] = NaN.NaN;
                        currentLength[j] = 0;
                        if (byPathLength) {
                            currentMeanValue[j] = NaN.NaN;
                            currentMeanScale[j] = 0;
                        }
                        continue;
                    }
                }
                currentCost[j] = localCost.plus(bestCost);
                currentLength[j] = bestLength + 1;
                if (byPathLength) {
                    if (bestLength == 0) {
                        // 起始单元格：路径总额即为本地成本本身。
                        currentMeanValue[j] = pathCost.value();
                        currentMeanScale[j] = pathCost.scale();
                    } else if (bestMeanValue == null) {
                        // 每个被采用的 predecessor 都带有一个 total 字段：一个空值只能表示一个损坏的不变式，对其进行解引用会导致 NPE
                        // 错误。不如让单元格保持未定义状态，而不是尝试创建一条路径。
                        currentCost[j] = NaN.NaN;
                        currentLength[j] = 0;
                        currentMeanValue[j] = NaN.NaN;
                        currentMeanScale[j] = 0;
                    } else {
                        // total = bestTotal + cost，表示为数值 * 2^scale
                        // 不导致溢出：将两个操作数对齐到更大的规模，并在原始类型支持的加法结果超出可表示范围时，使用相应的指数将两者都减半。
                        int scale = Math.max(bestMeanScale, pathCost.scale());
                        // 当差异大于等于 1024 时，2 的X 次幂的溢出，即使如此
                        // 真正的商仍然可以表示（例如，在 1024 的规模下，一个平方的成本与一个简单的 1e308
                        // 的成本相邻）：通过除以全幂可以消除较小的操作数。相反，应该将幂分成几块进行限制。
                        Num bestTotal = bestMeanScale == scale ? bestMeanValue
                                : scaledDivide(bestMeanValue, scale - bestMeanScale, numFactory, exponentLimit);
                        Num costTotal = pathCost.scale() == scale ? pathCost.value()
                                : scaledDivide(pathCost.value(), scale - pathCost.scale(), numFactory, exponentLimit);
                        // 下方的加号必须在委托域中保持有限：当缩放域的和超过委托本身的容量时，就会发生溢出，因此需与 maxValue
                        // 进行比较。如果比较结果除以携带的指数，则会在零开销的加法操作中不断重新触发（将两个操作数都减半后，结果仍然会超过原来的数值）
                        // 那个分隔的天花板，因此，规模会在每个后续单元格中增长一次，直到最终的重建过程中出现溢出的剩余能量。
                        if (overflowCapable && bestTotal.isGreaterThan(maxValue.minus(costTotal))) {
                            bestTotal = bestTotal.dividedBy(numFactory.two());
                            costTotal = costTotal.dividedBy(numFactory.two());
                            scale++;
                        }
                        currentMeanValue[j] = bestTotal.plus(costTotal);
                        currentMeanScale[j] = scale;
                    }
                }
            }

            Num[] swapCost = previousCost;
            previousCost = currentCost;
            currentCost = swapCost;
            int[] swapLength = previousLength;
            previousLength = currentLength;
            currentLength = swapLength;
            if (byPathLength) {
                Num[] swapMeanValue = previousMeanValue;
                previousMeanValue = currentMeanValue;
                currentMeanValue = swapMeanValue;
                int[] swapMeanScale = previousMeanScale;
                previousMeanScale = currentMeanScale;
                currentMeanScale = swapMeanScale;
            }
        }

        if (byPathLength) {
            // 从缩放的总额中计算平均值：数值 * 2^缩放值 / 长度。
            // 一个正值的总和为零，其均值低于零，这将违反“零均值相同”的约定，因此该总和是未定义的。
            Num totalValue = previousMeanValue[sampleCount - 1];
            if (totalValue == null) {
                return NaN.NaN;
            }
            Num mean = totalValue.dividedBy(numFactory.numOf(previousLength[sampleCount - 1]));
            int meanScale = previousMeanScale[sampleCount - 1];
            if (meanScale > 0) {
                // 2 的 scale 值超过了委托对象自身的指数上限（对于 Double 类型为 2^1023，对于 Float 类型为
                // 2^127），即使缩放后的总数的实际值仍然可以表示（例如，平方后的成本可以表示为m^2 * 2^1024，其中平均值为 9.8e307，或者在 Float
                // 类型中为m^2 * 2^128），因此永远不会完全体现全部力量：当值乘以 2 的 limit 时，结果总是有限的。
                // 数值乘以 2 的刻度值，剩下的 2^(刻度-限制)则还原为真实值。
                mean = mean.multipliedBy(pow2(Math.min(meanScale, exponentLimit), numFactory));
                if (meanScale > exponentLimit) {
                    mean = mean.multipliedBy(pow2(meanScale - exponentLimit, numFactory));
                }
            }
            if (mean.isZero() && totalValue.isPositive()) {
                return NaN.NaN;
            }
            return Num.isFinite(mean) ? mean : NaN.NaN;
        }
        Num total = previousCost[sampleCount - 1];
        return Num.isFinite(total) ? total : NaN.NaN;
    }

    /**
     * @return {@code true} 当候选前代在以下方面有显著提升时：成本显著降低，或者成本相同但路径明显更短
     */
    private static boolean better(Num candidateCost, int candidateLength, Num bestCost, int bestLength) {
        // 未定义的成本表示无法到达的单元格：NaN 候选者永远无法获胜，而 NaN 则永远不会阻塞有限的最佳结果（在原始支持的 Num 实现中，compareTo
        // 与 NaN 处于并列状态）。
        if (candidateCost == null || candidateCost.isNaN()) {
            return false;
        }
        if (bestCost == null || bestCost.isNaN()) {
            return true;
        }
        int comparison = candidateCost.compareTo(bestCost);
        return comparison < 0 || (comparison == 0 && candidateLength < bestLength);
    }

    /**
     * @return {@code true} 当候选前代在路径长度归一化下严格改进了选择结果时：总成本严格低于
     *         {@code value * 2^scale}，或者总成本与路径长度严格较短的情况下总成本相等
     */
    private static boolean betterNormalized(Num candidateValue, int candidateScale, int candidateLength, Num bestValue,
            int bestScale, int bestLength, NumFactory numFactory, int exponentLimit) {
        // 未定义的值表示无法访问的单元格：NaN 候选者永远无法获胜，而 NaN 则永远不会阻塞有限的最佳结果（在基于原生的 Num 实现中，compareTo 与
        // NaN 并列）。
        if (candidateValue == null || candidateValue.isNaN()) {
            return false;
        }
        if (bestValue == null || bestValue.isNaN()) {
            return true;
        }
        // 比较精确缩放后的总数，而不是通过四舍五入的累计平均值来进行比较：四舍五入后的平均值可能会重新排序相同的总额（尤其是中等路径成本，其中间平均值会被大幅调整，导致较长的路径看起来成本更低），而缩放后的总数则能够准确反映每一阶段的累计成本，并达到规定的要求。
        // 当总得分完全相同时，采用较短路径的加赛来决出胜负。
        int comparison = compareScaledTotals(candidateValue, candidateScale, bestValue, bestScale, numFactory,
                exponentLimit);
        return comparison < 0 || (comparison == 0 && candidateLength < bestLength);
    }

    /**
     * 比较两个缩放后的总数 {@code value * 2^scale}，无需计算乘积。如果比例相同，则直接比较数值；否则，较小比例的部分会除以 2
     * 的幂，这样可以保持对齐因子的有限性（乘法方向可以溢出），并且即使在除法结果下溢至 0 时，也能保持排序的连续性。
     */
    private static int compareScaledTotals(Num valueA, int scaleA, Num valueB, int scaleB, NumFactory numFactory,
            int exponentLimit) {
        boolean zeroA = valueA.isZero();
        boolean zeroB = valueB.isZero();
        if (zeroA || zeroB) {
            // 零总数严格小于任何正数总数。
            return zeroA && zeroB ? 0 : zeroA ? -1 : 1;
        }
        if (scaleA == scaleB) {
            return valueA.compareTo(valueB);
        }
        if (scaleA > scaleB) {
            return valueA.compareTo(scaledDivide(valueB, scaleA - scaleB, numFactory, exponentLimit));
        }
        return scaledDivide(valueA, scaleB - scaleA, numFactory, exponentLimit).compareTo(valueB);
    }

    private static int columnMin(int row, WarpingWindow warpingWindow, int sampleCount) {
        if (warpingWindow.unrestricted()) {
            return 0;
        }
        long minimum = Math.max(0L, (long) row - warpingWindow.radius());
        return (int) Math.min(minimum, sampleCount - 1L);
    }

    private static int columnMax(int row, WarpingWindow warpingWindow, int sampleCount) {
        if (warpingWindow.unrestricted()) {
            return sampleCount - 1;
        }
        long maximum = Math.min((long) sampleCount - 1L, (long) row + warpingWindow.radius());
        return (int) Math.max(maximum, 0L);
    }

    private static Num localCost(Num firstValue, Num secondValue, LocalDistance localDistance) {
        Num delta = firstValue.minus(secondValue);
        if (localDistance == LocalDistance.ABSOLUTE) {
            return delta.abs();
        }
        Num squared = delta.multipliedBy(delta);
        // 一个非零的 delta，其平方小于零（在 NONE 归一化下为原始次正规
        // delta），在这种情况下会被视为相同，从而打破“零均值相同”的约定。这样的成本无法以要求的精度表示：将其报告为 NaN，这样距离就保持未定义状态。
        if (squared.isZero() && (delta.isPositive() || delta.isNegative())) {
            return NaN.NaN;
        }
        return squared;
    }

    /**
     * 一个非负成本以 {@code value * 2^scale} 形式呈现，但没有产生溢出的结果；NaN 值表示未定义的成本，而零刻度则是原始数值。
     */
    private record ScaledCost(Num value, int scale) {
        static ScaledCost undefined() {
            return new ScaledCost(NaN.NaN, 0);
        }
    }

    /**
     * 以缩放形式计算本地成本，避免原始差值（例如 {@code |-1e308 - 1e308|}）或其平方的溢出问题。
     *
     * <p>
     * 一个绝对差异的溢出情况，其处理方式与 {@code (|first| / 2 + |second| / 2) * 2}
     * 相同，因为两半部分都符合可表示的范围。平方后的差异则以 {@code (m * 2^e)^2 = m^2 * 2^(2e)}
     * 的形式从幅度的双重分解中传递出来。非有限的操作数、溢出的原始差异，或者一个非零差异，其平方下溢至零时，该差异仍保持未定义状态。
     * </p>
     */
    private static ScaledCost scaledLocalCost(Num firstValue, Num secondValue, LocalDistance localDistance,
            NumFactory numFactory) {
        if (!Num.isFinite(firstValue) || !Num.isFinite(secondValue)) {
            return ScaledCost.undefined();
        }
        Num delta = firstValue.minus(secondValue);
        if (localDistance == LocalDistance.ABSOLUTE) {
            Num magnitude = delta.abs();
            if (Num.isFinite(magnitude)) {
                return new ScaledCost(magnitude, 0);
            }
            // |first - second| = |first| + |second| 会溢出，但是可以减半
            // 求和结果精确，并且以缩放形式保留了真实值。
            return new ScaledCost(
                    firstValue.abs().dividedBy(numFactory.two()).plus(secondValue.abs().dividedBy(numFactory.two())),
                    1);
        }
        if (delta.isZero()) {
            return new ScaledCost(numFactory.zero(), 0);
        }
        if (!Num.isFinite(delta)) {
            // 一个溢出的原始 Delta 平方超出了任何可实现的路径平均值：其成本无法用常规方法表示。
            return ScaledCost.undefined();
        }
        Num squared = delta.multipliedBy(delta);
        if (Num.isFinite(squared)) {
            // 一个非零的 delta，其平方小于零（在 NONE 归一化下为原始次正规
            // delta），在这种情况下会被视为相同，从而打破“零均值相同”的约定。这样的成本无法以要求的精度表示：将其保持为未定义状态，这样距离也就保持为未定义。
            if (squared.isZero()) {
                return ScaledCost.undefined();
            }
            return new ScaledCost(squared, 0);
        }
        // delta^2 的溢出：carry m^2 * 2^(2e)，其中 delta = m * 2^e
        // m 在[1, 2)范围内。这种分解是精确的，因此缩放后的数值能够再现 delta^2 的双重四舍五入效果。
        double magnitude = delta.abs().doubleValue();
        int exponent = Math.getExponent(magnitude);
        double mantissa = Math.scalb(magnitude, -exponent);
        return new ScaledCost(numFactory.numOf(mantissa * mantissa), 2 * exponent);
    }

    private static Num pow2(int exponent, NumFactory numFactory) {
        return numFactory.numOf(2).pow(exponent);
    }

    /**
     * @return {@code value / 2^exponent} 未完全发挥全部潜力： {@code 2^exponent}
     *         导致代理的指数超出限制（对于 Double 类型为 {@code exponentLimit}，即 1023，对于 Float 类型为
     *         127），尽管商仍然可以表示。
     */
    private static Num scaledDivide(Num value, int exponent, NumFactory numFactory, int exponentLimit) {
        return value.dividedBy(pow2(Math.min(exponent, exponentLimit), numFactory))
                .dividedBy(pow2(exponent - Math.min(exponent, exponentLimit), numFactory));
    }

    /**
     * @return 归一化序列，即 {@code NONE} 的输入，或者当z 分数归一化在数值上无法定义时（即输入、均值或方差不有限），则为
     *         {@code null} 的输入
     */
    private static Num[] normalize(NumFactory numFactory, Num[] values, SequenceNormalization normalization) {
        if (normalization == SequenceNormalization.NONE) {
            return values;
        }
        // 在计算矩之前，先按最大绝对值对数据进行重新排序：
        // 在双精度计算中，一个极小量变化的窗口的原始平方偏差在接近 1e-200 时趋于零，这会导致将其误分类为常数序列。Z
        // 分数具有尺度不变性，因此对重新缩放后的序列进行归一化处理，仍然可以得到相同的结果，同时所有中间值都保持在[-1, 1]的范围内。
        Num scale = numFactory.zero();
        for (Num value : values) {
            if (!Num.isFinite(value)) {
                // 非有限长度的输入会导致均值和方差无法定义。
                return null;
            }
            Num magnitude = value.abs();
            if (magnitude.isGreaterThan(scale)) {
                scale = magnitude;
            }
        }
        if (scale.isZero()) {
            // 全零序列：恒定，因此形状距离忽略水平。
            Num[] zeros = new Num[values.length];
            java.util.Arrays.fill(zeros, numFactory.zero());
            return zeros;
        }
        Num[] rescaled = new Num[values.length];
        for (int i = 0; i < values.length; i++) {
            rescaled[i] = values[i].dividedBy(scale);
        }
        // 锚点偏移矩：数值相对于首次重新缩放后的数值来居中，而不是基于均值。接近端点的数值的均值（例如 1 和
        // Math.nextDown(1)）无法精确表示，将其四舍五入为某个端点会扭曲数据的形态：z 评分
        // [Double.MAX_VALUE, Math.nextDown(Double.MAX_VALUE)] 将产生
        // [0, -sqrt(2)] 而不是 [1, -1]，这打破了比例/水平不变性。
        // 相对于 anchor 点的 delta 值非常精确，通过减去其精确的平均 delta 值，可以得到以中心值为基准的值，而无需进行平均值的计算。
        Num anchor = rescaled[0];
        Num deltaSum = numFactory.zero();
        for (Num value : rescaled) {
            deltaSum = deltaSum.plus(value.minus(anchor));
        }
        Num meanDelta = deltaSum.dividedBy(numFactory.numOf(rescaled.length));
        Num sumOfSquares = numFactory.zero();
        for (Num value : rescaled) {
            Num centered = value.minus(anchor).minus(meanDelta);
            sumOfSquares = sumOfSquares.plus(centered.multipliedBy(centered));
        }
        Num standardDeviation = sumOfSquares.dividedBy(numFactory.numOf(values.length)).sqrt();
        if (standardDeviation.isZero()) {
            // 恒定序列：映射到零，因此形状距离可以忽略级别
            Num[] zeros = new Num[values.length];
            java.util.Arrays.fill(zeros, numFactory.zero());
            return zeros;
        }
        if (!Num.isFinite(standardDeviation)) {
            // 均值或方差溢出：z 评分在数值上无法定义。
            // 将距离报告为 NaN，而不是默默地测量原始数值，这样才不会误导所要求的归一化处理结果。
            return null;
        }
        Num[] normalized = new Num[values.length];
        for (int i = 0; i < values.length; i++) {
            normalized[i] = rescaled[i].minus(anchor).minus(meanDelta).dividedBy(standardDeviation);
        }
        return normalized;
    }
}
