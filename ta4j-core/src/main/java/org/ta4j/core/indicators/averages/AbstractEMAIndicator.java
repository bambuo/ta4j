/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.RecursiveCachedIndicator;
import org.ta4j.core.num.Num;

import static org.ta4j.core.num.NaN.NaN;

/**
 * 指数移动平均线各实现共用的基类。
 *
 * <p>
 * 遇到无效数据时，避免 NaN 影响后续计算。输入为 NaN 时立即返回 NaN。若上一次结果为 NaN，则用当前输入值重新初始化指标，恢复计算。
 *
 * <p>
 * 对于有容量限制的滚动序列，即使窗口起点前移，递推计算也会继续。 保留的缓存值包含完整历史的影响。每追加一根 K
 * 线，就从缓存中的前一个值继续递推。因此结果与无界序列一致，且每根 K
 * 线的计算成本不受容量上限影响。只有前一个值不在缓存中时（例如刚创建指标，或缓存失效后首次读取），才从保留区间的起点重新初始化递推。此时，从该起点算起的不稳定期内返回预热值（{@code NaN}），与从此处开始的无界序列相同。预热期从递推初值所在位置起算，因此只要递推连续，即使窗口长度小于预热期，先前的预热进度也会保留。预热期间同样会读取源指标，以免嵌套递推在均值稳定前丢失最初的原始输入。
 */
public abstract class AbstractEMAIndicator extends RecursiveCachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final int barCount;
    private final transient Num multiplier;
    /**
     * 当前递推链的起始索引，即上一次因缺少前一个缓存值而初始化递推时的窗口起点。从该处计算预热期，因此窗口前移后连续递推仍可保留完整历史的预热进度。
     */
    private volatile transient int chainStartIndex = getBarSeries().getBeginIndex();

    /**
     * 构造方法。
     *
     * @param indicator  输入指标 {@link Indicator}
     * @param barCount   计算周期
     * @param multiplier 乘数
     * @throws IllegalArgumentException 如果 {@code barCount < 1} 或 {@code multiplier}
     *                                  不是有限的
     */
    protected AbstractEMAIndicator(Indicator<Num> indicator, int barCount, double multiplier) {
        super(validatedSource(indicator, barCount, multiplier));
        this.indicator = indicator;
        this.barCount = barCount;
        this.multiplier = getBarSeries().numFactory().numOf(multiplier);
    }

    private static Indicator<Num> validatedSource(Indicator<Num> indicator, int barCount, double multiplier) {
        if (barCount < 1 || !Double.isFinite(multiplier)) {
            throw new IllegalArgumentException("barCount must be >= 1 and multiplier finite");
        }
        return indicator;
    }

    @Override
    protected Num calculate(int index) {
        for (int attempt = 0;; attempt++) {
            if (seriesChangeRetriesExhausted(attempt)) {
                return NaN;
            }
            int beginIndex = getBarSeries().getBeginIndex();
            if (beginIndex < 0) {
                // 空序列：没有可供种子或递归的 K 线。
                return NaN;
            }
            Num value;
            if (index < beginIndex) {
                // 保留已消耗的头部信息，包括一个终端值，以及从保留的缓存前置头中延续下来的头部信息。如果没有这些，移除的索引别名不得预先填充后续的 K
                // 线，也不得将新链中的预热锚点移至已移除的历史中。
                boolean consumedHead = beginIndex == getBarSeries().getEndIndex()
                        || getCachedValueOrNull(beginIndex) != null || getCachedValueOrNull(beginIndex - 1) != null;
                value = consumedHead ? getValue(beginIndex) : seed(beginIndex);
            } else {
                Num predecessor = index == beginIndex ? getCachedValueOrNull(index - 1) : getValue(index - 1);
                value = predecessor == null ? seed(index) : continueChain(index, predecessor);
            }
            if (getBarSeries().getBeginIndex() == beginIndex) {
                return value;
            }
            // 在计算该值时，头部已经向前移动，因此其前一个或原始数据可能来自现在已被移除的数据。重新尝试计算新的头部值：该值将是该头部的延续或重新生成的数据，而不是两者的混合。
        }
    }

    private Num seed(int index) {
        // 没有保留的前身：链在保留的头部处（重新）播种。
        chainStartIndex = index;
        Num current = indicator.getValue(index);
        if (getCountOfUnstableBars() > 0) {
            return NaN;
        }
        // 通过 initialValue 扩展点来启动递归，而不是将 getValue（索引-1）纳入已删除的历史记录或自递归中。
        return Num.isFinite(current) ? initialValue(index, current) : NaN;
    }

    private Num continueChain(int index, Num prevValue) {
        // 即使在平均值仍然不稳定时，也应在原始数据离开移动窗口之前处理递归输入。
        Num current = indicator.getValue(index);
        if (index < (long) chainStartIndex + getCountOfUnstableBars()) {
            // 预热时间是从链的种子位置开始计算的，而不是从当前头部开始计算。即使窗口时间较短，从旧头部延续下来的链仍然会保持其完整的预热时间。
            return NaN;
        }

        // 检查当前值中是否存在 NaN
        if (!Num.isFinite(current)) {
            return NaN;
        }

        if (!Num.isFinite(prevValue)) {
            // 优雅的恢复：当前一个值等于 NaN 时，重置为当前值。这样可以避免对后续的值造成污染。
            return initialValue(index, current);
        }

        // 标准 EMA 计算
        try {
            Num value = prevValue.plus(current.minus(prevValue).multipliedBy(multiplier));
            // A NaN 结果允许下一个有限的输入重新开始流程
            return Num.isFinite(value) ? value : NaN;
        } catch (ArithmeticException unrepresentable) {
            // 活跃的 MathContext 无法表示中间结果或结果，例如，RoundingMode 表示的差值可能需要四舍五入。
            return NaN;
        }
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount;
    }

    public int getBarCount() {
        return barCount;
    }

    /**
     * 返回预热后或 NaN 重置后首次使用的值。
     *
     * @param index   当前索引
     * @param current 当前源值
     * @return 初始 EMA 值
     * @since 0.22.9
     */
    protected Num initialValue(int index, Num current) {
        return current;
    }

}
