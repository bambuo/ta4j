/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.named.conflict;

import org.ta4j.core.rules.FixedRule;
import org.ta4j.core.strategy.named.NamedStrategy;

/**
 * 有两种具体策略，它们的名称都是
 * {@code ConflictingStrategy}。它们位于每个默认扫描包之外，因此只有那些明确包含此包的扫描才会观察到这种冲突。
 */
public final class ConflictingStrategies {

    private ConflictingStrategies() {
    }

    /** 第一个持有者。 */
    public static final class First {

        private First() {
        }

        /** 第一个策略命名为 {@code ConflictingStrategy}。 */
        public static final class ConflictingStrategy extends NamedStrategy {

            private ConflictingStrategy() {
                super("ConflictingStrategy", new FixedRule(1), new FixedRule(2), 0);
            }
        }
    }

    /** 第二持有者。 */
    public static final class Second {

        private Second() {
        }

        /** 第二个策略命名为 {@code ConflictingStrategy} */
        public static final class ConflictingStrategy extends NamedStrategy {

            private ConflictingStrategy() {
                super("ConflictingStrategy", new FixedRule(1), new FixedRule(2), 0);
            }
        }
    }
}
