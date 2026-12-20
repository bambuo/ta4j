/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.portfolio;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.time.temporal.TemporalUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToLongFunction;

import org.ta4j.core.num.Num;

/**
 * 决定将哪些对齐的投资组合 K 线 {@link PortfolioSeriesManager} 交易至目标配置。
 *
 * <p>
 * <b>该政策管理每一笔交易，包括初始投资。</b> 投资组合从现金开始，并一直保持现金状态，直到政策选定的第一根 K 线出现。
 * {@link #atStart()}（管理员的默认设置）意味着持有不动；{@code onIndexes(3)} 则故意将初始投资推迟到指数 3
 * 对齐时；而 {@code atStart().or(onIndexes(3))} 则在第一根 K 线时进行投资，并在指数 3 时再次再平衡。
 * {@link #everyNthBar(int)} 和 {@link #firstBarOf(TemporalUnit, ZoneId)} 总是选择第一根
 * K 线，而 {@link #whenDriftExceeds(double)} 则在 K 线宽度小于初始的全价波动时选择它。
 * </p>
 *
 * <p>
 * 计划与 {@link #or(RebalancePolicy)} 和 {@link #and(RebalancePolicy)}
 * 相结合；例如，{@code firstBarOf(MONTHS, UTC).and(whenDriftExceeds(0.05))}
 * 每月检查一次，但只有当某些权重偏离超过五个百分点时才进行交易。策略是无状态的，可以在不同投资组合和运行中重复使用。
 * </p>
 *
 * @since 0.25.1
 */
@FunctionalInterface
public interface RebalancePolicy {

    /**
     * 在上下文的 K 线时刻，当投资组合应朝着目标配置进行交易时，返回 {@code true}。
     *
     * @param context 当前 K 线收盘时、执行交易前的投资组合状态
     * @return 若应在当前 K 线上执行再平衡，则返回 true
     * @since 0.25.1
     */
    boolean shouldRebalance(Context context);

    /**
     * 返回一个会在此策略或 {@code other} 发生变化时再平衡的策略。
     *
     * @param other 其他政策
     * @return 两项政策的结合
     * @since 0.25.1
     */
    default RebalancePolicy or(RebalancePolicy other) {
        Objects.requireNonNull(other, "other");
        return context -> shouldRebalance(context) || other.shouldRebalance(context);
    }

    /**
     * 返回一个策略，该策略仅在此策略和 {@code other} 都满足条件时才进行再平衡，例如一个由漂移带控制的日历检查。
     *
     * @param other 其他政策
     * @return 两种策略的交汇点
     * @since 0.25.1
     */
    default RebalancePolicy and(RebalancePolicy other) {
        Objects.requireNonNull(other, "other");
        return context -> shouldRebalance(context) && other.shouldRebalance(context);
    }

    /**
     * 在第一个对齐的 K 线时进行投资，然后保持持有（买入并持有策略）。
     *
     * @return 每根 K 线策略
     * @since 0.25.1
     */
    static RebalancePolicy atStart() {
        return context -> context.getIndex() == 0;
    }

    /**
     * 在每一条对齐的 K 线时再平衡。
     *
     * @return 每根 K 线策略
     * @since 0.25.1
     */
    static RebalancePolicy everyBar() {
        return context -> true;
    }

    /**
     * 在对齐的索引 {@code 0, n, 2n, ...} 上进行再平衡。这指的是对齐的 K 线，而不是日历时间；使用
     * {@link #firstBarOf(TemporalUnit, ZoneId)} 进行日历计划。
     *
     * @param n 正值 K 线区间
     * @return 每隔N 根 K 线才执行一次的策略
     * @since 0.25.1
     */
    static RebalancePolicy everyNthBar(int n) {
        if (n <= 0) {
            throw new IllegalArgumentException("n must be > 0");
        }
        return context -> context.getIndex() % n == 0;
    }

