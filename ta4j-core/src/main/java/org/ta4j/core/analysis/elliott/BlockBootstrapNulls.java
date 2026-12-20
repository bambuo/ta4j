/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.function.BiConsumer;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBar;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.NumFactory;

/**
 * 确定性静态块引导随机化空生成器。
 *
 * <p>
 * 该生成器对观测到的对数收益率在圆形收益率轴上进行重新采样。从这些收益率中重建价格时，能够保留观测到的收益率比例和局部依赖性，同时保留原始的 K
 * 线时间戳和非价格字段。源序列在整个过程中不会发生变化。
 * </p>
 */
final class BlockBootstrapNulls {

    private static final long SEED_MULTIPLIER = 1_000_003L;

    /**
     * 最大的|对数收益率|作为直接的 {@code previous * exp(return)} 步骤来应用； exp(+/-700)
     * 保持一个有限的正双数，与溢出值（约 709.78）以及下溢至零的边界相比，具有较大的幅度。
     */
    private static final double MAX_DIRECT_EXPONENT = 700d;
    private static final double MAX_FINITE_DOUBLE_LOG = Math.log(Double.MAX_VALUE);

    /**
     * 检查重新构造的闭包是否在活动数字域中是一个有限的正值。这将拒绝空、NaN 和无限委托，但不会忽略通过 {@code double} 处理的任意精度值。
     */
    private static boolean representableInDomain(final Num value) {
        return Num.isFinite(value) && value.isPositive();
    }

    private BlockBootstrapNulls() {
    }

    /**
     * 为预期的数据块长度生成确定性的一致性结果。
     *
     * @param source       源价格序列
     * @param blockLength  以 K 线表示的预期块长度
     * @param ensembleSize 空序列的数量
     * @param seed         稳定集合种子
     * @return 不可变空序列按整体顺序
     */
    static List<BarSeries> generate(final BarSeries source, final int blockLength, final int ensembleSize,
            final long seed) {
        final List<BarSeries> generated = new ArrayList<>(ensembleSize);
        forEachMember(source, blockLength, ensembleSize, seed, (ignoredIndex, member) -> generated.add(member));
        return List.copyOf(generated);
    }

