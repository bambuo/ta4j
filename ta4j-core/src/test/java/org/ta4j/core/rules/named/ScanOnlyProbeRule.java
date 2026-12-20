/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules.named;

import java.util.Objects;

import org.ta4j.core.BarSeries;
import org.ta4j.core.TradingRecord;

/**
 * 测试规则仅针对 {@link NamedRule} 的类路径扫描默认包进行注册：它没有自注册静态初始化器，并且扫描过程在未初始化类的情况下进行。
 */
public final class ScanOnlyProbeRule extends NamedRule {

    public ScanOnlyProbeRule(BarSeries series, String... params) {
        super(ScanOnlyProbeRule.class, params);
        Objects.requireNonNull(series, "series");
    }

    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        return false;
    }
}
