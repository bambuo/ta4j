/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.statistics;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * Z 分数指标。
 *
 * <p>
 * 计算一个观测值相对于参考均值和标准差的z 分数：
 *
 * <pre>
 * z = deviation / standardDeviation
 * </pre>
 *
 * <p>
 * 输入数据以指标的形式提供，因此调用者可以插入任何偏差定义（例如，{@code price - SMA}）以及任何标准差定义。当标准差为零或任一输入为
 * {@code NaN} 时，z 分数将不会被定义。
 *
 * @see <a href="https://en.wikipedia.org/wiki/Standard_score">Wikipedia:
 *      标准分数</a>
 * @since 0.22.3
 */
public class ZScoreIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> deviationIndicator;
    private final Indicator<Num> standardDeviationIndicator;

    /**
     * 构造方法。
     *
     * @param deviationIndicator         与参考均值的偏差（例如 {@code value - mean}）
     * @param standardDeviationIndicator 观测集的标准差
     * @since 0.22.3
     */
    public ZScoreIndicator(Indicator<Num> deviationIndicator, Indicator<Num> standardDeviationIndicator) {
        super(deviationIndicator, standardDeviationIndicator);
        this.deviationIndicator = deviationIndicator;
        this.standardDeviationIndicator = standardDeviationIndicator;
    }

    /**
     * 该模型能够生成一个与指标自身历史窗口相关的因果滚动Z 分数。
     *
     * <pre>
     * z[i] = (x[i] - mean(x[i - barCount + 1 .. i])) / populationStdev(x[i - barCount + 1 .. i])
     * </pre>
     *
     * <p>
     * 窗口在评估的 K 线处结束，因此z 分数不使用未来的数据。它将具有不同单位的指标放在相同的尺度上，例如作为组合器的输入。在源数据达到
     * {@code barCount} 稳定值之前，所有值都保持为 {@code NaN}，并且当窗口具有未定义的值或零偏差时也是如此。每根 K
     * 线的连续读取成本为O(1)。
     *
     * @param indicator 来源指标
     * @param barCount  trailing 窗口（至少 2 个）
     * @return {@code indicator} 的滚动Z 分数
     * @since 0.30.2
     */
    public static ZScoreIndicator ofRolling(Indicator<Num> indicator, int barCount) {
        if (indicator == null) {
            throw new NullPointerException("indicator must not be null");
        }
        if (barCount < 2) {
            throw new IllegalArgumentException("barCount must be >= 2");
        }
        return new ZScoreIndicator(
                BinaryOperationIndicator.difference(indicator, new SMAIndicator(indicator, barCount)),
                new StandardDeviationIndicator(indicator, barCount));
    }

    /**
     * 在请求的索引处计算指标值。
     */
    @Override
    protected Num calculate(int index) {
        BarSeries series = getBarSeries();
        if (series == null || index < series.getBeginIndex()) {
            return NaN.NaN;
        }
        if (index < series.getBeginIndex() + getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num deviation = deviationIndicator.getValue(index);
        Num standardDeviation = standardDeviationIndicator.getValue(index);
        if (!Num.isFinite(deviation) || !Num.isFinite(standardDeviation) || standardDeviation.isZero()) {
            return NaN.NaN;
        }
        Num score = deviation.dividedBy(standardDeviation);
        return Num.isFinite(score) ? score : NaN.NaN;
    }

    /**
     * 返回在数值变得可靠之前所需的不稳定 K 线的数量。
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(deviationIndicator.getCountOfUnstableBars(),
                standardDeviationIndicator.getCountOfUnstableBars());
    }

    /**
     * 返回此组件的字符串表示形式。
     */
    @Override
    public String toString() {
        return getClass().getSimpleName() + " deviation: " + deviationIndicator + " std: " + standardDeviationIndicator;
    }

}
