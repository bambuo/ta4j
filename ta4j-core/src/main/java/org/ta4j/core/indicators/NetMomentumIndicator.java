/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

import java.util.Objects;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 净动量指标
 *
 * <p>
 * 该指标将振荡器的极端情况模拟为在指定时间周期内的有限心理能量。对于 RSI
 * 风格的输入，低于中性枢轴点的读数表示正能量，而高于枢轴点的读数则表明能量正在减少。该指标有助于识别：
 * <ul>
 * <li>在下行压力之后，当反弹能量曲线再次回到零以上时，可能出现低点。</li>
 * <li>在反弹能量耗尽且价格跌破零时可能出现顶部走势。</li>
 * <li>价格走势与剩余振荡器指标之间的背离现象。</li>
 * </ul>
 *
 * <p>
 * 计算过程：
 * <ol>
 * <li>对输入的振荡器应用卡尔曼滤波平滑处理</li>
 * <li>计算与中性枢轴点值相关的倒距</li>
 * <li>增加了一个以枢轴为基准的平方距离项，这样极端情况会比重复的轻微偏差更有影响力。</li>
 * <li>在指定的时间范围内保持滚动的动量余额</li>
 * <li>可选择应用指数衰减，以便动量可以随时间或横向动作重新确定。</li>
 * </ol>
 *
 * <p>
 * 为什么使用这个指标而不是原始的振荡器呢？原始振荡器显示的是瞬时状态，而净动量则整合了非线性幅度以及偏离中性枢轴的时间长度（例如，RSI 50）。
 * 这能够区分真正的政权燃料储备与短暂的波段噪声，并为政权耗尽的波段幅度提供更稳定的信号。
 * <ul>
 * <li>两个时期可以以相同的振荡器数值结束，但是那些在枢轴点下方积累了更多时间和距离的振荡器，其反弹能力会更强。</li>
 * <li>一个更严重的极端情况比多个轻微的偏差具有更大的影响力；例如，RSI 指数达到 90 点的变动比两个 70 点的读数具有更大的影响。</li>
 * <li>卡尔曼平滑处理在积累数据前减少了市场波动对决策的影响，从而提高了运行总数的实用性，有助于做出更明智的决策。</li>
 * </ul>
 *
 * <p>
 * 在以下实际场景中，净动量提供的洞察力超越了振荡器的分析：
 * <ul>
 * <li><b>反弹准备度</b>：在下跌的 RSI 压力之后，持续上涨至零点，这通常标志着局部低点或早期从这一状态过渡的开始。</li>
 * <li><b>衰竭时机</b>：在上升的 RSI 压力后跌至零，通常标志着局部顶部或向局部顶部的过渡。</li>
 * <li><b>均值回归极端值</b>：异常高的/低的累积动量值，与滚动历史中的高亮条件相比，通常意味着均值回归。</li>
 * <li><b>噪声降低范围</b>：振荡器在枢轴附近经常出现跳跃现象；净动量倾向于接近零，从而减少虚假信号。</li>
 * </ul>
 *
 * <p>
 * 可选的衰减因子（默认为 {@code 1}）用于模拟横向价格走势如何重置极端读数。当值低于 {@code 1}
 * 时，窗口内较旧的数据对最终结果的影响会呈指数级减小，除非有新的动能持续存在，否则累计数值会逐渐回到零。
 *
 * <p>
 * RSI 相关的直觉判断（以 50 为基准点）：
 * <ul>
 * <li>当 RSI 读数略低于 50 时，表示市场呈现较小的正面趋势；当 RSI 在 0 到 30 之间时，许多 K 线会呈现较大的正面反弹。</li>
 * <li>读数高于 50 则减去该数值；低于零则表明之前的反弹动能已被消耗殆尽。</li>
 * <li>与单一的 RSI 阈值检查相比，零线交叉和斜率变化可以作为 Swing-Turn 的时机判断依据。</li>
 * </ul>
 *
 * <p>
 * 与 RSI 的常用结合：
 *
 * <pre>{@code
 * RSIIndicator rsi = new RSIIndicator(closePrice, 14);
 * NetMomentumIndicator netMomentum = NetMomentumIndicator.forRsi(rsi, 20);
 * }</pre>
 *
 * 包括一个衰减因子，以强调基于时间的均值回归：
 *
 * <pre>{@code
 * RSIIndicator rsi = new RSIIndicator(closePrice, 14);
 * NetMomentumIndicator netMomentum = NetMomentumIndicator.forRsiWithDecay(rsi, 20, 0.85);
 * }</pre>
 *
 * <p>
 * TheCookieLab 改编的动量蓄积模型。
 *
 * @see RSIIndicator
 * @see KalmanFilterIndicator
 *
 * @since 0.19
 */
