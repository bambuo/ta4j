/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 滚动动态时间扭曲（DTW）距离指标。
 *
 * <p>
 * DTW 测量两个相同长度的滚动窗口之间的最小成本单调对齐，因此它能够捕捉到形状相似性，即使一个序列的发展速度比另一个序列快或慢。
 * 结果是一个距离，而不是相关性：数值越低表示越相似，而数值为零则表示在选定的归一化和局部成本下，零成本的扭曲对齐；这本身并不能确定序列的同一性。
 * 该值始终为非负。
 * </p>
 *
 * <p>
 * 对齐带是通过嵌套的 {@link Config} 配置来设定的： Sakoe–Chiba
 * 半径界定了变形窗口的范围，而无限制的变形是一种明确的选择行为。两个窗口都在评估的索引处结束，因此不会读取任何未来的样本。如果一个窗口不可用、包含非有限值，或者无法在范围内进行锚定对齐（例如，在原始算术中平方的局部成本会降为零），则会产生
 * {@code NaN}。
 * </p>
 *
 * <p>
 * 窗口大小 {@code W} 和 Sakoe–Chiba 半径 {@code r} 的复杂性是 {@code O(W * min(W, 2r + 1))}
 * 时间，内存消耗为 {@code O(W)}；无约束模式的复杂度为 {@code O(W^2)} 时间。
 * </p>
 *
 * @since 0.24.2
 */
public final class DynamicTimeWarpingDistanceIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> first;
    private final Indicator<Num> second;
    private final int barCount;
    private final SequenceNormalization normalization;
    private final LocalDistance localDistance;
    private final int radius;
    private final boolean unconstrained;
    private final PathCostNormalization pathCostNormalization;

    /**
     * 在实践中，DTW 评估可能呈现的最大滚动窗口长度。 每项评估包含两个窗口数组、两行 DP 成本以及它们的路径长度行，还有每个单元格的成本对象：大约每根 K
     * 线有 150 字节，对于 {@link PathCostNormalization#BY_PATH_LENGTH} 来说，1,000,000 根 K
     * 线的窗口已经占据了约 150MB 的工作集。 在构建过程中，较大的窗口会被拒绝，而不是在第一次评估时冒着 {@code OutOfMemoryError}
     * 的风险使用典型的堆结构。
     */
    private static final int MAX_PRACTICAL_BAR_COUNT = 1_000_000;

    private final transient Config config;

    /**
     * 构造方法。
     *
     * @param first    第一个数字指标
     * @param second   第二个数字指标
     * @param barCount 滚动窗口长度必须至少为 2
     * @param config   归一化、局部距离、对齐带以及路径成本归一化
     * @throws IllegalArgumentException 如果 {@code barCount < 2}，{@code barCount}
     *                                  超过实际的 DTW 窗口限制，或者指标使用不同的序列
     * @throws NullPointerException     如果指标或配置为空
     * @since 0.24.2
     */
    public DynamicTimeWarpingDistanceIndicator(Indicator<Num> first, Indicator<Num> second, int barCount,
            Config config) {
        this(first, second, barCount, Objects.requireNonNull(config, "config").normalization(), config.localDistance(),
                config.warpingWindow().radius(), config.warpingWindow().unrestricted(), config.pathCostNormalization());
    }

    /**
     * 指标 JSON 反序列化中使用的扁平化构造方法，只能重构枚举、布尔值和数值型构造方法参数。
     *
     * @param first                 第一个数字指标
     * @param second                第二个数字指标
     * @param barCount              滚动窗口长度必须至少为 2
     * @param normalization         序列归一化
     * @param localDistance         逐点局部距离
     * @param radius                Sakoe–Chiba 半径，当 {@code unconstrained} 为
     *                              {@code true} 时必须为 0
     * @param unconstrained         对齐带是否有边界
     * @param pathCostNormalization 路径成本归一化
     * @throws IllegalArgumentException 如果 {@code barCount < 2}，{@code barCount}
     *                                  超过实际的 DTW 窗口限制，指标使用不同的序列，或者半径对对齐带无效
     * @throws NullPointerException     如果指标或枚举参数为空
     */
    DynamicTimeWarpingDistanceIndicator(Indicator<Num> first, Indicator<Num> second, int barCount,
            SequenceNormalization normalization, LocalDistance localDistance, int radius, boolean unconstrained,
            PathCostNormalization pathCostNormalization) {
        super(first, second);
        IndicatorUtils.requireSameSeries(first, second);
        this.first = first;
        this.second = second;
        this.barCount = CorrelationWindowSupport.validateBarCount(barCount);
        if (this.barCount > MAX_PRACTICAL_BAR_COUNT) {
            throw new IllegalArgumentException(
                    "barCount exceeds the practical DTW window bound (at most " + MAX_PRACTICAL_BAR_COUNT + ")");
        }
        this.normalization = Objects.requireNonNull(normalization, "normalization");
        this.localDistance = Objects.requireNonNull(localDistance, "localDistance");
        this.pathCostNormalization = Objects.requireNonNull(pathCostNormalization, "pathCostNormalization");
        WarpingWindow warpingWindow = new WarpingWindow(radius, unconstrained);
        this.radius = warpingWindow.radius();
        this.unconstrained = warpingWindow.unrestricted();
        this.config = new Config(normalization, localDistance, warpingWindow, pathCostNormalization);
    }

    @Override
    protected Num calculate(int index) {
        // 不稳定的 K 线计数是相对于保留的系列头部而言的，所以
        // 绝对索引需要开始索引的偏移量；长整型运算在整数范围的极端情况下确保比较不会溢出，并采用精确的（未缩小的）边界，因此饱和的已发布计数永远不会使无法到达的预热边界看起来是完整的。
        if ((long) index < (long) getBarSeries().getBeginIndex()
                + CorrelationWindowSupport.unstableBarsAsLong(barCount, first, second)) {
            return NaN.NaN;
        }
        CorrelationWindowSupport.NumericWindow window = CorrelationWindowSupport.pairedWindow(first, second, index,
                barCount);
        if (window == null) {
            return NaN.NaN;
        }
        return DynamicTimeWarpingSupport.distance(getBarSeries().numFactory(), window.firstValues(),
                window.secondValues(), config);
    }

    @Override
    public int getCountOfUnstableBars() {
        return CorrelationWindowSupport.unstableBars(barCount, first, second);
    }

    /**
     * 不可更改的 {@link DynamicTimeWarpingDistanceIndicator} 配置：
     * 序列标准化、逐点局部距离、对齐带以及路径成本标准化。
     *
     * @param normalization         对两个窗口均应用序列归一化处理
     * @param localDistance         对齐样本之间的点距
     * @param warpingWindow         动态程序的对齐带
     * @param pathCostNormalization 如何报告累计路径成本。
     * @since 0.24.2
     */
    public record Config(SequenceNormalization normalization, LocalDistance localDistance, WarpingWindow warpingWindow,
            PathCostNormalization pathCostNormalization) {

        /**
         * 验证配置是否正确。
         *
         * @throws NullPointerException 如果组件为 null
         */
        public Config {
            Objects.requireNonNull(normalization, "normalization");
            Objects.requireNonNull(localDistance, "localDistance");
            Objects.requireNonNull(warpingWindow, "warpingWindow");
            Objects.requireNonNull(pathCostNormalization, "pathCostNormalization");
        }

        /**
         * 创建形状比较配置：Z 分数归一化、平方局部距离、给定半径的 Sakoe–Chiba 带，以及精确路径长度归一化。这是仅通过形状来比较两个序列的推荐基准。
         *
         * @param radius Sakoe–Chiba 半径，{@code >= 0}
         * @return 形状比较配置
         * @throws IllegalArgumentException 如果 {@code radius < 0}
         * @since 0.24.2
         */
        public static Config shapeComparison(int radius) {
            return new Config(SequenceNormalization.Z_SCORE, LocalDistance.SQUARED, WarpingWindow.sakoeChiba(radius),
                    PathCostNormalization.BY_PATH_LENGTH);
        }
    }

    /**
     * {@link DynamicTimeWarpingDistanceIndicator} 的对齐带
     *
     * <p>
     * Sakoe–Chiba 带限制了最优路径能够到达的细胞，这些细胞的行/列索引相差最多为 {@code radius}。
     * 零半径限制了路径的走向，因此变形距离是根据沿对角线的逐点局部成本来计算的，并根据配置的 {@link PathCostNormalization
     * path-cost normalization}进行组合：在 {@link PathCostNormalization#NONE} 下是它们的总和，在
     * {@link PathCostNormalization#BY_PATH_LENGTH} 下则是它们的平均值。 无约束的变形是一种明确的自愿选择，其成本为
     * {@code O(W^2)} 时间，而非 {@code O(W * min(W, 2r + 1))} 时间。
     * </p>
     *
     * @param radius       当 {@code unrestricted} 为 {@code true} 时，Sakoe–Chiba
     *                     半径，{@code >= 0}，必须等于 {@code 0}
     * @param unrestricted {@code true} 当允许所有单调排列时
     * @since 0.24.2
     */
    public record WarpingWindow(int radius, boolean unrestricted) {

        /**
         * 创建有界的 Sakoe–Chiba 窗口。
         *
         * @param radius 带宽半径，{@code >= 0}
         * @return 有限窗口
         * @throws IllegalArgumentException 如果 {@code radius < 0}
         * @since 0.24.2
         */
        public static WarpingWindow sakoeChiba(int radius) {
            return new WarpingWindow(radius, false);
        }

        /**
         * 创建无约束窗口。除非需要完全对齐 {@code O(W^2)}，否则建议使用 Sakoe–Chiba 带。
         *
         * @return 无约束窗口
         * @since 0.24.2
         */
        public static WarpingWindow unconstrained() {
            return new WarpingWindow(0, true);
        }

        /**
         * 验证窗口的有效性。
         *
         * @throws IllegalArgumentException 如果 {@code radius < 0}，或者当
         *                                  {@code radius != 0} 且 {@code unrestricted}
         *                                  等于 {@code true} 时：
         */
        public WarpingWindow {
            if (radius < 0 || (unrestricted && radius != 0)) {
                throw new IllegalArgumentException(
                        "radius must be >= 0 and must be 0 when the window is unconstrained");
            }
        }

        /**
         * @param firstIndex  行索引
         * @param secondIndex 列索引
         * @return {@code true} 当单元格位于对齐带内时
         * @since 0.24.2
         */
        boolean inBand(int firstIndex, int secondIndex) {
            return unrestricted || Math.abs((long) firstIndex - secondIndex) <= radius;
        }
    }

    /**
     * {@link DynamicTimeWarpingDistanceIndicator} 序列标准化。
     *
     * <p>
     * {@link #Z_SCORE} 去除了水平和比例，因此扭曲距离仅衡量形状。 在Z
     * 分数标准化下，零标准差序列被映射为零，因此两个恒定序列无论处于何种水平，其形状距离均为零。而一个恒定序列与变化序列相比，则用于衡量相对于零的变化标准化形状。
     * 关心绝对水平的用户可以使用 {@link #NONE}。
     * </p>
     *
     * @since 0.24.2
     */
    public enum SequenceNormalization {

        /**
         * 未进行归一化；距离是基于原始数值计算的。
         */
        NONE,
        /**
         * 在计算距离之前，将每个序列标准化为零均值和单位标准差。
         */
        Z_SCORE
    }

    /**
     * 两个对齐的样本之间的局部距离，{@link DynamicTimeWarpingDistanceIndicator} 为量化交易编号。
     *
     * @since 0.24.2
     */
    public enum LocalDistance {

        /**
         * 两个样本之间的绝对差异。
         */
        ABSOLUTE,
        /**
         * 两个样本的平方差；对较大的局部偏差进行更强的惩罚。
         */
        SQUARED
    }

    /**
     * 如何将 {@link DynamicTimeWarpingDistanceIndicator} 的累积路径成本转换为报告的距离。
     *
     * @since 0.24.2
     */
    public enum PathCostNormalization {

        /**
         * 报告最优扭曲路径的原始累计成本。
         */
        NONE,
        /**
         * 将累计成本除以最优路径上的单元格数量，这样不同长度的路径仍然具有可比性。
         */
        BY_PATH_LENGTH
    }
}
