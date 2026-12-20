/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.Serializable;
import java.math.MathContext;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.num.DecimalNum;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 针对某个场所、工具以及数量单位，有一个不可更改且一致的L2 观测值。 这些水平描述的是显示的总数量，而不是订单或保证的成交数量。
 * 实现者使用各自的数值生成器，以独特的数值价格进行发布，并优先选择价格最高的商品。 不需要 K 线序列。
 * 当计算无法在当前的数字环境中完成时，派生测量值会返回 NaN，这包括需要四舍五入的中间结果溢出或精确的十进制算术。 它们不替代其他精度。
 *
 * @since 0.27.1
 */
public interface OrderBook extends Serializable {

    /**
     * 书籍两侧，与执行方向无关
     *
     * @since 0.27.1
     */
    enum Side {
        BID, ASK
    }

    /**
     * 已知的数据源/重建的连续性
     *
     * @since 0.27.1
     */
    enum State {
        SYNCHRONIZED, UNSYNCHRONIZED
    }

    /**
     * 不可改变的观察身份和覆盖范围。不完整的侧面是一个已知连续的最佳价格前缀。完整性仅指显示的深度。
     * 源序列不透明；仅进行重置并不能形成间隙。事件和可用性时钟可能存在偏差。
     *
     * @param venue          非空白的场地
     * @param instrument     非空白工具
     * @param quantityUnit   非空白显示的计量单位（例如 BTC 或合约）。
     * @param eventTime      源时间戳，如果未知则为空
     * @param availableTime  当观察到或验证出连续性后，不再进行重建/查询操作。
     * @param sourceSequence 不透明的源序列，或当不存在时返回 null。
     * @param state          已知的同步状态
     * @param completeBids   是否已知全部显示的买入侧信息
     * @param completeAsks   是否已知全部显示的卖出侧信息
     * @since 0.27.1
     */
    record Metadata(String venue, String instrument, String quantityUnit, Instant eventTime, Instant availableTime,
            String sourceSequence, State state, boolean completeBids, boolean completeAsks) implements Serializable {
        /**
         * 验证所需的身份、可用性和状态。
         * 
         * @since 0.27.1
         */
        public Metadata {
            Objects.requireNonNull(venue, "venue");
            Objects.requireNonNull(instrument, "instrument");
            Objects.requireNonNull(quantityUnit, "quantityUnit");
            if (venue.isBlank() || instrument.isBlank() || quantityUnit.isBlank()) {
                throw new IllegalArgumentException("venue, instrument and quantityUnit must be nonblank");
            }
            Objects.requireNonNull(availableTime, "availableTime");
            Objects.requireNonNull(state, "state");
        }
    }

    /**
     * @return 数值工厂的拥有权
     *
     * @since 0.27.1
     */
    NumFactory numFactory();

    /**
     * @return 不可修改的观测元数据
     *
     * @since 0.27.1
     */
    Metadata getMetadata();

    /**
     * @return 以严格降序的方式排列不可变的正数出价。
     *
     * @since 0.27.1
     */
    List<OrderBookLevel> getBids();

    /**
     * @return 按价格升序排列，不可变的正数量请求
     *
     * @since 0.27.1
     */
    List<OrderBookLevel> getAsks();

    /**
     * @return 包括保留的未同步报价在内的最佳买入价
     *
     * @since 0.27.1
     */
    default Optional<OrderBookLevel> getBestBid() {
        return getBids().isEmpty() ? Optional.empty() : Optional.of(getBids().getFirst());
    }

    /**
     * @return 包括保留的未同步报价在内的最佳卖出价
     *
     * @since 0.27.1
     */
    default Optional<OrderBookLevel> getBestAsk() {
        return getAsks().isEmpty() ? Optional.empty() : Optional.of(getAsks().getFirst());
    }

    /**
     * 测试覆盖度与同步无关。一个完整的边可以在N 之前结束，包括在零级别上；一个不完整的边必须包含N 个级别。
     *
     * @param side       所需侧
     * @param levelCount 请求的积极深度
     * @return 是否已知请求的深度
     * @since 0.27.1
     */
    default boolean hasDepth(Side side, int levelCount) {
        Objects.requireNonNull(side, "side");
        if (levelCount <= 0) {
            throw new IllegalArgumentException("levelCount must be positive");
        }
        return side == Side.BID ? getMetadata().completeBids() || getBids().size() >= levelCount
                : getMetadata().completeAsks() || getAsks().size() >= levelCount;
    }

