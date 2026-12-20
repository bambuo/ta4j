/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.reports;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Strategy;
import org.ta4j.core.TradingRecord;

/**
 * 用于生成交易报告的通用接口。
 *
 * @param <T> 要生成的报告类型
 */
public interface ReportGenerator<T> {

    /**
     * 根据 {@code tradingRecord} 生成报告。
     *
     * @param tradingRecord 交易记录（不为空）
     * @param series        K 线序列（非空）
     * @return 生成的报告
     */
    T generate(Strategy strategy, TradingRecord tradingRecord, BarSeries series);
}
