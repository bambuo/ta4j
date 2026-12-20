/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.RecentFractalSwingHighIndicator;
import org.ta4j.core.indicators.RecentFractalSwingLowIndicator;
import org.ta4j.core.indicators.RecentSwingIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.zigzag.RecentZigZagSwingHighIndicator;
import org.ta4j.core.indicators.zigzag.RecentZigZagSwingLowIndicator;
import org.ta4j.core.indicators.zigzag.ZigZagStateIndicator;
import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.Num;

/**
 * 根据确认的交易高点和低点，识别艾略特波浪理论中的交替转折点。
 *
 * <p>
 * 该指标由两个 {@link RecentSwingIndicator}
 * 实例组成：一个用于报告波段高点，另一个用于报告波段低点。它们各自的确认波段拐点索引被合并成一个交替的枢轴点序列，而同一类型的连续枢轴点则通过保留最极端的枢轴点（即更高的最高点与更低的最低点）来压缩。
 *
 * <p>
 * 每个结果都是完整且不可更改的历史快照。未改变的波动及其背后的存储会在不同的快照之间共享；后续读取的 K 线永远不会改变之前的结果。
 *
 * <p>
 * 对于传统的基于窗口的波动，使用分形构造方法（由 {@link RecentFractalSwingHighIndicator} 和
 * {@link RecentFractalSwingLowIndicator} 支持）。对于 ZigZag 风格的波动，在高低波动指标之间共享一个
 * {@link ZigZagStateIndicator}，或者使用 {@link #zigZag(BarSeries, ElliottDegree)}
 * 辅助工具来避免不一致的波动状态。
 *
 * <p>
 * 通过展望条来确认波段点，因此结果会延迟到所选的展望窗口时间。在使用实时或延迟敏感的工作流时，需要注意这种固有的确认延迟。
 *
 * <p>
 * 将这一指标作为艾略特波浪分析的规范波段源。 该规则支持
 * {@link ElliottWaveFacade}、{@link ElliottPhaseIndicator} 和
 * {@link ElliottScenarioIndicator}。
 *
 * @since 0.22.0
 */
public class ElliottSwingIndicator extends CachedIndicator<List<ElliottSwing>> {

    private final RecentSwingIndicator swingHighIndicator;
    private final RecentSwingIndicator swingLowIndicator;
    private final ElliottDegree degree;
    private transient SwingHistory previousSwings = SwingHistory.EMPTY;

    /**
     * 构建一个新的指标，其回溯期和预测期长度相同，使用 {@link HighPriceIndicator}/{@link LowPriceIndicator}
     * 作为参数。
     *
     * @param series 源 K 线序列
     * @param window 在枢轴点前后要检查的 K 线数量
     * @param degree 波段级别元数据
     * @since 0.22.0
     */
    public ElliottSwingIndicator(final BarSeries series, final int window, final ElliottDegree degree) {
        this(validateInputs(fractalHigh(series, window, window, window), fractalLow(series, window, window, window),
                degree));
    }

    /**
     * 使用 {@link HighPriceIndicator}/{@link LowPriceIndicator} 的专用回顾/前进长度构建新的指标。
     *
     * @param series            源 K 线序列
     * @param lookbackLength    在候选点之前检查了 K 线
     * @param lookforwardLength 在候选枢轴点之后检查的 K 线
     * @param degree            波段级别元数据
     * @since 0.22.0
     */
    public ElliottSwingIndicator(final BarSeries series, final int lookbackLength, final int lookforwardLength,
            final ElliottDegree degree) {
        this(validateInputs(
                fractalHigh(series, lookbackLength, lookforwardLength, Math.min(lookbackLength, lookforwardLength)),
                fractalLow(series, lookbackLength, lookforwardLength, Math.min(lookbackLength, lookforwardLength)),
                degree));
    }

