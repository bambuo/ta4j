/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.strategies;

import org.apache.logging.log4j.LogManager;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Strategy;
import org.ta4j.core.indicators.helpers.DateTimeIndicator;
import org.ta4j.core.rules.HourOfDayRule;
import org.ta4j.core.strategy.named.NamedStrategy;

import java.util.ArrayList;
import java.util.List;

/**
 * 一种根据一天中的特定时间进平仓的交易策略。
 *
 * <p>
 * 该策略使用 {@link HourOfDayRule} 来根据序列中每根 K 线在一天中的小时（0-23）来确定进入和平仓信号。当 K
 * 线在一天中的小时与指定的进入小时匹配时，策略将进入头寸；当 K 线在一天中的小时与指定的平仓小时匹配时，策略将平仓头寸。
 *
 * <p>
 * 该策略名称会自动生成为
 * {@code "HourOfDayStrategy_<entryHour>_<exitHour>"}（例如：“HourOfDayStrategy_9_17”）。
 *
 * <p>
 * 该策略适用于测试日内交易模式，例如市场开盘/收盘效应或不同时区的特定交易时段。
 *
 * @since 0.19
 */
public final class HourOfDayStrategy extends NamedStrategy {

    static {
        registerImplementation(HourOfDayStrategy.class);
    }

    /**
     * 构造一个新的 HourOfDayStrategy，并指定进入和平仓时间。
     *
     * @param series    要分析的 K 线序列
     * @param entryHour 进入持仓的日期时间（0-23）
     * @param exitHour  在一天中的特定时间（0-23）平仓
     * @throws IllegalArgumentException 如果系列值为空，或者 entryHour 或 exitHour 的值不在 0-23
     *                                  的范围内，或者 entryHour 等于 exitHour
     */
    public HourOfDayStrategy(BarSeries series, int entryHour, int exitHour) {
        super(NamedStrategy.buildLabel(HourOfDayStrategy.class, String.valueOf(entryHour), String.valueOf(exitHour)),
                new HourOfDayRule(new DateTimeIndicator(series), entryHour),
                new HourOfDayRule(new DateTimeIndicator(series), exitHour));
        if (entryHour == exitHour) {
            throw new IllegalArgumentException(
                    "Entry hour and exit hour must be different, but both were: " + entryHour);
        }
    }

    /**
     * 根据字符串参数构建一个新的 HourOfDayStrategy。
     *
     * <p>
     * 两个字符串参数分别指定每天开仓和平仓的小时数，取值为 0 至 23 的整数（含两端）。
     *
     * @param series 要分析的 K 线序列
     * @param params 数组包含[entryHour, exitHour]作为字符串
     * @throws IllegalArgumentException 如果参数 is 为 null，元素数量少于 2 个，小时值无效，或者 entryHour
     *                                  等于 exitHour。
     */
    public HourOfDayStrategy(BarSeries series, String... params) {
        this(series, parseEntryHour(params), parseExitHour(params));
    }

    /**
     * 针对所有进入和平仓时间组合，构建所有可能的策略排列。
     *
     * <p>
     * 为一天中所有不同的小时对生成策略（24 × 23 = 552 个策略），排除开仓和平仓小时相同的组合。若某个策略构建失败，则记录警告并跳过该策略。
     *
     * @param series 要分析的 K 线序列
     * @return 所有有效 HourOfDayStrategy 排列的列表
     */
    public static List<Strategy> buildAllStrategyPermutations(BarSeries series) {
        List<String[]> permutations = new ArrayList<>();

        for (int entryHour = 0; entryHour < 24; entryHour++) {
            for (int exitHour = 0; exitHour < 24; exitHour++) {
                if (entryHour != exitHour) {
                    permutations.add(new String[] { String.valueOf(entryHour), String.valueOf(exitHour) });
                }
            }
        }

        return NamedStrategy.buildAllStrategyPermutations(series, permutations, HourOfDayStrategy::new,
                (params, error) -> {
                    String entry = params.length > 0 ? params[0] : "<missing>";
                    String exit = params.length > 1 ? params[1] : "<missing>";
                    LogManager.getLogger()
                            .warn("Failed to build strategy for entry hour {} and exit hour {} - {}", entry, exit,
                                    error.getMessage());
                });
    }

    private static int parseEntryHour(String... params) {
        if (params == null) {
            throw new IllegalArgumentException("Params cannot be null");
        }
        if (params.length < 1) {
            throw new IllegalArgumentException(
                    "At least 2 parameters required (entryHour, exitHour), but got " + params.length);
        }
        try {
            int hour = Integer.parseInt(params[0]);
            if (hour < 0 || hour > 23) {
                throw new IllegalArgumentException("Invalid entry hour value: '" + params[0]
                        + "'. Valid values are integers in the range 0-23 (inclusive)");
            }
            return hour;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid entry hour value: '" + params[0]
                    + "'. Valid values are integers in the range 0-23 (inclusive)", e);
        }
    }

    private static int parseExitHour(String... params) {
        if (params == null) {
            throw new IllegalArgumentException("Params cannot be null");
        }
        if (params.length < 2) {
            throw new IllegalArgumentException(
                    "At least 2 parameters required (entryHour, exitHour), but got " + params.length);
        }
        try {
            int hour = Integer.parseInt(params[1]);
            if (hour < 0 || hour > 23) {
                throw new IllegalArgumentException("Invalid exit hour value: '" + params[1]
                        + "'. Valid values are integers in the range 0-23 (inclusive)");
            }
            return hour;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid exit hour value: '" + params[1]
                    + "'. Valid values are integers in the range 0-23 (inclusive)", e);
        }
    }
}
