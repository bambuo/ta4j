/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.ta4j.core.num.NaN.NaN;

import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.analysis.elliott.swing.AdaptiveZigZagConfig;
import org.ta4j.core.analysis.elliott.swing.ProminenceSwingConfig;
import org.ta4j.core.analysis.elliott.swing.SlopeChangeConfig;
import org.ta4j.core.analysis.elliott.swing.SwingDetector;
import org.ta4j.core.analysis.elliott.swing.SwingDetectors;
import org.ta4j.core.analysis.elliott.swing.SwingPivot;
import org.ta4j.core.analysis.elliott.swing.SwingPivotType;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.zigzag.RecentZigZagSwingHighIndicator;
import org.ta4j.core.indicators.zigzag.RecentZigZagSwingLowIndicator;
import org.ta4j.core.indicators.zigzag.ZigZagStateIndicator;
import org.ta4j.core.num.Num;

/**
 * 针对最近的波段高点和波段低点指标，提供工厂视图和配对视图。
 *
 * <p>
 * 这种类型连接了一流的 {@code *Indicator} 实现，并提供了它们配对的高/低视图；它本身并不是一种 {@link Indicator}
 * 实现。
 *
 * <p>
 * {@link #defaultFor(BarSeries)} 是标准的通用选择。它使用柱内高低点、收盘价确认以及 ATR(14)的 ZigZag
 * 反转距离。命名的工厂明确保留了每种方法，因此特定领域的用户可以继续选择分形、显著性、斜率变化、自适应 ZigZag 或共识语义。
 *
 * @since 0.23.1
 */
public final class RecentSwingIndicators {

    private static final int DEFAULT_FRACTAL_WINDOW = 3;
    private static final int DEFAULT_SLOPE_WINDOW = 5;
    private static final int DEFAULT_CONSENSUS_TOLERANCE = 2;
    private static final int DEFAULT_CONSENSUS_VOTES = 2;

    private RecentSwingIndicators() {
    }

    /**
     * 构建标准的通用近期波段对。
     *
     * @param series 源 K 线序列
     * @return ATR 缩放的 ZigZag 高/低对
     * @since 0.23.1
     */
    public static Pair defaultFor(final BarSeries series) {
        return zigZag(series);
    }

    /**
     * 构建默认的七条柱状 fractal 结构：前三根 K 线、一个枢轴点 K 线，以及后三根 K 线。
     *
     * @param series 源 K 线序列
     * @return 分形高低点组合
     * @since 0.23.1
     */
    public static Pair fractal(final BarSeries series) {
        return fractal(series, DEFAULT_FRACTAL_WINDOW, DEFAULT_FRACTAL_WINDOW, 0);
    }

    /**
     * 构建配置好的分形组合。
     *
     * @param series           源 K 线序列
     * @param precedingBars    在转折点之前需要显示 K 线
     * @param followingBars    在转折点之后所需的 K 线数量
     * @param allowedEqualBars 高原区的最大额外 K 线
     * @return 分形高低点组合
     * @since 0.23.1
     */
    public static Pair fractal(final BarSeries series, final int precedingBars, final int followingBars,
            final int allowedEqualBars) {
        Objects.requireNonNull(series, "series");
        return new Pair(Method.FRACTAL,
                new RecentFractalSwingHighIndicator(new HighPriceIndicator(series), precedingBars, followingBars,
                        allowedEqualBars),
                new RecentFractalSwingLowIndicator(new LowPriceIndicator(series), precedingBars, followingBars,
                        allowedEqualBars));
    }

    /**
     * 构建一个具有 OHLC 感知的 ATR(14) ZigZag 组合，并采用共享状态。
     *
     * @param series 源 K 线序列
     * @return ZigZag 高低双线
     * @since 0.23.1
     */
    public static Pair zigZag(final BarSeries series) {
        final ZigZagStateIndicator state = new ZigZagStateIndicator(Objects.requireNonNull(series, "series"));
        return new Pair(Method.ZIGZAG, new RecentZigZagSwingHighIndicator(state),
                new RecentZigZagSwingLowIndicator(state));
    }

