/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.lppl;

import java.util.Arrays;
import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;

/**
 * LPPLS 置信度扫描：将对数周期幂律奇异性模型应用于每个以当前 K 线为结束窗口的数据，并统计符合该模型的窗口数量。
 *
 * <p>
 * 模型为
 *
 * <pre>
 * ln p(t) = A + B (tc - t)^m + C1 (tc - t)^m cos(omega ln(tc - t)) + C2 (tc - t)^m sin(omega ln(tc - t))
 * </pre>
 *
 * 采用 Filimonov-Sornette 方法进行校准：仅搜索 {@code (tc, m, omega)}，在
 * {@code tc in [t2 - 0.2dt, t2 + 0.2dt]}、{@code m in [0, 2]} 和
 * {@code omega in [1, 50]} 上，而 {@code A, B, C1, C2} 则通过普通最小二乘法进行求解。一个确定的 15 x 8
 * x 12 网格作为搜索的起始点，而最佳的 3 个起始点则通过 Nelder-Mead 方法进行细化。
 *
 * <p>
 * 当
 * {@code m in [0.01, 1.2]}、{@code omega in [2, 25]}、{@code tc in [t2 - 0.05dt, t2 + 0.1dt]}
 * 满足时，且其完成至少 2.5 次振荡，并且其阻尼系数 {@code m|B| / (omega|C|)} 至少为 0.8，则满足“适合”条件（Filter
 * 1）。{@code B < 0} 表示正泡沫，{@code B > 0} 表示负泡沫。这些界限是已发布的数值，且并非可配置的。
 *
 * <p>
 * 在索引 {@code t2} 处，扫描只显示了 {@code t2 - maxWindow + 1} 到 {@code t2} 的 K
 * 线，因此没有领先迹象。 每根 K 线在每个窗口中需要一次校准，因此应在每日或 4 小时收盘时进行计算，让更快的策略读取最新值；不要在内日 K
 * 线上运行此功能。 使用 {@link #shortScale(BarSeries)} 或 {@link #longScale(BarSeries)}
 * 作为标准窗口范围，并将一次扫描在 {@link LPPLSConfidenceIndicator} 和
 * {@link LPPLSCriticalTimeProximityIndicator} 之间共享，以便每根 K 线都能得到一次校准。
 *
 * <p>
 * 如果可用的最大窗口前的 K 线，以及包含缺失、非有限或非正值价格的窗口，请返回 {@link LPPLSConfidence#undefined()}。
 *
 * @since 0.30.2
 */
public final class LPPLSConfidenceScanIndicator extends CachedIndicator<LPPLSConfidence> {

    /** 最小的短窗口，以 K 线表示。 */
    public static final int SHORT_MIN_WINDOW = 40;
    /** 最大的短期窗口，以 K 线表示。 */
    public static final int SHORT_MAX_WINDOW = 120;
    /** 以 K 线为单位表示的短周期窗口步长 */
    public static final int SHORT_WINDOW_STEP = 4;
    /** 最小的长周期窗口，以 K 线表示。 */
    public static final int LONG_MIN_WINDOW = 125;
    /** 最大的长尺度窗口，以 K 线表示。 */
    public static final int LONG_MAX_WINDOW = 750;
    /** 以 K 线为单位的长周期窗口步长 */
    public static final int LONG_WINDOW_STEP = 5;

    static final int MINIMUM_WINDOW = 10;
    static final int MAXIMUM_WINDOW = 5_000;
    static final int MAXIMUM_WINDOW_COUNT = 1_000;

    private final Indicator<Num> priceIndicator;
    private final int minWindow;
    private final int maxWindow;
    private final int windowStep;

    /**
     * 对近期价格进行扫描
     *
     * @param series     基础 K 线序列
     * @param minWindow  以 K 线表示的最小窗口
     * @param maxWindow  最大的窗口，以 K 线表示
     * @param windowStep 窗口大小增量，以 K 线表示
     * @since 0.30.2
     */
    public LPPLSConfidenceScanIndicator(BarSeries series, int minWindow, int maxWindow, int windowStep) {
        this(new ClosePriceIndicator(Objects.requireNonNull(series, "series")), minWindow, maxWindow, windowStep);
    }

