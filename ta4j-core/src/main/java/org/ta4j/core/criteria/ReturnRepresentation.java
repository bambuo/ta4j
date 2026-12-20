/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.num.Num;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;

/**
 * 规范了基于百分比/收益率的分析指标对用户的展示方式。
 * <p>
 * Ta4j 通过乘法总收益来进行内部计算（{@code 1.12} 值表示+12%的收益，{@code 0.85} 值表示-15%的亏损）。
 * {@code ReturnRepresentation} 定义了如何将该内部值返回给调用者。全局默认设置可以通过
 * {@link ReturnRepresentationPolicy}
 * 进行覆盖，或者通过将表示传递给相关的分析指标构造方法来实现。所有转换辅助函数都会自动使用提供的 {@code Num} 参数中的
 * {@link org.ta4j.core.num.NumFactory}，以确保数值实现的一致性。
 * <p>
 * <b>使用示例：</b>
 * <ul>
 * <li><b>从总收益率（以 1 为基础）</b>开始：当您有一个乘法总收益率时，使用
 * {@link #toRepresentationFromTotalReturn(Num)}（例如，对于+12%的收益率，使用
 * {@code 1.12}）。这通常用于计算汇总收益率的分析指标分类。
 * <li><b>从收益率（以 0 为基础）</b>开始：当使用算术收益率时，使用
 * {@link #toRepresentationFromRateOfReturn(Num)}（例如，对于+12%的收益，使用 {@code 0.12}）。
 * 在格式化算术收益率时，{@link org.ta4j.core.analysis.Returns}
 * 会使用这一参数；在转换比率输出时，则由产生比率的分析指标（例如
 * {@link VersusEnterAndHoldCriterion}、{@link org.ta4j.core.criteria.drawdown.ReturnOverMaxDrawdownCriterion}）来使用。
 * <li><b>从对数收益率</b>开始：当存在对数收益率时，使用
 * {@link #toRepresentationFromLogReturn(Num)}（例如，对于+12%的收益，使用
 * {@code ln(1.12) ≈ 0.113}）。 这是用于风险分析指标，如 {@link ValueAtRiskCriterion} 和
 * {@link ExpectedShortfallCriterion} 的。
 * </ul>
 * <p>
 * <b>产生比率的分析指标：</b>
 * 产生比率或百分比的指标（例如，{@link VersusEnterAndHoldCriterion}、{@link org.ta4j.core.criteria.drawdown.ReturnOverMaxDrawdownCriterion}、{@link PositionsRatioCriterion}）使用
 * {@link #toRepresentationFromRateOfReturn(Num)} 来转换比率输出。例如，0.5 的比率（比之前好
 * 50%）可以表示为：
 * <ul>
 * <li>DECIMAL: 0.5
 * <li>PERCENTAGE: 50.0
 * <li>MULTIPLICATIVE: 1.5 (1 + 0.5)
 * </ul>
 * 请查看每个产生比率的分析指标的 javadoc，了解具体的示例。
 *
 * @see org.ta4j.core.analysis.Returns
 * @see ReturnRepresentationPolicy
 * @see VersusEnterAndHoldCriterion
 * @since 0.20
 */
public enum ReturnRepresentation {

    /**
     * 乘法收益率（包括基数）。一个 {@code 0%} 的移动由 {@code 1.0} 表示，而 {@code +12%} 则由 {@code 1.12}
     * 表示。这种格式表示增长因子，其中数值需要相乘以计算最终结果。
     */
    MULTIPLICATIVE(true),

    /**
     * decimal 收益（不包括基础收益）。一个 {@code 0%} 的移动由 {@code 0.0} 表示，而 {@code +12%} 则由
     * {@code 0.12} 表示。这种格式将收益表示为一个小数形式。
     */
    DECIMAL(false),

    /**
     * 百分比值。{@code 0%} 的变动用 {@code 0.0} 表示，{@code +5%} 的上涨用 {@code 5.0} 表示，而
     * {@code -15%} 的下跌则用 {@code -15.0} 表示。 此表示方式将收益率乘以 100，以便直观地显示百分比。
     */
    PERCENTAGE(false),