    /**
     * 构建一种自适应 ATR ZigZag 组合，其中 {@link AdaptiveZigZagConfig#defaults()} 为辅助指标。
     *
     * @param series 源 K 线序列
     * @return 自适应 ZigZag 高/低组合
     * @since 0.23.1
     */
    public static Pair adaptiveZigZag(final BarSeries series) {
        return adaptiveZigZag(series, AdaptiveZigZagConfig.defaults());
    }

    /**
     * 构建自适应 ATR ZigZag 组合。
     *
     * @param series 源 K 线序列
     * @param config 自适应 ZigZag 配置
     * @return 自适应 ZigZag 高/低组合
     * @since 0.23.1
     */
    public static Pair adaptiveZigZag(final BarSeries series, final AdaptiveZigZagConfig config) {
        return fromDetector(series, SwingDetectors.adaptiveZigZag(Objects.requireNonNull(config, "config")),
                Method.ADAPTIVE_ZIGZAG);
    }

    /**
     * 构建具有平衡默认值的斜率变化对。
     *
     * @param series 源 K 线序列
     * @return 斜率变化高/低组合
     * @since 0.23.1
     */
    public static Pair slopeChange(final BarSeries series) {
        return slopeChange(series, SlopeChangeConfig.defaults(DEFAULT_SLOPE_WINDOW));
    }

    /**
     * 构建了一个配置好的斜率变化对
     *
     * @param series 源 K 线序列
     * @param config 斜率变化配置
     * @return 斜率变化高/低组合
     * @since 0.23.1
     */
    public static Pair slopeChange(final BarSeries series, final SlopeChangeConfig config) {
        return fromDetector(series, SwingDetectors.slopeChange(Objects.requireNonNull(config, "config")),
                Method.SLOPE_CHANGE);
    }

    /**
     * 构建具有平衡默认设置的价格优势对。
     *
     * @param series 源 K 线序列
     * @return 高/低值对的出现频率
     * @since 0.23.1
     */
    public static Pair prominence(final BarSeries series) {
        return prominence(series, ProminenceSwingConfig.defaults());
    }