    /**
     * @return 卖出价减去买入价，或者 NaN 表示不同步、单边或交叉报价，或者在数字环境中无法完成的计算；锁定报价的价差为零
     * @since 0.27.1
     */
    default Num getSpread() {
        if (!hasNormalQuotes()) {
            return NaN.NaN;
        }
        Num ask = getAsks().getFirst().price();
        Num bid = getBids().getFirst().price();
        try {
            Num spread = ask.minus(bid);
            return Num.isFinite(spread) ? spread : NaN.NaN;
        } catch (ArithmeticException unrepresentable) {
            return NaN.NaN;
        }
    }

    /**
     * 平均价以数字形式呈现，仅在两个报价数值相等时才会对小数平均值进行四舍五入。
     *
     * @return 对于同步的、双侧的、不交叉的报价，或者 NaN，或者在无法在数值环境中完成计算的情况下，计算报价中点。
     * @since 0.27.1
     */
    default Num getMidPrice() {
        if (!hasNormalQuotes()) {
            return NaN.NaN;
        }
        Num ask = getAsks().getFirst().price();
        Num bid = getBids().getFirst().price();
        Num two = numFactory().two();
        try {
            Num midpoint;
            if (ask instanceof DecimalNum decimalAsk) {
                midpoint = decimalMidpoint((DecimalNum) bid, decimalAsk, (DecimalNum) two);
            } else {
                // 为了保留次低价格，先显示 Sum 原语引用。
                Num sum = ask.plus(bid);
                midpoint = Num.isFinite(sum) ? sum.dividedBy(two) : ask.dividedBy(two).plus(bid.dividedBy(two));
            }
            return Num.isFinite(midpoint) ? midpoint : NaN.NaN;
        } catch (ArithmeticException unrepresentable) {
            return NaN.NaN;
        }
    }

    private static Num decimalMidpoint(DecimalNum bid, DecimalNum ask, DecimalNum two) {
        MathContext context = ask.getMathContext();
        if (bid.getMathContext().getPrecision() > context.getPrecision()) {
            context = bid.getMathContext();
        }
        if (two.getMathContext().getPrecision() > context.getPrecision()) {
            context = two.getMathContext();
        }
        // 每半部分的划分轮次过早结束；精确的代理人减半受到输入精度的限制，只保留最终的总和进行四舍五入。
        Num halfAsk = DecimalNum.valueOf(ask.getDelegate().divide(two.getDelegate()), context);
        Num halfBid = DecimalNum.valueOf(bid.getDelegate().divide(two.getDelegate()), context);
        return halfAsk.plus(halfBid);
    }

    /**
     * @param side       所需侧
     * @param levelCount 请求的积极深度
     * @return 显示的数量最多为N 级，如果为完全空白侧则为零，或者对于未同步/覆盖范围不足或无法在数值环境中完成的计算，则显示为 NaN。
     * @since 0.27.1
     */
    default Num getDepth(Side side, int levelCount) {
        boolean covered = hasDepth(side, levelCount);
        if (!covered || getMetadata().state() != State.SYNCHRONIZED) {
            return NaN.NaN;
        }
        List<OrderBookLevel> levels = side == Side.BID ? getBids() : getAsks();
        Num depth = numFactory().zero();
        try {
            for (int i = 0; i < Math.min(levelCount, levels.size()); i++) {
                depth = depth.plus(levels.get(i).amount());
            }
            return Num.isFinite(depth) ? depth : NaN.NaN;
        } catch (ArithmeticException unrepresentable) {
            return NaN.NaN;
        }
    }

    /**
     * @param levelCount 双方请求的深度均为正数。
     * @return （买卖价差 / 卖价价差） / 总价差，或者没有正常报价、覆盖充分且总数量有限的
     *         NaN，或者在计算中无法在数值范围内完成；这不是一个概率。
     * @since 0.27.1
     */
    default Num getImbalance(int levelCount) {
        Num bids = getDepth(Side.BID, levelCount);
        Num asks = getDepth(Side.ASK, levelCount);
        if (!hasNormalQuotes() || !Num.isFinite(bids) || !Num.isFinite(asks)) {
            return NaN.NaN;
        }
        try {
            Num total = bids.plus(asks);
            if (!Num.isFinite(total) || !total.isPositive()) {
                return NaN.NaN;
            }
            Num imbalance = bids.minus(asks).dividedBy(total);
            return Num.isFinite(imbalance) ? imbalance : NaN.NaN;
        } catch (ArithmeticException unrepresentable) {
            return NaN.NaN;
        }
    }

    private boolean hasNormalQuotes() {
        return getMetadata().state() == State.SYNCHRONIZED && !getBids().isEmpty() && !getAsks().isEmpty()
                && (getBids().getFirst().price().isZero() && getAsks().getFirst().price().isZero()
                        || getBids().getFirst().price().isLessThanOrEqual(getAsks().getFirst().price()));
    }
}