    /**
     * 使用 {@link HighPriceIndicator}/{@link LowPriceIndicator} 的专用回顾/前进长度构建新的指标。
     *
     * @param series            源 K 线序列
     * @param lookbackLength    在候选点之前检查了 K 线
     * @param lookforwardLength 在候选枢轴点之后检查的 K 线
     * @param allowedEqualBars  在平坦的顶端/底部高原中，具有最大数量的等价值 K 线
     * @param degree            波段级别元数据
     * @since 0.22.0
     */
    public ElliottSwingIndicator(final BarSeries series, final int lookbackLength, final int lookforwardLength,
            final int allowedEqualBars, final ElliottDegree degree) {
        this(validateInputs(fractalHigh(series, lookbackLength, lookforwardLength, allowedEqualBars),
                fractalLow(series, lookbackLength, lookforwardLength, allowedEqualBars), degree));
    }

    /**
     * 使用提供的数值来源，构建一个具有相同回溯期/预测期长度的新指标。
     *
     * @param indicator 提供用于分析的指标的数值。
     * @param window    在枢轴点前后要检查的 K 线数量
     * @param degree    波段级别元数据
     * @since 0.22.0
     */
    public ElliottSwingIndicator(final Indicator<Num> indicator, final int window, final ElliottDegree degree) {
        this(validateInputs(fractalHigh(indicator, window, window, window),
                fractalLow(indicator, window, window, window), degree));
    }

    /**
     * 使用特定的回顾/前进长度以及自定义值源来构建新的指标。
     *
     * @param indicator         提供用于分析的指标的数值。
     * @param lookbackLength    在候选点之前检查了 K 线
     * @param lookforwardLength 在候选枢轴点之后检查的 K 线
     * @param degree            波段级别元数据
     * @since 0.22.0
     */
    public ElliottSwingIndicator(final Indicator<Num> indicator, final int lookbackLength, final int lookforwardLength,
            final ElliottDegree degree) {
        this(validateInputs(
                fractalHigh(indicator, lookbackLength, lookforwardLength, Math.min(lookbackLength, lookforwardLength)),
                fractalLow(indicator, lookbackLength, lookforwardLength, Math.min(lookbackLength, lookforwardLength)),
                degree));
    }

    /**
     * 使用特定的回顾/前进长度以及自定义值源来构建新的指标。
     *
     * @param indicator         提供用于分析的指标的数值。
     * @param lookbackLength    在候选点之前检查了 K 线
     * @param lookforwardLength 在候选枢轴点之后检查的 K 线
     * @param allowedEqualBars  在平坦的顶端/底部高原中，具有最大数量的等价值 K 线
     * @param degree            波段级别元数据
     * @since 0.22.0
     */
    public ElliottSwingIndicator(final Indicator<Num> indicator, final int lookbackLength, final int lookforwardLength,
            final int allowedEqualBars, final ElliottDegree degree) {
        this(validateInputs(fractalHigh(indicator, lookbackLength, lookforwardLength, allowedEqualBars),
                fractalLow(indicator, lookbackLength, lookforwardLength, allowedEqualBars), degree));
    }

    /**
     * 根据提供的波动高/低检测器构建一个新的指标。
     *
     * @param swingHighIndicator 已确认的波段高点检测器
     * @param swingLowIndicator  确认的振荡低点检测器
     * @param degree             波段级别元数据
     * @since 0.22.0
     */
    public ElliottSwingIndicator(final RecentSwingIndicator swingHighIndicator,
            final RecentSwingIndicator swingLowIndicator, final ElliottDegree degree) {
        this(validateInputs(swingHighIndicator, swingLowIndicator, degree));
    }

    private ElliottSwingIndicator(final ValidatedSwingInputs inputs) {
        super(inputs.series(), inputs.swingHighIndicator(), inputs.swingLowIndicator());
        this.swingHighIndicator = inputs.swingHighIndicator();
        this.swingLowIndicator = inputs.swingLowIndicator();
        this.degree = inputs.degree();
    }

    private static BarSeries requireSeries(final RecentSwingIndicator swingHighIndicator,
            final RecentSwingIndicator swingLowIndicator) {
        final BarSeries highSeries = swingHighIndicator.getBarSeries();
        final BarSeries lowSeries = swingLowIndicator.getBarSeries();
        if (!IndicatorUtils.isSameSeries(highSeries, lowSeries)) {
            throw new IllegalArgumentException("Swing indicators must share the same bar series instance");
        }
        return highSeries;
    }

