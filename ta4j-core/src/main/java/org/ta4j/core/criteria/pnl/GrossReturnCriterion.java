/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.pnl;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.num.Num;

/**
 * 投资收益率分析指标
 *
 * <p>
 * 计算持仓的总收益，其中不包括从计算中扣除的交易成本。输出格式由构造方法中指定的 {@link ReturnRepresentation} 或
 * {@link org.ta4j.core.criteria.ReturnRepresentationPolicy} 的全局默认值控制。
 *
 * <p>
 * 例如，实现+12%的收益率：
 * <ul>
 * <li>乘法形式：1.12（包括基数和增长因子）
 * <li>十进制：0.12（不包括基数和小数部分）
 * <li>百分比：12.0（百分比值）
 * <li>LOG：ln(1.12) ≈ 0.113（对数收益率）
 * </ul>
 *
 * <p>
 * 提供的 {@link Position position(s)} 在 {@link BarSeries series} 上的收益率。
 *
 * @see ReturnRepresentation
 * @see org.ta4j.core.criteria.ReturnRepresentationPolicy
 */
public class GrossReturnCriterion extends AbstractReturnCriterion {

    public GrossReturnCriterion() {
        super();
    }

    public GrossReturnCriterion(ReturnRepresentation representation) {
        super(representation);
    }

    @Deprecated(since = "0.24.0")
    public GrossReturnCriterion(boolean addBase) {
        super(addBase);
    }

    @Override
    protected Num calculateReturn(BarSeries series, Position position) {
        return position.getGrossReturn(series);
    }

}