    /**
     * 对数收益率（自然对数）。收益率以 {@code ln(P_i/P_(i-1))} 的形式计算，并以原样呈现。这种表示形式适用于统计分析和风险计算（例如
     * VaR，预期亏损），因为对数收益率具有理想的数学特性。
     */
    LOG(false);

    private static final Logger log = LoggerFactory.getLogger(ReturnRepresentation.class);

    private final boolean includesBase;

    ReturnRepresentation(boolean includesBase) {
        this.includesBase = includesBase;
    }

    /**
     * @return 该表征是否包含基础值（1.0）
     */
    public boolean includesBase() {
        return includesBase;
    }

    /**
     * 将乘法总收益率转换为配置的表示形式。
     * <p>
     * 当您的总收益率中包含基础部分时，请使用此方法（例如，对于+12%的收益，{@code 1.12} 表示基础部分）。这是 Ta4j
     * 分析指标用于汇总收益率的内部格式。
     * <p>
     * 例如：将 {@code 1.12}（总收益）转换为百分比后，得到 {@code 12.0}。
     *
     * @param totalReturn 基于 1 的总收益率（例如，{@code 1.12} 表示+12%）
     * @return 按配置格式表示的收益率
     */
    public Num toRepresentationFromTotalReturn(Num totalReturn) {
        if (includesBase) {
            return totalReturn;
        }
        if (this == LOG) {
            return totalReturn.log();
        }
        var rateOfReturn = totalReturn.minus(totalReturn.getNumFactory().one());
        if (this == PERCENTAGE) {
            return rateOfReturn.multipliedBy(totalReturn.getNumFactory().numOf(100));
        }
        return rateOfReturn;
    }

    /**
     * 将算术式的收益率（以 0 为基数）转换为配置中的表示形式。
     * <p>
     * 当您有一个算术收益率，该收益率不包括基数时，请使用此方法（例如，{@code 0.12} 表示+12%的收益）。这是
     * {@link org.ta4j.core.analysis.Returns} 用于原始算术收益率的格式。
     * <p>
     * 例如：将 {@code 0.12}（收益率）转换为百分比后，得到 {@code 12.0}。
     *
     * @param rateOfReturn 算术收益率（例如，{@code 0.12} 表示+12%）
     * @return 按配置格式表示的收益率
     */
    public Num toRepresentationFromRateOfReturn(Num rateOfReturn) {
        var one = rateOfReturn.getNumFactory().one();
        if (includesBase) {
            return rateOfReturn.plus(one);
        }
        if (this == LOG) {
            return rateOfReturn.plus(one).log();
        }
        if (this == PERCENTAGE) {
            return rateOfReturn.multipliedBy(rateOfReturn.getNumFactory().numOf(100));
        }
        return rateOfReturn;
    }

    /**
     * 将对数收益率转换为配置后的表示形式。
     * <p>
     * 当您计算出的是以 {@code ln(P_i/P_(i-1))} 为底的对数收益率时，请使用此方法。这是
     * {@link ValueAtRiskCriterion} 和 {@link ExpectedShortfallCriterion}
     * 等风险分析指标用于统计计算时所使用的格式。
     * <p>
     * 示例：将 {@code ln(1.12) ≈ 0.113}（对数收益）转换为百分比，结果约为 {@code 12.0}。
     *
     * @param logReturn 需要转换的对数收益率（例如，{@code ln(1.12)} 表示+12%）
     * @return 按配置格式表示的收益率
     */
    public Num toRepresentationFromLogReturn(Num logReturn) {
        if (this == LOG) {
            // 对数收益率以原样返回。
            return logReturn;
        }
        var totalReturn = toTotalReturnFromLogReturn(logReturn);
        return toRepresentationFromTotalReturn(totalReturn);
    }

    /**
     * 将表示的值转换为乘法总收益率。
     *
     * @param representedReturn 使用这种表示方式来表示收益。
     * @return 基于 1 的总收益率
     */
    public Num toTotalReturn(Num representedReturn) {
        var one = representedReturn.getNumFactory().one();
        if (includesBase) {
            return representedReturn;
        }
        if (this == PERCENTAGE) {
            var rateOfReturn = representedReturn.dividedBy(representedReturn.getNumFactory().numOf(100));
            return rateOfReturn.plus(one);
        }
        if (this == LOG) {
            return representedReturn.exp();
        }
        return representedReturn.plus(one);
    }

