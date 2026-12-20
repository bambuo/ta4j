/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.strategies;

import org.apache.logging.log4j.LogManager;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Strategy;
import org.ta4j.core.indicators.helpers.DateTimeIndicator;
import org.ta4j.core.rules.DayOfWeekRule;
import org.ta4j.core.strategy.named.NamedStrategy;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.List;

/**
 * 一种基于一周中的特定日期来进出仓位的交易策略。
 *
 * <p>
 * 该策略使用 {@link DayOfWeekRule} 来根据序列中每根 K 线的星期几来确定开仓和平仓信号。当 K
 * 线的星期几与指定的开仓日期匹配时，策略将进入头寸；当星期几与指定的平仓日期匹配时，策略将平仓头寸。
 *
 * <p>
 * 该策略名称会自动生成为
 * {@code "DayOfWeekStrategy_<entryDay>_<exitDay>"}（例如：“DayOfWeekStrategy_MONDAY_FRIDAY”）。
 *
 * <p>
 * 该策略适用于测试交易日效应，例如在某些市场中观察到的“周一效应”或“周五效应”。
 *
 * @since 0.19
 */
public class DayOfWeekStrategy extends NamedStrategy {

    static {
        registerImplementation(DayOfWeekStrategy.class);
    }

    /**
     * 构建一个具有指定进出仓日期的新 DayOfWeekStrategy。
     *
     * @param series         要分析的 K 线序列
     * @param entryDayOfWeek 进入持仓的星期几
     * @param exitDayOfWeek  平仓的日期
     * @throws IllegalArgumentException 如果系列为空，或者 entryDayOfWeek 等于 exitDayOfWeek
     */
    public DayOfWeekStrategy(BarSeries series, DayOfWeek entryDayOfWeek, DayOfWeek exitDayOfWeek) {
        super(NamedStrategy.buildLabel(DayOfWeekStrategy.class, entryDayOfWeek.name(), exitDayOfWeek.name()),
                new DayOfWeekRule(new DateTimeIndicator(series), entryDayOfWeek),
                new DayOfWeekRule(new DateTimeIndicator(series), exitDayOfWeek));
    }

    /**
     * 根据字符串参数构建一个新的 DayOfWeekStrategy。
     *
     * <p>
     * 参数应为两个字符串，分别代表交易的进入日和平仓日。有效值包括：MONDAY、TUESDAY、WEDNESDAY、THURSDAY、FRIDAY、SATURDAY、SUNDAY（注意大小写）。
     *
     * @param series 要分析的 K 线序列
     * @param params 数组包含[entryDayOfWeek, exitDayOfWeek]作为字符串
     * @throws IllegalArgumentException 如果 params 为 null，元素数量少于 2
     *                                  个，或者包含无效的日期名称，则执行此操作。
     */
    public DayOfWeekStrategy(BarSeries series, String... params) {
        this(series, parseEntryDayOfWeek(params), parseExitDayOfWeek(params));
    }

    /**
     * 构建所有可能的策略组合，涵盖所有进平仓的日期组合。
     *
     * <p>
     * 该方法为一周中不同日期的所有货币对生成策略（共 7×6=42
     * 种策略）。其中，仅排除那些进入日和平仓日相同的策略。如果任何策略的构建失败，系统会记录警告，并跳过该策略。
     *
     * @param series 要分析的 K 线序列
     * @return 所有有效 DayOfWeekStrategy 排列的列表
     */
    public static List<Strategy> buildAllStrategyPermutations(BarSeries series) {
        List<String[]> permutations = new ArrayList<>();

        for (DayOfWeek entryDay : DayOfWeek.values()) {
            for (DayOfWeek exitDay : DayOfWeek.values()) {
                if (entryDay != exitDay) {
                    permutations.add(new String[] { entryDay.name(), exitDay.name() });
                }
            }
        }

        return NamedStrategy.buildAllStrategyPermutations(series, permutations, DayOfWeekStrategy::new,
                (params, error) -> {
                    String entry = params.length > 0 ? params[0] : "<missing>";
                    String exit = params.length > 1 ? params[1] : "<missing>";
                    LogManager.getLogger()
                            .warn("Failed to build strategy for entry day {} and exit day {} - {}", entry, exit,
                                    error.getMessage());
                });
    }

    private static DayOfWeek parseEntryDayOfWeek(String... params) {
        if (params == null) {
            throw new IllegalArgumentException("Params cannot be null");
        }
        if (params.length < 1) {
            throw new IllegalArgumentException(
                    "At least 2 parameters required (entryDayOfWeek, exitDayOfWeek), but got " + params.length);
        }
        try {
            return DayOfWeek.valueOf(params[0]);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid entry DayOfWeek value: '" + params[0]
                    + "'. Valid values are: MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY", e);
        }
    }

    private static DayOfWeek parseExitDayOfWeek(String... params) {
        if (params == null) {
            throw new IllegalArgumentException("Params cannot be null");
        }
        if (params.length < 2) {
            throw new IllegalArgumentException(
                    "At least 2 parameters required (entryDayOfWeek, exitDayOfWeek), but got " + params.length);
        }
        try {
            return DayOfWeek.valueOf(params[1]);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid exit DayOfWeek value: '" + params[1]
                    + "'. Valid values are: MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY", e);
        }
    }
}
