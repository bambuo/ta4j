/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.strategies;

import org.apache.logging.log4j.LogManager;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Strategy;
import org.ta4j.core.indicators.helpers.DateTimeIndicator;
import org.ta4j.core.rules.MinuteOfHourRule;
import org.ta4j.core.strategy.named.NamedStrategy;

import java.util.ArrayList;
import java.util.List;

/**
 * 一种交易策略，根据特定时间点的分钟数来进出仓位。
 *
 * <p>
 * 该策略使用 {@link MinuteOfHourRule} 来根据序列中每根 K 线的小时分钟数（0-59）来确定进入和平仓信号。当 K
 * 线的小时分钟数与指定的进入分钟数匹配时，策略将进入头寸；当小时分钟数与指定的平仓分钟数匹配时，策略将平仓头寸。
 *
 * <p>
 * 该策略名称会自动生成为
 * {@code "MinuteOfHourStrategy_<entryMinute>_<exitMinute>"}（例如：“MinuteOfHourStrategy_15_45”）。
 *
 * <p>
 * 该策略适用于以更精细的粒度测试日内交易模式，例如在一小时内特定分钟级别的进平仓点。
 *
 * @since 0.19
 */
public final class MinuteOfHourStrategy extends NamedStrategy {

    static {
        registerImplementation(MinuteOfHourStrategy.class);
    }

    /**
     * 构建一个新的 MinuteOfHourStrategy，使用指定的开仓和平仓时间。
     *
     * @param series      要分析的 K 线序列
     * @param entryMinute 进入持仓的分钟数（0-59）
     * @param exitMinute  平仓的分钟数（0-59）
     * @throws IllegalArgumentException 如果系列值为空，如果 entryMinute 或 exitMinute 不在 0-59
     *                                  的范围内，或者如果 entryMinute 等于 exitMinute
     */
    public MinuteOfHourStrategy(BarSeries series, int entryMinute, int exitMinute) {
        super(NamedStrategy.buildLabel(MinuteOfHourStrategy.class, String.valueOf(entryMinute),
                String.valueOf(exitMinute)), new MinuteOfHourRule(new DateTimeIndicator(series), entryMinute),
                new MinuteOfHourRule(new DateTimeIndicator(series), exitMinute));
        if (entryMinute == exitMinute) {
            throw new IllegalArgumentException(
                    "Entry minute and exit minute must be different, but both were: " + entryMinute);
        }
    }

    /**
     * 根据字符串参数构建一个新的 MinuteOfHourStrategy。
     *
     * <p>
     * 两个字符串参数分别指定一小时内开仓和平仓的分钟数，取值为 0 至 59 的整数（含两端）。
     *
     * @param series 要分析的 K 线序列
     * @param params 数组包含[entryMinute, exitMinute]作为字符串
     * @throws IllegalArgumentException 如果 params 为 null，或者元素数量少于 2 个，或者包含无效的分钟值，或者
     *                                  entryMinute 等于 exitMinute，则执行此操作。
     */
    public MinuteOfHourStrategy(BarSeries series, String... params) {
        this(series, parseEntryMinute(params), parseExitMinute(params));
    }

    /**
     * 构建所有可能的策略组合，涵盖所有进平仓的分钟时间组合。
     *
     * <p>
     * 该方法为所有不同分钟的时间段（共 60×59=3540
     * 种）生成策略。其中，排除了那些进入和平仓时间相同的策略。如果任何策略的构建失败，系统会记录警告，并跳过该策略。
     *
     * @param series 要分析的 K 线序列
     * @return 所有有效 MinuteOfHourStrategy 排列的列表
     */
    public static List<Strategy> buildAllStrategyPermutations(BarSeries series) {
        List<String[]> permutations = new ArrayList<>();

        for (int entryMinute = 0; entryMinute < 60; entryMinute++) {
            for (int exitMinute = 0; exitMinute < 60; exitMinute++) {
                if (entryMinute != exitMinute) {
                    permutations.add(new String[] { String.valueOf(entryMinute), String.valueOf(exitMinute) });
                }
            }
        }

        return NamedStrategy.buildAllStrategyPermutations(series, permutations, MinuteOfHourStrategy::new,
                (params, error) -> {
                    String entry = params.length > 0 ? params[0] : "<missing>";
                    String exit = params.length > 1 ? params[1] : "<missing>";
                    LogManager.getLogger()
                            .warn("Failed to build strategy for entry minute {} and exit minute {} - {}", entry, exit,
                                    error.getMessage());
                });
    }

    private static int parseEntryMinute(String... params) {
        if (params == null) {
            throw new IllegalArgumentException("Params cannot be null");
        }
        if (params.length < 1) {
            throw new IllegalArgumentException(
                    "At least 2 parameters required (entryMinute, exitMinute), but got " + params.length);
        }
        try {
            int minute = Integer.parseInt(params[0]);
            if (minute < 0 || minute > 59) {
                throw new IllegalArgumentException("Invalid entry minute value: '" + params[0]
                        + "'. Valid values are integers in the range 0-59 (inclusive)");
            }
            return minute;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid entry minute value: '" + params[0]
                    + "'. Valid values are integers in the range 0-59 (inclusive)", e);
        }
    }

    private static int parseExitMinute(String... params) {
        if (params == null) {
            throw new IllegalArgumentException("Params cannot be null");
        }
        if (params.length < 2) {
            throw new IllegalArgumentException(
                    "At least 2 parameters required (entryMinute, exitMinute), but got " + params.length);
        }
        try {
            int minute = Integer.parseInt(params[1]);
            if (minute < 0 || minute > 59) {
                throw new IllegalArgumentException("Invalid exit minute value: '" + params[1]
                        + "'. Valid values are integers in the range 0-59 (inclusive)");
            }
            return minute;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid exit minute value: '" + params[1]
                    + "'. Valid values are integers in the range 0-59 (inclusive)", e);
        }
    }
}
