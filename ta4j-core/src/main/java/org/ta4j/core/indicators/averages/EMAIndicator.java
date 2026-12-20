/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.averages;

import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

/**
 * 指数移动平均线（EMA）指标。
 *
 * <p>
 * EMA 为近期价格分配更高权重，因此比简单移动平均线更快地响应价格变化。平滑系数为 {@code 2 / (barCount + 1)}。
 *
 * <p>
 * <strong>NaN 处理：</strong>为避免 NaN 影响后续计算，输入指标为 NaN 时直接返回 NaN。若上一个 EMA 值为
 * NaN，则用当前输入值重新初始化 EMA，恢复计算。
 *
 * <p>
 * <strong>不稳定期：</strong>当索引小于 {@code beginIndex + barCount} 时，指标返回
 * {@link org.ta4j.core.num.NaN#NaN NaN}，以保证计算 EMA 时有足够的数据。不稳定期结束后，第一次计算以当前输入值作为
 * EMA 初值。
 *
 * @see <a href=
 *      "https://www.investopedia.com/terms/e/ema.asp">https://www.investopedia.com/terms/e/ema.asp</a>
 */
public class EMAIndicator extends AbstractEMAIndicator {

    /**
     * 构造方法。
     *
     * @param indicator 指标
     * @param barCount  EMA 计算周期
     */
    public EMAIndicator(Indicator<Num> indicator, int barCount) {
        super(indicator, barCount, (2.0 / (barCount + 1)));
    }

    @Override
    public int getCountOfUnstableBars() {
        return getBarCount();
    }
}
