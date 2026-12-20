/*
 * SPDX-License-Identifier: MIT
 */
package ta4jtest.external;

import java.util.concurrent.atomic.AtomicInteger;

import org.ta4j.core.TradingRecord;
import org.ta4j.core.rules.AbstractRule;

/**
 * {@code org.ta4j.core} 之外的规则类型，用于检查不可信的描述符无法加载它们。
 */
public final class ExternalRules {

    /** {@link UntrustedProbe} 的初始计数。 */
    public static final AtomicInteger PROBE_INITIALIZATIONS = new AtomicInteger();

    private ExternalRules() {
    }

    /** 从未通过可信路径恢复，因此必须保持未初始化状态 */
    public static final class UntrustedProbe extends AbstractRule {

        static {
            PROBE_INITIALIZATIONS.incrementAndGet();
        }

        public UntrustedProbe() {
        }

        @Override
        public boolean isSatisfied(int index, TradingRecord tradingRecord) {
            return true;
        }
    }

    /** 通过可信的 API 恢复合法的自定义规则 */
    public static final class TrustedRule extends AbstractRule {

        public TrustedRule() {
        }

        @Override
        public boolean isSatisfied(int index, TradingRecord tradingRecord) {
            return true;
        }
    }
}