    /**
     * 生成每个确定的集成成员，并在消费者返回后释放它。
     *
     * @param source         源价格序列
     * @param blockLength    以 K 线表示的预期块长度
     * @param ensembleSize   空序列的数量
     * @param seed           稳定集合种子
     * @param memberConsumer 成员索引和系列消费者
     */
    static void forEachMember(final BarSeries source, final int blockLength, final int ensembleSize, final long seed,
            final BiConsumer<Integer, BarSeries> memberConsumer) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(memberConsumer, "memberConsumer");
        if (blockLength <= 0 || ensembleSize <= 0) {
            throw new IllegalArgumentException("blockLength and ensembleSize must be positive");
        }
        final double[] logReturns = bootstrapReturns(source);
        for (int ensembleIndex = 0; ensembleIndex < ensembleSize; ensembleIndex++) {
            memberConsumer.accept(ensembleIndex,
                    generateMember(source, logReturns, blockLength, memberSeed(seed, ensembleIndex), ensembleIndex));
        }
    }

    /**
     * 在 {@code memberIndex} 处重新生成与
     * {@link #forEachMember(BarSeries, int, int, long, BiConsumer)}
     * 发出的集合成员完全相同的数据，而不生成任何其他成员。
     *
     * @param source      源价格序列
     * @param blockLength 以 K 线表示的预期块长度
     * @param seed        稳定集合种子
     * @param memberIndex 基于零点的集成成员索引
     * @return 重新生成的成员序列
     */
    static BarSeries member(final BarSeries source, final int blockLength, final long seed, final int memberIndex) {
        Objects.requireNonNull(source, "source");
        if (blockLength <= 0) {
            throw new IllegalArgumentException("blockLength must be positive");
        }
        if (memberIndex < 0) {
            throw new IllegalArgumentException("memberIndex must not be negative");
        }
        return generateMember(source, bootstrapReturns(source), blockLength, memberSeed(seed, memberIndex),
                memberIndex);
    }

    private static double[] bootstrapReturns(final BarSeries source) {
        if (source.getBarCount() < 2) {
            throw new IllegalArgumentException("stationary bootstrap requires at least two bars");
        }
        return logReturns(source);
    }

    private static long memberSeed(final long seed, final int memberIndex) {
        return seed * SEED_MULTIPLIER + memberIndex;
    }

    /**
     * 源代码的近闭式回弹记录，每根 K 线对应一个条目。
     *
     * <p>
     * 表示 Floor：根据冻结的 null 协议，收益率以原始双精度数存储。因此，在相对移动中，如果完整的 Num 增量小于最小的正双精度数（大约低于
     * 4.9e-324），则记录为零。这种移动的量级远小于任何已记录的市场跳动量化值。 保留它们需要放弃冻结的双重收益率机制。
     */
    static double[] logReturns(final BarSeries source) {
        final int count = source.getBarCount();
        final double[] returns = new double[count - 1];
        final NumFactory numFactory = source.numFactory();
        for (int offset = 1; offset < count; offset++) {
            // 相对差异值保持在活跃的 Num 域中，因此 DecimalNum 的关闭幅度超过双精度范围时，仍能保持有限的比例，并且像 1e30 到 1e30+1
            // 这样的微小变动能够经受住缩小的考验：log(1 + delta)
            // 以全精度计算增量时，会保持一种变化幅度，这种变化幅度在缩小比例的情况下会四舍五入为零。
            final Num previous = source.getBar(source.getBeginIndex() + offset - 1).getClosePrice();
            final Num current = source.getBar(source.getBeginIndex() + offset).getClosePrice();
            if (!previous.isPositive() || !current.isPositive()) {
                throw new IllegalArgumentException("bootstrap source close prices must be positive");
            }
            // 自启动协议要求每个 Num 实现都有有限的值，包括除 Double 之外的有界代理。
            if (!Num.isFinite(previous) || !Num.isFinite(current)) {
                throw new IllegalArgumentException(
                        "bootstrap source close prices must be finite; bar " + offset + " holds " + current);
            }
            final Num ratio = current.dividedBy(previous);
            final double narrowedRatio = ratio.doubleValue();
            if (Double.isFinite(narrowedRatio) && narrowedRatio != 0.0d) {
                final double d = ratio.minus(numFactory.one()).doubleValue();
                if (d != 0.0d && Math.abs(d) <= 0.5d) {
                    // 接近单位时，比率的四舍五入会忽略微小的差异
                    // 移动；全精度数值的增量不会缩小到最小的正双精度数。
                    returns[offset - 1] = Math.log1p(d);
                } else {
                    returns[offset - 1] = Math.log(narrowedRatio);
                }
            } else {
                // 当比值超过或低于双精度数的范围时，对非有限数的数字进行缩放会导致无限循环（无限大的 DoubleNum
                // 除以一个无限大的比例仍然保持无限），因此应该分别分解对数，然后取差值。
                returns[offset - 1] = logNum(numFactory, current) - logNum(numFactory, previous);
            }
        }
        return returns;
    }

    /**
     * 一个正数 Num 的自然对数，其数值可能超过双倍的幅度范围：
     * 在可能的情况下直接缩小，然后在缩小之前使用可表示的工厂规模进行分解。该规模仅用于那些在原始表示下会下溢或上溢的数值，因此有限的工厂不会被要求为普通输入构造一个任意的
     * {@code 1e300} 值。
     *
     * <p>
     * 该分解过程使用了工厂的 {@link NumFactory#two()} 值。调用方必须在自己的 Num
     * 域中传递有限且为正的值（由上述的正性检查保证）；每个分解步骤都会严格地缩小或放大该值的幅度，然后循环终止。
     */
    private static double logNum(final NumFactory numFactory, final Num value) {
        double narrowed = value.doubleValue();
        if (Double.isFinite(narrowed) && narrowed > 0d) {
            return Math.log(narrowed);
        }
        if (!Num.isFinite(value) || !value.isPositive()) {
            throw new IllegalArgumentException("logarithm requires a finite positive Num: " + value);
        }

        final Num scale = numFactory.two();
        final double scaleValue = scale.doubleValue();
        if (!Double.isFinite(scaleValue) || scaleValue <= 1d) {
            throw new IllegalStateException("NumFactory.two() must be finite and greater than one");
        }
        final double logScale = Math.log(scaleValue);
        Num scaled = value;
        long applications = 0L;
        while (Double.isInfinite(narrowed)) {
            scaled = scaled.dividedBy(scale);
            narrowed = scaled.doubleValue();
            applications++;
        }
        while (narrowed == 0.0d) {
            scaled = scaled.multipliedBy(scale);
            narrowed = scaled.doubleValue();
            applications--;
        }
        if (!Double.isFinite(narrowed) || narrowed <= 0d) {
            throw new IllegalStateException("unable to decompose finite positive Num into double range: " + value);
        }
        return Math.log(narrowed) + applications * logScale;
    }

    /**
     * e^y 的十进制表示：小数部分在活跃的数字域中进行指数运算，而整数部分则在该域内进行快速指数平方运算。双缓冲序列仍使用有界原语实现，以完成整个指数运算。
     */
    private static Num expNum(final NumFactory numFactory, final double y) {
        if (y < 0.0d) {
            if (numFactory instanceof DoubleNumFactory) {
                return numFactory.numOf(Math.exp(y));
            }
            return numFactory.one().dividedBy(expNum(numFactory, -y));
        }
        if (numFactory instanceof DoubleNumFactory) {
            final double exponent = y <= MAX_FINITE_DOUBLE_LOG ? Math.min(y, Math.nextDown(MAX_FINITE_DOUBLE_LOG)) : y;
            return numFactory.numOf(Math.exp(exponent));
        }
        final long whole = (long) Math.floor(y);
        Num result = numFactory.numOf(y - whole).exp();
        Num base = numFactory.one().exp();
        long n = whole;
        while (n > 0) {
            if ((n & 1L) == 1L) {
                result = result.multipliedBy(base);
            }
            n >>= 1;
            if (n > 0) {
                base = base.multipliedBy(base);
            }
        }
        return result;
    }

    static BarSeries generateMember(final BarSeries source, final double[] logReturns, final int blockLength,
            final long seed, final int ensembleIndex) {
        final int count = source.getBarCount();
        final SplittableRandom random = new SplittableRandom(seed);
        // 会员价格完全在活跃的 Num 域中重新构建，因此 DecimalNum 来源在双范围之外既不会溢出也不会丢失
        // 高精度返回变化；只有传递给 Math.exp/Math.log 的有界值才会转换为双精度数。普通的转换会进行乘法运算。
        // 直接采用之前的收盘价；如果过渡过于陡峭，以至于无法用任何可表示的乘法因子来表示（两个端点都是有限的，但超出双精度数的范围，例如从 MIN_VALUE 到
        // MAX_VALUE），则回退到之前的数值。
        // 累积的运行日志关闭操作，因此不会出现无限关闭的情况。
        final Num[] closes = new Num[count];
        closes[0] = source.getBar(source.getBeginIndex()).getClosePrice();

        final NumFactory numFactory = source.numFactory();
        final BarSeries result = new BaseBarSeriesBuilder().withName(source.getName() + "-null-" + ensembleIndex)
                .withNumFactory(numFactory)
                .build();
        // intrabar 形态随着重新采样后的收益率走势变化：某个成员的周期中的 K 线，会携带源周期中接近收盘时的收益率的 OHLC
        // 比率，而不是同一时间点的比率。
        // 否则，每个成员都将继承真实序列的灯芯序列。
        final int[] shapePositions = new int[count];
        double runningLogClose = logNum(numFactory, closes[0]);
        int tapePosition = random.nextInt(logReturns.length);
        for (int offset = 1; offset < count; offset++) {
            if (offset > 1 && random.nextInt(blockLength) == 0) {
                tapePosition = random.nextInt(logReturns.length);
            }
            final double drawnReturn = logReturns[tapePosition];
            runningLogClose += drawnReturn;
            final Num previousClose = closes[offset - 1];
            Num direct = null;
            if (Math.abs(drawnReturn) <= MAX_DIRECT_EXPONENT) {
                // 精确的相对步长；普通市场的成员会保持他们紧密的连续关闭比率。产品本身决定了：一个平坦的 MIN_VALUE 来源具有接近-744
                // 的累积对数关闭值，而一个完全可表示的直接关闭值，因此仅累积对数大小本身绝不应拒绝它。
                final Num candidate = previousClose.multipliedBy(expNum(numFactory, drawnReturn));
                if (representableInDomain(candidate)) {
                    direct = candidate;
                }
            }
            if (direct != null) {
                closes[offset] = direct;
            } else {
                // A 更陡峭的过渡（例如 MIN_VALUE 到 MAX_VALUE），或者
                // 在双区间之外形成的累积路径，无法表示
                // 乘法重构；从运行日志中体现出来，拒绝那些被范围限制的 Num 域无法容纳的内容，而不是默默写入零或无限大的闭包。
                final Num reconstructed = expNum(numFactory, runningLogClose);
                if (!Num.isFinite(reconstructed) || !reconstructed.isPositive()) {
                    throw new IllegalStateException("resampled null path leaves the active Num domain at member bar "
                            + offset + " (accumulated log-close " + runningLogClose
                            + "); not representable in the active Num domain");
                }
                closes[offset] = reconstructed;
            }
            shapePositions[offset] = tapePosition + 1;
            tapePosition = (tapePosition + 1) % logReturns.length;
        }
        for (int offset = 0; offset < count; offset++) {
            // 时间线保持按时间顺序；只有 K 线内的形状遵循采样返回的源 K 线。
            final Bar timelineBar = source.getBar(source.getBeginIndex() + offset);
            final Bar shapeBar = offset == 0 ? timelineBar
                    : source.getBar(source.getBeginIndex() + shapePositions[offset]);
            final Num close = closes[offset];
            final Num sourceClose = shapeBar.getClosePrice();
            final Num open = scaled(shapeBar.getOpenPrice(), sourceClose, close);
            Num high = scaled(shapeBar.getHighPrice(), sourceClose, close);
            Num low = scaled(shapeBar.getLowPrice(), sourceClose, close);
            if (high == null || high.isLessThan(open)) {
                high = open;
            }
            if (high.isLessThan(close)) {
                high = close;
            }
            if (low == null || low.isGreaterThan(open)) {
                low = open;
            }
            if (low.isGreaterThan(close)) {
                low = close;
            }
            final Num volume = timelineBar.getVolume() == null ? numFactory.zero() : timelineBar.getVolume();
            final Num amount = timelineBar.getAmount() == null ? numFactory.zero() : timelineBar.getAmount();
            final BaseBar nullBar = new BaseBar(timelineBar.getTimePeriod(), timelineBar.getBeginTime(),
                    timelineBar.getEndTime(), open, high, low, close, volume, amount, timelineBar.getTrades());
            result.addBar(nullBar);
        }
        return result;
    }

    static Num scaled(final Num value, final Num sourceClose, final Num close) {
        if (value == null || !sourceClose.isPositive()) {
            return close;
        }
        // 一个 Wick 与其源点的距离缩放正好为 1；短路处理使得在计算比例为 1 的情况下，一个范围有限的域永远不会溢出（例如，一个固定的
        // Double.MAX_VALUE 源）。
        if (value.equals(sourceClose)) {
            return close;
        }
        // 在相乘之前进行除法操作：即使数学上精确缩放的值可以表示，wick * memberClose 仍可能溢出（例如，wick 1e308 与源代码的
        // close Double.MAX_VALUE 相比），而 wick / sourceClose 的比值仍然在 double
        // 范围内。重新排序后的乘积能够保留这样的 wick 值，而不是将其限制为 close 范围。
        Num scaled = close.multipliedBy(value.dividedBy(sourceClose));
        if (scaled.isZero() && !value.isZero() && !close.isZero()) {
            // 如果在乘法之前比率已经趋近于零，则需要反转操作顺序，以避免丢失可表示的次低粘度物质。
            scaled = value.multipliedBy(close.dividedBy(sourceClose));
        } else if (!Num.isFinite(scaled)) {
            // 即使最终缩放后的 Wick 也可能会出现溢出情况。
            // 可表示；首先使用有限的缩放因子进行重试。
            scaled = value.multipliedBy(close.dividedBy(sourceClose));
        }
        if (scaled.isZero() && !value.isZero() && !close.isZero()) {
            return close;
        }

        // 一个有限范围的域，无法将缩放后的 Wick 约束在成员闭区间，而是让无穷大或 NaN 达到 BaseBar。
        if (!Num.isFinite(scaled)) {
            return close;
        }
        return scaled;
    }
}