    /**
     * 仅在指定的对齐索引上再平衡。在第一个索引出现之前，投资组合将保持现金状态；与 {@link #atStart()} 结合使用，以便立即进行投资。
     *
     * @param indexes 非负对齐索引
     * @return 明确索引政策
     * @since 0.25.1
     */
    static RebalancePolicy onIndexes(int... indexes) {
        Objects.requireNonNull(indexes, "indexes");
        return onIndexes(Arrays.stream(indexes).boxed().toList());
    }

    /**
     * 仅在指定的对齐索引上再平衡。在第一个索引出现之前，投资组合将保持现金状态；与 {@link #atStart()} 结合使用，以便立即进行投资。
     *
     * @param indexes 非负对齐索引
     * @return 明确索引政策
     * @since 0.25.1
     */
    static RebalancePolicy onIndexes(Set<Integer> indexes) {
        Objects.requireNonNull(indexes, "indexes");
        return onIndexes(List.copyOf(indexes));
    }

    private static RebalancePolicy onIndexes(List<Integer> indexes) {
        for (Integer index : indexes) {
            if (Objects.requireNonNull(index, "indexes must not contain null") < 0) {
                throw new IllegalArgumentException("indexes must be >= 0 but was " + index);
            }
        }
        Set<Integer> rebalanceIndexes = Set.copyOf(indexes);
        return context -> rebalanceIndexes.contains(context.getIndex());
    }

