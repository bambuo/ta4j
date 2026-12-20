/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.regime;

import java.util.Objects;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.LogReturnIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 动量分歧：快速动量在慢速趋势中表现出的强烈对立，这一结论源自 Goulding、Harvey 和 Mazzoleni 在《动量转折点》中的研究。
 *
 * <pre>
 * SLOW[i] = sign(ln(price[i] / price[i - slowBarCount]))
 * FAST[i] = ln(price[i] / price[i - fastBarCount]) / (RV_fast[i] * sqrt(fastBarCount))
 * value[i] = max(0, -d * FAST[i])   when SLOW[i] = d
 *          = 0                      otherwise
 * </pre>
 *
 * <p>
 * {@code RV_fast} 是快速窗口中的 {@link RealizedVolatilityIndicator}，因此 {@code FAST}
 * 是一个无尺度、经过波动率标准化的快速收益率，由 {@code |FAST| <= sqrt(fastBarCount)} 构成。 方向 {@code d}
 * 表示多头持仓时的值为 {@code +1}，而空头持仓时的值为 {@code -1}。
 * 默认构造方法遵循缓慢的趋势（{@code d = SLOW}）；{@link TradeType} 的重载版本将 {@code d}
 * 固定为持仓，因此当缓慢趋势与该持仓不一致时，该值为零。 正值表示“修正”状态：慢速趋势仍然与持仓方向一致，但快速移动则与持仓方向相反。
 *
 * <p>
 * 默认值为 252 和 21 根 K 线（代表每日股票数据）。将其按 K 线大小进行缩放：对于持续交易的 1 小时加密货币 K 线，365 天的慢速回顾和
 * 21 天的快速回顾分别对应 8,760 条和 504 根 K 线。在预热期（{@code slowBarCount} 根 K
 * 线）以及收益率或波动率无法定义或为零时，这些数值为 {@code NaN}。每次连续读取这些 K 线需要O(1)的成本。
 *
 * @see <a href="https://papers.ssrn.com/sol3/papers.cfm?abstract_id=3489539">
 *      Goulding, Harvey 和 Mazzoleni, Momentum 转折点</a>
 * @since 0.30.2
 */
@SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Fail-fast parameter validation is a documented constructor contract; subclassing remains supported.")
public class MomentumDisagreementIndicator extends CachedIndicator<Num> {

    /** 默认慢速动量回测（为期一年的日度股票 K 线图）。 */
    public static final int DEFAULT_SLOW_BAR_COUNT = 252;

    /** 默认快速动量回测（一个月的每日股票 K 线数据）。 */
    public static final int DEFAULT_FAST_BAR_COUNT = 21;

    private final Indicator<Num> priceIndicator;
    private final int slowBarCount;
    private final int fastBarCount;
    private final TradeType positionType;
    private final transient LogReturnIndicator slowReturn;
    private final transient LogReturnIndicator fastReturn;
    private final transient RealizedVolatilityIndicator fastVolatility;

    /**
     * 产生与 252 天和 21 天周期相比的趋势跟随动量差异，表现为 K 线形态。
     *
     * @param series K 线序列
     * @since 0.30.2
     */
    public MomentumDisagreementIndicator(BarSeries series) {
        this(new ClosePriceIndicator(series), DEFAULT_SLOW_BAR_COUNT, DEFAULT_FAST_BAR_COUNT);
    }

    /**
     * 产生趋势跟随动量不一致：方向是慢回归的符号。
     *
     * @param priceIndicator 正向价格来源
     * @param slowBarCount   慢速回顾（大于 {@code fastBarCount}）
     * @param fastBarCount   快速回抽（至少 2 次）
     * @since 0.30.2
     */
    public MomentumDisagreementIndicator(Indicator<Num> priceIndicator, int slowBarCount, int fastBarCount) {
        this(priceIndicator, slowBarCount, fastBarCount, null);
    }

