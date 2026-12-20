/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 滚动互信息指标。
 *
 * <p>
 * 互信息衡量了观测到一个窗口化变量如何减少另一个变量的不确定性。这个v1
 * 实现将数字窗口离散化为等宽的区间，并以纳特为单位报告自然对数互信息。常数窗口的互信息为零，因为它们不包含需要减少的不确定性。
 * </p>
 *
 * <p>
 * <b>备注：</b>等宽区间是为此初始 API
 * 而特意设定的。对于偏斜或重尾的金融数据系列，大多数样本可能只属于少数几个区间，因此应将输出结果视为按配置区间划分的离散互信息，而非连续的互信息估计值。
 * </p>
 *
 * <p>
 * 当活跃的 {@link NumFactory} 无法代表计算时，返回 {@code NaN}，例如非终止的箱子宽度、概率或具有无限
 * {@code DecimalNum} 精度的对数。
 * </p>
 *
 * @since 0.22.7
 */
public class MutualInformationIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> first;
    private final Indicator<Num> second;
    private final int barCount;
    private final int binCount;

    /**
     * 构造方法。
     *
     * @param first    第一个数字指标
     * @param second   第二个数字指标
     * @param barCount 滚动窗口长度必须至少为 2
     * @param binCount 等宽区间的数量，至少必须为 2；数值越大，分辨率越高，但在较小的或偏斜的窗口中，可能会产生稀疏的区间
     * @throws IllegalArgumentException 如果 {@code barCount < 2}、{@code binCount < 2}
     *                                  或指标使用不同的序列
     * @throws NullPointerException     如果指标为 null
     * @since 0.22.7
     */
    public MutualInformationIndicator(Indicator<Num> first, Indicator<Num> second, int barCount, int binCount) {
        super(first, second);
        IndicatorUtils.requireSameSeries(first, second);
        this.first = first;
        this.second = second;
        this.barCount = CorrelationWindowSupport.validateBarCount(barCount);
        this.binCount = CorrelationWindowSupport.validateBinCount(binCount);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        CorrelationWindowSupport.NumericWindow window = CorrelationWindowSupport.pairedWindow(first, second, index,
                barCount);
        if (window == null) {
            return NaN.NaN;
        }

        try {
            return mutualInformation(window, getBarSeries().numFactory());
        } catch (ArithmeticException unrepresentable) {
            // 激活的 MathContext 无法表示二进制宽度、二进制坐标、概率或对数，例如，具有无限精度但非终止的商
            return NaN.NaN;
        }
    }

    private Num mutualInformation(CorrelationWindowSupport.NumericWindow window, NumFactory numFactory) {
        BinMapper firstMapper = BinMapper.from(window.firstValues(), window.sampleCount(), binCount);
        BinMapper secondMapper = BinMapper.from(window.secondValues(), window.sampleCount(), binCount);
        if (firstMapper == null || secondMapper == null) {
            return NaN.NaN;
        }
        if (firstMapper.constant || secondMapper.constant) {
            return numFactory.zero();
        }

        // 只有被占用的桶会被存储，因此内存和工作量会遵循样本计数，而不是 binCount^2。递增的联合键保持了密集直方图的行优先排序。
        Map<Long, Integer> jointCounts = new HashMap<>();
        Map<Integer, Integer> firstCounts = new HashMap<>();
        Map<Integer, Integer> secondCounts = new HashMap<>();
        for (int i = 0; i < window.sampleCount(); i++) {
            int firstBin = firstMapper.bin(window.firstValues()[i]);
            int secondBin = secondMapper.bin(window.secondValues()[i]);
            jointCounts.merge((long) firstBin * binCount + secondBin, 1, Integer::sum);
            firstCounts.merge(firstBin, 1, Integer::sum);
            secondCounts.merge(secondBin, 1, Integer::sum);
        }
        long[] occupiedJointBins = new long[jointCounts.size()];
        int occupiedIndex = 0;
        for (long jointBin : jointCounts.keySet()) {
            occupiedJointBins[occupiedIndex++] = jointBin;
        }
        Arrays.sort(occupiedJointBins);

        Num sampleCount = numFactory.numOf(window.sampleCount());
        Num mutualInformation = numFactory.zero();
        for (long jointBin : occupiedJointBins) {
            int firstBin = (int) (jointBin / binCount);
            int secondBin = (int) (jointBin % binCount);
            Num jointProbability = numFactory.numOf(jointCounts.get(jointBin)).dividedBy(sampleCount);
            Num firstProbability = numFactory.numOf(firstCounts.get(firstBin)).dividedBy(sampleCount);
            Num secondProbability = numFactory.numOf(secondCounts.get(secondBin)).dividedBy(sampleCount);
            Num ratio = jointProbability.dividedBy(firstProbability.multipliedBy(secondProbability));
            mutualInformation = mutualInformation.plus(jointProbability.multipliedBy(ratio.log()));
        }
        return Num.isFinite(mutualInformation) ? mutualInformation : NaN.NaN;
    }

    @Override
    public int getCountOfUnstableBars() {
        return CorrelationWindowSupport.unstableBars(barCount, first, second);
    }

    static final class BinMapper {

        private final Num minimum;
        private final Num maximum;
        private final Num width;
        private final int binCount;
        private final boolean constant;

        private BinMapper(Num minimum, Num maximum, Num width, int binCount, boolean constant) {
            this.minimum = minimum;
            this.maximum = maximum;
            this.width = width;
            this.binCount = binCount;
            this.constant = constant;
        }

        static BinMapper from(Num[] values, int sampleCount, int binCount) {
            Num minimum = values[0];
            Num maximum = values[0];
            for (int i = 1; i < sampleCount; i++) {
                minimum = minimum.min(values[i]);
                maximum = maximum.max(values[i]);
            }
            if (minimum.compareTo(maximum) == 0) {
                return new BinMapper(minimum, maximum, minimum.getNumFactory().zero(), binCount, true);
            }
            Num width = maximum.minus(minimum).dividedBy(minimum.getNumFactory().numOf(binCount));
            return !Num.isFinite(width) || width.isZero() ? null
                    : new BinMapper(minimum, maximum, width, binCount, false);
        }

        int bin(Num value) {
            if (value.isGreaterThanOrEqual(maximum)) {
                return binCount - 1;
            }
            Num coordinate = value.minus(minimum).dividedBy(width);
            if (coordinate.isNegative()) {
                return 0;
            }
            Number delegate = coordinate.getDelegate();
            if (delegate instanceof BigDecimal decimalValue ? decimalValue.compareTo(BigDecimal.valueOf(binCount)) >= 0
                    : delegate != null ? delegate.doubleValue() >= binCount
                            : coordinate.bigDecimalValue().compareTo(BigDecimal.valueOf(binCount)) >= 0) {
                return binCount - 1;
            }
            return coordinate.intValue();
        }
    }
}
