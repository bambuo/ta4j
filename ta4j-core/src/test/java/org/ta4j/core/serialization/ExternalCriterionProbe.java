/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.serialization;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * Criterion outside {@code org.ta4j.core.criteria}，用于记录反序列化初始化或构造时的情况。测试只能通过
 * {@code ExternalCriterionProbe.class} 和 {@link Probe}
 * 引用此类，因此除非在反序列化过程中初始化，否则它保持未初始化状态。
 */
public final class ExternalCriterionProbe implements AnalysisCriterion {

    static {
        Probe.initialized = true;
    }

    public ExternalCriterionProbe() {
        Probe.constructed = true;
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        return series.numFactory().zero();
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        return series.numFactory().zero();
    }

    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }

    static final class Probe {

        static boolean initialized;
        static boolean constructed;

        private Probe() {
        }
    }
}
