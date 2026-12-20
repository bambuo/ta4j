/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.util.List;

/**
 * 已弃用的兼容视图，包含已平仓和未平仓头寸。
 * <p>
 * 新代码应直接使用
 * {@link TradingRecord#getPositions()}、{@link TradingRecord#getOpenPositions()}
 * 和 {@link TradingRecord#getCurrentPosition()}。
 * </p>
 *
 * @since 0.22.2
 */
@Deprecated(since = "0.22.4")
public interface PositionLedger {

    /**
     * @return 已记录的已平仓头寸
     * @since 0.22.2
     */
    List<Position> getPositions();

    /**
     * @return 未平仓头寸
     * @since 0.22.2
     */
    List<Position> getOpenPositions();

    /**
     * @return 汇总后的净持仓
     * @since 0.22.2
     */
    Position getNetOpenPosition();
}
