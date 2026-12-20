/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.portfolio;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 计算一个完全投资的仅做多型最小方差分配方案。
 *
 * <p>
 * 优化器估计了对齐的单个柱状简单收益率的协方差矩阵，并在有界概率单纯形空间中最小化投资组合的方差。
 * 它不估计预期收益率。可选的最大资产权重提供了一个集中限制，而不改变仅做多、全额投资的合约。
 * </p>
 *
 * <p>
 * 默认情况下，协方差的估计采用 Ledoit-Wolf 收缩法。
 * 当每个资产的观测值较少时，原始样本协方差会出现噪声，而最小方差优化器会专注于那些被它低估的资产；收缩法则能够产生更稳定、更多样化的权重，适用于外部样本数据。
 * {@link CovarianceEstimator#SAMPLE} 可通过
 * {@link #withCovarianceEstimator(CovarianceEstimator)} 获取：
 * </p>
 *
 * <pre>{@code
 * PortfolioAllocation capped = new MinimumVarianceOptimizer(series, 0.25).optimize();
 * PortfolioAllocation sample = new MinimumVarianceOptimizer(series).withCovarianceEstimator(CovarianceEstimator.SAMPLE)
 *         .optimize();
 * }</pre>
 *
 * <p>
 * 计算使用了投资组合系列的 {@link NumFactory}。一个确定性的投影梯度求解器避免了矩阵求逆，因此支持奇异协方差矩阵。
 * </p>
 *
 * @since 0.25.1
 */
public final class MinimumVarianceOptimizer {

    private static final int MAX_ITERATIONS = 20_000;

    private final PortfolioSeries series;
    private final int index;
    private final int barCount;
    private final Num maximumAssetWeight;
    private final CovarianceEstimator covarianceEstimator;

    /**
     * 优化器如何估计收益率协方差矩阵。
     *
     * @since 0.25.1
     */
    public enum CovarianceEstimator {

        /**
         * 窗口内简单收益率的群体样本协方差。在大样本中具有无偏性，但当窗口长度相对于资产数量较短时，会出现噪声。
         *
         * @since 0.25.1
         */
        SAMPLE,

        /**
         * Ledoit-Wolf (2004) 方法将样本协方差收缩到 {@code mu * I}，其中 {@code mu}
         * 是平均样本方差。收缩强度是根据数据估计出来的，目的是最小化预期平方误差，这与 scikit-learn 中的 {@code LedoitWolf}
         * 估计器相匹配。这是默认设置。
         *
         * @since 0.25.1
         */
        LEDOIT_WOLF
    }

    /**
     * 在所有可用的简单收益率上创建一个无上限的优化器。
     *
     * @param series 对齐的投资组合系列
     * @since 0.25.1
     */
    public MinimumVarianceOptimizer(PortfolioSeries series) {
        this(series, Objects.requireNonNull(series, "series").getEndIndex(), series.getEndIndex(), 1);
    }

    /**
     * 为所有可用的简单收益率创建一个上限优化的模型。
     *
     * @param series             对齐的投资组合系列
     * @param maximumAssetWeight 例如，{@code (0, 1]} 中任何资产的最大权重为 {@code 0.25}
     * @since 0.25.1
     */
    public MinimumVarianceOptimizer(PortfolioSeries series, Number maximumAssetWeight) {
        this(series, Objects.requireNonNull(series, "series").getEndIndex(), series.getEndIndex(), maximumAssetWeight);
    }

    /**
     * 在指定的历史收益率窗口上创建一个无上限的优化器。
     *
     * @param series   对齐的投资组合系列
     * @param index    包含在估计中的最终对齐索引
     * @param barCount 单根 K 线收益率观察值的数量
     * @since 0.25.1
     */
    public MinimumVarianceOptimizer(PortfolioSeries series, int index, int barCount) {
        this(series, index, barCount, 1);
    }

    /**
     * 在明确的历史收益率窗口上创建一个上限优化的模型。
     *
     * @param series             对齐的投资组合系列
     * @param index              包含在估计中的最终对齐索引
     * @param barCount           单根 K 线收益率观察值的数量
     * @param maximumAssetWeight 例如，{@code (0, 1]} 中任何资产的最大权重为 {@code 0.25}
     * @since 0.25.1
     */
    public MinimumVarianceOptimizer(PortfolioSeries series, int index, int barCount, Number maximumAssetWeight) {
        this.series = Objects.requireNonNull(series, "series");
        if (index < series.getBeginIndex() || index > series.getEndIndex()) {
            throw new IndexOutOfBoundsException(
                    "index must be between " + series.getBeginIndex() + " and " + series.getEndIndex());
        }
        if (barCount < 2 || barCount > index - series.getBeginIndex()) {
            throw new IllegalArgumentException("barCount must be between 2 and the available return count");
        }
        this.index = index;
        this.barCount = barCount;
        this.maximumAssetWeight = normalizeMaximumWeight(maximumAssetWeight);
        this.covarianceEstimator = CovarianceEstimator.LEDOIT_WOLF;
    }

    private MinimumVarianceOptimizer(MinimumVarianceOptimizer source, CovarianceEstimator covarianceEstimator) {
        this.series = source.series;
        this.index = source.index;
        this.barCount = source.barCount;
        this.maximumAssetWeight = source.maximumAssetWeight;
        this.covarianceEstimator = covarianceEstimator;
    }

    /**
     * 返回一个优化器，其窗口和上限与估计 {@code estimator} 的协方差相同。默认情况下，窗口和上限为
     * {@link CovarianceEstimator#LEDOIT_WOLF}。
     *
     * @param estimator 协方差估计器
     * @return 使用 {@code estimator} 的优化器
     * @since 0.25.1
     */
    public MinimumVarianceOptimizer withCovarianceEstimator(CovarianceEstimator estimator) {
        return new MinimumVarianceOptimizer(this, Objects.requireNonNull(estimator, "estimator"));
    }

    /**
     * 计算最小方差分配。
     *
     * @return 完全投资的仅做多配置
     * @throws IllegalArgumentException 如果估计窗口中包含无效价格或返回结果
     * @throws IllegalStateException    如果数值求解器没有收敛，
     * @since 0.25.1
     */
    public PortfolioAllocation optimize() {
        Num[] weights = minimize(covarianceMatrix());
        List<String> assets = series.getAssets();
        Map<String, BigDecimal> targetWeights = new LinkedHashMap<>();
        for (int assetIndex = 0; assetIndex < assets.size(); assetIndex++) {
            targetWeights.put(assets.get(assetIndex), weights[assetIndex].bigDecimalValue());
        }
        return new PortfolioAllocation(targetWeights);
    }

    private Num normalizeMaximumWeight(Number maximumWeight) {
        Objects.requireNonNull(maximumWeight, "maximumAssetWeight");
        Num normalized;
        try {
            normalized = series.numFactory().numOf(maximumWeight);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("maximumAssetWeight must be finite and in (0, 1]", exception);
        }
        Num one = series.numFactory().one();
        if (!Num.isFinite(normalized) || normalized.isNegativeOrZero() || normalized.isGreaterThan(one)) {
            throw new IllegalArgumentException("maximumAssetWeight must be finite and in (0, 1]");
        }
        Num assetCount = series.numFactory().numOf(series.getAssets().size());
        if (normalized.multipliedBy(assetCount).isLessThan(one)) {
            throw new IllegalArgumentException("maximumAssetWeight is infeasible for the portfolio asset count");
        }
        return normalized;
    }

    /**
     * 在窗口期间，一根 K 线简单收益率的协方差：当估计量为 {@link CovarianceEstimator#LEDOIT_WOLF}
     * 时，样本协方差会缩小。
     */
    Num[][] covarianceMatrix() {
        List<String> assets = series.getAssets();
        int assetCount = assets.size();
        NumFactory numFactory = series.numFactory();
        Num[][] deviations = new Num[assetCount][barCount];
        int firstReturnIndex = index - barCount + 1;
        Num observationCount = numFactory.numOf(barCount);

        for (int assetIndex = 0; assetIndex < assetCount; assetIndex++) {
            String asset = assets.get(assetIndex);
            Num[] assetDeviations = deviations[assetIndex];
            Num sum = numFactory.zero();
            Num previous = requirePositive(series.getClosePrice(asset, firstReturnIndex - 1), asset,
                    firstReturnIndex - 1);
            for (int observation = 0; observation < barCount; observation++) {
                int currentIndex = firstReturnIndex + observation;
                Num current = requirePositive(series.getClosePrice(asset, currentIndex), asset, currentIndex);
                Num value = current.dividedBy(previous).minus(numFactory.one());
                if (!Num.isFinite(value)) {
                    throw new IllegalArgumentException(
                            "simple return must be finite for asset " + asset + " at index " + currentIndex);
                }
                assetDeviations[observation] = value;
                sum = sum.plus(value);
                previous = current;
            }
            // 将中心位置设为一次，因此协方差循环需要每项都进行乘加运算。
            Num mean = sum.dividedBy(observationCount);
            for (int observation = 0; observation < barCount; observation++) {
                assetDeviations[observation] = assetDeviations[observation].minus(mean);
            }
        }

        Num[][] covariance = new Num[assetCount][assetCount];
        for (int row = 0; row < assetCount; row++) {
            Num[] rowDeviations = deviations[row];
            for (int column = row; column < assetCount; column++) {
                Num[] columnDeviations = deviations[column];
                Num sum = numFactory.zero();
                for (int observation = 0; observation < barCount; observation++) {
                    sum = sum.plus(rowDeviations[observation].multipliedBy(columnDeviations[observation]));
                }
                Num value = sum.dividedBy(observationCount);
                if (!Num.isFinite(value)) {
                    throw new IllegalArgumentException("covariance matrix must contain only finite values");
                }
                covariance[row][column] = value;
                covariance[column][row] = value;
            }
        }
        if (covarianceEstimator == CovarianceEstimator.LEDOIT_WOLF) {
            shrinkTowardScaledIdentity(covariance, deviations);
        }
        return covariance;
    }

    /**
     * Ledoit 和 Wolf（2004 年）的论文《大维数协方差矩阵的一个条件良好的估计量》。假设有p 种资产，n 个中心化观测值x_k，样本协方差S，μ
     * = trace(S) / p。估计的 intensities 为 min(beta, delta) / delta，其中 delta = ||S - mu
     * I||^2 / p，beta = (sum_k ||x_k||^4 / n - ||S||^2) / (p n)，这里使用 Frobenius 范数。
     */
    private void shrinkTowardScaledIdentity(Num[][] covariance, Num[][] deviations) {
        NumFactory numFactory = series.numFactory();
        int assetCount = covariance.length;
        int observationCount = barCount;
        Num assets = numFactory.numOf(assetCount);
        Num observations = numFactory.numOf(observationCount);

        Num trace = numFactory.zero();
        Num squaredNorm = numFactory.zero();
        for (int row = 0; row < assetCount; row++) {
            trace = trace.plus(covariance[row][row]);
            for (int column = 0; column < assetCount; column++) {
                squaredNorm = squaredNorm.plus(covariance[row][column].multipliedBy(covariance[row][column]));
            }
        }

        Num[] observationNorms = new Num[observationCount];
        Arrays.fill(observationNorms, numFactory.zero());
        for (int row = 0; row < assetCount; row++) {
            Num[] assetDeviations = deviations[row];
            for (int observation = 0; observation < observationCount; observation++) {
                Num value = assetDeviations[observation];
                observationNorms[observation] = observationNorms[observation].plus(value.multipliedBy(value));
            }
        }

        Num fourthMoment = numFactory.zero();
        for (int observation = 0; observation < observationCount; observation++) {
            Num observationNorm = observationNorms[observation];
            fourthMoment = fourthMoment.plus(observationNorm.multipliedBy(observationNorm));
        }

        // ||S - mu I||^2 = ||S||^2 - trace(S)^2 / p。
        Num delta = squaredNorm.minus(trace.multipliedBy(trace).dividedBy(assets)).dividedBy(assets);
        if (!delta.isPositive()) {
            return; // S 已经是身份的倍数。
        }
        Num beta = fourthMoment.dividedBy(observations)
                .minus(squaredNorm)
                .dividedBy(assets.multipliedBy(observations))
                .max(numFactory.zero())
                .min(delta);
        Num shrinkage = beta.dividedBy(delta);
        Num retained = numFactory.one().minus(shrinkage);
        Num target = shrinkage.multipliedBy(trace.dividedBy(assets));
        for (int row = 0; row < assetCount; row++) {
            for (int column = 0; column < assetCount; column++) {
                covariance[row][column] = covariance[row][column].multipliedBy(retained);
            }
            covariance[row][row] = covariance[row][row].plus(target);
        }
    }

    /**
     * 加速投影梯度法（FISTA）与基于梯度的自适应重启机制（O'Donoghue 和 Candes，2015
     * 年）。当重启机制指向上升方向时，会消除过时的动量，从而确保在条件恶化的协方差矩阵上实现线性收敛，而不会出现振荡现象。
     */
    private Num[] minimize(Num[][] covariance) {
        NumFactory numFactory = series.numFactory();
        int assetCount = covariance.length;
        Num one = numFactory.one();
        Num two = numFactory.two();
        Num four = two.multipliedBy(two);
        Num tolerance = numFactory.epsilon();
        Num lipschitzBound = lipschitzBound(covariance);
        if (!Num.isFinite(lipschitzBound)) {
            throw new IllegalArgumentException("covariance matrix must contain only finite values");
        }
        Num[] weights = new Num[assetCount];
        Arrays.fill(weights, one.dividedBy(numFactory.numOf(assetCount)));
        if (lipschitzBound.isZero()) {
            return weights;
        }

        // w'Cw 的梯度为 2Cw；将 2 合并到步骤中可避免乘法操作。
        Num step = two.dividedBy(lipschitzBound);
        Num[] accelerated = weights.clone();
        Num acceleration = one;
        Num[] unprojected = new Num[assetCount];

        for (int iteration = 0; iteration < MAX_ITERATIONS; iteration++) {
            for (int row = 0; row < assetCount; row++) {
                Num product = numFactory.zero();
                for (int column = 0; column < assetCount; column++) {
                    product = product.plus(covariance[row][column].multipliedBy(accelerated[column]));
                }
                unprojected[row] = accelerated[row].minus(step.multipliedBy(product));
            }
            Num[] nextWeights = project(unprojected);

            Num maximumChange = numFactory.zero();
            Num momentumAlignment = numFactory.zero();
            for (int assetIndex = 0; assetIndex < assetCount; assetIndex++) {
                Num change = nextWeights[assetIndex].minus(weights[assetIndex]);
                maximumChange = maximumChange.max(change.abs());
                momentumAlignment = momentumAlignment
                        .plus(accelerated[assetIndex].minus(nextWeights[assetIndex]).multipliedBy(change));
            }
            if (maximumChange.isLessThanOrEqual(tolerance)) {
                return nextWeights;
            }

            if (momentumAlignment.isPositive()) {
                acceleration = one;
                accelerated = nextWeights.clone();
            } else {
                Num nextAcceleration = one
                        .plus(one.plus(four.multipliedBy(acceleration.multipliedBy(acceleration))).sqrt())
                        .dividedBy(two);
                Num momentum = acceleration.minus(one).dividedBy(nextAcceleration);
                for (int assetIndex = 0; assetIndex < assetCount; assetIndex++) {
                    Num change = nextWeights[assetIndex].minus(weights[assetIndex]);
                    accelerated[assetIndex] = nextWeights[assetIndex].plus(momentum.multipliedBy(change));
                }
                acceleration = nextAcceleration;
            }
            weights = nextWeights;
        }

        throw new IllegalStateException("minimum-variance optimization did not converge");
    }

    /**
     * 格什戈林界限：两个最大绝对行和的两倍不超过 2 * lambdaMax。
     */
    private Num lipschitzBound(Num[][] covariance) {
        Num maxRowSum = series.numFactory().zero();
        for (Num[] row : covariance) {
            Num rowSum = series.numFactory().zero();
            for (Num value : row) {
                rowSum = rowSum.plus(value.abs());
            }
            maxRowSum = maxRowSum.max(rowSum);
        }
        return series.numFactory().two().multipliedBy(maxRowSum);
    }

    /**
     * 在 {@code {w : sum w = 1, 0 <= w <= cap}}上进行精确的欧几里得投影。当阈值 {@code tau} 时，投影为
     * {@code clamp(v - tau)}；在分段线性、非递增的 {@code sum clamp(v - tau)}
     * 等于一的情况下，投影位于两个排序的断点之间，并在那里以线性方式解决。
     */
    private Num[] project(Num[] values) {
        NumFactory numFactory = series.numFactory();
        Num one = numFactory.one();
        Num[] breakpoints = new Num[values.length * 2];
        for (int assetIndex = 0; assetIndex < values.length; assetIndex++) {
            Num value = values[assetIndex];
            if (!Num.isFinite(value)) {
                throw new IllegalStateException("minimum-variance optimization did not converge");
            }
            breakpoints[2 * assetIndex] = value.minus(maximumAssetWeight);
            breakpoints[2 * assetIndex + 1] = value;
        }
        Arrays.sort(breakpoints);

        // 在最低断点处的总和为 assetCount * 上限 >= 1，在最高断点处的总和为……
        // 如果为 0，则根点位于断点[low]和断点[low + 1]之间。
        int low = 0;
        int high = breakpoints.length - 1;
        while (high - low > 1) {
            int middle = (low + high) >>> 1;
            if (clampedSum(values, breakpoints[middle]).isGreaterThanOrEqual(one)) {
                low = middle;
            } else {
                high = middle;
            }
        }
        Num lowSum = clampedSum(values, breakpoints[low]);
        Num highSum = clampedSum(values, breakpoints[high]);
        Num threshold = breakpoints[low];
        if (lowSum.isGreaterThan(highSum)) {
            threshold = threshold.plus(lowSum.minus(one)
                    .dividedBy(lowSum.minus(highSum))
                    .multipliedBy(breakpoints[high].minus(breakpoints[low])));
        }

        Num[] projected = new Num[values.length];
        Num sum = numFactory.zero();
        for (int assetIndex = 0; assetIndex < values.length; assetIndex++) {
            projected[assetIndex] = clamp(values[assetIndex].minus(threshold));
            sum = sum.plus(projected[assetIndex]);
        }
        correctProjectionResidual(projected, one.minus(sum));
        return projected;
    }

    private Num clampedSum(Num[] values, Num threshold) {
        Num sum = series.numFactory().zero();
        for (Num value : values) {
            sum = sum.plus(clamp(value.minus(threshold)));
        }
        return sum;
    }

    /** 吸收四舍五入后的余数，使得权重之和恰好为 1。 */
    private void correctProjectionResidual(Num[] projected, Num residual) {
        for (int index = 0; index < projected.length && !residual.isZero(); index++) {
            Num current = projected[index];
            if (residual.isPositive()) {
                Num adjustment = residual.min(maximumAssetWeight.minus(current));
                projected[index] = current.plus(adjustment);
                residual = residual.minus(adjustment);
            } else {
                Num adjustment = residual.abs().min(current);
                projected[index] = current.minus(adjustment);
                residual = residual.plus(adjustment);
            }
        }
        if (residual.abs().isGreaterThan(series.numFactory().epsilon())) {
            throw new IllegalStateException("failed to project allocation weights");
        }
    }

    private Num clamp(Num value) {
        if (value.isNegative()) {
            return series.numFactory().zero();
        }
        return value.min(maximumAssetWeight);
    }

    private static Num requirePositive(Num value, String asset, int index) {
        if (!Num.isFinite(value) || value.isNegativeOrZero()) {
            throw new IllegalArgumentException(
                    "close price must be finite and > 0 for asset " + asset + " at index " + index);
        }
        return value;
    }
}
