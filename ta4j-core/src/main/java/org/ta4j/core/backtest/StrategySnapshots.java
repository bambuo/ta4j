/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import java.util.Objects;

import org.ta4j.core.BaseStrategy;
import org.ta4j.core.Strategy;
import org.ta4j.core.rules.RuleCopies;

/**
 * 包本地策略快照支持由回测结果和规模指标共享，这些指标会显示 {@link Strategy} 引用。
 */
final class StrategySnapshots {

    private StrategySnapshots() {
    }

    static Strategy copy(Strategy strategy) {
        Strategy source = Objects.requireNonNull(strategy, "strategy");
        if (source.getClass() != BaseStrategy.class) {
            // 将子类或自定义策略重构为 BaseStrategy 会删除其已覆盖的开仓/平仓/操作行为，因此请保留原始版本。
            return source;
        }
        return new BaseStrategy(source.getName(), RuleCopies.copy(source.getEntryRule()),
                RuleCopies.copy(source.getExitRule()), source.getUnstableBars(), source.getStartingType());
    }
}
