/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import org.ta4j.core.rules.named.NamedRule;

/**
 * 仅用于测试的命名规则，必须位于默认扫描包（{@code org.ta4j.core.rules.named}）之外，因此声明其不存在的注册表查找与扫描顺序无关。
 */
public class TestUnregisterRule extends NamedRule {

    private final ClosePredicate closePredicate;

    public TestUnregisterRule(ClosePredicate closePredicate) {
        super(TestUnregisterRule.class, closePredicate.name());
        this.closePredicate = closePredicate;
    }

    public TestUnregisterRule(String... parameters) {
        this(ClosePredicate.valueOf(parameters[0]));
    }

    @Override
    public boolean isSatisfied(int index, org.ta4j.core.TradingRecord tradingRecord) {
        return closePredicate == ClosePredicate.ALWAYS;
    }

    public enum ClosePredicate {
        ALWAYS
    }
}
