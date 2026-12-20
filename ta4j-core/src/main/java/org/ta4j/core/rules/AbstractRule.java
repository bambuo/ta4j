/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

/**
 * 一个抽象的交易 {@link Rule rule}
 */
public abstract class AbstractRule implements Rule {

    /** 记录器 */
    protected final transient Logger log = LoggerFactory.getLogger(getClass());

    /** 类名。 */
    private final String className = getClass().getSimpleName();

    /** 可配置的显示名称 */
    private volatile String name;

    /**
     * 返回在跟踪日志中使用的显示名称。如果已配置名称，则使用该名称；否则将回退到类名。
     *
     * @return 用于追踪的显示名称
     */
    protected String getTraceDisplayName() {
        return name != null ? name : className;
    }

    /**
     * 追踪 {@code isSatisfied()} 方法的调用。
     *
     * @param index       K 线索引
     * @param isSatisfied 如果规则满足则返回 true，否则返回 false
     */
    protected void traceIsSatisfied(int index, boolean isSatisfied) {
        traceIsSatisfied(index, isSatisfied, Map.of());
    }

    /**
     * 追踪具有结构化诊断上下文的 {@code isSatisfied()} 方法调用。
     *
     * @param index       K 线索引
     * @param isSatisfied 如果规则满足则返回 true，否则返回 false
     * @param context     用于评估的确定性上下文字段
     * @since 0.22.7
     */
    protected void traceIsSatisfied(int index, boolean isSatisfied, Map<String, String> context) {
        if (isTraceEnabled()) {
            log.trace("{}", createTraceEvent(index, isSatisfied, context).formatMessage());
        }
    }

    /**
     * @return 如果此规则的跟踪日志记录已启用，则结果为“true”
     */
    protected boolean isTraceEnabled() {
        return log.isTraceEnabled() && RuleTraceContext.activeMode() != null;
    }

    /**
     * 在评估范围内的跟踪上下文中，对子规则进行评估。
     *
     * @param childRule     待评估的规则
     * @param relation      轨迹路径的子关系标签
     * @param index         K 线索引
     * @param tradingRecord 交易历史
     * @return 如果子规则得到满足，则结果为 true
     * @since 0.22.7
     */
    protected boolean evaluateChildRule(Rule childRule, String relation, int index, TradingRecord tradingRecord) {
        if (RuleTraceContext.currentFrame() == null && !log.isTraceEnabled()) {
            return childRule.isSatisfied(index, tradingRecord);
        }
        try (RuleTraceContext.Scope ignored = RuleTraceContext.openChild(getTraceDisplayName(), relation)) {
            return childRule.isSatisfied(index, tradingRecord);
        }
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.7
     */
    @Override
    public boolean isSatisfiedWithTraceMode(int index, TradingRecord tradingRecord, TraceMode traceMode) {
        if (!log.isTraceEnabled()) {
            return isSatisfied(index, tradingRecord);
        }
        return RuleTraceContext.evaluate(traceMode, "root", null, () -> isSatisfied(index, tradingRecord));
    }

    @Override
    public void setName(String name) {
        this.name = name == null || name.isBlank() ? null : name;
    }

    @Override
    public String getName() {
        return name != null ? name : createDefaultName();
    }

    /**
     * @return 如果通过 {@link #setName(String)} 分配了自定义名称，则结果为 true
     */
    public boolean hasCustomName() {
        return name != null;
    }

    @Override
    public String toString() {
        return getName();
    }

    /**
     * 为规则名称创建默认的 JSON 表示形式。子类可以覆盖此功能，以提供更丰富的元数据。
     *
     * @return 描述规则的 JSON 负载
     */
    protected String createDefaultName() {
        return className;
    }

    /**
     * 构建一个 JSON 对象，包含类型以及子规则描述符，无需重新解析已缓存的规则名称。
     *
     * @param type     规则类型标签
     * @param children 子规则
     * @return JSON 字符串
     */
    protected String createCompositeName(String type, Rule... children) {
        StringBuilder builder = new StringBuilder(type);
        if (children != null && children.length > 0) {
            builder.append('(');
            for (int i = 0; i < children.length; i++) {
                if (i > 0) {
                    builder.append(',');
                }
                if (children[i] == null) {
                    builder.append("null");
                } else {
                    builder.append(children[i].getName());
                }
            }
            builder.append(')');
        }
        return builder.toString();
    }

    private RuleTraceEvent createTraceEvent(int index, boolean isSatisfied, Map<String, String> context) {
        RuleTraceContext.Frame frame = RuleTraceContext.currentFrame();
        String path = frame == null ? "root" : frame.path();
        int depth = frame == null ? 0 : frame.depth();
        String parentRuleName = frame == null ? null : frame.parentRuleName();
        return new RuleTraceEvent(index, className, getTraceDisplayName(), RuleTraceContext.activeMode(), isSatisfied,
                path, depth, parentRuleName, context);
    }

    /**
     * 从交替的键/值对中构建确定性的追踪上下文字段。 省略了空键和值，这样调用者可以传递可选的诊断信息，而不会导致部分或混乱的日志字段。
     *
     * @param keyValues 交替的键和值
     * @return 插入顺序的追踪上下文
     */
    static Map<String, String> traceContext(Object... keyValues) {
        if (keyValues.length % 2 != 0) {
            throw new IllegalArgumentException("Trace context requires key/value pairs");
        }
        Map<String, String> context = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            Object key = keyValues[i];
            if (key == null) {
                continue;
            }
            Object value = keyValues[i + 1];
            if (value != null) {
                context.put(String.valueOf(key), String.valueOf(value));
            }
        }
        return context;
    }

