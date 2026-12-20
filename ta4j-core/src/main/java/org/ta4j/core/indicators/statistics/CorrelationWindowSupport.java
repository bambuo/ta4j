/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import java.util.Arrays;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

final class CorrelationWindowSupport {

    private CorrelationWindowSupport() {
    }

    /**
     * 在 {@code Num} 数组中，滚动窗口会回放配对样本，窗口长度为该长度。因此，每次评估至少会分配两个 {@code Num[barCount]}
     * 临时数组。 仅 VM 数组限制这一项，在第一次评估之前，其存储需求就已经达到了数百兆字节（或吉字节）级别，因此实际的共享上限会提前将他们排除在外。 每根
     * K 线中的指标工作集越重，其自身的限制就越严格（例如 {@link DynamicTimeWarpingDistanceIndicator}）。
     */
    private static final int MAX_BAR_COUNT = 10_000_000;

    static int validateBarCount(int barCount) {
        if (barCount < 2) {
            throw new IllegalArgumentException("barCount must be >= 2");
        }
        if (barCount > MAX_BAR_COUNT) {
            throw new IllegalArgumentException("barCount exceeds the maximum window length");
        }
        return barCount;
    }

    static int validateBinCount(int binCount) {
        if (binCount < 2) {
            throw new IllegalArgumentException("binCount must be >= 2");
        }
        return binCount;
    }

    static int validateLag(int lag, int barCount) {
        long absoluteLag = Math.abs((long) lag);
        if (absoluteLag > Integer.MAX_VALUE - (long) barCount) {
            throw new IllegalArgumentException("absolute lag is too large for barCount");
        }
        return lag;
    }

    static int unstableBars(int barCount, Indicator<?> first, Indicator<?> second) {
        return clampUnstableBars(unstableBarsAsLong(barCount, first, second));
    }

    /**
     * 配对窗口的精确（未限制）不稳定 K 线边界：比任一指标的最大不稳定 K 线计数多一根 K
     * 线。较长的算术运算可以确保边界在整数范围之外保持精确，因此可用性保护机制不会将饱和的发布计数误认为是指数范围极限处的可达边界。
     */
    static long unstableBarsAsLong(int barCount, Indicator<?> first, Indicator<?> second) {
        long baseUnstableBars = Math.max((long) first.getCountOfUnstableBars(), (long) second.getCountOfUnstableBars());
        return baseUnstableBars + (long) barCount - 1L;
    }

    static int unstableBars(int barCount, Indicator<?> first, Indicator<?> second, Indicator<?> third) {
        int baseUnstableBars = Math.max(first.getCountOfUnstableBars(), second.getCountOfUnstableBars());
        baseUnstableBars = Math.max(baseUnstableBars, third.getCountOfUnstableBars());
        long unstableBars = (long) baseUnstableBars + (long) barCount - 1L;
        return clampUnstableBars(unstableBars);
    }

    static int laggedUnstableBars(int barCount, int lag, Indicator<?> first, Indicator<?> second) {
        return clampUnstableBars(laggedUnstableBarsAsLong(barCount, lag, first, second));
    }

    /**
     * 窗口偏移 {@code lag} 后的精确（未夹紧的）不稳定 K 线边界：两个指标中不稳定 K
     * 线计数最差的值，加上推动该指标窗口开始时间最晚的延迟偏移，再加上 {@code barCount - 1}。
     * 长算术运算将边界精确控制在整数范围之外，因此可用性保护机制无法将已发布的饱和计数误认为是在指数范围极限处可触及的边界。
     */
    static long laggedUnstableBarsAsLong(int barCount, int lag, Indicator<?> first, Indicator<?> second) {
        long firstOffset = Math.max((long) lag, 0L);
        long secondOffset = Math.max(-(long) lag, 0L);
        long firstUnstable = (long) first.getCountOfUnstableBars() + firstOffset;
        long secondUnstable = (long) second.getCountOfUnstableBars() + secondOffset;
        long unstableBars = Math.max(firstUnstable, secondUnstable) + (long) barCount - 1L;
        return unstableBars;
    }