    /**
     * 将表示的值转换为基于 0 的收益率。
     *
     * @param representedReturn 使用这种表示方式来表示收益。
     * @return 基于 0 的收益率
     */
    public Num toRateOfReturn(Num representedReturn) {
        if (this == PERCENTAGE) {
            return representedReturn.dividedBy(representedReturn.getNumFactory().numOf(100));
        }
        if (this == LOG) {
            var one = representedReturn.getNumFactory().one();
            return representedReturn.exp().minus(one);
        }
        var one = representedReturn.getNumFactory().one();
        return toTotalReturn(representedReturn).minus(one);
    }

    /**
     * 将对数收益率转换为乘法总收益率。
     *
     * @param logReturn 用于转换的对数收益率
     * @return 基于 1 的总收益率
     */
    public Num toTotalReturnFromLogReturn(Num logReturn) {
        return logReturn.exp();
    }

    /**
     * 将旧的 {@code addBase} 标志映射到 {@link ReturnRepresentation}。
     *
     * @param addBase 是否需要添加基数
     * @return 相应的表示方式
     */
    public static ReturnRepresentation fromAddBase(boolean addBase) {
        return addBase ? MULTIPLICATIVE : DECIMAL;
    }

    /**
     * 以不区分大小写的方式解析表示名称。
     * <p>
     * 支持多种格式，包括空格、连字符、下划线和混合大小写。示例：“multiplicative”、“MULTIPLICATIVE”、“decimal”、“Decimal”、“percentage”、“Percentage”
     * <p>
     * 如果解析失败，将记录错误，并返回 {@code null}。
     *
     * @param name 文本表示名称。
     * @return 匹配的表示形式，或者如果解析失败则为 {@code null}
     */
    public static ReturnRepresentation parse(String name) {
        if (name == null) {
            log.warn("Cannot parse null representation name. Valid values are: {}", Arrays.toString(values()));
            return null;
        }

        // 快速路径：首先尝试精确匹配（区分大小写）
        try {
            return valueOf(name);
        } catch (IllegalArgumentException ignored) {
            // 继续标准化
        }

        // 规范化输入：去除多余字符，转换为大写字母，将非字母数字字符用下划线替代
        String normalized = normalizeEnumName(name);

        if (normalized.isEmpty()) {
            log.warn("Cannot parse empty or invalid representation name: \"{}\". Valid values are: {}", name,
                    Arrays.toString(values()));
            return null;
        }

        try {
            return valueOf(normalized);
        } catch (IllegalArgumentException e) {
            log.warn("Cannot parse representation name: \"{}\" (normalized: \"{}\"). Valid values are: {}", name,
                    normalized, Arrays.toString(values()));
            return null;
        }
    }

    /**
     * 将字符串规范化，以符合枚举的命名规范。转换为大写形式，用下划线替代非字母数字字符，并删除首尾的下划线。
     *
     * @param name 要规范的名称
     * @return 标准化名称
     */
    private static String normalizeEnumName(String name) {
        if (name == null || name.isEmpty()) {
            return "";
        }

        // 使用 StringBuilder 比正则表达式具有更好的性能。
        StringBuilder builder = new StringBuilder(name.length());
        boolean lastWasUnderscore = false;
        boolean hasValidChar = false;

        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);

            if (Character.isLetterOrDigit(ch)) {
                builder.append(Character.toUpperCase(ch));
                lastWasUnderscore = false;
                hasValidChar = true;
            } else if (!lastWasUnderscore && hasValidChar) {
                // 如果之前已经出现过有效字符，且最后一个字符不是下划线，则添加下划线。这用于处理多个连续的分隔符情况。
                builder.append('_');
                lastWasUnderscore = true;
            }
            // 跳过其他字符（如空格、破折号等）。
        }

        // 如果存在，请删除最后的下划线
        int length = builder.length();
        if (length > 0 && builder.charAt(length - 1) == '_') {
            builder.setLength(length - 1);
        }

        return builder.toString();
    }
}