    /**
     * 在每个日历周期的第一个对齐的 K 线时再平衡持仓，例如
     * {@code firstBarOf(ChronoUnit.MONTHS, ZoneOffset.UTC)} 表示每月一次的再平衡。第一个对齐的 K
     * 线总是会进行再平衡。
     *
     * <p>
     * 一根 K 线属于其结束时间之前的那个时间段，因此，一个在午夜正好结束的日线仍然计入它所覆盖的那一天。
     * 支持的计量单位有：{@link ChronoUnit#DAYS}、{@link ChronoUnit#WEEKS}（以周一为起始日的 ISO
     * 周）、{@link ChronoUnit#MONTHS}、{@link IsoFields#QUARTER_YEARS} 和
     * {@link ChronoUnit#YEARS}。
     * </p>
     *
     * @param unit 日历周期
     * @param zone 使用的时区用于根据 K 线结束时间推算日历日期。
     * @return 日历政策
     * @since 0.25.1
     */
    static RebalancePolicy firstBarOf(TemporalUnit unit, ZoneId zone) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(zone, "zone");
        ToLongFunction<LocalDate> periodKey;
        if (unit == ChronoUnit.DAYS) {
            periodKey = LocalDate::toEpochDay;
        } else if (unit == ChronoUnit.WEEKS) {
            periodKey = date -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay();
        } else if (unit == ChronoUnit.MONTHS) {
            periodKey = date -> date.getYear() * 12L + date.getMonthValue();
        } else if (unit == IsoFields.QUARTER_YEARS) {
            periodKey = date -> date.getYear() * 4L + date.get(IsoFields.QUARTER_OF_YEAR);
        } else if (unit == ChronoUnit.YEARS) {
            periodKey = LocalDate::getYear;
        } else {
            throw new IllegalArgumentException("unsupported calendar unit: " + unit);
        }
        return context -> {
            int index = context.getIndex();
            if (index == 0) {
                return true;
            }
            List<Instant> endTimes = context.getSeries().getEndTimes();
            LocalDate current = endTimes.get(index).minusNanos(1).atZone(zone).toLocalDate();
            LocalDate previous = endTimes.get(index - 1).minusNanos(1).atZone(zone).toLocalDate();
            return periodKey.applyAsLong(current) != periodKey.applyAsLong(previous);
        };
    }

    /**
     * 阈值（漂移带）再平衡：只有当某些资产的权重或现金权重与其目标值相差超过 {@code band}（以权重单位计；{@code 0.05}
     * 表示五个百分点）时，才将交易回退到目标值。 小的波动不会被处理，这样可以避免为微不足道的修正支付交易成本。
     *
     * <p>
     * 全现金起始投资组合会遍历每个目标，因此初始投资会在第一根 K 线出现，除非 {@code band} 至少等于最大目标（或投资）权重。请对每根 K
     * 线进行评估，或者通过 {@link #and(RebalancePolicy)} 使用计划进行划分。
     * </p>
     *
     * @param band {@code (0, 1)} 中的漂移阈值
     * @return 带状政策
     * @since 0.25.1
     */
    static RebalancePolicy whenDriftExceeds(double band) {
        if (!(band > 0 && band < 1)) {
            throw new IllegalArgumentException("band must be in (0, 1) but was " + band);
        }
        return context -> context.getMaxDrift().isGreaterThan(context.getSeries().numFactory().numOf(band));
    }

    /**
     * 在某一对齐 K 线关闭时，预交易投资组合的状态，传递给
     * {@link RebalancePolicy#shouldRebalance(Context)}。权重是预交易投资组合价值的分数，并会在需要时进行计算。每个上下文都会保留其
     * K 线的状态，并可用于与后续的回调结果进行比较。
     *
     * @since 0.25.1
     */
    final class Context {

        private final PortfolioSeries series;
        private final int index;
        private final Num[] units;
        private final Num cash;
        private final Num portfolioValue;
        private final Num[] targetWeights;
        private Num maxDrift;

        Context(PortfolioSeries series, int index, Num[] units, Num cash, Num portfolioValue, Num[] targetWeights) {
            this.series = series;
            this.index = index;
            this.units = units;
            this.cash = cash;
            this.portfolioValue = portfolioValue;
            this.targetWeights = targetWeights;
        }

        /**
         * @return 正在运行的对齐投资组合系列
         * @since 0.25.1
         */
        public PortfolioSeries getSeries() {
            return series;
        }

        /**
         * @return 投资组合序列对齐后的索引
         * @since 0.25.1
         */
        public int getIndex() {
            return index;
        }

        /**
         * @return 对齐的 K 线结束时间
         * @since 0.25.1
         */
        public Instant getEndTime() {
            return series.getEndTimes().get(index);
        }

        /**
         * @return 当前 K 线收盘时、执行交易前的投资组合价值
         * @since 0.25.1
         */
        public Num getPortfolioValue() {
            return portfolioValue;
        }

        /**
         * @param asset 资产名称
         * @return {@code asset} 的交易前权重
         * @since 0.25.1
         */
        public Num getAssetWeight(String asset) {
            int position = position(asset);
            return weight(series.closePrice(position, index).multipliedBy(units[position]));
        }

        /**
         * @param asset 资产名称
         * @return {@code asset} 的目标权重
         * @since 0.25.1
         */
        public Num getTargetWeight(String asset) {
            return targetWeights[position(asset)];
        }

        /**
         * @return 交易前现金权重
         * @since 0.25.1
         */
        public Num getCashWeight() {
            return weight(cash);
        }

        /**
         * @return 实现重量与目标重量之间的最大绝对差异，包括现金
         * @since 0.25.1
         */
        public Num getMaxDrift() {
            if (maxDrift == null) {
                Num one = series.numFactory().one();
                Num targetCash = one;
                Num drift = series.numFactory().zero();
                for (int position = 0; position < units.length; position++) {
                    Num weight = weight(series.closePrice(position, index).multipliedBy(units[position]));
                    drift = drift.max(weight.minus(targetWeights[position]).abs());
                    targetCash = targetCash.minus(targetWeights[position]);
                }
                maxDrift = drift.max(weight(cash).minus(targetCash).abs());
            }
            return maxDrift;
        }

        private Num weight(Num value) {
            return portfolioValue.isZero() ? series.numFactory().zero() : value.dividedBy(portfolioValue);
        }

        private int position(String asset) {
            Objects.requireNonNull(asset, "asset");
            int position = series.getAssets().indexOf(asset);
            if (position < 0) {
                throw new IllegalArgumentException("asset is not in this portfolio: " + asset);
            }
            return position;
        }
    }
}