    /**
     * 使用共享状态指标，为 ZigZag 驱动的艾略特波浪提供便捷工厂。
     *
     * @param stateIndicator ZigZag 状态指标，提供波动指数
     * @param price          用于检索波动值的价格指标（通常应与 {@code stateIndicator} 中使用的价格指标相匹配）
     * @param degree         波段级别元数据
     * @return 由 ZigZag 支撑的 Elliott 波段指标
     * @since 0.22.0
     */
    public static ElliottSwingIndicator zigZag(final ZigZagStateIndicator stateIndicator, final Indicator<Num> price,
            final ElliottDegree degree) {
        Objects.requireNonNull(stateIndicator, "stateIndicator");
        Objects.requireNonNull(price, "price");
        return new ElliottSwingIndicator(new RecentZigZagSwingHighIndicator(stateIndicator, price),
                new RecentZigZagSwingLowIndicator(stateIndicator, price), degree);
    }

    /**
     * 构建具有 OHLC 意识的 ZigZag 走势，源自状态自身的高点/低点。
     *
     * @param stateIndicator 共享的 ZigZag 状态与价格来源
     * @param degree         波段级别元数据
     * @return OHLC 感知的艾略特波段指标
     * @since 0.22.9
     */
    public static ElliottSwingIndicator zigZag(final ZigZagStateIndicator stateIndicator, final ElliottDegree degree) {
        Objects.requireNonNull(stateIndicator, "stateIndicator");
        return new ElliottSwingIndicator(new RecentZigZagSwingHighIndicator(stateIndicator),
                new RecentZigZagSwingLowIndicator(stateIndicator), degree);
    }

    /**
     * 构建以 ZigZag 为驱动力的艾略特波浪形态，并配备专门的高价/低价数据源。
     *
     * @param stateIndicator 共享的 ZigZag 状态
     * @param highPrice      用于计算波段高点的来源
     * @param lowPrice       用于确定支撑位的来源
     * @param degree         波段级别元数据
     * @return OHLC 感知的艾略特波段指标
     * @since 0.22.9
     */
    public static ElliottSwingIndicator zigZag(final ZigZagStateIndicator stateIndicator,
            final Indicator<Num> highPrice, final Indicator<Num> lowPrice, final ElliottDegree degree) {
        Objects.requireNonNull(stateIndicator, "stateIndicator");
        Objects.requireNonNull(highPrice, "highPrice");
        Objects.requireNonNull(lowPrice, "lowPrice");
        return new ElliottSwingIndicator(new RecentZigZagSwingHighIndicator(stateIndicator, highPrice),
                new RecentZigZagSwingLowIndicator(stateIndicator, lowPrice), degree);
    }

    /**
     * 该平台利用收盘价和 ATR(14)反转阈值，进行 ZigZag 驱动的艾略特波浪分析。
     *
     * @param series 源 K 线序列
     * @param degree 波段级别元数据
     * @return 由 ZigZag 支撑的 Elliott 波段指标
     * @since 0.22.0
     */
    public static ElliottSwingIndicator zigZag(final BarSeries series, final ElliottDegree degree) {
        Objects.requireNonNull(series, "series");
        final Indicator<Num> highPrice = new HighPriceIndicator(series);
        final Indicator<Num> lowPrice = new LowPriceIndicator(series);
        final Indicator<Num> reversal = new ATRIndicator(series, 14);
        return zigZag(new ZigZagStateIndicator(highPrice, lowPrice, reversal), highPrice, lowPrice, degree);
    }

    @Override
    public int getCountOfUnstableBars() {
        return Math.max(swingHighIndicator.getCountOfUnstableBars(), swingLowIndicator.getCountOfUnstableBars());
    }

    /**
     * 每个值都是直到其索引的完整枢轴列表，而当波段追踪器在窗口起点前移后保留历史数据时，该列表会发生变化。
     *
     * @return {@code true}
     */
    @Override
    protected boolean requiresFullCacheInvalidationAfterHeadAdvance() {
        return true;
    }