    /**
     * 构建配置好的价格-突出度对。
     *
     * @param series 源 K 线序列
     * @param config 突出度配置
     * @return 高/低值对的出现频率
     * @since 0.23.1
     */
    public static Pair prominence(final BarSeries series, final ProminenceSwingConfig config) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(config, "config");
        return new Pair(Method.PROMINENCE, new RecentProminenceSwingHighIndicator(series, config),
                new RecentProminenceSwingLowIndicator(series, config));
    }

    /**
     * 构建标准的二对三共识：七根 K 线分形（前三根 K 线、枢轴点 K 线、后三根 K 线），自适应 ZigZag，以及五根 K
     * 线斜率变化，这些特征都集中在两根 K 线内。
     *
     * @param series 源 K 线序列
     * @return 共识高低点对
     * @since 0.23.1
     */
    public static Pair consensus(final BarSeries series) {
        return fromDetector(series,
                SwingDetectors.consensus(DEFAULT_CONSENSUS_TOLERANCE, DEFAULT_CONSENSUS_VOTES,
                        SwingDetectors.fractal(DEFAULT_FRACTAL_WINDOW),
                        SwingDetectors.adaptiveZigZag(AdaptiveZigZagConfig.defaults()),
                        SwingDetectors.slopeChange(DEFAULT_SLOPE_WINDOW)),
                Method.CONSENSUS);
    }

    /**
     * 将任何波段检测器，包括复合/共识检测器，转换为成对的近期高值/低值指标。
     *
     * @param series   源 K 线序列
     * @param detector 波段检测器
     * @return 检测器支持的高低位组合
     * @since 0.23.1
     */
    public static Pair fromDetector(final BarSeries series, final SwingDetector detector) {
        return fromDetector(series, detector, Method.CUSTOM);
    }

    private static Pair fromDetector(final BarSeries series, final SwingDetector detector, final Method method) {
        Objects.requireNonNull(series, "series");
        return fromDetector(new HighPriceIndicator(series), new LowPriceIndicator(series), detector, method);
    }

    /**
     * 使用自定义的高价/低价来源来适配 Swing 检测器。
     * <p>
     * 基于检测器的指标会返回检测器提供的 {@link SwingPivot#price()} 值，用于反映通过当前序列结束时间检测到的 pivots 情况。
     * 自定义价格来源定义了共享的 K 线序列，并作为那些未知的 K 线数据的默认取值。 在评估之前，Revisionless
     * 价格会读取清晰注册的后备缓存，因此即使没有最近的波段查询，保留在位的编辑内容仍然可见。
     *
     * @param highPrice 波段高点作为价格来源
     * @param lowPrice  波段低点的价格来源
     * @param detector  波段检测器
     * @return 检测器支持的高低位组合
     * @since 0.23.1
     */
    public static Pair fromDetector(final Indicator<Num> highPrice, final Indicator<Num> lowPrice,
            final SwingDetector detector) {
        return fromDetector(highPrice, lowPrice, detector, Method.CUSTOM);
    }

    private static Pair fromDetector(final Indicator<Num> highPrice, final Indicator<Num> lowPrice,
            final SwingDetector detector, final Method method) {
        IndicatorUtils.requireSameSeries(Objects.requireNonNull(highPrice, "highPrice"),
                Objects.requireNonNull(lowPrice, "lowPrice"));
        final DetectorPivotIndicator pivots = new DetectorPivotIndicator(highPrice.getBarSeries(),
                Objects.requireNonNull(detector, "detector"));
        final DetectorSwingPriceIndicator highPivotPrices = new DetectorSwingPriceIndicator(highPrice, pivots,
                SwingPivotType.HIGH);
        final DetectorSwingPriceIndicator lowPivotPrices = new DetectorSwingPriceIndicator(lowPrice, pivots,
                SwingPivotType.LOW);
        return new Pair(method, new DetectorRecentSwingIndicator(highPivotPrices, pivots, SwingPivotType.HIGH),
                new DetectorRecentSwingIndicator(lowPivotPrices, pivots, SwingPivotType.LOW));
    }

    /**
     * 配对工厂所使用的摆动方法。
     *
     * @since 0.23.1
     */
    public enum Method {
        FRACTAL, ZIGZAG, ADAPTIVE_ZIGZAG, SLOPE_CHANGE, PROMINENCE, CONSENSUS, CUSTOM
    }

    /**
     * 针对状态感知的波段拐点的确认状态。
     *
     * @since 0.23.1
     */
    public enum Confirmation {
        CONFIRMED, PROVISIONAL
    }

    /**
     * 一个已确认或正在发展的波段拐点
     *
     * @param pivotIndex        包含极值的 K 线
     * @param confirmationIndex 确认了转折点 olan bar，{@code -1}
     *                          虽然只是临时性的，或者作为评估指标的合成替代方案，在调整无法揭示因果确认时的时间点时使用
     * @param price             极端价格
     * @param type              高或低
     * @param confirmation      确认状态
     * @since 0.23.1
     */
    public record SwingPoint(int pivotIndex, int confirmationIndex, Num price, SwingPivotType type,
            Confirmation confirmation) {

        public SwingPoint {
            if (pivotIndex < 0) {
                throw new IllegalArgumentException("pivotIndex must be non-negative");
            }
            Objects.requireNonNull(price, "price");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(confirmation, "confirmation");
            if (confirmation == Confirmation.CONFIRMED && confirmationIndex < pivotIndex) {
                throw new IllegalArgumentException("confirmed points require confirmationIndex >= pivotIndex");
            }
            if (confirmation == Confirmation.PROVISIONAL && confirmationIndex != -1) {
                throw new IllegalArgumentException("provisional points require confirmationIndex == -1");
            }
        }
    }

    /**
     * 成对的最新波段高点和波段低点指标，同时具有对当前发展中的终端极端情况的独立状态感知视图。
     *
     * <p>
     * 基础指标仍然被确认有效，且不会重新绘制。 {@link #formingPoint(int)} 在最新的确认转折点之后扫描了该交易段，并标记其最极端的点为
     * {@link Confirmation#PROVISIONAL}。
     *
     * @since 0.23.1
     */
    public static final class Pair {

        private final RecentSwingIndicator highs;
        private final RecentSwingIndicator lows;
        private final BarSeries series;
        private final Method method;

        /**
         * 从确认的波段指标中创建一对视图。
         *
         * @param highs 确认的振幅高值指标
         * @param lows  已确认的振荡低点指标
         * @since 0.23.1
         */
        public Pair(final RecentSwingIndicator highs, final RecentSwingIndicator lows) {
            this(Method.CUSTOM, highs, lows);
        }

        private Pair(final Method method, final RecentSwingIndicator highs, final RecentSwingIndicator lows) {
            this.method = Objects.requireNonNull(method, "method");
            this.highs = Objects.requireNonNull(highs, "highs");
            this.lows = Objects.requireNonNull(lows, "lows");
            this.series = highs.getBarSeries();
            if (!IndicatorUtils.isSameSeries(series, lows.getBarSeries())) {
                throw new IllegalArgumentException("highs and lows must share the same bar series instance");
            }
        }

        /**
         * @return 波段方法或 {@link Method#CUSTOM}
         * @since 0.23.1
         */
        public Method method() {
            return method;
        }

        /**
         * @return 确认的振幅高值指标
         * @since 0.23.1
         */
        public RecentSwingIndicator highs() {
            return highs;
        }

        /**
         * @return 已确认的振荡低点指标
         * @since 0.23.1
         */
        public RecentSwingIndicator lows() {
            return lows;
        }

        /**
         * 在活跃期上升时，返回最新的最高价，优先选择正在形成的终端最高价。
         *
         * @param index 评估指标
         * @return 最新确认的或临时性的高点
         * @since 0.23.1
         */
        public Optional<SwingPoint> latestHigh(final int index) {
            final Optional<SwingPoint> forming = formingPoint(index);
            return forming.filter(point -> point.type() == SwingPivotType.HIGH)
                    .or(() -> confirmedPoint(highs, SwingPivotType.HIGH, index));
        }

        /**
         * 返回最新的低点，当当前趋势处于下跌时，会优先选择正在形成的终端低点。
         *
         * @param index 评估指标
         * @return 最新确认的或临时性的低点
         * @since 0.23.1
         */
        public Optional<SwingPoint> latestLow(final int index) {
            final Optional<SwingPoint> forming = formingPoint(index);
            return forming.filter(point -> point.type() == SwingPivotType.LOW)
                    .or(() -> confirmedPoint(lows, SwingPivotType.LOW, index));
        }

        /**
         * 返回最近一次确认枢轴点之后，当前波段中未确认的极端值。
         *
         * @param index 评估指标
         * @return 在方向确定之前，临时终端处于极端状态，或者处于空白状态
         * @since 0.23.1
         */
        public Optional<SwingPoint> formingPoint(final int index) {
            if (series == null || series.isEmpty() || index < series.getBeginIndex() || index > series.getEndIndex()) {
                return Optional.empty();
            }
            final Optional<SwingPoint> confirmedHigh = confirmedPoint(highs, SwingPivotType.HIGH, index);
            final Optional<SwingPoint> confirmedLow = confirmedPoint(lows, SwingPivotType.LOW, index);
            final SwingPoint lastConfirmed = laterPoint(confirmedHigh.orElse(null), confirmedLow.orElse(null));
            if (lastConfirmed == null || lastConfirmed.pivotIndex() >= index) {
                return Optional.empty();
            }

            final SwingPivotType formingType = lastConfirmed.type() == SwingPivotType.HIGH ? SwingPivotType.LOW
                    : SwingPivotType.HIGH;
            final Indicator<Num> priceIndicator = formingType == SwingPivotType.HIGH ? highs.getPriceIndicator()
                    : lows.getPriceIndicator();
            int extremeIndex = -1;
            Num extremePrice = null;
            for (int current = lastConfirmed.pivotIndex() + 1; current <= index; current++) {
                final Num price = priceIndicator.getValue(current);
                if (!Num.isFinite(price)) {
                    continue;
                }
                if (extremePrice == null || formingType == SwingPivotType.HIGH && price.isGreaterThan(extremePrice)
                        || formingType == SwingPivotType.LOW && price.isLessThan(extremePrice)) {
                    extremeIndex = current;
                    extremePrice = price;
                }
            }
            if (extremeIndex < 0
                    || formingType == SwingPivotType.HIGH && !extremePrice.isGreaterThan(lastConfirmed.price())
                    || formingType == SwingPivotType.LOW && !extremePrice.isLessThan(lastConfirmed.price())) {
                return Optional.empty();
            }
            return Optional.of(new SwingPoint(extremeIndex, -1, extremePrice, formingType, Confirmation.PROVISIONAL));
        }

        private Optional<SwingPoint> confirmedPoint(final RecentSwingIndicator indicator, final SwingPivotType type,
                final int index) {
            final int pivotIndex = indicator.getLatestSwingIndex(index);
            if (pivotIndex < series.getBeginIndex()) {
                return Optional.empty();
            }
            final Num price = indicator.getPriceIndicator().getValue(pivotIndex);
            if (!Num.isFinite(price)) {
                return Optional.empty();
            }
            final int reportedConfirmation = indicator.getLatestSwingConfirmationIndex(index);
            final int confirmationIndex = reportedConfirmation >= pivotIndex ? reportedConfirmation : index;
            return Optional.of(new SwingPoint(pivotIndex, confirmationIndex, price, type, Confirmation.CONFIRMED));
        }

        private SwingPoint laterPoint(final SwingPoint high, final SwingPoint low) {
            if (high == null) {
                return low;
            }
            if (low == null) {
                return high;
            }
            if (high.pivotIndex() != low.pivotIndex()) {
                return high.pivotIndex() > low.pivotIndex() ? high : low;
            }
            if (high.confirmationIndex() != low.confirmationIndex()) {
                return high.confirmationIndex() > low.confirmationIndex() ? high : low;
            }
            return null;
        }
    }

    private static final class DetectorRecentSwingIndicator extends AbstractRecentSwingIndicator {

        private final Indicator<List<SwingPivot>> pivots;
        private final SwingPivotType type;

        private DetectorRecentSwingIndicator(final Indicator<Num> priceIndicator,
                final Indicator<List<SwingPivot>> pivots, final SwingPivotType type) {
            super(priceIndicator, 0, pivots);
            this.pivots = pivots;
            this.type = type;
        }

        @Override
        protected int detectLatestSwingIndex(final int index) {
            final List<SwingPivot> detected = pivots.getValue(index);
            for (int pivotIndex = detected.size() - 1; pivotIndex >= 0; pivotIndex--) {
                final SwingPivot pivot = detected.get(pivotIndex);
                if (pivot.type() == type) {
                    return pivot.index();
                }
            }
            return -1;
        }
    }

    private static final class DetectorSwingPriceIndicator extends CachedIndicator<Num> {

        private final Indicator<Num> fallbackPrice;
        private final Indicator<List<SwingPivot>> pivots;
        private final SwingPivotType type;
        private long observedRevision;
        private int observedEndIndex;
        private Bar observedLastBar;

        private DetectorSwingPriceIndicator(final Indicator<Num> fallbackPrice,
                final Indicator<List<SwingPivot>> pivots, final SwingPivotType type) {
            super(fallbackPrice);
            this.fallbackPrice = fallbackPrice;
            this.pivots = pivots;
            this.type = type;
            final BarSeries series = getBarSeries();
            this.observedRevision = series.getBarHistoryRevision();
            this.observedEndIndex = series.getEndIndex();
            this.observedLastBar = observedRevision < 0L && !series.isEmpty() ? series.getLastBar() : null;
        }

        @Override
        public Num getValue(final int index) {
            if (getBarSeries().getBarHistoryRevision() < 0L) {
                // 暴露的非枢轴读数可以绕过最近的趋势跟踪器。
                // 刷新缓存的备用来源，同时验证检测器。
                invalidateCacheIncludingDependencies();
                return calculate(index);
            }
            resetIfHistoryChanged();
            return super.getValue(index);
        }

        @Override
        protected Num calculate(final int index) {
            final BarSeries series = getBarSeries();
            if (!series.isEmpty() && index >= series.getBeginIndex() && index <= series.getEndIndex()) {
                final List<SwingPivot> detected;
                try {
                    detected = readNonTransient(pivots::getValue, series.getEndIndex());
                } catch (TransientValueException unavailable) {
                    // 没有 pivots 的情况下，这可能是一个波段价格，也可能不是。
                    markResultTransient();
                    return NaN;
                }
                for (int pivotIndex = detected.size() - 1; pivotIndex >= 0; pivotIndex--) {
                    final SwingPivot pivot = detected.get(pivotIndex);
                    if (pivot.type() == type && pivot.index() == index) {
                        return pivot.price();
                    }
                }
            }
            return fallbackPrice.getValue(index);
        }

        @Override
        public int getCountOfUnstableBars() {
            return fallbackPrice.getCountOfUnstableBars();
        }

        private synchronized void resetIfHistoryChanged() {
            final BarSeries series = getBarSeries();
            final long currentRevision = series.getBarHistoryRevision();
            final int currentEndIndex = series.getEndIndex();
            final Bar currentLastBar = currentRevision < 0L && !series.isEmpty() ? series.getLastBar() : null;
            final boolean trackedRevisionChanged = currentRevision >= 0L && observedRevision >= 0L
                    && currentRevision != observedRevision;
            final boolean fallbackHistoryChanged = currentRevision < 0L && (currentEndIndex < observedEndIndex
                    || currentEndIndex == observedEndIndex && currentLastBar != observedLastBar);
            if (trackedRevisionChanged || fallbackHistoryChanged) {
                invalidateCache();
            }
            observedRevision = currentRevision;
            observedEndIndex = currentEndIndex;
            observedLastBar = currentLastBar;
        }
    }

    /**
     * 检测器针对某个查询的索引进行枢轴移动
     * <p>
     * 每个结果都列出了每个枢轴点及其索引，因此将每个索引分别缓存一次（如 {@link CachedIndicator}
     * 所示）会在最近趋势追踪器扫描到大量数据时占用二次方级别的内存。只保留两个结果：最近扫描的索引，该索引由追踪器依次查询；以及序列的结束点，这是每次查看波段价格时都会请求的信息。
     */
    private static final class DetectorPivotIndicator extends CachedIndicator<List<SwingPivot>> {

        private final SwingDetector detector;
        private long observedRevision;
        private int observedEndIndex;
        private Bar observedLastBar;
        private PivotMemo scanMemo;
        private PivotMemo endMemo;

        private DetectorPivotIndicator(final BarSeries series, final SwingDetector detector) {
            super(series);
            this.detector = detector;
            this.observedRevision = series.getBarHistoryRevision();
            this.observedEndIndex = series.getEndIndex();
            this.observedLastBar = observedRevision < 0L && !series.isEmpty() ? series.getLastBar() : null;
        }

        @Override
        public synchronized List<SwingPivot> getValue(final int index) {
            if (getBarSeries().getBarHistoryRevision() < 0L) {
                return calculate(index);
            }
            invalidateIfHistoryChanged();
            final BarSeries series = getBarSeries();
            final int clampedIndex = series.isEmpty() ? index
                    : Math.max(series.getBeginIndex(), Math.min(index, series.getEndIndex()));
            final boolean atEnd = !series.isEmpty() && clampedIndex == series.getEndIndex();
            final PivotMemo current = atEnd ? endMemo : scanMemo;
            final List<SwingPivot> result;
            if (current != null && current.matches(series, clampedIndex)) {
                result = current.pivots();
            } else {
                // 在备忘录中标记检测前观察到的历史信息，并且只有在该历史信息仍然有效时才会发布，这样就不会出现同时更新导致旧版本的信息被错误地标记为新版本的情况。
                final PivotMemo computed = new PivotMemo(clampedIndex, series.getBarHistoryRevision(),
                        series.getBeginIndex(), series.getEndIndex(), TerminalBar.capture(series), null);
                final TransientScope scope = enterTransientScope();
                final boolean outerTainted = scope.tainted;
                scope.tainted = false;
                final boolean tainted;
                try {
                    result = calculate(clampedIndex);
                } finally {
                    tainted = scope.tainted;
                    scope.tainted = outerTainted || tainted;
                    exitTransientScope(scope);
                }
                if (!tainted && computed.matches(series, clampedIndex)) {
                    final PivotMemo published = computed.withPivots(result);
                    if (atEnd) {
                        endMemo = published;
                    } else {
                        scanMemo = published;
                    }
                }
            }
            observedRevision = series.getBarHistoryRevision();
            observedEndIndex = series.getEndIndex();
            observedLastBar = observedRevision < 0L && !series.isEmpty() ? series.getLastBar() : null;
            return result;
        }

        @Override
        protected List<SwingPivot> calculate(final int index) {
            final BarSeries series = getBarSeries();
            if (series.isEmpty()) {
                return List.of();
            }
            final int clampedIndex = Math.max(series.getBeginIndex(), Math.min(index, series.getEndIndex()));
            try {
                return List.copyOf(detector.detectPivots(series, clampedIndex));
            } catch (ConcurrentModificationException exhausted) {
                // 检测器放弃了对不断变化的历史的依赖；稍后的读取可能会成功。
                markResultTransient();
                return List.of();
            }
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        @Override
        protected synchronized void invalidateCache() {
            scanMemo = null;
            endMemo = null;
            super.invalidateCache();
        }

        private void invalidateIfHistoryChanged() {
            final BarSeries series = getBarSeries();
            final long currentRevision = series.getBarHistoryRevision();
            final int currentEndIndex = series.getEndIndex();
            final Bar currentLastBar = currentRevision < 0L && !series.isEmpty() ? series.getLastBar() : null;
            final boolean trackedRevisionChanged = currentRevision >= 0L && observedRevision >= 0L
                    && currentRevision != observedRevision;
            final boolean fallbackHistoryChanged = currentRevision < 0L && (currentEndIndex < observedEndIndex
                    || currentEndIndex == observedEndIndex && currentLastBar != observedLastBar);
            if (trackedRevisionChanged || fallbackHistoryChanged) {
                invalidateCache();
            } else {
                observedRevision = currentRevision;
                observedEndIndex = currentEndIndex;
                observedLastBar = currentLastBar;
            }
        }
    }

    /**
     * 检测器结果加上其计算所依据的历史数据。终端栏的数值也是该历史数据的一部分，因为无法发布自身突变的栏位可以发生变化，而无需移动序列的修订点。
     */
    private record PivotMemo(int index, long revision, int beginIndex, int endIndex, TerminalBar terminalBar,
            List<SwingPivot> pivots) {

        private PivotMemo withPivots(final List<SwingPivot> detected) {
            return new PivotMemo(index, revision, beginIndex, endIndex, terminalBar, detected);
        }

        private boolean matches(final BarSeries series, final int queriedIndex) {
            return index == queriedIndex && revision == series.getBarHistoryRevision()
                    && beginIndex == series.getBeginIndex() && endIndex == series.getEndIndex()
                    && Objects.equals(terminalBar, TerminalBar.capture(series));
        }
    }

    private record TerminalBar(Bar bar, Num open, Num high, Num low, Num close, Num volume, Num amount, long trades) {

        private static TerminalBar capture(final BarSeries series) {
            if (series.isEmpty()) {
                return null;
            }
            final Bar bar = series.getLastBar();
            return new TerminalBar(bar, bar.getOpenPrice(), bar.getHighPrice(), bar.getLowPrice(), bar.getClosePrice(),
                    bar.getVolume(), bar.getAmount(), bar.getTrades());
        }
    }
}