public class NetMomentumIndicator extends RecursiveCachedIndicator<Num> {

    private static final double DEFAULT_RSI_NEUTRAL_PIVOT = 50.0;
    private static final double DEFAULT_DECAY_FACTOR = 1.0;

    private final KalmanFilterIndicator smoothedIndicator;
    private final Indicator<Num> oscillatingIndicator;
    private final Indicator<Num> deltaFromNeutralIndicator;
    private final int timeFrame;
    private final Num decayFactor;
    private final Num decayFactorAtWindowLimit;
    private final Num convexityScale;
    private final Num zero;
    private final int unstableBars;

    /**
     * 净动量指标的构造方法。
     *
     * @param oscillatingIndicator 输入 oscillating 指标（例如，RSI、Stochastic）
     * @param timeFrame            运行总计的计算周期（必须大于 0）
     * @param neutralPivotValue    振荡器的中性/均衡值； 支持部分枢轴点
     * @throws IllegalArgumentException 如果 timeFrame {@literal <=} 0
     * @throws NullPointerException     如果 oscillatingIndicator 或 neutralPivotValue
     *                                  为空
     */
    public NetMomentumIndicator(Indicator<Num> oscillatingIndicator, int timeFrame, Number neutralPivotValue) {
        this(validatedConfig(oscillatingIndicator, timeFrame, neutralPivotValue, DEFAULT_DECAY_FACTOR));
    }

    /**
     * 具有可配置衰减因子的网络动量指标的构造方法。
     *
     * @param oscillatingIndicator 输入 oscillating 指标（例如，RSI、Stochastic）
     * @param timeFrame            运行总计的计算周期（必须大于 0）
     * @param neutralPivotValue    振荡器的中性/均衡值； 支持部分枢轴点
     * @param decayFactor          每根 K 线的保留系数，取值范围为 [0, 1]。设为 1 表示不衰减
     * @throws IllegalArgumentException 如果 timeFrame {@literal <=} 0 或 decayFactor
     *                                  在[0, 1]之外
     * @throws NullPointerException     如果 oscillatingIndicator、neutralPivotValue 或
     *                                  decayFactor 为空
     * @since 0.19
     */
    public NetMomentumIndicator(Indicator<Num> oscillatingIndicator, int timeFrame, Number neutralPivotValue,
            Number decayFactor) {
        this(validatedConfig(oscillatingIndicator, timeFrame, neutralPivotValue, decayFactor));
    }

    private NetMomentumIndicator(Config config) {
        super(config.oscillatingIndicator());
        this.oscillatingIndicator = config.oscillatingIndicator();
        this.timeFrame = config.timeFrame();
        this.smoothedIndicator = config.smoothedIndicator();
        this.deltaFromNeutralIndicator = config.deltaFromNeutralIndicator();
        this.decayFactor = config.decayFactor();
        this.decayFactorAtWindowLimit = config.decayFactorAtWindowLimit();
        this.convexityScale = config.convexityScale();
        this.zero = config.zero();
        this.unstableBars = config.unstableBars();
    }

    private static Config validatedConfig(Indicator<Num> oscillatingIndicator, int timeFrame, Number neutralPivotValue,
            Number decayFactor) {
        Indicator<Num> validatedOscillatingIndicator = Objects.requireNonNull(oscillatingIndicator,
                "Oscillating indicator must not be null");
        Objects.requireNonNull(neutralPivotValue, "Neutral pivot value must not be null");
        Objects.requireNonNull(decayFactor, "Decay factor must not be null");

        if (timeFrame <= 0) {
            throw new IllegalArgumentException("Time frame must be greater than 0");
        }

        KalmanFilterIndicator smoothedIndicator = new KalmanFilterIndicator(validatedOscillatingIndicator);
        Indicator<Num> deltaFromNeutralIndicator = BinaryOperationIndicator.difference(smoothedIndicator,
                neutralPivotValue);

        double rawDecay = decayFactor.doubleValue();
        if (Double.isNaN(rawDecay) || Double.isInfinite(rawDecay) || rawDecay < 0.0 || rawDecay > 1.0) {
            throw new IllegalArgumentException("Decay factor must be between 0 and 1 inclusive");
        }

        NumFactory numFactory = validatedOscillatingIndicator.getBarSeries().numFactory();
        Num neutralPivot = numFactory.numOf(neutralPivotValue);
        double rawPivot = neutralPivot.doubleValue();
        if (Num.isNaNOrNull(neutralPivot) || Double.isInfinite(rawPivot)) {
            throw new IllegalArgumentException("Neutral pivot value must be finite (not NaN or infinite)");
        }
        Num validatedDecayFactor = numFactory.numOf(decayFactor);
        Num decayFactorAtWindowLimit = validatedDecayFactor.pow(timeFrame);
        Num convexityScale = neutralPivot.abs().max(numFactory.one());
        Num zero = numFactory.zero();
        int smoothingUnstable = Math.max(validatedOscillatingIndicator.getCountOfUnstableBars(),
                smoothedIndicator.getCountOfUnstableBars());
        int windowUnstable = Math.max(0, timeFrame - 1);
        int unstableBars = smoothingUnstable + windowUnstable;
        return new Config(validatedOscillatingIndicator, smoothedIndicator, deltaFromNeutralIndicator, timeFrame,
                validatedDecayFactor, decayFactorAtWindowLimit, convexityScale, zero, unstableBars);
    }

