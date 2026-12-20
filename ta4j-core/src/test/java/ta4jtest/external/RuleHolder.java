/*
 * SPDX-License-Identifier: MIT
 */
package ta4jtest.external;

import org.ta4j.core.BarSeries;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.rules.named.NamedRule;

/** 在 ta4j 之外保留了一个嵌套的 {@link NamedRule}；测试其注册情况。 */
public final class RuleHolder {

    private RuleHolder() {
    }

    /** 在偶数索引上满意 */
    public static final class RegisteredRule extends NamedRule {

        RegisteredRule() {
            super(RegisteredRule.class);
        }

        public RegisteredRule(BarSeries series, String... parameters) {
            super(RegisteredRule.class, parameters);
        }

        public static RegisteredRule create() {
            return new RegisteredRule();
        }

        @Override
        public boolean isSatisfied(int index, TradingRecord tradingRecord) {
            return index % 2 == 0;
        }
    }

    /** 用字面量'$'表示，因此其二进制名称具有歧义。 */
    public static final class Dollar$Rule extends NamedRule {

        Dollar$Rule() {
            super(Dollar$Rule.class);
        }

        public Dollar$Rule(BarSeries series, String... parameters) {
            super(Dollar$Rule.class, parameters);
        }

        public static Dollar$Rule create() {
            return new Dollar$Rule();
        }

        @Override
        public boolean isSatisfied(int index, TradingRecord tradingRecord) {
            return index % 2 == 1;
        }
    }
}