    static int clampUnstableBars(long unstableBars) {
        if (unstableBars > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        if (unstableBars < 0L) {
            return 0;
        }
        return (int) unstableBars;
    }

    static NumericWindow pairedWindow(Indicator<Num> first, Indicator<Num> second, int index, int barCount) {
        int startIndex = index - barCount + 1;
        if (!windowIsAvailable(first.getBarSeries(), startIndex, index)
                || !windowIsAvailable(second.getBarSeries(), startIndex, index)) {
            return null;
        }
        Num[] firstValues = values(first, startIndex, barCount);
        Num[] secondValues = values(second, startIndex, barCount);
        if (firstValues == null || secondValues == null) {
            return null;
        }
        return new NumericWindow(firstValues, secondValues, barCount);
    }

    static NumericWindow laggedWindow(Indicator<Num> first, Indicator<Num> second, int index, int barCount, int lag) {
        long secondEndIndexValue = lag >= 0 ? index : (long) index + lag;
        long secondStartIndexValue = secondEndIndexValue - (long) barCount + 1L;
        long firstStartIndexValue = secondStartIndexValue - lag;
        long firstEndIndexValue = secondEndIndexValue - lag;
        if (!isIntegerIndex(secondStartIndexValue) || !isIntegerIndex(secondEndIndexValue)
                || !isIntegerIndex(firstStartIndexValue) || !isIntegerIndex(firstEndIndexValue)) {
            return null;
        }

        int secondEndIndex = (int) secondEndIndexValue;
        int secondStartIndex = (int) secondStartIndexValue;
        int firstStartIndex = (int) firstStartIndexValue;
        int firstEndIndex = (int) firstEndIndexValue;
        if (!windowIsAvailable(first.getBarSeries(), firstStartIndex, firstEndIndex)
                || !windowIsAvailable(second.getBarSeries(), secondStartIndex, secondEndIndex)) {
            return null;
        }

        Num[] firstValues = new Num[barCount];
        Num[] secondValues = new Num[barCount];
        for (int i = 0; i < barCount; i++) {
            Num firstValue = first.getValue(firstStartIndex + i);
            Num secondValue = second.getValue(secondStartIndex + i);
            if (!Num.isFinite(firstValue) || !Num.isFinite(secondValue)) {
                return null;
            }
            firstValues[i] = firstValue;
            secondValues[i] = secondValue;
        }
        return new NumericWindow(firstValues, secondValues, barCount);
    }

    static NumericWindow activeRegimeWindow(Indicator<Num> first, Indicator<Num> second, Indicator<Boolean> regime,
            int index, int barCount) {
        int startIndex = index - barCount + 1;
        if (!windowIsAvailable(first.getBarSeries(), startIndex, index)
                || !windowIsAvailable(second.getBarSeries(), startIndex, index)
                || !windowIsAvailable(regime.getBarSeries(), startIndex, index)) {
            return null;
        }

        Num[] firstValues = new Num[barCount];
        Num[] secondValues = new Num[barCount];
        int sampleCount = 0;
        for (int i = startIndex; i <= index; i++) {
            Boolean active = regime.getValue(i);
            if (!Boolean.TRUE.equals(active)) {
                continue;
            }
            Num firstValue = first.getValue(i);
            Num secondValue = second.getValue(i);
            if (!Num.isFinite(firstValue) || !Num.isFinite(secondValue)) {
                continue;
            }
            firstValues[sampleCount] = firstValue;
            secondValues[sampleCount] = secondValue;
            sampleCount++;
        }
        return new NumericWindow(firstValues, secondValues, sampleCount);
    }

    static Num pearson(NumFactory numFactory, NumericWindow window) {
        return pearson(numFactory, window.firstValues(), window.secondValues(), window.sampleCount());
    }

    static Num pearson(NumFactory numFactory, Num[] firstValues, Num[] secondValues, int sampleCount) {
        if (firstValues.length != secondValues.length || sampleCount < 2) {
            return NaN.NaN;
        }

        // 皮尔逊相关系数在对每个序列进行独立缩放后仍然保持不变，因此在平均之前，每个值都会除以其自身序列的最大绝对值：极端但有限的值之和（例如 1e308 和
        // 1.1e308）会导致结果溢出到无穷大，而使用相同的比例尺度则会使较小的序列结果不足为道。
        // （例如 1 和 2 紧邻 1e308 和 1.1e308）并对其进行平方处理
        // 偏差值趋近于零。每个缩放后的数值都小于等于 1，因此
        // 均值和中心化后的总和保持有限，且比率等于未缩放的相关度。
        Num firstScale = numFactory.zero();
        Num secondScale = numFactory.zero();
        for (int i = 0; i < sampleCount; i++) {
            firstScale = firstScale.max(firstValues[i].abs());
            secondScale = secondScale.max(secondValues[i].abs());
        }
        if (firstScale.isZero() || secondScale.isZero()) {
            // 一个常数侧的方差为零，这使得相关性无法定义。
            return NaN.NaN;
        }
        // 锚移双通中心化：数值相对于窗口的首次缩放值进行居中处理，而不是基于其平均值。近端值的平均值（例如 1 和
        // Math.nextDown(1)）无法精确表示，将其四舍五入为端点值会导致偏差完全消失：双样本相关性
        // [双 MAX_VALUE, Math.nextDown(Double.MAX_VALUE)] 与 [1, 0] 的比较结果会显示为
        // ~0.7071，而不是确切的 1。与锚点的差异是精确的，其平均值是一个小值，因此每个中心偏差计算为 delta 减去那个平均
        // delta，而永远不会出现重新缩放后的平均值。一次性处理
        // 在几乎恒定的窗口范围内，身份（平方和减去和的平方）的抵消会非常显著，因为方差相对于平方差异来说非常小（DecimalNum 的 16
        // 位上下文会将其四舍五入为完全为零）。
        Num firstAnchor = firstValues[0].dividedBy(firstScale);
        Num secondAnchor = secondValues[0].dividedBy(secondScale);
        Num firstDeltaSum = numFactory.zero();
        Num secondDeltaSum = numFactory.zero();
        for (int i = 0; i < sampleCount; i++) {
            firstDeltaSum = firstDeltaSum.plus(firstValues[i].dividedBy(firstScale).minus(firstAnchor));
            secondDeltaSum = secondDeltaSum.plus(secondValues[i].dividedBy(secondScale).minus(secondAnchor));
        }
        Num count = numFactory.numOf(sampleCount);
        Num firstMeanDelta = firstDeltaSum.dividedBy(count);
        Num secondMeanDelta = secondDeltaSum.dividedBy(count);
        Num covariance = numFactory.zero();
        Num firstVariance = numFactory.zero();
        Num secondVariance = numFactory.zero();
        for (int i = 0; i < sampleCount; i++) {
            Num firstCentered = firstValues[i].dividedBy(firstScale).minus(firstAnchor).minus(firstMeanDelta);
            Num secondCentered = secondValues[i].dividedBy(secondScale).minus(secondAnchor).minus(secondMeanDelta);
            covariance = covariance.plus(firstCentered.multipliedBy(secondCentered));
            firstVariance = firstVariance.plus(firstCentered.multipliedBy(firstCentered));
            secondVariance = secondVariance.plus(secondCentered.multipliedBy(secondCentered));
        }

        Num denominatorSquared = firstVariance.multipliedBy(secondVariance);
        if (!Num.isFinite(denominatorSquared) || !denominatorSquared.isPositive()) {
            return NaN.NaN;
        }
        Num denominator = denominatorSquared.sqrt();
        if (!Num.isFinite(denominator) || denominator.isZero()) {
            return NaN.NaN;
        }
        Num result = covariance.dividedBy(denominator);
        return Num.isFinite(result) ? result : NaN.NaN;
    }

    static Num[] averageRanks(NumFactory numFactory, Num[] values, int sampleCount) {
        Integer[] indexes = new Integer[sampleCount];
        for (int i = 0; i < sampleCount; i++) {
            indexes[i] = i;
        }
        Arrays.sort(indexes, (left, right) -> values[left].compareTo(values[right]));

        Num[] ranks = new Num[sampleCount];
        int orderedIndex = 0;
        while (orderedIndex < indexes.length) {
            int tieEnd = orderedIndex;
            while (tieEnd + 1 < indexes.length
                    && values[indexes[orderedIndex]].compareTo(values[indexes[tieEnd + 1]]) == 0) {
                tieEnd++;
            }
            Num averageRank = numFactory.numOf(orderedIndex + tieEnd + 2).dividedBy(numFactory.two());
            for (int i = orderedIndex; i <= tieEnd; i++) {
                ranks[indexes[i]] = averageRank;
            }
            orderedIndex = tieEnd + 1;
        }
        return ranks;
    }

    record NumericWindow(Num[] firstValues, Num[] secondValues, int sampleCount) {
    }

    private static boolean windowIsAvailable(BarSeries series, int startIndex, int endIndex) {
        return startIndex >= series.getBeginIndex() && endIndex <= series.getEndIndex() && startIndex <= endIndex;
    }

    private static boolean isIntegerIndex(long index) {
        return index >= Integer.MIN_VALUE && index <= Integer.MAX_VALUE;
    }

    private static Num[] values(Indicator<Num> indicator, int startIndex, int barCount) {
        Num[] values = new Num[barCount];
        for (int i = 0; i < barCount; i++) {
            Num value = indicator.getValue(startIndex + i);
            if (!Num.isFinite(value)) {
                return null;
            }
            values[i] = value;
        }
        return values;
    }
}
