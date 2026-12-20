/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.ta4j.core.Trade.TradeType;
import org.ta4j.core.rules.RuleCopies;

/**
 * {@link Strategy} 的基础实现。
 */
public class BaseStrategy implements Strategy {

    /** 日志记录器。 */
    protected final Logger log = LoggerFactory.getLogger(getClass());

    /** 类名。 */
    private final String className = getClass().getSimpleName();

    /** 策略名称。 */
    private final String name;

    /** 开仓规则。 */
    private final Rule entryRule;

    /** 平仓规则。 */
    private final Rule exitRule;

    /** 此策略的开仓交易类型。 */
    private final TradeType startingType;

    /**
     * 策略从 K 线序列起点开始忽略的 K 线数量。策略在不稳定期内会取消下单， 即在 {@code index == unstableBars}
     * 之前不会触发开仓或平仓信号。
     */
    private int unstableBars;

    /**
     * 构造方法。
     *
     * @param entryRule 开仓规则
     * @param exitRule  平仓规则
     */
    public BaseStrategy(Rule entryRule, Rule exitRule) {
        this(validateConfig(null, entryRule, exitRule, 0, TradeType.BUY));
    }

    /**
     * 构造方法。
     *
     * @param entryRule    开仓规则
     * @param exitRule     平仓规则
     * @param unstableBars 策略忽略 {@code index < unstableBars} 时可能出现的信号
     */
    public BaseStrategy(Rule entryRule, Rule exitRule, int unstableBars) {
        this(validateConfig(null, entryRule, exitRule, unstableBars, TradeType.BUY));
    }

    /**
     * 构造方法。
     *
     * @param entryRule    开仓规则
     * @param exitRule     平仓规则
     * @param startingType 开仓交易类型
     * @since 0.22.2
     */
    public BaseStrategy(Rule entryRule, Rule exitRule, TradeType startingType) {
        this(validateConfig(null, entryRule, exitRule, 0, startingType));
    }

    /**
     * 构造方法。
     *
     * @param entryRule    开仓规则
     * @param exitRule     平仓规则
     * @param unstableBars 策略忽略 {@code index < unstableBars} 时可能出现的信号
     * @param startingType 开仓交易类型
     * @since 0.22.2
     */
    public BaseStrategy(Rule entryRule, Rule exitRule, int unstableBars, TradeType startingType) {
        this(validateConfig(null, entryRule, exitRule, unstableBars, startingType));
    }

    /**
     * 构造方法。
     *
     * @param name      策略名称
     * @param entryRule 开仓规则
     * @param exitRule  平仓规则
     */
    public BaseStrategy(String name, Rule entryRule, Rule exitRule) {
        this(validateConfig(name, entryRule, exitRule, 0, TradeType.BUY));
    }

    /**
     * 构造方法。
     *
     * @param name         策略名称
     * @param entryRule    开仓规则
     * @param exitRule     平仓规则
     * @param startingType 开仓交易类型
     * @since 0.22.2
     */
    public BaseStrategy(String name, Rule entryRule, Rule exitRule, TradeType startingType) {
        this(validateConfig(name, entryRule, exitRule, 0, startingType));
    }

    /**
     * 构造方法。
     *
     * @param name         策略名称
     * @param entryRule    开仓规则
     * @param exitRule     平仓规则
     * @param unstableBars 策略忽略 {@code index < unstableBars} 时可能出现的信号
     * @throws IllegalArgumentException 当 entryRule 或 exitRule 为 null 时抛出
     */
    public BaseStrategy(String name, Rule entryRule, Rule exitRule, int unstableBars) {
        this(validateConfig(name, entryRule, exitRule, unstableBars, TradeType.BUY));
    }

