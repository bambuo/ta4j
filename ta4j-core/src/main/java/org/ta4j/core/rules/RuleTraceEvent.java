/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.ta4j.core.Rule;

/**
 * 由 {@link AbstractRule} 发出的结构化规则跟踪负载
 *
 * @param index          评估后的 K 线索引
 * @param ruleType       具体规则类名
 * @param ruleName       日志中使用的显示名称
 * @param traceMode      此事件的活跃跟踪模式
 * @param satisfied      评估结果
 * @param path           从轨迹根开始的评估路径
 * @param depth          从轨迹根开始的计算深度
 * @param parentRuleName 可选的父规则或策略名称。
 * @param context        用于状态密集型规则的确定性上下文字段。
 * @since 0.22.7
 */
record RuleTraceEvent(int index, String ruleType, String ruleName, Rule.TraceMode traceMode, boolean satisfied,
        String path, int depth, String parentRuleName, Map<String, String> context) {

    /**
     * 构造方法。
     *
     * @since 0.22.7
     */
    public RuleTraceEvent {
        context = context == null || context.isEmpty() ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(context));
    }

    /**
     * 为旧的 SLF4J 跟踪接收器格式化此结构化事件。
     *
     * @return 稳定日志消息
     * @since 0.22.7
     */
    public String formatMessage() {
        StringBuilder builder = new StringBuilder().append(ruleName)
                .append("#isSatisfied(")
                .append(index)
                .append("): ")
                .append(satisfied)
                .append(" mode=")
                .append(traceMode)
                .append(" ruleType=")
                .append(ruleType)
                .append(" path=")
                .append(path)
                .append(" depth=")
                .append(depth);

        if (parentRuleName != null && !parentRuleName.isBlank()) {
            builder.append(" parent=").append(parentRuleName);
        }
        for (Map.Entry<String, String> entry : context.entrySet()) {
            builder.append(' ').append(entry.getKey()).append('=').append(entry.getValue());
        }

        return builder.toString();
    }
}