    /**
     * 在积极的价格来源上进行扫描。
     *
     * @param priceIndicator 正向价格来源
     * @param minWindow      最小窗口，以 K 线显示（至少 10 个）
     * @param maxWindow      最大的窗口，以 K 线形式显示（最多 5,000 个）
     * @param windowStep     窗口大小增量，以 K 线表示
     * @throws IllegalArgumentException 当窗口超出范围或需要扫描超过 1,000 个窗口时
     * @since 0.30.2
     */
    public LPPLSConfidenceScanIndicator(Indicator<Num> priceIndicator, int minWindow, int maxWindow, int windowStep) {
        super(requirePriceIndicator(priceIndicator));
        if (minWindow < MINIMUM_WINDOW || maxWindow < minWindow || maxWindow > MAXIMUM_WINDOW) {
            throw new IllegalArgumentException(
                    "windows must satisfy " + MINIMUM_WINDOW + " <= minWindow <= maxWindow <= " + MAXIMUM_WINDOW);
        }
        if (windowStep < 1) {
            throw new IllegalArgumentException("windowStep must be positive");
        }
        if ((maxWindow - minWindow) / windowStep + 1 > MAXIMUM_WINDOW_COUNT) {
            throw new IllegalArgumentException("a scan may cover at most " + MAXIMUM_WINDOW_COUNT + " windows");
        }
        this.priceIndicator = priceIndicator;
        this.minWindow = minWindow;
        this.maxWindow = maxWindow;
        this.windowStep = windowStep;
    }

    /**
     * @param series 基础 K 线序列
     * @return 短周期扫描：40 至 120 根 K 线窗口，步长 4
     * @since 0.30.2
     */
    public static LPPLSConfidenceScanIndicator shortScale(BarSeries series) {
        return new LPPLSConfidenceScanIndicator(series, SHORT_MIN_WINDOW, SHORT_MAX_WINDOW, SHORT_WINDOW_STEP);
    }

    /**
     * @param series 基础 K 线序列
     * @return 长周期扫描：125 至 750 根 K 线窗口，步长 5
     * @since 0.30.2
     */
    public static LPPLSConfidenceScanIndicator longScale(BarSeries series) {
        return new LPPLSConfidenceScanIndicator(series, LONG_MIN_WINDOW, LONG_MAX_WINDOW, LONG_WINDOW_STEP);
    }

    private static Indicator<Num> requirePriceIndicator(Indicator<Num> priceIndicator) {
        Indicator<Num> source = Objects.requireNonNull(priceIndicator, "priceIndicator");
        if (source.getBarSeries() == null) {
            throw new IllegalArgumentException("priceIndicator must expose a backing BarSeries");
        }
        return source;
    }

    @Override
    protected LPPLSConfidence calculate(int index) {
        int startIndex = index - maxWindow + 1;
        if (startIndex < priceIndicator.getCountOfUnstableBars()) {
            return LPPLSConfidence.undefined();
        }
        double[] logPrices = readLogPrices(startIndex, index);
        if (logPrices == null) {
            return LPPLSConfidence.undefined();
        }
        int windowCount = windowCount();
        int positive = 0;
        int negative = 0;
        double[] positiveOffsets = new double[windowCount];
        double[] negativeOffsets = new double[windowCount];
        for (int ordinal = 0; ordinal < windowCount; ordinal++) {
            // 该残差基于序数，因此较大的步长不会使循环溢出。
            int window = minWindow + ordinal * windowStep;
            double[] windowPrices = Arrays.copyOfRange(logPrices, logPrices.length - window, logPrices.length);
            LPPLSCalibrator.Fit fit = LPPLSCalibrator.fit(windowPrices);
            if (fit == null) {
                continue;
            }
            LPPLSBubble bubble = fit.qualify();
            if (bubble == LPPLSBubble.POSITIVE) {
                positiveOffsets[positive++] = fit.criticalTimeOffset();
            } else if (bubble == LPPLSBubble.NEGATIVE) {
                negativeOffsets[negative++] = fit.criticalTimeOffset();
            }
        }
        return new LPPLSConfidence(windowCount, positive, negative, proximity(positiveOffsets, positive),
                proximity(negativeOffsets, negative));
    }