    @Override
    protected synchronized List<ElliottSwing> calculate(final int index) {
        final BarSeries series = getBarSeries();
        if (series == null || index < series.getBeginIndex() || index > series.getEndIndex()) {
            previousSwings = SwingHistory.EMPTY;
            return List.of();
        }

        final List<Pivot> pivots = pivots(index);
        if (pivots.size() < 2) {
            previousSwings = SwingHistory.EMPTY;
            return List.of();
        }

        final SwingHistory previous = previousSwings == null ? SwingHistory.EMPTY : previousSwings;
        final int swingCount = pivots.size() - 1;
        int shared = 0;
        while (shared < Math.min(previous.size(), swingCount)) {
            final ElliottSwing swing = previous.get(shared);
            final Pivot from = pivots.get(shared);
            final Pivot to = pivots.get(shared + 1);
            if (swing.fromIndex() != from.index || swing.toIndex() != to.index
                    || !samePrice(swing.fromPrice(), from.price) || !samePrice(swing.toPrice(), to.price)) {
                break;
            }
            shared++;
        }
        SwingHistory swings = previous.prefix(shared);
        for (int i = shared; i < swingCount; i++) {
            final Pivot from = pivots.get(i);
            final Pivot to = pivots.get(i + 1);
            swings = swings.append(new ElliottSwing(from.index, to.index, from.price, to.price, degree));
        }
        previousSwings = swings;
        return swings;
    }

    /**
     * 仅数值相等性并不包含小数价格的算术上下文。
     */
    private static boolean samePrice(final Num previous, final Num current) {
        return previous == current || previous.equals(current)
                && (!(previous instanceof DecimalNum previousDecimal) || current instanceof DecimalNum currentDecimal
                        && previousDecimal.getMathContext().equals(currentDecimal.getMathContext()));
    }

    /**
     * 返回用于构建波段列表的交替枢轴索引，该索引位于请求的索引位置。
     *
     * @param index K 线索引
     * @return 不可更改的枢轴索引列表（交替的高点和低点）
     * @since 0.22.0
     */
    public List<Integer> getPivotIndexes(final int index) {
        final List<Pivot> pivots = pivots(index);
        if (pivots.isEmpty()) {
            return List.of();
        }
        final List<Integer> indexes = new ArrayList<>(pivots.size());
        for (Pivot pivot : pivots) {
            indexes.add(pivot.index);
        }
        return List.copyOf(indexes);
    }

    /**
     * @return 用于收集支撑点的波段高检测器
     * @since 0.22.0
     */
    public RecentSwingIndicator getSwingHighIndicator() {
        return swingHighIndicator;
    }

    /**
     * @return 用于枢轴收市的波段低点检测器
     * @since 0.22.0
     */
    public RecentSwingIndicator getSwingLowIndicator() {
        return swingLowIndicator;
    }

    /**
     * @return 应用于生成波动的等级元数据
     * @since 0.22.0
     */
    public ElliottDegree getDegree() {
        return degree;
    }

    ElliottSwingIndicator copy() {
        return new ElliottSwingIndicator(swingHighIndicator, swingLowIndicator, degree);
    }