    /**
     * 为固定持仓方向创建动量不一致性
     *
     * @param priceIndicator 正向价格来源
     * @param slowBarCount   慢速回顾（大于 {@code fastBarCount}）
     * @param fastBarCount   快速回抽（至少 2 次）
     * @param positionType   {@link TradeType#BUY} 表示多头持仓，{@link TradeType#SELL}
     *                       表示空头持仓，{@code null} 则用于跟随慢速趋势。
     * @since 0.30.2
     */
    public MomentumDisagreementIndicator(Indicator<Num> priceIndicator, int slowBarCount, int fastBarCount,
            TradeType positionType) {
        super(Objects.requireNonNull(priceIndicator, "priceIndicator must not be null"));
        if (fastBarCount < 2) {
            throw new IllegalArgumentException("fastBarCount must be >= 2");
        }
        if (slowBarCount <= fastBarCount) {
            throw new IllegalArgumentException("slowBarCount must be > fastBarCount");
        }
        this.priceIndicator = priceIndicator;
        this.slowBarCount = slowBarCount;
        this.fastBarCount = fastBarCount;
        this.positionType = positionType;
        this.slowReturn = new LogReturnIndicator(priceIndicator, slowBarCount);
        this.fastReturn = new LogReturnIndicator(priceIndicator, fastBarCount);
        this.fastVolatility = new RealizedVolatilityIndicator(priceIndicator, fastBarCount);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num slow = slowReturn.getValue(index);
        Num fast = fastMomentum(index);
        if (!Num.isFinite(slow) || !Num.isFinite(fast)) {
            return NaN.NaN;
        }
        NumFactory numFactory = getBarSeries().numFactory();
        int slowSign = slow.isPositive() ? 1 : slow.isNegative() ? -1 : 0;
        int direction = positionType == null ? slowSign : positionType == TradeType.BUY ? 1 : -1;
        if (slowSign == 0 || slowSign != direction) {
            return numFactory.zero();
        }
        Num opposing = direction > 0 ? fast.negate() : fast;
        return opposing.isPositive() ? opposing : numFactory.zero();
    }

    /**
     * 返回某一指数下，经过标准化后的快速动量 {@code FAST} 值。
     *
     * @param index K 线索引
     * @return 快速收益率除以 {@code RV_fast * sqrt(fastBarCount)}，或在未定义时除以 {@code NaN}
     * @since 0.30.2
     */
    public Num fastMomentum(int index) {
        if (index < getBarSeries().getBeginIndex() + fastVolatility.getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num fast = fastReturn.getValue(index);
        Num volatility = fastVolatility.getValue(index);
        if (!Num.isFinite(fast) || !Num.isFinite(volatility) || !volatility.isPositive()) {
            return NaN.NaN;
        }
        Num scale = volatility.multipliedBy(getBarSeries().numFactory().numOf(fastBarCount).sqrt());
        Num normalized = fast.dividedBy(scale);
        return Num.isFinite(normalized) ? normalized : NaN.NaN;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.30.2
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(slowReturn.getCountOfUnstableBars(), fastVolatility.getCountOfUnstableBars());
    }

    /**
     * @return 价格来源
     * @since 0.30.2
     */
    public Indicator<Num> getPriceIndicator() {
        return priceIndicator;
    }

    /**
     * @return 慢速回顾
     * @since 0.30.2
     */
    public int getSlowBarCount() {
        return slowBarCount;
    }

    /**
     * @return 快速回顾
     * @since 0.30.2
     */
    public int getFastBarCount() {
        return fastBarCount;
    }

    /**
     * @return 固定位置方向，或者当指标遵循缓慢趋势时，{@code null}
     * @since 0.30.2
     */
    public TradeType getPositionType() {
        return positionType;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " slowBarCount: " + slowBarCount + " fastBarCount: " + fastBarCount
                + " positionType: " + positionType;
    }
}