    /**
     * 从该序列的一个一致快照中读取最大窗口的数据。在读取过程中，如果 K
     * 线被修剪或历史记录被修改，则会重试有限次数；之后，或者当某个源值处于临时状态时，结果会被标记为临时状态，因此不会被缓存。
     *
     * @return 以对数价格为中心，或者当不存在定义的窗口时使用 {@code null}。
     */
    private double[] readLogPrices(int startIndex, int index) {
        BarSeries series = getBarSeries();
        for (int attempt = 0;; attempt++) {
            if (seriesChangeRetriesExhausted(attempt)) {
                return null;
            }
            int removedBarsCount = series.getRemovedBarsCount();
            long barHistoryRevision = series.getBarHistoryRevision();
            if (startIndex < series.getBeginIndex()) {
                return null;
            }
            double[] logPrices;
            try {
                logPrices = centeredLogPrices(startIndex, index);
            } catch (TransientValueException transientRead) {
                markResultTransient();
                return null;
            }
            if (series.getRemovedBarsCount() == removedBarsCount
                    && series.getBarHistoryRevision() == barHistoryRevision) {
                return logPrices;
            }
        }
    }

    /**
     * 读取最大的窗口，以以当前 K 线为中心的对数价格。这种居中方式可以使得最小二乘法在任何价格水平下都能保持良好的条件；它只会在 {@code A}
     * 处发生移动。由于校准是仅基于原生的，因此价格在取对数后会转换为 {@code double}。
     */
    private double[] centeredLogPrices(int startIndex, int index) {
        Num reference = readNonTransient(priceIndicator::getValue, index);
        if (!Num.isFinite(reference) || !reference.isPositive()) {
            return null;
        }
        double[] logPrices = new double[index - startIndex + 1];
        for (int i = startIndex; i <= index; i++) {
            Num value = readNonTransient(priceIndicator::getValue, i);
            if (!Num.isFinite(value) || !value.isPositive()) {
                return null;
            }
            double logRatio = logRatio(value, reference);
            if (!Double.isFinite(logRatio)) {
                return null;
            }
            logPrices[i - startIndex] = logRatio;
        }
        return logPrices;
    }

    /**
     * @return {@code ln(value / reference)}，或 {@code NaN}，当活跃的小数上下文无法表示该比例或其对数时
     */
    private static double logRatio(Num value, Num reference) {
        try {
            Num ratio = value.dividedBy(reference);
            if (Num.isFinite(ratio) && ratio.isPositive()) {
                return ratio.log().doubleValue();
            }
        } catch (ArithmeticException unrepresentableRatio) {
            // 转换为对数的差值。
        }
        try {
            return value.log().minus(reference.log()).doubleValue();
        } catch (ArithmeticException unrepresentableLog) {
            return Double.NaN;
        }
    }

    private static double proximity(double[] offsets, int count) {
        if (count == 0) {
            return Double.NaN;
        }
        double[] sorted = Arrays.copyOf(offsets, count);
        Arrays.sort(sorted);
        double median = (count & 1) == 1 ? sorted[count / 2] : (sorted[count / 2 - 1] + sorted[count / 2]) * 0.5;
        return 1.0 - Math.max(0.0, Math.min(1.0, median));
    }

    /**
     * @return 每根 K 线中扫描的窗口数量
     * @since 0.30.2
     */
    public int windowCount() {
        return (maxWindow - minWindow) / windowStep + 1;
    }

    /**
     * @return 来源：不稳定时期的 K 线，加上最大窗口之前的 K 线，上限为 {@link Integer#MAX_VALUE}
     * @since 0.30.2
     */
    @Override
    public int getCountOfUnstableBars() {
        return (int) Math.min(Integer.MAX_VALUE, (long) priceIndicator.getCountOfUnstableBars() + maxWindow - 1);
    }

    /**
     * @return 源价格指标
     * @since 0.30.2
     */
    public Indicator<Num> getPriceIndicator() {
        return priceIndicator;
    }

    /**
     * @return 以 K 线表示的最小窗口
     * @since 0.30.2
     */
    public int getMinWindow() {
        return minWindow;
    }

    /**
     * @return 最大的窗口，以 K 线表示
     * @since 0.30.2
     */
    public int getMaxWindow() {
        return maxWindow;
    }

    /**
     * @return 窗口大小增量，以 K 线表示
     * @since 0.30.2
     */
    public int getWindowStep() {
        return windowStep;
    }
}