    /**
     * 创建一个配置为 RSI 输入的 {@link NetMomentumIndicator}，其标准中性枢轴点为 50。
     *
     * @param rsiIndicator RSI 指标
     * @param timeFrame    运行总计的计算周期（必须大于 0）
     * @return 配置的 {@link NetMomentumIndicator}
     * @throws IllegalArgumentException 如果 timeFrame {@literal <=} 0
     * @throws NullPointerException     如果 rsiIndicator 为空
     * @since 0.19
     */
    public static NetMomentumIndicator forRsi(RSIIndicator rsiIndicator, int timeFrame) {
        return new NetMomentumIndicator(rsiIndicator, timeFrame, DEFAULT_RSI_NEUTRAL_PIVOT);
    }

    /**
     * 创建一个 {@link NetMomentumIndicator} 配置，用于 RSI 输入，具有标准的中性转折点 50，以及一个自定义的衰减因子。
     *
     * @param rsiIndicator RSI 指标
     * @param timeFrame    运行总计的计算周期（必须大于 0）
     * @param decayFactor  每根 K 线的保留系数，取值范围为 [0, 1]
     * @return 配置的 {@link NetMomentumIndicator}
     * @throws IllegalArgumentException 如果 timeFrame {@literal <=} 0 或 decayFactor
     *                                  在[0, 1]之外
     * @throws NullPointerException     如果 rsiIndicator 或 decayFactor 为空
     * @since 0.19
     */
    public static NetMomentumIndicator forRsiWithDecay(RSIIndicator rsiIndicator, int timeFrame, Number decayFactor) {
        return new NetMomentumIndicator(rsiIndicator, timeFrame, DEFAULT_RSI_NEUTRAL_PIVOT, decayFactor);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        Num delta = contribution(index);
        if (Num.isNaNOrNull(delta)) {
            return NaN;
        }

        if (index <= getBarSeries().getBeginIndex()) {
            // 有界序列可以丢弃之前的递归值。
            return delta;
        }

        Num previousValue = getValue(index - 1);
        if (Num.isNaNOrNull(previousValue)) {
            previousValue = zero;
        }
        Num decayedWithCurrent = previousValue.multipliedBy(decayFactor).plus(delta);

        if (index - getBarSeries().getBeginIndex() >= timeFrame) {
            int expiredIndex = index - timeFrame;
            if (expiredIndex < getBarSeries().getBeginIndex()) {
                // 已过期的贡献属于已清除的历史记录。保留的窗口中没有任何相关记录，因此部分窗口总和会停留在保留的头部，而不会减去那些从未被累积的贡献。
                return decayedWithCurrent;
            }
            Num expiredContribution = expiredIndex < getCountOfUnstableBars() ? zero : contribution(expiredIndex);
            if (Num.isNaNOrNull(expiredContribution)) {
                expiredContribution = zero;
            }
            expiredContribution = expiredContribution.multipliedBy(decayFactorAtWindowLimit);
            return decayedWithCurrent.minus(expiredContribution);
        }

        return decayedWithCurrent;
    }

    private Num contribution(int index) {
        Num rawDistance = deltaFromNeutralIndicator.getValue(index);
        if (Num.isNaNOrNull(rawDistance)) {
            return NaN;
        }

        Num distance = rawDistance.abs();
        Num convexDistance = distance.plus(distance.pow(2).dividedBy(convexityScale));
        return rawDistance.isNegative() ? convexDistance : convexDistance.negate();
    }

    /**
     * 累计值涵盖了固定的 {@code timeFrame}
     * 后延窗口，因此递归默认设置被关闭：在窗口起点前移之后，陈旧区间将重新根据保留的窗口进行计算，就像任何带窗口的指标一样。
     *
     * @return {@code false}
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return false;
    }

    @Override
    public int getCountOfUnstableBars() {
        return unstableBars;
    }

    private record Config(Indicator<Num> oscillatingIndicator, KalmanFilterIndicator smoothedIndicator,
            Indicator<Num> deltaFromNeutralIndicator, int timeFrame, Num decayFactor, Num decayFactorAtWindowLimit,
            Num convexityScale, Num zero, int unstableBars) {
    }
}