    private List<Pivot> pivots(final int index) {
        final List<Integer> highs = swingHighIndicator.getSwingPointIndexesUpTo(index);
        final List<Integer> lows = swingLowIndicator.getSwingPointIndexesUpTo(index);
        if (highs.isEmpty() && lows.isEmpty()) {
            return List.of();
        }

        final List<Pivot> pivots = new ArrayList<>(highs.size() + lows.size());
        int highPointer = 0;
        int lowPointer = 0;

        while (highPointer < highs.size() || lowPointer < lows.size()) {
            final int highIndex = highPointer < highs.size() ? highs.get(highPointer) : Integer.MAX_VALUE;
            final int lowIndex = lowPointer < lows.size() ? lows.get(lowPointer) : Integer.MAX_VALUE;

            if (highIndex == lowIndex) {
                final Num highPrice = swingHighIndicator.getPriceIndicator().getValue(highIndex);
                final Num lowPrice = swingLowIndicator.getPriceIndicator().getValue(lowIndex);

                final PivotType chosen;
                if (pivots.isEmpty()) {
                    if (Num.isNaNOrNull(highPrice)) {
                        chosen = PivotType.LOW;
                    } else if (Num.isNaNOrNull(lowPrice)) {
                        chosen = PivotType.HIGH;
                    } else {
                        chosen = !highPrice.isLessThan(lowPrice) ? PivotType.HIGH : PivotType.LOW;
                    }
                } else {
                    chosen = pivots.get(pivots.size() - 1).type.opposite();
                }

                if (chosen == PivotType.HIGH) {
                    absorbPivot(pivots, new Pivot(highIndex, highPrice, PivotType.HIGH));
                } else {
                    absorbPivot(pivots, new Pivot(lowIndex, lowPrice, PivotType.LOW));
                }
                highPointer++;
                lowPointer++;
                continue;
            }

            if (highIndex < lowIndex) {
                absorbPivot(pivots, new Pivot(highIndex, swingHighIndicator.getPriceIndicator().getValue(highIndex),
                        PivotType.HIGH));
                highPointer++;
            } else {
                absorbPivot(pivots,
                        new Pivot(lowIndex, swingLowIndicator.getPriceIndicator().getValue(lowIndex), PivotType.LOW));
                lowPointer++;
            }
        }

        if (pivots.isEmpty()) {
            return List.of();
        }
        return List.copyOf(pivots);
    }

    private void absorbPivot(final List<Pivot> pivots, final Pivot pivot) {
        if (pivot == null || Num.isNaNOrNull(pivot.price)) {
            return;
        }
        if (pivots.isEmpty()) {
            pivots.add(pivot);
            return;
        }
        final Pivot last = pivots.get(pivots.size() - 1);
        if (last.type == pivot.type) {
            if (pivot.type == PivotType.HIGH && !pivot.price.isLessThan(last.price)) {
                pivots.set(pivots.size() - 1, pivot);
            } else if (pivot.type == PivotType.LOW && !pivot.price.isGreaterThan(last.price)) {
                pivots.set(pivots.size() - 1, pivot);
            }
            return;
        }
        pivots.add(pivot);
    }

    private static RecentSwingIndicator fractalHigh(final BarSeries series, final int lookbackLength,
            final int lookforwardLength, final int allowedEqualBars) {
        Objects.requireNonNull(series, "series");
        return fractalHigh(new HighPriceIndicator(series), lookbackLength, lookforwardLength, allowedEqualBars);
    }

    private static RecentSwingIndicator fractalLow(final BarSeries series, final int lookbackLength,
            final int lookforwardLength, final int allowedEqualBars) {
        Objects.requireNonNull(series, "series");
        return fractalLow(new LowPriceIndicator(series), lookbackLength, lookforwardLength, allowedEqualBars);
    }

    private static RecentSwingIndicator fractalHigh(final Indicator<Num> indicator, final int lookbackLength,
            final int lookforwardLength, final int allowedEqualBars) {
        Objects.requireNonNull(indicator, "indicator");
        if (lookbackLength < 1 || lookforwardLength < 1) {
            throw new IllegalArgumentException("Window lengths must be positive");
        }
        if (allowedEqualBars < 0) {
            throw new IllegalArgumentException("allowedEqualBars must be non-negative");
        }
        return new RecentFractalSwingHighIndicator(indicator, lookbackLength, lookforwardLength, allowedEqualBars);
    }

    private static RecentSwingIndicator fractalLow(final Indicator<Num> indicator, final int lookbackLength,
            final int lookforwardLength, final int allowedEqualBars) {
        Objects.requireNonNull(indicator, "indicator");
        if (lookbackLength < 1 || lookforwardLength < 1) {
            throw new IllegalArgumentException("Window lengths must be positive");
        }
        if (allowedEqualBars < 0) {
            throw new IllegalArgumentException("allowedEqualBars must be non-negative");
        }
        return new RecentFractalSwingLowIndicator(indicator, lookbackLength, lookforwardLength, allowedEqualBars);
    }