    /**
     * 构建解释一个交叉规则决策所需的价值背景。
     *
     * @param first     预期被穿越的指标
     * @param second    参考指标
     * @param index     评估后的 K 线索引
     * @param satisfied 当交叉事件发生时为 true
     * @param crossedUp 对于上涨交叉，值为 true；对于下跌交叉，值为 false。
     * @return 具有当前值、先前值和先前不相等的值的跟踪上下文
     */
    static Map<String, String> traceCrossContext(Indicator<Num> first, Indicator<Num> second, int index,
            boolean satisfied, boolean crossedUp) {
        int unstableBoundary = Math.max(first.getCountOfUnstableBars(), second.getCountOfUnstableBars());
        int priorIndex = priorUnequalIndex(first, second, index, unstableBoundary);
        int previousIndex = Math.max(0, index - 1);
        Num firstValue = first.getValue(index);
        Num secondValue = second.getValue(index);
        Num priorFirstValue = first.getValue(priorIndex);
        Num priorSecondValue = second.getValue(priorIndex);
        return traceContext("firstValue", firstValue, "secondValue", secondValue, "previousIndex", previousIndex,
                "previousFirstValue", first.getValue(previousIndex), "previousSecondValue",
                second.getValue(previousIndex), "priorIndex", priorIndex, "priorFirstValue", priorFirstValue,
                "priorSecondValue", priorSecondValue, "unstableBoundary", unstableBoundary, "reason",
                crossReason(index, unstableBoundary, satisfied, crossedUp, firstValue, secondValue, priorFirstValue,
                        priorSecondValue));
    }

    private static int priorUnequalIndex(Indicator<Num> first, Indicator<Num> second, int index, int unstableBoundary) {
        int priorIndex = index;
        if (priorIndex <= unstableBoundary) {
            return priorIndex;
        }
        do {
            priorIndex--;
        } while (priorIndex > unstableBoundary && first.getValue(priorIndex).isEqual(second.getValue(priorIndex)));
        return priorIndex;
    }

    private static String crossReason(int index, int unstableBoundary, boolean satisfied, boolean crossedUp,
            Num firstValue, Num secondValue, Num priorFirstValue, Num priorSecondValue) {
        if (index <= unstableBoundary) {
            return "unstable";
        }
        if (satisfied) {
            return crossedUp ? "crossedUp" : "crossedDown";
        }
        if (crossedUp && !firstValue.isGreaterThan(secondValue)) {
            return "firstAtOrBelowSecond";
        }
        if (!crossedUp && !firstValue.isLessThan(secondValue)) {
            return "firstAtOrAboveSecond";
        }
        if (crossedUp) {
            return priorSecondValue.isGreaterThan(priorFirstValue) ? "crossedUp" : "alreadyAboveSecond";
        }
        return priorFirstValue.isGreaterThan(priorSecondValue) ? "crossedDown" : "alreadyBelowSecond";
    }
}
