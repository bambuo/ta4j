/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.strategy;

import org.ta4j.core.rules.FixedRule;
import org.ta4j.core.strategy.named.NamedStrategy;

/**
 * 测试夹具在另一个包中运行时，其名称与 {@code NamedStrategyTest.TestUnregisterStrategy}
 * 相同。它从未被实例化，也没有静态初始化器，因此不会进行注册。{@link NamedStrategy#unregisterImplementation(Class)}
 * 不得仅因为此类名称相同就移除已注册的策略。
 */
public class TestUnregisterStrategy extends NamedStrategy {

    TestUnregisterStrategy() {
        super("TestUnregisterStrategy", new FixedRule(1), new FixedRule(2), 0);
    }
}