    private static ValidatedSwingInputs validateInputs(final RecentSwingIndicator swingHighIndicator,
            final RecentSwingIndicator swingLowIndicator, final ElliottDegree degree) {
        final RecentSwingIndicator validatedSwingHighIndicator = Objects.requireNonNull(swingHighIndicator,
                "swingHighIndicator");
        final RecentSwingIndicator validatedSwingLowIndicator = Objects.requireNonNull(swingLowIndicator,
                "swingLowIndicator");
        final ElliottDegree validatedDegree = Objects.requireNonNull(degree, "degree");
        final BarSeries series = requireSeries(validatedSwingHighIndicator, validatedSwingLowIndicator);
        return new ValidatedSwingInputs(validatedSwingHighIndicator, validatedSwingLowIndicator, validatedDegree,
                series);
    }

    /**
     * 持久性基数树：每个变化的波段副本仅保留其路径，而不保留完整的历史记录。前缀会修剪掉被丢弃的后缀，以避免无序的读取和修正导致无法识别的未来的波段。
     */
    private static final class SwingHistory extends AbstractList<ElliottSwing> implements RandomAccess {

        private static final int BITS = 5;
        private static final int WIDTH = 1 << BITS;
        private static final int MASK = WIDTH - 1;
        private static final SwingHistory EMPTY = new SwingHistory(0, 0, new Object[WIDTH]);

        private final int size;
        private final int shift;
        private final Object[] root;

        private SwingHistory(final int size, final int shift, final Object[] root) {
            this.size = size;
            this.shift = shift;
            this.root = root;
        }

        @Override
        public ElliottSwing get(final int index) {
            Objects.checkIndex(index, size);
            Object[] node = root;
            for (int level = shift; level > 0; level -= BITS) {
                node = (Object[]) node[(index >>> level) & MASK];
            }
            return (ElliottSwing) node[index & MASK];
        }

        @Override
        public int size() {
            return size;
        }

        private SwingHistory append(final ElliottSwing swing) {
            if (size == 1L << (shift + BITS)) {
                final Object[] expanded = new Object[WIDTH];
                expanded[0] = root;
                expanded[1] = updated(null, shift, size, swing);
                return new SwingHistory(size + 1, shift + BITS, expanded);
            }
            return new SwingHistory(size + 1, shift, updated(root, shift, size, swing));
        }

        private SwingHistory prefix(final int length) {
            if (length == size) {
                return this;
            }
            if (length == 0) {
                return EMPTY;
            }
            Object[] prefixRoot = root;
            int prefixShift = shift;
            while (prefixShift > 0 && length <= 1L << prefixShift) {
                prefixRoot = (Object[]) prefixRoot[0];
                prefixShift -= BITS;
            }
            return new SwingHistory(length, prefixShift, pruned(prefixRoot, prefixShift, length - 1));
        }

        private static Object[] updated(final Object[] node, final int level, final int index,
                final ElliottSwing swing) {
            final Object[] copy = node == null ? new Object[WIDTH] : node.clone();
            final int slot = (index >>> level) & MASK;
            copy[slot] = level == 0 ? swing : updated((Object[]) copy[slot], level - BITS, index, swing);
            return copy;
        }

        private static Object[] pruned(final Object[] node, final int level, final int lastIndex) {
            final long capacity = 1L << (level + BITS);
            if ((lastIndex + 1L) % capacity == 0) {
                return node;
            }
            final Object[] copy = node.clone();
            final int slot = (lastIndex >>> level) & MASK;
            Arrays.fill(copy, slot + 1, WIDTH, null);
            if (level > 0) {
                copy[slot] = pruned((Object[]) copy[slot], level - BITS, lastIndex);
            }
            return copy;
        }
    }

    private enum PivotType {
        HIGH, LOW;

        private PivotType opposite() {
            return this == HIGH ? LOW : HIGH;
        }
    }

    private record Pivot(int index, Num price, PivotType type) {
    }

    private record ValidatedSwingInputs(RecentSwingIndicator swingHighIndicator, RecentSwingIndicator swingLowIndicator,
            ElliottDegree degree, BarSeries series) {
    }
}
