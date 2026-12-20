/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.candles;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.PreviousValueIndicator;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 该包中用于 K 线图模式指标的共享、因果阈值评估。
 *
 * <p>
 * 每个谓词都会将 {@code index} 处的 K 线与从 {@code averagePeriod} 至</em>之前的<em>K
 * 线中计算出的基线进行比较：一个指标在 {@code m} 处的基线则位于 {@code index} 处。
 *
 * <pre>
 * average(m[index - averagePeriod] ... m[index - 1])
 * </pre>
 *
 * 实现为
 * {@code new PreviousValueIndicator(new PriorAverageIndicator(m, averagePeriod))}，其中
 * {@code m} 是半比例源（半体或半范围）。 {@link PriorAverageIndicator}
 * 的平均值采用半比例，因此当全比例的平均值可表示时，其中间值的总和始终有限，并返回半比例的平均值；当 SMA
 * 累积值溢出到非有限数值时，同一窗口将重新计算平均值，作为增量平均值。
 * 全尺寸视图仅在消费者仍然期望原始量级时才能得出（通过加倍半尺寸平均值，并进行阴影比较和基线处理）。 在进行实体、doji
 * 和近似比较时，如果两个操作数都是有限值，还会参考原始的全尺寸基线：将两个相邻的次正常值减半后，它们会被缩放到相同的半规模值，因此原始比较能够保持
 * {@link org.ta4j.core.num.DecimalNum} 所观察到的严格排序。
 * 对于十分之一因子，原始十倍比较会保持低于正常顺序，而融合的十倍差异则能够解决任何有限的 {@link DoubleNum}
 * 舍入后的平局；非有限的原始操作数则会退回到半比例路径。 因此，正在评估的 K 线图不会影响其自身的基线，这使得模式评估具有因果性（无需预测未来）。
 *
 * <p>
 * 推荐的阈值配置（已记录的默认值）：
 *
 * <table>
 * <caption>阈值剖面 </caption>
 * <tr>
 * <th>前提条件</th>
 * <th>条件</th>
 * <th>基准值</th>
 * <th>比较</th>
 * <th>因素</th>
 * </tr>
 * <tr>
 * <td>{@link #isLongBody(int)}</td>
 * <td>实体长度</td>
 * <td>此前的平均实体长度</td>
 * <td>{@code >}</td>
 * <td>{@value #LONG_BODY_FACTOR}</td>
 * </tr>
 * <tr>
 * <td>{@link #isShortBody(int)}</td>
 * <td>实体长度</td>
 * <td>此前的平均实体长度</td>
 * <td>{@code <}</td>
 * <td>{@value #SHORT_BODY_FACTOR}</td>
 * </tr>
 * <tr>
 * <td>{@link #isDoji(int)}</td>
 * <td>实体长度</td>
 * <td>此前的平均振幅</td>
 * <td>{@code <=}</td>
 * <td>{@value #DOJI_RANGE_FACTOR}</td>
 * </tr>
 * <tr>
 * <td>{@link #isLongShadow(int, Indicator)}</td>
 * <td>影线长度</td>
 * <td>此前的平均实体长度</td>
 * <td>{@code >}</td>
 * <td>{@value #LONG_SHADOW_FACTOR}</td>
 * </tr>
 * <tr>
 * <td>{@link #isShortShadow(int, Indicator)}</td>
 * <td>影线长度</td>
 * <td>此前的平均振幅</td>
 * <td>{@code <=}</td>
 * <td>{@value #SHORT_SHADOW_RANGE_FACTOR}</td>
 * </tr>
 * <tr>
 * <td>{@link #isNear(int, Indicator, Indicator)}</td>
 * <td>{@code |first - second|}</td>
 * <td>此前的平均振幅</td>
 * <td>{@code <=}</td>
 * <td>{@value #NEAR_RANGE_FACTOR}</td>
 * </tr>
 * </table>
 *
 * <p>
 * 一个阈值仅比索引值低 {@linkplain #isValid(int) valid}，而前一个窗口的结束位置为
 * {@code index >= series.getBeginIndex() + averagePeriod}。每个谓词在该边界以下返回
 * {@code false}，因此调用此包的方法可以将 {@code false} 统一视为“尚未确认”。
 *
 * <p>
 * 该图表遵循了 Bulkowski 在《K 线图图表学百科全书》<em>和</em>中记录的与基线相关的规范。 {@code averagePeriod}
 * 可以逐系列进行调整，而各个因素都是固定常数，因此整个体系具有相同的推荐配置。
 *
 * <p>
 * 实例按照 {@code (series, averagePeriod)} 到 {@link #forSeries(BarSeries, int)}
 * 的配对进行存储，这样在同一系列中构建的每个模式指标都可以共享相同的缓存原语和基线，而不是为每个具有相同值的重复值创建单独的缓存。
 * 这个实习生表格通过身份对系列进行了比较，并且弱化了键和值的存储：一个条目只有在至少有一个模式指标仍然引用它时才会保留，并且当系列本身变得无法访问时才会被收集。
 *
 * <p>
 * 公共模式指标应将其实例保留在 {@code transient} 字段中，就像其他派生指标字段一样。
 */
final class CandleThresholdSupport {

    /**
     * 一个弱化的、基于身份键的实习表。键通过比较参照身份来匹配，而不是基于 {@code equals}，因此自定义 {@link BarSeries}
     * 实现可以覆盖
     * {@link Object#equals(Object)}，但仍能映射到它们自己的条目。查找键的构建没有引用队列，因此它们永远不会被排入队列；只有存储的键才会进入队列，并在其参照对象收集完毕之后从映射表中移除。
     *
     * @param <K> 关键类型
     * @param <V> 数值类型
     */
    private static final class WeakIdentityInternTable<K, V> {

        private final ReferenceQueue<K> queue = new ReferenceQueue<>();
        private final Map<IdentityKey<K>, V> entries = new HashMap<>();

        synchronized V get(K key) {
            purgeClearedKeys();
            return entries.get(new IdentityKey<>(key, null));
        }

        synchronized void put(K key, V value) {
            purgeClearedKeys();
            entries.put(new IdentityKey<>(key, queue), value);
        }

        private void purgeClearedKeys() {
            IdentityKey<?> cleared;
            while ((cleared = (IdentityKey<?>) queue.poll()) != null) {
                entries.remove(cleared);
            }
        }
    }

    /**
     * 一个弱引用，其相等性和哈希码由其引用对象的身份决定，在引用对象仍然存活时会被捕获。
     *
     * @param <K> 参考类型
     */
    private static final class IdentityKey<K> extends WeakReference<K> {

        private final int identityHash;

        IdentityKey(K referent, ReferenceQueue<K> queue) {
            super(referent, queue);
            this.identityHash = System.identityHashCode(referent);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(Object other) {
            if (other == this) {
                return true;
            }
            if (!(other instanceof IdentityKey<?>)) {
                return false;
            }
            final K referent = get();
            return referent != null && referent == ((IdentityKey<?>) other).get();
        }
    }

    /** 内部支撑，以序列身份为关键，两侧均较弱。 */
    private static final WeakIdentityInternTable<BarSeries, Map<Integer, WeakReference<CandleThresholdSupport>>> INTERNED_SUPPORTS = new WeakIdentityInternTable<>();

    /** 为延迟清理而收集了每个周期的支持参考数据。 */
    private static final ReferenceQueue<CandleThresholdSupport> SUPPORT_QUEUE = new ReferenceQueue<>();

    /**
     * 对某个被存储的支撑位进行弱引用，该引用会记住它所属的平均周期键以及拥有该条记录的映射关系。因此，{@link #forSeries(BarSeries, int)}
     * 可以在不扫描整个周期映射关系的情况下，删除那些已收集到值的记录。该映射关系的所有者被弱引用：它会随着所属系列一同消亡。
     */
    private static final class SupportReference extends WeakReference<CandleThresholdSupport> {

        private final int averagePeriod;
        private final WeakReference<Map<Integer, WeakReference<CandleThresholdSupport>>> owner;

        SupportReference(CandleThresholdSupport support, int averagePeriod,
                Map<Integer, WeakReference<CandleThresholdSupport>> owner) {
            super(support, SUPPORT_QUEUE);
            this.averagePeriod = averagePeriod;
            this.owner = new WeakReference<>(owner);
        }
    }

    /**
     * 返回给定序列和平均周期的内嵌支撑值，首次使用时会创建该值。所有具有相同 {@code (series, averagePeriod)}
     * 对的调用者共享一个实例，因此缓存的原始数据和基线仅对每个序列计算一次。
     *
     * @param series        则评估该 K 线序列
     * @param averagePeriod 将之前的所有 K 线数平均到每个基线中
     * @return 该序列和周期的共同支撑点
     * @throws NullPointerException     如果 {@code series} 为空
     * @throws IllegalArgumentException 如果 {@code averagePeriod} 不在支持的范围内
     */
    static CandleThresholdSupport forSeries(BarSeries series, int averagePeriod) {
        validateSeriesAndAveragePeriod(series, averagePeriod);
        synchronized (INTERNED_SUPPORTS) {
            Map<Integer, WeakReference<CandleThresholdSupport>> byPeriod = INTERNED_SUPPORTS.get(series);
            if (byPeriod == null) {
                byPeriod = new HashMap<>();
                INTERNED_SUPPORTS.put(series, byPeriod);
            }
            removeCollectedPeriods();
            final WeakReference<CandleThresholdSupport> existing = byPeriod.get(averagePeriod);
            CandleThresholdSupport support = existing == null ? null : existing.get();
            if (support == null) {
                support = new CandleThresholdSupport(series, averagePeriod);
                byPeriod.put(averagePeriod, new SupportReference(support, averagePeriod, byPeriod));
            }
            return support;
        }
    }

    /**
     * 返回给定系列中记录的内部处理周期条目。
     * <p>
     * 包级私有的接缝：允许包级本地测试验证收集的支持引用是否从其所属的映射中移除，而无需访问私有状态。
     *
     * @param series 要求保留的介入周期序列
     * @return 被锁定的期间条目，或者当系列中没有任何数据时，表示为 {@code null}
     */
    static Map<Integer, WeakReference<CandleThresholdSupport>> internedPeriods(BarSeries series) {
        synchronized (INTERNED_SUPPORTS) {
            return INTERNED_SUPPORTS.get(series);
        }
    }

    /**
     * 移除那些支持值已通过 {@link #SUPPORT_QUEUE}
     * 收集到的周期记录。每个收集到的引用都有自己的映射，因此其他系列的记录会从该所有者那里被清除，而不是被遗留下来。移除操作以收集到的确切引用为关键，因此自收集以来存储的替换内容永远不会被删除。
     */
    private static void removeCollectedPeriods() {
        SupportReference collected;
        while ((collected = (SupportReference) SUPPORT_QUEUE.poll()) != null) {
            final Map<Integer, WeakReference<CandleThresholdSupport>> owner = collected.owner.get();
            if (owner != null) {
                owner.remove(collected.averagePeriod, collected);
            }
        }
    }

    /** 之前的所有 K 线图数量被平均后作为基线。 */
    static final int DEFAULT_AVERAGE_PERIOD = 5;

    /**
     * 最大支持的平均周期。边界重新检查以及超出安全范围的基线重置会持续整个窗口时间，因此窗口大小限制了每根 K
     * 线的计算范围；同时，这也保持了每个模式指标的预热计算，这些计算总共涉及两根 K 线，远未超出安全范围。
     */
    static final int MAX_AVERAGE_PERIOD = 1_000;

    /** 针对 {@link #isLongBody(int)}，与之前的平均体值的对比因子 */
    static final double LONG_BODY_FACTOR = 1.0;

    /** 针对 {@link #isShortBody(int)}，与之前的平均体值的对比因子 */
    static final double SHORT_BODY_FACTOR = 0.5;

    /** 与 {@link #isDoji(int)} 的先前平均范围相比，因素不利。 */
    static final double DOJI_RANGE_FACTOR = 0.1;

    /**
     * 针对 {@link #isLongShadow(int, Indicator)}，与之前的平均体值的对比因子
     */
    static final double LONG_SHADOW_FACTOR = 2.0;

    /**
     * 与 {@link #isShortShadow(int, Indicator)} 的先前平均范围相比，因素不利。
     */
    static final double SHORT_SHADOW_RANGE_FACTOR = 0.1;

    /**
     * 与 {@link #isNear(int, Indicator, Indicator)} 的先前平均范围相比，因素不利。
     */
    static final double NEAR_RANGE_FACTOR = 0.1;

    /**
     * 乘法比例应用于所测量的数值，而不是将基线乘以 {@link #DOJI_RANGE_FACTOR} 或
     * {@link #NEAR_RANGE_FACTOR}。
     * 这两个因素都相差十分之一，这在二进制浮点数中无法精确表示，而乘以十后的缩放则适用于所有低于正常范围的数值，因此缩放后的比较能够保留相邻低于正常范围的数值之间的顺序。
     */
    static final double RANGE_SCALE = 10.0;

    /**
     * 计算加权点，避免中间端点求和溢出。 当直接计算是有限的时候，会保留传统的计算方法，同时保留每个 {@link Num}
     * 实现的既定边界舍入方式。如果求和结果超出范围，则有限的两个端点会按照它们更大的数值进行缩放，之后再恢复加权和到其原始规模。
     *
     * @param first        第一个终点
     * @param firstWeight  第一个端点的权重
     * @param second       第二个终点
     * @param secondWeight 第二个终点的权重
     * @return {@code first * firstWeight + second * secondWeight}
     */
    static Num weightedPoint(Num first, Num firstWeight, Num second, Num secondWeight) {
        final Num directPoint = first.multipliedBy(firstWeight).plus(second.multipliedBy(secondWeight));
        if (Num.isFinite(directPoint)) {
            return directPoint;
        }
        final Num firstMagnitude = first.abs();
        final Num secondMagnitude = second.abs();
        final Num scale = firstMagnitude.isGreaterThan(secondMagnitude) ? firstMagnitude : secondMagnitude;
        if (scale.isZero()) {
            return scale;
        }
        return first.dividedBy(scale)
                .multipliedBy(firstWeight)
                .plus(second.dividedBy(scale).multipliedBy(secondWeight))
                .multipliedBy(scale);
    }

    private final BarSeries series;
    private final int averagePeriod;
    private final Indicator<Num> body;
    private final Indicator<Num> range;
    private final Indicator<Num> upperShadow;
    private final Indicator<Num> lowerShadow;
    private final Indicator<Num> halfBody;
    private final Indicator<Num> halfRange;
    private final Indicator<Num> halfUpperShadow;
    private final Indicator<Num> halfLowerShadow;
    private final Indicator<Num> halfPriorAverageBody;
    private final Indicator<Num> halfPriorAverageRange;
    private final Indicator<Num> priorAverageBody;
    private final Indicator<Num> priorAverageRange;
    private final Indicator<Num> rawPriorAverageBody;
    private final Indicator<Num> rawPriorAverageRange;
    private final Num longBodyFactor;
    private final Num shortBodyFactor;
    private final Num dojiRangeFactor;
    private final Num longShadowFactor;
    private final Num shortShadowRangeFactor;
    private final Num nearRangeFactor;
    private final Num restoreFactor;
    private final Num rangeScale;

    /**
     * {@link #DEFAULT_AVERAGE_PERIOD default average period} 的建造者
     *
     * @param series 则评估该 K 线序列
     * @throws NullPointerException     如果 {@code series} 为空
     * @throws IllegalArgumentException 如果 {@code averagePeriod} 不在支持的范围内
     */
    CandleThresholdSupport(BarSeries series) {
        this(series, DEFAULT_AVERAGE_PERIOD);
    }

    /**
     * 具有自定义平均期的构造方法。
     *
     * @param series        则评估该 K 线序列
     * @param averagePeriod 将之前的所有 K 线数平均到每个基线中
     * @throws NullPointerException     如果 {@code series} 为空
     * @throws IllegalArgumentException 如果 {@code averagePeriod} 不在支持的范围内
     */
    CandleThresholdSupport(BarSeries series, int averagePeriod) {
        this.series = validateSeriesAndAveragePeriod(series, averagePeriod);
        this.averagePeriod = averagePeriod;
        this.body = new CandleBodyIndicator(this.series);
        this.range = new CandleRangeIndicator(this.series);
        this.upperShadow = new UpperShadowIndicator(this.series);
        this.lowerShadow = new LowerShadowIndicator(this.series);
        this.halfBody = new HalfBodyIndicator(this.series);
        this.halfRange = new HalfRangeIndicator(this.series);
        this.halfUpperShadow = new HalfUpperShadowIndicator(this.series);
        this.halfLowerShadow = new HalfLowerShadowIndicator(this.series);
        this.halfPriorAverageBody = new PreviousValueIndicator(new PriorAverageIndicator(halfBody, averagePeriod));
        this.halfPriorAverageRange = new PreviousValueIndicator(new PriorAverageIndicator(halfRange, averagePeriod));
        this.priorAverageBody = new DoubledIndicator(halfPriorAverageBody);
        this.priorAverageRange = new DoubledIndicator(halfPriorAverageRange);
        final NumFactory numFactory = this.series.numFactory();
        // 原始的全尺寸滚动基线：仅用于保持相邻次正规量之间的严格顺序，因为低于此级别的半尺度路径会崩溃。它们的窗口可能会溢出，这没关系，因为当原始操作数不是有限值时，每次比较都会回退到半尺度路径。
        this.rawPriorAverageBody = new PreviousValueIndicator(new PriorAverageIndicator(body, averagePeriod));
        this.rawPriorAverageRange = new PreviousValueIndicator(new PriorAverageIndicator(range, averagePeriod));
        this.longBodyFactor = numFactory.numOf(LONG_BODY_FACTOR);
        this.shortBodyFactor = numFactory.numOf(SHORT_BODY_FACTOR);
        this.dojiRangeFactor = numFactory.numOf(DOJI_RANGE_FACTOR);
        this.longShadowFactor = numFactory.numOf(LONG_SHADOW_FACTOR);
        this.shortShadowRangeFactor = numFactory.numOf(SHORT_SHADOW_RANGE_FACTOR);
        this.nearRangeFactor = numFactory.numOf(NEAR_RANGE_FACTOR);
        this.restoreFactor = numFactory.numOf(2);
        this.rangeScale = numFactory.numOf(RANGE_SCALE);
    }

    /**
     * 验证每条构建路径所共享的序列和平均周期。
     *
     * @param series        则评估该 K 线序列
     * @param averagePeriod 将之前的所有 K 线数平均到每个基线中
     * @return 已验证的数据序列
     * @throws NullPointerException     如果 {@code series} 为空
     * @throws IllegalArgumentException 如果 {@code averagePeriod} 低于 1 或高于
     *                                  {@link #MAX_AVERAGE_PERIOD}，这限定了预热窗口和中间值的计算范围。
     */
    static BarSeries validateSeriesAndAveragePeriod(BarSeries series, int averagePeriod) {
        final BarSeries validatedSeries = Objects.requireNonNull(series, "series must not be null");
        if (averagePeriod < 1 || averagePeriod > MAX_AVERAGE_PERIOD) {
            throw new IllegalArgumentException(
                    "averagePeriod must be in [1, " + MAX_AVERAGE_PERIOD + "], but was: " + averagePeriod);
        }
        return validatedSeries;
    }

    /**
     * 验证穿透/暗云与明星形态构建路径所共有的序列、平均周期以及穿透比例。
     *
     * @param series        则评估该 K 线序列
     * @param averagePeriod 将之前的所有 K 线数平均到每个基线中
     * @param penetration   第二收盘必须穿透第一个实体的部分
     * @return 已验证的数据序列
     * @throws NullPointerException     如果 {@code series} 为空
     * @throws IllegalArgumentException 如果 {@code averagePeriod} 超出支持范围，或者
     *                                  {@code penetration} 不是有限的，或者位于(0, 1]之外。
     */
    static BarSeries validateSeriesAndAveragePeriodAndPenetration(BarSeries series, int averagePeriod,
            double penetration) {
        BarSeries validatedSeries = validateSeriesAndAveragePeriod(series, averagePeriod);
        if (!Double.isFinite(penetration) || penetration <= 0 || penetration > 1) {
            throw new IllegalArgumentException("penetration must be finite and in (0, 1], but was: " + penetration);
        }
        return validatedSeries;
    }

    /**
     * 验证穿空/暗云形态中的序列、平均周期和穿透比例，其防吞噬的收盘条款不得有能满足全身穿透的值。
     *
     * @param series        则评估该 K 线序列
     * @param averagePeriod 将之前的所有 K 线数平均到每个基线中
     * @param penetration   第二收盘点必须穿透的第一主体的部分，低于 1
     * @return 已验证的数据序列
     * @throws NullPointerException     如果 {@code series} 为空
     * @throws IllegalArgumentException 如果 {@code averagePeriod}
     *                                  不在支持范围内，{@code penetration} 不是有限的或者超出(0,
     *                                  1)范围，或者 {@code penetration} 等于
     *                                  1（全身穿透占据第一个实体，并且永远无法与任一模式相匹配）
     */
    static BarSeries validateSeriesAndAveragePeriodAndPartialPenetration(BarSeries series, int averagePeriod,
            double penetration) {
        BarSeries validatedSeries = validateSeriesAndAveragePeriodAndPenetration(series, averagePeriod, penetration);
        if (penetration == 1) {
            throw new IllegalArgumentException(
                    "penetration must be below 1: a full-body penetration engulfs the first body and can never match,"
                            + " but was: " + penetration);
        }
        return validatedSeries;
    }

    /**
     * 前一 {@code averagePeriod}K 线体变化的滚动平均值，作为基准线，根据这一基准线在每个索引处评估与 K 线体相关的阈值。
     *
     * @return 之前的平均体基线
     */
    Indicator<Num> priorAverageBody() {
        return priorAverageBody;
    }

    /**
     * 前一 {@code averagePeriod}K 线图的移动平均线，作为每个索引处评估范围依赖阈值的基准线。
     *
     * @return 之前的平均范围基线
     */
    Indicator<Num> priorAverageRange() {
        return priorAverageRange;
    }

    /**
     * 前一 {@code averagePeriod}K
     * 线图的原始全尺寸偏移平均值。当这一数值有限时，消费者会使用这一基准值来保持低于正常水平的排序；当数值超过这一范围时，他们必须回到恢复的
     * {@link #priorAverageRange()} 值。
     *
     * @return 原始历史平均范围基线
     */
    Indicator<Num> rawPriorAverageRange() {
        return rawPriorAverageRange;
    }

    /**
     * 与同一系列中每个模式指标共享的缓存体量原始值。
     *
     * @return 实体强度指标
     */
    Indicator<Num> bodyIndicator() {
        return body;
    }

    /**
     * 与每个模式指标共享的缓存 K 线图范围原语，存储在相同的序列中。
     *
     * @return K 线图范围指标
     */
    Indicator<Num> rangeIndicator() {
        return range;
    }

    /**
     * 缓存中的上影元素与每个模式指标共享，这些元素都存储在同一系列数据中。
     *
     * @return 上影线指标
     */
    Indicator<Num> upperShadow() {
        return upperShadow;
    }

    /**
     * 缓存中的下影元素也与每个模式指标共享，这些元素同样存储在同一系列数据中。
     *
     * @return 下影线指标
     */
    Indicator<Num> lowerShadow() {
        return lowerShadow;
    }

    /**
     * 前一 {@code averagePeriod}K
     * 线图的半比例移动平均线。在计算时，消费者会先对这个数值应用一个缩小因子，然后再恢复全比例显示，因此一个会溢出的原始平均值仍然可以被识别。
     *
     * @return 半比例前日平均范围指标
     * @since 0.24.2
     */
    Indicator<Num> halfPriorAverageRange() {
        return halfPriorAverageRange;
    }

    /**
     * 在 {@code index} 处是否存在一个完整的前一个窗口，即 在 {@code long} 算术中计算
     * {@code index >= series.getBeginIndex() + averagePeriod} 时，较大的开始索引不会溢出。
     *
     * @param index K 线图指标
     * @return 如果所有谓词都可以在 {@code index} 时进行评估，则结果为 {@code true}。
     */
    boolean isValid(int index) {
        return index >= (long) series.getBeginIndex() + averagePeriod;
    }

    /**
     * K 线体的长度是否大于 {@value #LONG_BODY_FACTOR} 乘以之前的平均 K 线体长度。
     *
     * <p>
     * 当原始数据体和原始比例的前一数据体都有限时，会将其进行比较。因此，两个相邻的低于正常水平的数值会保持严格的顺序，而不会合并到同一比例值上。
     * 否则，比较将以半比例进行：半体部分与半比例前的平均半体部分进行比较，因此两个原始值都可能超出范围，但在 {@link NumFactory}s
     * 中仍然可以保持一个明确的严格排序。 无法使用的测量项（NaN）不会被分类。
     *
     * @param index K 线图指标
     * @return {@code true} 表示长体形态，{@code false} 表示在预热区间以下形成短体形态，或者表示无法测量的情况。
     */
    boolean isLongBody(int index) {
        return isLongBody(index, longBodyFactor);
    }

    /**
     * K 线柱体是否严格大于 {@code factor} 倍的前一平均柱体。
     *
     * <p>
     * 当原始数值是有限的时候，它们的顺序保持不变。否则，比较操作会退回到共享的半比例原语，因此溢出的有限源价格仍然可以被判定。
     *
     * @param index  K 线图指标
     * @param factor 正波与平均正波的比例
     * @return {@code true} 当实体长度超过缩放基线时
     */
    boolean isLongBody(int index, Num factor) {
        if (!isValid(index)) {
            return false;
        }
        final Num rawBody = body.getValue(index);
        final Num rawBaseline = rawPriorAverageBody.getValue(index);
        if (Num.isFinite(rawBody) && Num.isFinite(rawBaseline)) {
            final Num rawThreshold = rawBaseline.multipliedBy(factor);
            if (!Num.isNaNOrNull(rawThreshold)) {
                return rawBody.isGreaterThan(rawThreshold);
            }
        }
        final Num bodyValue = halfBody.getValue(index);
        final Num baseline = halfPriorAverageBody.getValue(index).multipliedBy(factor);
        return !Num.isNaNOrNull(bodyValue) && !Num.isNaNOrNull(baseline) && bodyValue.isGreaterThan(baseline);
    }

    /**
     * K 线体长度是否小于前一日平均体长的 {@value #SHORT_BODY_FACTOR} 倍。
     *
     * <p>
     * 当 {@code body < factor * priorBody} 和 {@code body / factor < priorBody}
     * 都在原始范围内时，这两个比较将在原始范围内进行评估。 在一个二元边界内，一个 ULP 单位内的基础资产 {@link DoubleNum}
     * 值会从其标准的十进制表示形式中进行重新检查，因此严格的比较结果会与 {@code DecimalNum} 一致；这条罕见的路径会穿过之前的窗口。
     * 否则，比较将以半比例进行：半体部分将相对于半比例之前的均值体部分进行测量，因此，即使半体部分有限，只要与原始均值体部分相比，该半体部分仍然可以被判定。
     * 无法使用的测量项（NaN）不会被分类。
     *
     * @param index K 线图指标
     * @return {@code true} 表示短体，{@code false} 表示在预热区间以下，表示长体，或者表示无法测量的情况。
     */
    boolean isShortBody(int index) {
        if (!isValid(index)) {
            return false;
        }
        final Num bodyValue = halfBody.getValue(index);
        final Num baseline = halfPriorAverageBody.getValue(index).multipliedBy(shortBodyFactor);
        if (Num.isNaNOrNull(bodyValue) || Num.isNaNOrNull(baseline)) {
            return false;
        }
        final Num rawBody = body.getValue(index);
        final Num rawBaseline = rawPriorAverageBody.getValue(index);
        if (Num.isFinite(rawBody) && Num.isFinite(rawBaseline)) {
            return isStrictlyShorterThanRawBaseline(index, rawBody, rawBaseline);
        }
        return bodyValue.isLessThan(baseline);
    }

    /**
     * 如果 K 线体高度不超过前一平均范围中的 {@value #DOJI_RANGE_FACTOR}，则属于经典的 Doji 形态。
     *
     * <p>
     * 当 {@code body <= factor * range} 和 {@code body * 10 <= range}
     * 都是有限数值时，它们之间的比较会在原始量级上进行计算。这里的因子为十分之一，在二进制浮点数中表示不出来，因此将测量值进行缩放后，两个相邻的亚正常量级数值会被严格排序，而不会合并到同一个半量级值上。
     * 否则，比较将在半比例尺度下进行：半实体部分将与半比例之前的预期范围进行比较，因此，如果实体部分超出预期范围，则仍然可以判定
     * {@link NumFactory} 值。 无法使用的测量项（NaN）不会被分类。
     *
     * @param index K 线图指标
     * @return {@code true} 表示类似十字星的形态，{@code false} 表示在预热区间以下，表示形态较为明显，或者表示无法测量
     */
    boolean isDoji(int index) {
        if (!isValid(index)) {
            return false;
        }
        final Num bodyValue = halfBody.getValue(index);
        final Num baseline = halfPriorAverageRange.getValue(index).multipliedBy(dojiRangeFactor);
        if (Num.isNaNOrNull(bodyValue) || Num.isNaNOrNull(baseline)) {
            return false;
        }
        final Num rawBody = body.getValue(index);
        final Num rawBaseline = rawPriorAverageRange.getValue(index);
        if (Num.isFinite(rawBody) && Num.isFinite(rawBaseline)) {
            final Num scaledBody = rawBody.multipliedBy(rangeScale);
            if (Num.isFinite(scaledBody)) {
                return isAtMostScaledRawBaseline(index, rawBody, scaledBody, rawBaseline, DOJI_RANGE_FACTOR);
            }
        }
        return !bodyValue.isGreaterThan(baseline);
    }

    /**
     * 判断给定的影线幅度是否大于 {@value #LONG_SHADOW_FACTOR} 倍的历史平均幅度。
     *
     * <p>
     * 当影线有限时，比较 {@code shadow > factor * baseline} 在原始量级的操作数上会被评估为
     * {@code shadow > baseline * factor}，因此两个相邻的次正态量值会保持严格的顺序，而不会合并到同一个半量级商中；一个基线值的两倍值溢出后，其大小会明显大于任何有限的影线，因此结果为假。
     * 一个影线的原始幅度从有限的起始价格无限延伸，然后以半比例从 K 线价格中重建（通过内嵌的半比例影线原语匹配
     * {@code shadow}），并与基线进行比较。基线对于可表示的数据来说保持有限；任何其他非有限影线指标的测量值则保持历史可确定的合同长度，大于任何有限的基线。
     * 无法使用的（NaN）测量数据永远不会被分类；来自非有限源价格（缺失数据）的溢出影线会被拒绝：源自无法使用价格的影线永远不符合资格。
     *
     * @param index  K 线图指标
     * @param shadow 用于评估影线测量值（上或下）
     * @return {@code true} 表示长影线，{@code false} 表示在预热边界以下的短影线，或者表示无法测量的情况。
     */
    boolean isLongShadow(int index, Indicator<Num> shadow) {
        if (!isValid(index)) {
            return false;
        }
        final Num shadowValue = shadow.getValue(index);
        final Num baseline = priorAverageBody.getValue(index);
        if (Num.isNaNOrNull(shadowValue) || Num.isNaNOrNull(baseline)) {
            return false;
        }
        if (Num.isFinite(shadowValue)) {
            final Num rawBaseline = rawPriorAverageBody.getValue(index).multipliedBy(longShadowFactor);
            if (Num.isFinite(rawBaseline)) {
                return shadowValue.isGreaterThan(rawBaseline);
            }
            final Num doubledBaseline = baseline.multipliedBy(longShadowFactor);
            if (!Num.isFinite(doubledBaseline)) {
                // 两倍于溢出的基线值超过了任何有限的阴影。
                return false;
            }
            return shadowValue.isGreaterThan(doubledBaseline);
        }
        if (!hasFiniteSourcePrices(index)) {
            // 来自不可用的或非有限价格的无限影线缺少数据，而非是溢出的有限幅度。
            return false;
        }
        // 从有限的来源价格中计算出超出范围的原始幅度：重建精确的半尺度影线，并将其与全尺度的基线进行比较。
        final Indicator<Num> halfShadow = shadow instanceof UpperShadowIndicator ? halfUpperShadow
                : shadow instanceof LowerShadowIndicator ? halfLowerShadow : null;
        if (halfShadow == null) {
            // 一个来自任意影线指标的非有限测量值：从有限操作数中溢出的量会持续存在的时间比任何有限基线都要长（负无穷与 false 比较，一个 NaN 在以上被拒绝）。
            return shadowValue.isGreaterThan(baseline);
        }
        return halfShadow.getValue(index).isGreaterThan(baseline);
    }

    /**
     * {@code index} 处 K 线的四个来源价格是否均为有限值，即 K 线是否不包含缺失或非有限值的 OHLC 值。
     *
     * @param index K 线图指标
     * @return {@code true} 在开盘、收盘、最高价和最低价均为有限时生效。
     */
    private boolean hasFiniteSourcePrices(int index) {
        final Bar bar = this.series.getBar(index);
        return Num.isFinite(bar.getOpenPrice()) && Num.isFinite(bar.getClosePrice()) && Num.isFinite(bar.getHighPrice())
                && Num.isFinite(bar.getLowPrice());
    }

    /**
     * 判断给定的阴影测量值是否不超过之前平均范围上限 {@value #SHORT_SHADOW_RANGE_FACTOR}。
     *
     * <p>
     * 当 {@code shadow <= factor * range} 和 {@code shadow * 10 <= range}
     * 都在有限范围内时，它们之间的比较会在原始量级的操作数上进行计算：这个因子是十分之一，在二进制浮点数中无法精确表示，因此将测量的影线进行缩放后，两个相邻的亚正常量级会被严格排序，而不会合并到同一个半量级值中。
     * 否则，该因子将应用于半比例之前的基准平均值范围，之后基线恢复到全比例，因此当原始平均值超出范围时，阈值仍然保持有限，并且有限的阴影在
     * {@link NumFactory}s 之间仍然可以明确区分。 无法使用的 NaN
     * 测量数据永远不会被分类；来自非有限源价格（缺失数据）的溢出影线会被拒绝；源自无法使用的价格的影线永远不符合“短”的标准。
     * 来自有限来源价格的非有限影线，包括溢出的幅度，永远无法被视为“短影线”。 由于 OHLC 排序错误导致的有限负阴影同样会被拒绝。
     *
     * @param index  K 线图指标
     * @param shadow 用于评估影线测量值（上或下）
     * @return {@code true} 表示短影线，{@code false} 表示位于预热边界以下的长影线，或者表示无法测量的情况。
     */
    boolean isShortShadow(int index, Indicator<Num> shadow) {
        if (!isValid(index)) {
            return false;
        }
        final Num shadowValue = shadow.getValue(index);
        final Num baseline = halfPriorAverageRange.getValue(index)
                .multipliedBy(shortShadowRangeFactor)
                .multipliedBy(restoreFactor);
        if (Num.isNaNOrNull(shadowValue) || Num.isNaNOrNull(baseline)) {
            return false;
        }
        if (!Num.isFinite(shadowValue) || shadowValue.isNegative()) {
            // 非有限的阴影要么缺少数据，要么是溢出的结果
            // 幅度；有限的负影不能代表 K 线长度，表明 OHLC 排序存在异常。
            return false;
        }
        final Num rawBaseline = rawPriorAverageRange.getValue(index);
        if (Num.isFinite(rawBaseline)) {
            final Num scaledShadow = shadowValue.multipliedBy(rangeScale);
            if (Num.isFinite(scaledShadow)) {
                return isAtMostScaledRawBaseline(index, shadowValue, scaledShadow, rawBaseline,
                        SHORT_SHADOW_RANGE_FACTOR);
            }
        }
        return !shadowValue.isGreaterThan(baseline);
    }

    /**
     * 该影线是否最多为当前实体的 {@code factor} 倍。
     *
     * <p>
     * 原始共享原语保留了普通和次普通的比较方式。当实体超出有限的源价格时，匹配的共享半比例影线和实体原语会保留比例。畸形、不可用或非有限的影线则永远不符合要求。
     *
     * @param index  K 线图指标
     * @param shadow 上或下共享影线元素。
     * @param factor 非负影线与体積比
     * @return {@code true} 当影线不超过缩放体时
     */
    boolean isShortShadowRelativeToBody(int index, Indicator<Num> shadow, Num factor) {
        if (!isValid(index)) {
            return false;
        }
        final Num shadowValue = shadow.getValue(index);
        if (!Num.isFinite(shadowValue) || shadowValue.isNegative()) {
            return false;
        }
        if (factor.isZero()) {
            return shadowValue.isZero();
        }
        final Num rawBody = body.getValue(index);
        if (Num.isFinite(rawBody)) {
            final Num rawThreshold = rawBody.multipliedBy(factor);
            if (!Num.isNaNOrNull(rawThreshold)) {
                return !shadowValue.isGreaterThan(rawThreshold);
            }
        }
        final Indicator<Num> halfShadow = shadow == upperShadow ? halfUpperShadow
                : shadow == lowerShadow ? halfLowerShadow : null;
        if (halfShadow == null) {
            return false;
        }
        final Num halfShadowValue = halfShadow.getValue(index);
        final Num halfBodyValue = halfBody.getValue(index);
        if (!Num.isFinite(halfShadowValue) || halfShadowValue.isNegative() || !Num.isFinite(halfBodyValue)) {
            return false;
        }
        final Num halfThreshold = halfBodyValue.multipliedBy(factor);
        return !Num.isNaNOrNull(halfThreshold) && !halfShadowValue.isGreaterThan(halfThreshold);
    }

    /**
     * 两个测量值之间的绝对差异是否不超过先前平均范围 {@value #NEAR_RANGE_FACTOR} 的限度。
     *
     * <p>
     * 差异和基线都是以半比例来计算的，因此会导致超出范围的原始差异或平均值在 {@link NumFactory}
     * 级别上仍然可以被处理，而低于正常值的差异也不会因减半操作而被抹去。
     *
     * @param index  K 线图指标
     * @param first  首次测量值
     * @param second 第二测量值
     * @return {@code true} 当两个测量值接近时，{@code false} 在预热边界以下时，当它们出现偏差时，或者当测量值缺失或非有限时
     */
    boolean isNear(int index, Indicator<Num> first, Indicator<Num> second) {
        if (!isValid(index)) {
            return false;
        }
        final Num firstValue = first.getValue(index);
        final Num secondValue = second.getValue(index);
        if (firstValue == null || secondValue == null) {
            return false;
        }
        return isNear(index, firstValue, secondValue);
    }

    /**
     * 两个测量值之间的绝对差异是否不超过先前平均范围 {@value #NEAR_RANGE_FACTOR} 的限度。
     *
     * <p>
     * 当 {@code |first - second| <= factor * range} 和
     * {@code |first - second| * 10 <= range}
     * 都是有限数值时，它们之间的比较会在原始量级上进行计算。这里的因子为十分之一，在二进制浮点数表示中无法精确表示，因此通过缩放测量到的差值，可以使两个相邻的亚正常量级数值保持严格的顺序，而不会合并到同一个半量级值中。
     * 否则，差异和基线都是以半比例进行计算的，因此会导致超出范围的原始差异或平均值仍然可以在 {@link NumFactory}s
     * 中得到有效处理，而低于正常值的差异也不会因减半操作而被抹去。
     *
     * @param index  K 线图指标
     * @param first  首次测量值
     * @param second 第二测量值
     * @return {@code true} 当两个测量值接近时，{@code false} 在预热边界以下时，当它们发散时，或者对于非有限测量值
     * @since 0.24.2
     */
    boolean isNear(int index, Num first, Num second) {
        if (!isValid(index)) {
            return false;
        }
        if (Num.isFinite(first) && Num.isFinite(second)) {
            final Num rawDifference = first.minus(second).abs();
            final Num rawBaseline = rawPriorAverageRange.getValue(index);
            if (Num.isFinite(rawDifference) && Num.isFinite(rawBaseline)) {
                final Num scaledDifference = rawDifference.multipliedBy(rangeScale);
                if (Num.isFinite(scaledDifference)) {
                    return isAtMostScaledRawBaseline(index, rawDifference, scaledDifference, rawBaseline,
                            NEAR_RANGE_FACTOR);
                }
            }
        }
        final Num halfDifference = halfDifference(first, second, series.numFactory());
        final Num baseline = halfPriorAverageRange.getValue(index).multipliedBy(nearRangeFactor);
        return Num.isFinite(halfDifference) && Num.isFinite(baseline) && !halfDifference.isGreaterThan(baseline);
    }

    /**
     * 在仅有一个 ULP 边界处解决严格的短体比较问题，在该边界处，四舍五入的原始平均值可能与 {@link DoubleNum}
     * 所公开的规范十进制值不一致。整个窗口仅在那个边界处被访问。
     */
    private boolean isStrictlyShorterThanRawBaseline(int index, Num rawBody, Num rawBaseline) {
        final Num scaledBody = rawBody.dividedBy(shortBodyFactor);
        final boolean shorter = scaledBody.isLessThan(rawBaseline);
        if (!(rawBody instanceof DoubleNum doubleBody) || !(rawBaseline instanceof DoubleNum doubleBaseline)
                || !isWithinUlps(scaledBody.doubleValue(), doubleBaseline.getDelegate(), averagePeriod)) {
            return shorter;
        }
        BigDecimal scaledCanonicalBody = BigDecimal.valueOf(doubleBody.getDelegate())
                .multiply(BigDecimal.valueOf(2L))
                .multiply(BigDecimal.valueOf(averagePeriod));
        BigDecimal priorCanonicalBodySum = BigDecimal.ZERO;
        for (int priorIndex = index - averagePeriod; priorIndex < index; priorIndex++) {
            priorCanonicalBodySum = priorCanonicalBodySum
                    .add(BigDecimal.valueOf(body.getValue(priorIndex).doubleValue()));
        }
        return scaledCanonicalBody.compareTo(priorCanonicalBodySum) < 0;
    }

    private static boolean isWithinUlps(double first, double second, int ulps) {
        return Double.isFinite(first) && Double.isFinite(second)
                && Math.abs(first - second) <= ulps * Math.max(Math.ulp(first), Math.ulp(second));
    }

    /**
     * 在累积窗口边界区域内，是否存在一个四舍五入的有限 {@link DoubleNum}
     * 比较值：如果不在该区域内，则四舍五入的顺序具有决定性；如果在该区域内，则需将结果与标准的十进制数值进行比对，以确保在包含边界处与
     * {@link DecimalNum} 一致，并在其上方一个标准步长处也保持一致。 基线本身是由 {@code averagePeriod}
     * 个数值的平均数构成的，因此其舍入误差会超过一个 ULP。 在 {@code averagePeriod} ULPs
     * 上执行门控操作，可以使得每个窗口大小的规范重新检查功能保持有效。
     */
    boolean isWithinUlpBoundary(Num scaledLeft, Num scaledRight) {
        return scaledLeft instanceof DoubleNum && scaledRight instanceof DoubleNum
                && isWithinUlps(scaledLeft.doubleValue(), scaledRight.doubleValue(), averagePeriod);
    }

    /**
     * 在递归缩放后，解决了包含性原始范围比较的问题。十倍乘积保留了次优排序；在单 ULP
     * 边界区域内，判决结果会再次与规范的小数运算结果进行比对，因此接受包含性边界上的测量值，而拒绝比该边界高一个规范的测量值，这与
     * {@link DecimalNum} 排序方式相匹配。
     *
     * @param index             前窗口提供的 K 线索引，作为基线
     * @param measurement       有限的原始数据
     * @param scaledMeasurement 有限倒数缩放测量
     * @param rawBaseline       有限的原始基线
     * @param canonicalFactor   与之前的平均范围相对的阈值因子
     * @return 该测量值是否最多为基线的十分之一
     */
    private boolean isAtMostScaledRawBaseline(int index, Num measurement, Num scaledMeasurement, Num rawBaseline,
            double canonicalFactor) {
        if (isWithinUlpBoundary(scaledMeasurement, rawBaseline)) {
            return isAtMostCanonicalFactorOfPriorAverageRange(index, measurement.doubleValue(), canonicalFactor);
        }
        return !scaledMeasurement.isGreaterThan(rawBaseline);
    }

    /**
     * 从 {@link DoubleNum} 操作数的规范十进制渲染中重新检查了包含性
     * {@code measurement <= factor * priorAverageRange(index)}。 将两边都除以
     * {@code averagePeriod} 可以保持精确的小数运算中的比较性：一个具有规范值的测量值位于边界上，此时该测量值应被保留（与
     * {@link DecimalNum} 一致）；而比它高一个规范步长的测量值则应该被拒绝；四舍五入后的双精度商无法保持这种排序。
     *
     * @param index       前窗口提供的 K 线索引，作为基线
     * @param measurement 正在评估的全尺寸测量结果
     * @param factor      与之前的平均范围相对的阈值因子
     * @return 无论测量值最多为 {@code factor} 倍于之前的平均范围
     */
    boolean isAtMostCanonicalFactorOfPriorAverageRange(int index, double measurement, double factor) {
        final BigDecimal scaledMeasurement = BigDecimal.valueOf(measurement)
                .multiply(BigDecimal.valueOf((long) averagePeriod));
        BigDecimal scaledBaseline = BigDecimal.ZERO;
        for (int priorIndex = index - averagePeriod; priorIndex < index; priorIndex++) {
            scaledBaseline = scaledBaseline.add(BigDecimal.valueOf(range.getValue(priorIndex).doubleValue()));
        }
        return scaledMeasurement.compareTo(scaledBaseline.multiply(BigDecimal.valueOf(factor))) <= 0;
    }

    /**
     * 两个量级的绝对差值，在求差之前先各自除以二，因此当原始差值溢出时，结果仍然有限。当两个数值相等时，原始差值会被返回：该差值为次正规数，不会溢出，否则会被减半操作抹去。非有限数值会继续传播。
     *
     * @param first  第一个操作数
     * @param second 第二个操作数
     * @return 半比例差异，或者在减半时出现的原始差异
     * @since 0.24.2
     */
    private static Num halfDifference(Num first, Num second, NumFactory numFactory) {
        final Num two = numFactory.numOf(2);
        final Num half = first.dividedBy(two).minus(second.dividedBy(two)).abs();
        if (!half.isZero() || first.equals(second)) {
            return half;
        }
        return first.minus(second).abs();
    }

    /**
     * 将 K 线体的一半，即 {@code |open - close| / 2}，通过除以每个操作数并在差分后计算，因此当原始实体大小超过
     * {@link Num} 类型时，结果会保持有限；而非正常的原始实体会被保留，而不是被减半。非有限性的终点会产生 {@link NaN#NaN}，与
     * {@link CandleBodyIndicator} 相对应。
     */
    private static final class HalfBodyIndicator extends CachedIndicator<Num> {
        private HalfBodyIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            final Bar bar = getBarSeries().getBar(index);
            final Num open = bar.getOpenPrice();
            final Num close = bar.getClosePrice();
            if (!Num.isFinite(open) || !Num.isFinite(close)) {
                return NaN.NaN;
            }
            return halfDifference(open, close, getBarSeries().numFactory());
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    /**
     * K 线图范围的一半，即 {@code (high - low) / 2}，是通过对各个数值进行差分计算后得到的。因此，当原始范围的大小超过
     * {@link Num} 类型的数据类型时，结果会保持有限。如果测量结果为负数（即异常 K 线），则保持其顺序。如果终点不是有限值，则得到
     * {@link NaN#NaN}，这与 {@link CandleRangeIndicator} 的情况类似。
     */
    private static final class HalfRangeIndicator extends CachedIndicator<Num> {
        private HalfRangeIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            final Bar bar = getBarSeries().getBar(index);
            final Num high = bar.getHighPrice();
            final Num low = bar.getLowPrice();
            if (!Num.isFinite(high) || !Num.isFinite(low)) {
                return NaN.NaN;
            }
            return halfSignedDifference(high, low, getBarSeries().numFactory());
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    /**
     * 两个量值的符号差，在求差之前先各自除以二，这样当原始差值溢出时，结果仍然保持有限，而负的测量值（畸形 K 线）则保持其顺序。
     * 当两个数值相减后，如果结果小于零，则返回原始有符号差值：该差值低于正常范围，不会溢出，否则会被减半操作抹去。 非有限数值会传播。
     *
     * @param first  第一个操作数
     * @param second 第二个操作数
     * @return 半比例符号差异，或者在减半处理过程中出现的内核差异
     * @since 0.24.2
     */
    private static Num halfSignedDifference(Num first, Num second, NumFactory numFactory) {
        final Num two = numFactory.numOf(2);
        final Num half = first.dividedBy(two).minus(second.dividedBy(two));
        if (!half.isZero() || first.equals(second)) {
            return half;
        }
        return first.minus(second);
    }

    /**
     * 上影的一半，即 {@code (high - max(open, close)) / 2}
     * 是通过对各个操作数进行差分计算后得到的数值，因此当原始阴影值超过 {@link Num} 类型的限制时，结果会保持有限；而负的测量值（异常 K
     * 线）则保持其顺序；原始阴影值低于正常水平时，不会被减半而保留。 非有限端点会生成 {@link NaN#NaN}，与
     * {@link UpperShadowIndicator} 相对应。
     */
    private static final class HalfUpperShadowIndicator extends CachedIndicator<Num> {
        private HalfUpperShadowIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            final Bar bar = getBarSeries().getBar(index);
            final Num open = bar.getOpenPrice();
            final Num close = bar.getClosePrice();
            final Num high = bar.getHighPrice();
            if (!Num.isFinite(high) || !Num.isFinite(open) || !Num.isFinite(close)) {
                return NaN.NaN;
            }
            final Num peak = close.isGreaterThan(open) ? close : open;
            return halfSignedDifference(high, peak, getBarSeries().numFactory());
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    /**
     * 下影的一半，即 {@code (min(open, close) - low) / 2} 是通过对各个操作数进行差分计算后得到的数值，因此当原始阴影值超过
     * {@link Num} 类型的限制时，结果会保持有限；而负的测量值（异常 K 线）则保持其顺序；原始阴影值低于正常水平时，不会被减半而保留。
     * 非有限端点会生成 {@link NaN#NaN}，与 {@link LowerShadowIndicator} 相对应。
     */
    private static final class HalfLowerShadowIndicator extends CachedIndicator<Num> {
        private HalfLowerShadowIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            final Bar bar = getBarSeries().getBar(index);
            final Num open = bar.getOpenPrice();
            final Num close = bar.getClosePrice();
            final Num low = bar.getLowPrice();
            if (!Num.isFinite(low) || !Num.isFinite(open) || !Num.isFinite(close)) {
                return NaN.NaN;
            }
            final Num trough = close.isGreaterThan(open) ? open : close;
            return halfSignedDifference(trough, low, getBarSeries().numFactory());
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    /**
     * 半比例源代码的全尺寸视图：源值翻倍。这种翻倍操作恢复了消费者在比较原始测量数据（阴影、基线访问器）时所期望的幅度，并且保留了在半比例迁移之前所记录的比较结果中的溢出行为：即，溢出的幅度仍然保持非有限状态，与原始平均值的情况完全相同。
     *
     * @since 0.24.2
     */
    private static final class DoubledIndicator extends CachedIndicator<Num> {

        private final Indicator<Num> source;
        private final Num two;

        private DoubledIndicator(Indicator<Num> source) {
            super(source);
            this.source = source;
            this.two = source.getBarSeries().numFactory().numOf(2);
        }

        @Override
        protected Num calculate(int index) {
            return source.getValue(index).multipliedBy(two);
        }

        @Override
        public int getCountOfUnstableBars() {
            return source.getCountOfUnstableBars();
        }
    }

    /**
     * 前一 {@code barCount} 半比例源值的平均值，以半比例形式保留，不会超过中间求和值。 主要路径委托给
     * {@link SMAIndicator}；当累积值溢出到非有限数值时（例如，{@code DoubleNum} 将几个接近 MAX
     * 的半值相加），相同的窗口将重新平均，作为缩放的增量平均值。 每个加权项在求和之前都会进行划分，因此退避机制永远不会在相反符号的极端之间形成过满的差值。
     * 因为每个术语的最大值最多为最大可表示幅度的二分之一，所以精确的平均值最多为最大可表示幅度的二分之一。因此，当数据可表示时，半比例平均值仍然是有意义的；即使基线仍然会溢出，但在所有比较中仍然可以判定其非有限性。
     * 全尺寸视图仅通过拥有者支撑来得出，在这种情况下，投资者仍然期望看到原始的数据量。 非有限源值会作为非有限结果传播。
     */
    private static final class PriorAverageIndicator extends CachedIndicator<Num> {

        private final Indicator<Num> source;
        private final int barCount;
        private final SMAIndicator primary;

        private PriorAverageIndicator(Indicator<Num> source, int barCount) {
            super(source);

            this.source = source;
            this.barCount = barCount;
            this.primary = new SMAIndicator(source, barCount);
        }

        @Override
        protected Num calculate(int index) {
            final Num result = primary.getValue(index);
            if (Num.isFinite(result)) {
                return result;
            }
            final NumFactory numFactory = getBarSeries().numFactory();
            final int beginIndex = getBarSeries().getBeginIndex();
            final int start = Math.max(beginIndex, index - barCount + 1);
            Num mean = numFactory.zero();
            for (int i = start; i <= index; i++) {
                final Num value = source.getValue(i);
                if (!Num.isFinite(value)) {
                    return value;
                }
                final Num count = numFactory.numOf(i - start + 1);
                final Num previousCount = numFactory.numOf(i - start);
                mean = mean.dividedBy(count).multipliedBy(previousCount).plus(value.dividedBy(count));
                if (i == index) {
                    // 在增量超过整数 MAX_VALUE 之前终止。
                    break;
                }
            }
            return mean;
        }

        @Override
        public int getCountOfUnstableBars() {
            return primary.getCountOfUnstableBars();
        }
    }
}
