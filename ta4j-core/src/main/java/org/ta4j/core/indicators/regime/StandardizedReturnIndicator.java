/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.regime;

import java.util.Objects;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.LogReturnIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 一根 K 线的对数收益率除以其之前的实现波动率。
 *
 * <pre>
 * value[i] = ln(price[i] / price[i - 1]) / RV[i - 1]
 * </pre>
 *
 * <p>
 * 波动率窗口在回归点前一栏结束，因此冲击与之前的波动率相比，而不是被自身所减弱。在稳定的波动率机制下，这些数值的变异系数大致为单位，这使得它们成为像
 * {@link org.ta4j.core.indicators.forecast.ChangePointProbabilityIndicator}
 * 这样的变化点模型的无尺度输入。 默认窗口为 60 根 K 线。在预热期间（即 {@code volatilityBarCount + 1} 根 K
 * 线），当收益率未定义，且之前的波动率未定义或为零时，数值为 {@code NaN}。在之前波动率为正的情况下，价格保持不变则视为有效的零值。
 *
 * @since 0.30.2
 */
@SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW", justification = "Fail-fast parameter validation is a documented constructor contract; subclassing remains supported.")
public class StandardizedReturnIndicator extends CachedIndicator<Num> {

    /** 默认实现的波动率窗口。 */
    public static final int DEFAULT_VOLATILITY_BAR_COUNT = 60;

    private final Indicator<Num> priceIndicator;
    private final int volatilityBarCount;
    private final transient LogReturnIndicator logReturn;
    private final transient RealizedVolatilityIndicator volatility;

    /**
     * 创建具有 60 根 K 线波动窗口的标准化收盘价收益率。
     *
     * @param series K 线序列
     * @since 0.30.2
     */
    public StandardizedReturnIndicator(BarSeries series) {
        this(new ClosePriceIndicator(series), DEFAULT_VOLATILITY_BAR_COUNT);
    }

    /**
     * 创建价格指标的标准化收益率。
     *
     * @param priceIndicator     正向价格来源
     * @param volatilityBarCount 实现波动窗口（至少 2 个）
     * @since 0.30.2
     */
    public StandardizedReturnIndicator(Indicator<Num> priceIndicator, int volatilityBarCount) {
        super(Objects.requireNonNull(priceIndicator, "priceIndicator must not be null"));
        if (volatilityBarCount < 2) {
            throw new IllegalArgumentException("volatilityBarCount must be >= 2");
        }
        this.priceIndicator = priceIndicator;
        this.volatilityBarCount = volatilityBarCount;
        this.logReturn = new LogReturnIndicator(priceIndicator);
        this.volatility = new RealizedVolatilityIndicator(priceIndicator, volatilityBarCount);
    }

    @Override
    protected Num calculate(int index) {
        if (index < getBarSeries().getBeginIndex() + getCountOfUnstableBars()) {
            return NaN.NaN;
        }
        Num currentReturn = logReturn.getValue(index);
        Num previousVolatility = volatility.getValue(index - 1);
        if (!Num.isFinite(currentReturn) || !Num.isFinite(previousVolatility) || !previousVolatility.isPositive()) {
            return NaN.NaN;
        }
        Num standardized = currentReturn.dividedBy(previousVolatility);
        return Num.isFinite(standardized) ? standardized : NaN.NaN;
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.30.2
     */
    @Override
    public int getCountOfUnstableBars() {
        return volatility.getCountOfUnstableBars() + 1;
    }

    /**
     * @return 价格来源
     * @since 0.30.2
     */
    public Indicator<Num> getPriceIndicator() {
        return priceIndicator;
    }

    /**
     * @return 实际波动率窗口
     * @since 0.30.2
     */
    public int getVolatilityBarCount() {
        return volatilityBarCount;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " volatilityBarCount: " + volatilityBarCount;
    }
}
