/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.cost;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.Position;
import org.ta4j.core.Trade;
import org.ta4j.core.TradeFill;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 以历史市价进行资金结算。 {@code (entryIndex, min(lastExitIndex, finalIndex)]} 中的每根 K
 * 线的成本为 {@code rate * mark * heldAmount}，空头持仓的成本为相反数；正成本则按实际支付。 A NaN 汇率意味着无结算。
 * 假设交易是平仓完成的，因此将 {@link org.ta4j.core.backtest.TradeOnCurrentCloseModel}
 * 与这一条件关联起来：一根 K 线代表了在该 K 线进入和平仓期间所持有的数量，因此资金流动会持续到累计平仓的最后一步。
 *
 * @since 0.30.2
 */
public final class FundingCostModel implements CostModel {

    private static final int READ_ATTEMPTS = 3;

    private final Indicator<Num> fundingRate;
    private final Indicator<Num> markPrice;

    /**
     * 以资金系列收盘价作为标记价格。
     *
     * @param fundingRate 结算率，而非年化率
     * @throws NullPointerException 如果指标或其系列值为空
     * @since 0.30.2
     */
    public FundingCostModel(Indicator<Num> fundingRate) {
        this(fundingRate, new ClosePriceIndicator(Objects.requireNonNull(fundingRate, "fundingRate").getBarSeries()));
    }

    /**
     * 使用明确的歷史结算率和市場價格。
     *
     * @param fundingRate 结算率；NaN 表示无结算
     * @param markPrice   相同绝对索引下的市场价格。
     * @throws NullPointerException     如果任一指标或其系列为空
     * @throws IllegalArgumentException 如果系列使用不兼容的数值类型
     * @since 0.30.2
     */
    public FundingCostModel(Indicator<Num> fundingRate, Indicator<Num> markPrice) {
        this.fundingRate = Objects.requireNonNull(fundingRate, "fundingRate");
        this.markPrice = Objects.requireNonNull(markPrice, "markPrice");
        Objects.requireNonNull(fundingRate.getBarSeries(), "fundingRate series");
        Objects.requireNonNull(markPrice.getBarSeries(), "markPrice series");
        if (!fundingRate.getBarSeries().numFactory().produces(markPrice.getBarSeries().numFactory().one())) {
            throw new IllegalArgumentException("Funding rates and mark prices must use compatible numeric types");
        }
    }

