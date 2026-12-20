/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria.drawdown;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.analysis.CashFlow;
import org.ta4j.core.analysis.PerformanceIndicator;
import org.ta4j.core.analysis.CumulativePnL;
import org.ta4j.core.num.Num;

/**
 * 用于在权益曲线上扫描降额的功能。
 * <p>
 * 提供的曲线通常属于 {@link CashFlow} 或 {@link CumulativePnL} 级别。
 * 扫描过程会沿着曲线进行，追踪峰值以及随后出现的最大回撤。可选地，损失程度可以用峰值作为参考来表示，或者以绝对值的形式呈现。
 *
 * @since 0.19
 */
public final class Drawdown {

    private Drawdown() {
    }

    /**
     * 返回给定权益曲线的最大<i>相对</i>亏损金额。
     *
     * @param series        K 线序列
     * @param tradingRecord 交易记录（可选，可能为 {@code null}）
     * @param curve         要扫描的权益曲线
     * @return 相对于峰值的最大回撤金额
     *
     * @since 0.19
     */
    public static Num amount(BarSeries series, TradingRecord tradingRecord, Indicator<Num> curve) {
        return amount(series, tradingRecord, curve, true);
    }

    /**
     * 返回从峰值到谷底之间的 K 线长度，即出现最大<i>相对</i>回撤的这段距离。
     *
     * @param series        K 线序列
     * @param tradingRecord 交易记录（可选，可能为 {@code null}）
     * @param curve         要扫描的权益曲线
     * @return 最大回撤对应的 K 线数量
     *
     * @since 0.19
     */
    public static Num length(BarSeries series, TradingRecord tradingRecord, Indicator<Num> curve) {
        return length(series, tradingRecord, curve, true);
    }

    /**
     * 返回给定权益曲线的最大回撤金额；
     *
     * @param series        K 线序列
     * @param tradingRecord 交易记录（可选，可能为 {@code null}）
     * @param curve         要扫描的权益曲线
     * @param relative      {@code true} 表示与峰值相关的回撤水平，{@code false} 则表示绝对数值。
     * @return 最大回撤金额
     *
     * @since 0.19
     */
    public static Num amount(BarSeries series, TradingRecord tradingRecord, Indicator<Num> curve, boolean relative) {
        return scan(series, tradingRecord, curve, relative).amount();
    }

    /**
     * 返回峰值与谷值之间、即最大回撤发生的那段 K 线长度。
     *
     * @param series        K 线序列
     * @param tradingRecord 交易记录（可选，可能为 {@code null}）
     * @param curve         要扫描的权益曲线
     * @param relative      {@code true} 表示与峰值相关的回撤水平，{@code false} 则表示绝对数值。
     * @return 最大回撤对应的 K 线数量
     *
     * @since 0.19
     */
    public static Num length(BarSeries series, TradingRecord tradingRecord, Indicator<Num> curve, boolean relative) {
        var numFactory = series.numFactory();
        var drawdownLength = scan(series, tradingRecord, curve, relative).length();
        return numFactory.numOf(drawdownLength);
    }

    private record Scan(Num amount, int length) {
    }

    private static Scan scan(BarSeries series, TradingRecord tradingRecord, Indicator<Num> curve, boolean relative) {
        var numFactory = series.numFactory();
        var zero = numFactory.zero();
        var peak = zero;
        var maxDrawdown = zero;
        var maxLength = 0;

        int begin;
        int end;
        if (curve instanceof PerformanceIndicator performanceCurve) {
            // 性能曲线的捕获窗口具有权威性：一个明确限定的曲线不得超出实时序列或记录范围，但明确限定的记录范围会缩小该范围。
            begin = performanceCurve.getBeginIndex();
            end = performanceCurve.getEndIndex();
            if (tradingRecord != null) {
                Integer explicitStartIndex = tradingRecord.getStartIndex();
                if (explicitStartIndex != null) {
                    begin = Math.max(begin, explicitStartIndex);
                }
                Integer explicitEndIndex = tradingRecord.getEndIndex();
                if (explicitEndIndex != null) {
                    end = Math.min(end, explicitEndIndex);
                }
            }
        } else {
            begin = tradingRecord == null ? series.getBeginIndex() : tradingRecord.getStartIndex(series);
            end = tradingRecord == null ? series.getEndIndex() : tradingRecord.getEndIndex(series);
        }

        // 长度是从扫描窗口的起始点开始测量的，而不是从曲线被捕获时可能已经移动的实时起始点开始测量的。
        int peakIndex = begin;
        // 如果为空，则报告[-1, -1]；从不读取负指数的曲线。
        if (begin >= 0 && begin <= end && (curve instanceof PerformanceIndicator || !series.isEmpty())) {
            if (curve instanceof PerformanceIndicator performanceCurve) {
                // 进入窗口的股价是第一个峰值：在窗口的第一根 K 线位置完成的交易，其后的股价会远离该峰值，而不是形成新的起始水平。缩小窗口的纪录则从之前的交易时段开始。
                peak = begin == performanceCurve.getBeginIndex() ? performanceCurve.getBaselineValue()
                        : curve.getValue(begin - 1);
                peakIndex = begin - 1;
            }
            for (long i = begin; i <= end; i++) {
                int index = (int) i;
                Num value = curve.getValue(index);
                // 与基线相连接的第一个时间档就是峰值本身：在它之前没有移动。
                if (value.isGreaterThan(peak) || (index == begin && value.isEqual(peak))) {
                    peak = value;
                    peakIndex = index;
                }
                var drop = relative ? peak.minus(value).dividedBy(peak) : peak.minus(value);
                if (drop.isGreaterThan(maxDrawdown)) {
                    maxDrawdown = drop;
                    maxLength = index - peakIndex;
                }
            }
        }

        return new Scan(maxDrawdown, maxLength);
    }

}