    /**
     * 构造方法。
     *
     * @param name         策略名称
     * @param entryRule    开仓规则
     * @param exitRule     平仓规则
     * @param unstableBars 策略忽略 {@code index < unstableBars} 时可能出现的信号
     * @param startingType 开仓交易类型
     * @throws IllegalArgumentException 当 entryRule 或 exitRule 为 null 时抛出
     * @since 0.22.2
     */
    public BaseStrategy(String name, Rule entryRule, Rule exitRule, int unstableBars, TradeType startingType) {
        this(validateConfig(name, entryRule, exitRule, unstableBars, startingType));
    }

    private BaseStrategy(ValidatedConfig config) {
        this.name = config.name();
        this.entryRule = config.entryRule();
        this.exitRule = config.exitRule();
        this.unstableBars = config.unstableBars();
        this.startingType = config.startingType();
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public Rule getEntryRule() {
        return RuleCopies.copy(entryRule);
    }

    @Override
    public Rule getExitRule() {
        return RuleCopies.copy(exitRule);
    }

    @Override
    public TradeType getStartingType() {
        return startingType;
    }

    @Override
    public int getUnstableBars() {
        return unstableBars;
    }

    @Override
    public void setUnstableBars(int unstableBars) {
        this.unstableBars = unstableBars;
    }

    @Override
    public boolean isUnstableAt(int index) {
        return index < unstableBars;
    }

    @Override
    public boolean shouldEnter(int index, TradingRecord tradingRecord) {
        return evaluateShouldEnter(index, tradingRecord, Rule.TraceMode.VERBOSE);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.7
     */
    @Override
    public boolean shouldEnterWithTraceMode(int index, TradingRecord tradingRecord, Rule.TraceMode traceMode) {
        return evaluateShouldEnter(index, tradingRecord, traceMode);
    }

    private boolean evaluateShouldEnter(int index, TradingRecord tradingRecord, Rule.TraceMode requestedTraceMode) {
        Rule.TraceMode activeTraceMode = requestedTraceMode == null ? Rule.TraceMode.VERBOSE : requestedTraceMode;
        boolean traceLoggingEnabled = log.isTraceEnabled();
        if (isUnstableAt(index)) {
            traceShouldEnter(index, false, traceLoggingEnabled, activeTraceMode, "unstable");
            return false;
        }
        boolean enter = traceLoggingEnabled ? entryRule.isSatisfiedWithTraceMode(index, tradingRecord, activeTraceMode)
                : entryRule.isSatisfied(index, tradingRecord);
        traceShouldEnter(index, enter, traceLoggingEnabled, activeTraceMode, enter ? null : "entryRule");
        return enter;
    }

    @Override
    public boolean shouldExit(int index, TradingRecord tradingRecord) {
        return evaluateShouldExit(index, tradingRecord, Rule.TraceMode.VERBOSE);
    }

    /**
     * {@inheritDoc}
     *
     * @since 0.22.7
     */
    @Override
    public boolean shouldExitWithTraceMode(int index, TradingRecord tradingRecord, Rule.TraceMode traceMode) {
        return evaluateShouldExit(index, tradingRecord, traceMode);
    }

    private boolean evaluateShouldExit(int index, TradingRecord tradingRecord, Rule.TraceMode requestedTraceMode) {
        Rule.TraceMode activeTraceMode = requestedTraceMode == null ? Rule.TraceMode.VERBOSE : requestedTraceMode;
        boolean traceLoggingEnabled = log.isTraceEnabled();
        if (isUnstableAt(index)) {
            traceShouldExit(index, false, traceLoggingEnabled, activeTraceMode, "unstable");
            return false;
        }
        boolean exit = traceLoggingEnabled ? exitRule.isSatisfiedWithTraceMode(index, tradingRecord, activeTraceMode)
                : exitRule.isSatisfied(index, tradingRecord);
        traceShouldExit(index, exit, traceLoggingEnabled, activeTraceMode, exit ? null : "exitRule");
        return exit;
    }

    @Override
    public Strategy and(Strategy strategy) {
        String andName = "and(" + name + "," + strategy.getName() + ")";
        int unstable = Math.max(unstableBars, strategy.getUnstableBars());
        return and(andName, strategy, unstable);
    }

    @Override
    public Strategy or(Strategy strategy) {
        String orName = "or(" + name + "," + strategy.getName() + ")";
        int unstable = Math.max(unstableBars, strategy.getUnstableBars());
        return or(orName, strategy, unstable);
    }

    @Override
    public Strategy opposite() {
        return new BaseStrategy("opposite(" + name + ")", exitRule, entryRule, unstableBars, startingType);
    }

    @Override
    public Strategy and(String name, Strategy strategy, int unstableBars) {
        return new BaseStrategy(name, entryRule.and(strategy.getEntryRule()), exitRule.and(strategy.getExitRule()),
                unstableBars, getStartingType());
    }

    @Override
    public Strategy or(String name, Strategy strategy, int unstableBars) {
        return new BaseStrategy(name, entryRule.or(strategy.getEntryRule()), exitRule.or(strategy.getExitRule()),
                unstableBars, getStartingType());
    }

    /**
     * 返回在跟踪日志中使用的显示名称。如果已配置名称，则使用该名称；否则将回退到类名。
     *
     * @return 用于追踪的显示名称
     */
    protected String getTraceDisplayName() {
        return name != null ? name : className;
    }

    /**
     * 追踪 {@code shouldEnter()} 方法的调用。
     *
     * @param index K 线索引
     * @param enter 如果策略应进入，则设置为“true”，否则设置为“false”。
     */
    protected void traceShouldEnter(int index, boolean enter) {
        traceShouldEnter(index, enter, log.isTraceEnabled(), Rule.TraceMode.VERBOSE, enter ? null : "entryRule");
    }

    private void traceShouldEnter(int index, boolean enter, boolean traceLoggingEnabled, Rule.TraceMode activeTraceMode,
            String reason) {
        if (traceLoggingEnabled) {
            log.trace(">>> {}#shouldEnter({}): {} mode={}{}", getTraceDisplayName(), index, enter, activeTraceMode,
                    strategyTraceContext(reason));
        }
    }

    /**
     * 追踪 {@code shouldExit()} 方法的调用。
     *
     * @param index K 线索引
     * @param exit  如果策略应平仓，则设置为 true，否则设置为 false
     */
    protected void traceShouldExit(int index, boolean exit) {
        traceShouldExit(index, exit, log.isTraceEnabled(), Rule.TraceMode.VERBOSE, exit ? null : "exitRule");
    }

    private void traceShouldExit(int index, boolean exit, boolean traceLoggingEnabled, Rule.TraceMode activeTraceMode,
            String reason) {
        if (traceLoggingEnabled) {
            log.trace(">>> {}#shouldExit({}): {} mode={}{}", getTraceDisplayName(), index, exit, activeTraceMode,
                    strategyTraceContext(reason));
        }
    }

    private String strategyTraceContext(String reason) {
        if (reason == null) {
            return "";
        }
        if ("unstable".equals(reason)) {
            return " reason=unstable unstableBars=" + unstableBars;
        }
        return " reason=" + reason;
    }

    private static ValidatedConfig validateConfig(String name, Rule entryRule, Rule exitRule, int unstableBars,
            TradeType startingType) {
        if (entryRule == null || exitRule == null) {
            throw new IllegalArgumentException("Rules cannot be null");
        }
        if (unstableBars < 0) {
            throw new IllegalArgumentException("Unstable bars must be >= 0");
        }
        if (startingType == null) {
            throw new IllegalArgumentException("Starting type cannot be null");
        }
        return new ValidatedConfig(name, entryRule, exitRule, unstableBars, startingType);
    }

    private record ValidatedConfig(String name, Rule entryRule, Rule exitRule, int unstableBars,
            TradeType startingType) {
    }
}