    /**
     * 在 UTC 时间戳对齐的时间间隔边界上，以固定利率进行融资，使用收盘价作为标记。
     *
     * @param series          价格和调度序列
     * @param ratePerInterval 每个结算的有限利率，可能为负数。
     * @param interval        正向结算区间
     * @return 持仓成本模型
     * @throws NullPointerException     如果任何参数为空
     * @throws IllegalArgumentException 如果利率不是有限的，或者区间不是正的
     * @since 0.30.2
     */
    public static FundingCostModel fixedRate(BarSeries series, Number ratePerInterval, Duration interval) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(ratePerInterval, "ratePerInterval");
        Objects.requireNonNull(interval, "interval");
        if (interval.isNegative() || interval.isZero()) {
            throw new IllegalArgumentException("Interval must be positive");
        }
        BigDecimal rate;
        try {
            rate = new BigDecimal(ratePerInterval.toString());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Rate must be finite", exception);
        }
        return new FundingCostModel(new ScheduledRateIndicator(series, rate, interval));
    }

    /**
     * 返回零：如果价格和数量本身没有持仓窗口。
     *
     * @since 0.30.2
     */
    @Override
    public Num calculate(Num price, Num amount) {
        Objects.requireNonNull(amount, "amount");
        return Objects.requireNonNull(price, "price").getNumFactory().zero();
    }

    /**
     * 計算已結單資位的完整融資成本。
     *
     * @throws IllegalArgumentException        如果持仓处于开放状态
     * @throws NullPointerException            当持仓为 null 时抛出
     * @throws ConcurrentModificationException 如果在有限次重试后仍无法获得一致的输入数据
     * @since 0.30.2
     */
    @Override
    public Num calculate(Position position) {
        Objects.requireNonNull(position, "position");
        if (position.isOpened()) {
            throw new IllegalArgumentException(
                    "Position is not closed. Final index of observation needs to be provided.");
        }
        return calculate(position, position.isClosed() ? lastFillIndex(position.getExit()) : -1);
    }

    /**
     * 通过提供的索引计算资金，上限为最后一个出清价格。
     *
     * @throws NullPointerException            当持仓为 null 时抛出
     * @throws ConcurrentModificationException 如果在有限次重试后仍无法获得一致的输入数据
     * @since 0.30.2
     */
    @Override
    public Num calculate(Position position, int finalIndex) {
        Objects.requireNonNull(position, "position");
        return retrying(() -> evaluate(position, finalIndex));
    }

    private Num evaluate(Position position, int finalIndex) {
        BarSeries rates = fundingRate.getBarSeries();
        BarSeries marks = markPrice.getBarSeries();
        Num total = rates.numFactory().zero();
        Trade entry = position.getEntry();
        if (entry == null) {
            return total;
        }
        InputWindow rateWindow = InputWindow.capture(rates);
        InputWindow markWindow = marks == rates ? rateWindow : InputWindow.capture(marks);
        long start = Math.max((long) entry.getIndex() + 1, Math.max(rateWindow.beginIndex(), markWindow.beginIndex()));
        int end = Math.min(finalIndex, Math.min(rateWindow.endIndex(), markWindow.endIndex()));
        Trade exit = position.isClosed() ? position.getExit() : null;
        if (exit != null) {
            end = Math.min(end, lastFillIndex(exit));
        }
        for (long index = start; index <= end; index++) {
            Num settlement = settlement(entry, exit, (int) index);
            if (settlement != null) {
                total = accumulate(total, settlement);
            }
        }
        if (start <= end) {
            rateWindow.validate(rates);
            if (marks != rates) {
                markWindow.validate(marks);
            }
        }
        return total;
    }

    /**
     * 单次覆盖 {@link CostModel#calculate(Position, int, int)}。
     *
     * @throws ConcurrentModificationException 如果在有限次重试后仍无法获得一致的输入数据
     * @since 0.30.2
     */
    @Override
    public Num[] calculate(Position position, int firstIndex, int finalIndex) {
        Objects.requireNonNull(position, "position");
        return retrying(() -> evaluate(position, firstIndex, finalIndex));
    }

    private Num[] evaluate(Position position, int firstIndex, int finalIndex) {
        long length = (long) finalIndex - firstIndex + 1;
        if (firstIndex < 0 || finalIndex < firstIndex || length > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid index range");
        }
        Num[] costs = new Num[(int) length];
        Trade entry = position.getEntry();
        if (entry == null) {
            Arrays.fill(costs, calculate(position, firstIndex));
            return costs;
        }
        Num zero = entry.getAmount().getNumFactory().zero();
        if (finalIndex < entry.getIndex()) {
            Arrays.fill(costs, zero);
            return costs;
        }

        BarSeries rates = fundingRate.getBarSeries();
        BarSeries marks = markPrice.getBarSeries();
        InputWindow rateWindow = InputWindow.capture(rates);
        InputWindow markWindow = marks == rates ? rateWindow : InputWindow.capture(marks);
        long start = Math.max((long) entry.getIndex() + 1, Math.max(rateWindow.beginIndex(), markWindow.beginIndex()));
        int end = Math.min(finalIndex, Math.min(rateWindow.endIndex(), markWindow.endIndex()));
        Trade exit = position.isClosed() ? position.getExit() : null;
        if (exit != null) {
            end = Math.min(end, lastFillIndex(exit));
        }

        Num total = rates.numFactory().zero();
        for (long index = start; index < firstIndex && index <= end; index++) {
            Num settlement = settlement(entry, exit, (int) index);
            if (settlement != null) {
                total = accumulate(total, settlement);
            }
        }
        Num cost = total;
        for (int offset = 0; offset < costs.length; offset++) {
            int index = firstIndex + offset;
            if (index >= start && index <= end) {
                Num settlement = settlement(entry, exit, index);
                if (settlement != null) {
                    total = accumulate(total, settlement);
                    cost = total;
                }
            }
            costs[offset] = index < entry.getIndex() ? zero : cost;
        }
        if (start <= end) {
            rateWindow.validate(rates);
            if (marks != rates) {
                markWindow.validate(marks);
            }
        }
        return costs;
    }

    private static Num accumulate(Num total, Num settlement) {
        // 两个有限的结算仍然可以超过当前的总额。
        Num sum = total.plus(settlement);
        return Num.isFinite(sum) ? sum : NaN.NaN;
    }

    private Num settlement(Trade entry, Trade exit, int index) {
        Num rate = stableRead(fundingRate, index);
        if (!Num.isValid(rate) || rate.isZero()) {
            return null;
        }
        Num mark = stableRead(markPrice, index);
        Num cost = rate.multipliedBy(mark).multipliedBy(heldAmount(entry, exit, index));
        if (!Num.isFinite(rate) || !Num.isFinite(mark) || !Num.isFinite(cost)) {
            return NaN.NaN;
        }
        return entry.isBuy() ? cost : cost.negate();
    }

    private static Num stableRead(Indicator<Num> indicator, int index) {
        Num value = TransientAwareRead.read(indicator, index);
        for (int attempt = 1; attempt < READ_ATTEMPTS && !Num.isValid(value); attempt++) {
            value = TransientAwareRead.read(indicator, index);
        }
        return value;
    }

    // 无需添加公共 API 或围绕资金输入再引入另一个缓存，即可利用现有的受保护、临时可读取的机制。
    private abstract static class TransientAwareRead extends CachedIndicator<Num> {

        private TransientAwareRead(BarSeries series) {
            super(series);
        }

        private static Num read(Indicator<Num> indicator, int index) {
            try {
                return readNonTransient(indicator::getValue, index);
            } catch (TransientValueException e) {
                throw new ConcurrentModificationException("Transient funding input at index " + index, e);
            }
        }
    }

    private static Num heldAmount(Trade entry, Trade exit, int index) {
        Num zero = entry.getAmount().getNumFactory().zero();
        Num held = zero;
        List<TradeFill> fills = entry.getRecordedFills();
        if (fills == null) {
            held = entry.getAmount();
        } else {
            for (TradeFill fill : fills) {
                if (fill.index() < index) {
                    held = held.plus(fill.amount());
                }
            }
        }
        List<TradeFill> exitFills = exit == null ? null : exit.getRecordedFills();
        boolean exited = false;
        if (exitFills != null) {
            for (TradeFill fill : exitFills) {
                if (fill.index() < index) {
                    held = held.minus(fill.amount());
                    exited = true;
                }
            }
        }
        // 超出已输入数量的出仓操作不会反转方向。
        return exited && held.isNegative() ? zero : held;
    }

    // 一个累计平仓的索引是其首次成交；融资将持续进行，直到最后一次成交才完成剩余数量的结算。
    private static int lastFillIndex(Trade exit) {
        int last = exit.getIndex();
        List<TradeFill> fills = exit.getRecordedFills();
        if (fills != null) {
            for (TradeFill fill : fills) {
                last = Math.max(last, fill.index());
            }
        }
        return last;
    }

    private static <T> T retrying(Supplier<T> calculation) {
        for (int attempt = 1;; attempt++) {
            try {
                return calculation.get();
            } catch (ConcurrentModificationException e) {
                if (attempt >= READ_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    /**
     * 比较的是指标实例，而不是它们当前的值。
     *
     * @since 0.30.2
     */
    @Override
    public boolean equals(CostModel otherModel) {
        return otherModel instanceof FundingCostModel other && fundingRate == other.fundingRate
                && markPrice == other.markPrice;
    }

    private record InputWindow(int beginIndex, int endIndex, long revision) {

        private static InputWindow capture(BarSeries series) {
            return series.withReadLock(() -> new InputWindow(series.getBeginIndex(), series.getEndIndex(),
                    series.getBarHistoryRevision()));
        }

        private void validate(BarSeries series) {
            series.withReadLock(() -> {
                if (series.getBeginIndex() != beginIndex || series.getEndIndex() < endIndex
                        || series.getBarHistoryRevision() != revision) {
                    throw new ConcurrentModificationException("Funding input history changed during evaluation");
                }
            });
        }
    }

    private static final class ScheduledRateIndicator extends AbstractIndicator<Num> {
        private static final BigInteger NANOS_PER_SECOND = BigInteger.valueOf(1_000_000_000);
        private final Num rate;
        private final Duration interval;
        private final BigInteger intervalNanos;

        private ScheduledRateIndicator(BarSeries series, BigDecimal rate, Duration interval) {
            super(series);
            this.rate = series.numFactory().numOf(rate);
            this.interval = interval;
            this.intervalNanos = BigInteger.valueOf(interval.getSeconds())
                    .multiply(NANOS_PER_SECOND)
                    .add(BigInteger.valueOf(interval.getNano()));
        }

        @Override
        public Num getValue(int index) {
            BarSeries series = getBarSeries();
            Bar bar = series.getBar(index);
            Instant start = index > series.getBeginIndex() ? series.getBar(index - 1).getEndTime() : bar.getBeginTime();
            Instant end = bar.getEndTime();
            if (interval.getNano() == 0) {
                long count = Math.floorDiv(end.getEpochSecond(), interval.getSeconds())
                        - Math.floorDiv(start.getEpochSecond(), interval.getSeconds());
                return rate.multipliedBy(series.numFactory().numOf(count));
            }
            BigInteger count = settlementNumber(end).subtract(settlementNumber(start));
            return rate.multipliedBy(series.numFactory().numOf(count));
        }

        private BigInteger settlementNumber(Instant instant) {
            BigInteger nanos = BigInteger.valueOf(instant.getEpochSecond())
                    .multiply(NANOS_PER_SECOND)
                    .add(BigInteger.valueOf(instant.getNano()));
            BigInteger[] division = nanos.divideAndRemainder(intervalNanos);
            return nanos.signum() < 0 && division[1].signum() != 0 ? division[0].subtract(BigInteger.ONE) : division[0];
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }
}
