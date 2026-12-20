/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Collection;
import java.util.Objects;

import org.ta4j.core.Position;
import org.ta4j.core.Rule;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;

/**
 * 在每根 K 线上评估一条始终生效的规则，同时允许一个或多个阶段在触发后对后续 K 线执行委托规则。
 * <p>
 * 适用于分阶段平仓等有生命周期的规则组合。触发规则成立时，阶段进入激活状态。此后由委托规则判断条件是否满足，直到窗口到期或按
 * {@link ResetPolicy} 重置。激活窗口从触发当根 K 线开始计数。激活期间重复触发不会延长窗口。阶段到期后，触发规则须至少有一根 K
 * 线不成立，此后才能再次激活该阶段。
 * </p>
 * <p>
 * 触发状态仅在一次按顺序执行的规则评估中有效。若 {@link TradingRecord} 实例发生变化（包括在 {@code null} 与非
 * {@code null} 之间切换），或评估完较大索引后又评估较小索引，则重置所有已激活阶段，避免不同回测之间相互影响。
 * </p>
 * <p>
 * 此规则有状态且非线程安全。每个独立策略、每次回测、每个评估线程都应使用独立实例。规则通过弱引用跟踪 TradingRecord
 * 实例。若调用方释放强引用，且交易记录在两次评估之间被垃圾回收，则下次调用时阶段状态可能被重置。
 * </p>
 *
 * @since 0.22.7
 */
public class TriggeredRule extends AbstractRule {

    /**
     * 特殊窗口值，表示阶段一经激活便保持有效，直到委托规则成立或阶段被重置。
     *
     * @since 0.22.7
     */
    public static final int UNBOUNDED_WINDOW = Integer.MAX_VALUE;

    /**
     * {@link TriggeredRule} 各阶段支持的重置策略。
     *
     * @since 0.22.7
     */
    public enum ResetPolicy {

        /**
         * 委托规则成立后重置当前阶段。
         */
        ON_SATISFACTION,

        /**
         * 观测到交易记录中的持仓发生变化时重置当前阶段。
         */
        ON_POSITION_CHANGE,

        /**
         * 可选的显式重置规则成立时重置当前阶段。
         */
        ON_EXPLICIT_RESET_RULE
    }

    /**
     * 单个触发与委托阶段的不可变配置。
     *
     * @param triggerRule                激活本阶段的触发规则
     * @param delegateRule               本阶段激活后评估的委托规则
     * @param activationWindowBars       阶段可保持激活状态的 K 线根数，或使用
     *                                   {@link #UNBOUNDED_WINDOW}
     * @param primeDelegateWhileInactive 为 true 时，即使阶段尚未激活也会评估委托规则，供有状态的委托规则预热
     * @param resetPolicy                阶段重置策略
     * @since 0.22.7
     */
    public record Stage(Rule triggerRule, Rule delegateRule, int activationWindowBars,
            boolean primeDelegateWhileInactive, ResetPolicy resetPolicy) {

        /**
         * 创建一个没有时限的阶段，委托规则成立后重置。
         *
         * @param triggerRule  激活本阶段的触发规则
         * @param delegateRule 本阶段激活后评估的委托规则
         * @since 0.22.7
         */
        public Stage(Rule triggerRule, Rule delegateRule) {
            this(triggerRule, delegateRule, UNBOUNDED_WINDOW);
        }

        /**
         * 创建一个在委托规则成立后重置的阶段。
         *
         * @param triggerRule          激活本阶段的触发规则
         * @param delegateRule         本阶段激活后评估的委托规则
         * @param activationWindowBars 阶段可保持激活状态的 K 线根数，或使用 {@link #UNBOUNDED_WINDOW}
         * @since 0.22.7
         */
        public Stage(Rule triggerRule, Rule delegateRule, int activationWindowBars) {
            this(triggerRule, delegateRule, activationWindowBars, false, ResetPolicy.ON_SATISFACTION);
        }

        /**
         * 按指定的生命周期配置创建阶段。
         *
         * @since 0.22.7
         */
        public Stage {
            triggerRule = RuleCopies.copy(Objects.requireNonNull(triggerRule, "triggerRule"));
            delegateRule = RuleCopies.copy(Objects.requireNonNull(delegateRule, "delegateRule"));
            resetPolicy = Objects.requireNonNull(resetPolicy, "resetPolicy");
            if (activationWindowBars < 0) {
                throw new IllegalArgumentException("activationWindowBars must be >= 0");
            }
        }

        public Rule triggerRule() {
            return RuleCopies.copy(triggerRule);
        }

        public Rule delegateRule() {
            return RuleCopies.copy(delegateRule);
        }
    }

    private final Rule alwaysActiveRule;
    private final Rule explicitResetRule;
    private final boolean resetAllStagesOnSatisfaction;
    private final Rule[] triggerRules;
    private final Rule[] delegateRules;
    private final int[] activationWindowBars;
    private final boolean[] primeDelegateWhileInactive;
    private final ResetPolicy[] resetPolicies;
    private final transient boolean hasPositionResetStages;
    private final transient boolean hasExplicitResetStages;
    private final transient StageState[] stageStates;

    private transient PositionSnapshot lastPositionSnapshot;
    private transient WeakReference<TradingRecord> lastTradingRecordRef;
    private transient int lastEvaluatedIndex = Integer.MIN_VALUE;
    private transient boolean evaluationStarted;

    /**
     * 构造方法。
     *
     * @param alwaysActiveRule 每根 K 线都要评估的规则。传入 {@code null} 时，基础规则始终返回 false
     * @param stages           由触发规则激活的各个阶段
     * @since 0.22.7
     */
    public TriggeredRule(Rule alwaysActiveRule, Stage... stages) {
        this(validatedConfig(alwaysActiveRule, null, false, toStageArrays(stages)));
    }

    /**
     * 构造方法。
     *
     * @param alwaysActiveRule  每根 K 线都要评估的规则。传入 {@code null} 时，基础规则始终返回 false
     * @param explicitResetRule 显式重置规则，成立时重置使用
     *                          {@link ResetPolicy#ON_EXPLICIT_RESET_RULE} 的阶段
     * @param stages            由触发规则激活的各个阶段
     * @since 0.22.7
     */
    public TriggeredRule(Rule alwaysActiveRule, Rule explicitResetRule, Stage... stages) {
        this(validatedConfig(alwaysActiveRule, explicitResetRule, false, toStageArrays(stages)));
    }

    /**
     * 构造方法。
     *
     * @param alwaysActiveRule             每根 K 线都要评估的规则。传入 {@code null} 时，基础规则始终返回
     *                                     false
     * @param explicitResetRule            显式重置规则，成立时重置使用
     *                                     {@link ResetPolicy#ON_EXPLICIT_RESET_RULE}
     *                                     的阶段
     * @param resetAllStagesOnSatisfaction 为 true 时，只要任一委托规则成立，就重置所有已激活的阶段
     * @param stages                       由触发规则激活的各个阶段
     * @since 0.22.7
     */
    public TriggeredRule(Rule alwaysActiveRule, Rule explicitResetRule, boolean resetAllStagesOnSatisfaction,
            Collection<Stage> stages) {
        this(validatedConfig(alwaysActiveRule, explicitResetRule, resetAllStagesOnSatisfaction, toStageArrays(stages)));
    }

    /**
     * 构造方法。
     *
     * @param alwaysActiveRule             每根 K 线都要评估的规则。传入 {@code null} 时，基础规则始终返回
     *                                     false
     * @param explicitResetRule            显式重置规则，成立时重置使用
     *                                     {@link ResetPolicy#ON_EXPLICIT_RESET_RULE}
     *                                     的阶段
     * @param resetAllStagesOnSatisfaction 为 true 时，只要任一委托规则成立，就重置所有已激活的阶段
     * @param stages                       由触发规则激活的各个阶段
     * @since 0.22.7
     */
    public TriggeredRule(Rule alwaysActiveRule, Rule explicitResetRule, boolean resetAllStagesOnSatisfaction,
            Stage... stages) {
        this(validatedConfig(alwaysActiveRule, explicitResetRule, resetAllStagesOnSatisfaction, toStageArrays(stages)));
    }

    /**
     * 用于序列化未指定显式重置规则的触发式规则。
     * <p>
     * 所有数组的长度必须相同，构造时会对它们进行防御性复制。
     * </p>
     *
     * @param alwaysActiveRule             每根 K 线都要评估的规则。传入 {@code null} 时，基础规则始终返回
     *                                     false
     * @param resetAllStagesOnSatisfaction 为 true 时，只要任一委托规则成立，就重置所有已激活的阶段
     * @param triggerRules                 各阶段的触发规则
     * @param delegateRules                各阶段的委托规则
     * @param activationWindowBars         各阶段的激活窗口
     * @param primeDelegateWhileInactive   各阶段是否预热委托规则的标志
     * @param resetPolicies                各阶段的重置策略
     * @since 0.22.7
     */
    public TriggeredRule(Rule alwaysActiveRule, boolean resetAllStagesOnSatisfaction, Rule[] triggerRules,
            Rule[] delegateRules, int[] activationWindowBars, boolean[] primeDelegateWhileInactive,
            ResetPolicy[] resetPolicies) {
        this(validatedConfig(alwaysActiveRule, null, resetAllStagesOnSatisfaction, triggerRules, delegateRules,
                activationWindowBars, primeDelegateWhileInactive, resetPolicies));
    }

    /**
     * 供规则序列化和需要用数组紧凑配置各阶段的高级调用方使用。
     * <p>
     * 所有数组的长度必须相同，构造时会对它们进行防御性复制。
     * </p>
     *
     * @param alwaysActiveRule             每根 K 线都要评估的规则。传入 {@code null} 时，基础规则始终返回
     *                                     false
     * @param explicitResetRule            显式重置规则，成立时重置使用
     *                                     {@link ResetPolicy#ON_EXPLICIT_RESET_RULE}
     *                                     的阶段
     * @param resetAllStagesOnSatisfaction 为 true 时，只要任一委托规则成立，就重置所有已激活的阶段
     * @param triggerRules                 各阶段的触发规则
     * @param delegateRules                各阶段的委托规则
     * @param activationWindowBars         各阶段的激活窗口
     * @param primeDelegateWhileInactive   各阶段是否预热委托规则的标志
     * @param resetPolicies                各阶段的重置策略
     * @since 0.22.7
     */
    public TriggeredRule(Rule alwaysActiveRule, Rule explicitResetRule, boolean resetAllStagesOnSatisfaction,
            Rule[] triggerRules, Rule[] delegateRules, int[] activationWindowBars, boolean[] primeDelegateWhileInactive,
            ResetPolicy[] resetPolicies) {
        this(validatedConfig(alwaysActiveRule, explicitResetRule, resetAllStagesOnSatisfaction, triggerRules,
                delegateRules, activationWindowBars, primeDelegateWhileInactive, resetPolicies));
    }

    private TriggeredRule(Config config) {
        this.alwaysActiveRule = config.alwaysActiveRule();
        this.explicitResetRule = config.explicitResetRule();
        this.resetAllStagesOnSatisfaction = config.resetAllStagesOnSatisfaction();
        this.triggerRules = config.triggerRules();
        this.delegateRules = config.delegateRules();
        this.activationWindowBars = config.activationWindowBars();
        this.primeDelegateWhileInactive = config.primeDelegateWhileInactive();
        this.resetPolicies = config.resetPolicies();
        this.hasPositionResetStages = hasResetPolicy(this.resetPolicies, ResetPolicy.ON_POSITION_CHANGE);
        this.hasExplicitResetStages = hasResetPolicy(this.resetPolicies, ResetPolicy.ON_EXPLICIT_RESET_RULE);
        this.stageStates = createStageStates(this.triggerRules.length);
    }

    @Override
    public boolean isSatisfied(int index, TradingRecord tradingRecord) {
        resetStagesOnEvaluationRestart(index, tradingRecord);
        resetStagesOnPositionChange(tradingRecord);
        resetStagesOnExplicitSignal(index, tradingRecord);

        boolean satisfied = alwaysActiveRule.isSatisfied(index, tradingRecord);
        if (!satisfied) {
            satisfied = evaluateStages(index, tradingRecord);
        }

        traceIsSatisfied(index, satisfied);
        return satisfied;
    }

    private void resetStagesOnEvaluationRestart(int index, TradingRecord tradingRecord) {
        TradingRecord lastTradingRecord = lastTradingRecordRef == null ? null : lastTradingRecordRef.get();
        if (evaluationStarted && (tradingRecord != lastTradingRecord || index < lastEvaluatedIndex)) {
            resetAllStages();
            lastPositionSnapshot = null;
        }
        evaluationStarted = true;
        lastTradingRecordRef = tradingRecord == null ? null : new WeakReference<>(tradingRecord);
        lastEvaluatedIndex = index;
    }

    private boolean evaluateStages(int index, TradingRecord tradingRecord) {
        boolean satisfied = false;
        for (int stageIndex = 0; stageIndex < triggerRules.length; stageIndex++) {
            StageState state = stageStates[stageIndex];

            final boolean triggered = triggerRules[stageIndex].isSatisfied(index, tradingRecord);
            if (triggered) {
                // 激活阶段会保持其原始的激活栏，而已过期的阶段则等待触发信号释放：在每一个栏上重新进行持续触发操作，将永远保持窗口开启状态。
                if (!state.active && !state.awaitingTriggerRelease) {
                    state.activate(index);
                }
            } else {
                state.awaitingTriggerRelease = false;
            }

            if (!state.active) {
                if (primeDelegateWhileInactive[stageIndex]) {
                    delegateRules[stageIndex].isSatisfied(index, tradingRecord);
                }
                continue;
            }

            if (isExpired(stageIndex, state, index)) {
                // 首先必须释放在到期 K 线上仍然保留的触发器。
                state.expire(triggered);
                continue;
            }

            if (delegateRules[stageIndex].isSatisfied(index, tradingRecord)) {
                satisfied = true;
                if (resetAllStagesOnSatisfaction) {
                    resetAllStages();
                    break;
                }
                if (resetPolicies[stageIndex] == ResetPolicy.ON_SATISFACTION) {
                    state.reset();
                }
            }
        }
        return satisfied;
    }

    private void resetStagesOnPositionChange(TradingRecord tradingRecord) {
        if (!hasPositionResetStages) {
            return;
        }
        PositionSnapshot currentPositionSnapshot = PositionSnapshot.from(tradingRecord);
        if (lastPositionSnapshot != null && !lastPositionSnapshot.equals(currentPositionSnapshot)) {
            resetStagesWithPolicy(ResetPolicy.ON_POSITION_CHANGE);
        }
        lastPositionSnapshot = currentPositionSnapshot;
    }

    private void resetStagesOnExplicitSignal(int index, TradingRecord tradingRecord) {
        if (explicitResetRule != null && hasExplicitResetStages
                && explicitResetRule.isSatisfied(index, tradingRecord)) {
            resetStagesWithPolicy(ResetPolicy.ON_EXPLICIT_RESET_RULE);
        }
    }

    private void resetStagesWithPolicy(ResetPolicy resetPolicy) {
        for (int stageIndex = 0; stageIndex < resetPolicies.length; stageIndex++) {
            if (resetPolicies[stageIndex] == resetPolicy) {
                stageStates[stageIndex].reset();
            }
        }
    }

    private void resetAllStages() {
        for (StageState stageState : stageStates) {
            stageState.reset();
        }
    }

    private boolean isExpired(int stageIndex, StageState stageState, int index) {
        return activationWindowBars[stageIndex] != UNBOUNDED_WINDOW
                && index - stageState.activatedAtIndex > activationWindowBars[stageIndex];
    }

    private static StageArrays toStageArrays(Stage... stages) {
        Objects.requireNonNull(stages, "stages");
        return toStageArrays(Arrays.asList(stages));
    }

    private static StageArrays toStageArrays(Collection<Stage> stages) {
        Objects.requireNonNull(stages, "stages");
        Rule[] triggerRules = new Rule[stages.size()];
        Rule[] delegateRules = new Rule[stages.size()];
        int[] activationWindowBars = new int[stages.size()];
        boolean[] primeDelegateWhileInactive = new boolean[stages.size()];
        ResetPolicy[] resetPolicies = new ResetPolicy[stages.size()];

        int index = 0;
        for (Stage stage : stages) {
            Stage checkedStage = Objects.requireNonNull(stage, "stage");
            triggerRules[index] = checkedStage.triggerRule();
            delegateRules[index] = checkedStage.delegateRule();
            activationWindowBars[index] = checkedStage.activationWindowBars();
            primeDelegateWhileInactive[index] = checkedStage.primeDelegateWhileInactive();
            resetPolicies[index] = checkedStage.resetPolicy();
            index++;
        }
        return new StageArrays(triggerRules, delegateRules, activationWindowBars, primeDelegateWhileInactive,
                resetPolicies);
    }

    private static void validateStageArrays(Rule[] triggerRules, Rule[] delegateRules, int[] activationWindowBars,
            boolean[] primeDelegateWhileInactive, ResetPolicy[] resetPolicies) {
        Objects.requireNonNull(triggerRules, "triggerRules");
        Objects.requireNonNull(delegateRules, "delegateRules");
        Objects.requireNonNull(activationWindowBars, "activationWindowBars");
        Objects.requireNonNull(primeDelegateWhileInactive, "primeDelegateWhileInactive");
        Objects.requireNonNull(resetPolicies, "resetPolicies");
        int stageCount = triggerRules.length;
        if (delegateRules.length != stageCount || activationWindowBars.length != stageCount
                || primeDelegateWhileInactive.length != stageCount || resetPolicies.length != stageCount) {
            throw new IllegalArgumentException("stage arrays must have the same length");
        }
        for (int index = 0; index < stageCount; index++) {
            Objects.requireNonNull(triggerRules[index], "triggerRules[" + index + "]");
            Objects.requireNonNull(delegateRules[index], "delegateRules[" + index + "]");
            Objects.requireNonNull(resetPolicies[index], "resetPolicies[" + index + "]");
            if (activationWindowBars[index] < 0) {
                throw new IllegalArgumentException("activationWindowBars[" + index + "] must be >= 0");
            }
        }
    }

    private static Config validatedConfig(Rule alwaysActiveRule, Rule explicitResetRule,
            boolean resetAllStagesOnSatisfaction, Rule[] triggerRules, Rule[] delegateRules, int[] activationWindowBars,
            boolean[] primeDelegateWhileInactive, ResetPolicy[] resetPolicies) {
        validateStageArrays(triggerRules, delegateRules, activationWindowBars, primeDelegateWhileInactive,
                resetPolicies);
        Rule resolvedAlwaysActiveRule = alwaysActiveRule != null ? alwaysActiveRule : BooleanRule.FALSE;
        Rule resolvedExplicitResetRule = explicitResetRule == null ? null : RuleCopies.copy(explicitResetRule);
        return new Config(resolvedAlwaysActiveRule, resolvedExplicitResetRule, resetAllStagesOnSatisfaction,
                triggerRules.clone(), delegateRules.clone(), activationWindowBars.clone(),
                primeDelegateWhileInactive.clone(), resetPolicies.clone());
    }

    private static Config validatedConfig(Rule alwaysActiveRule, Rule explicitResetRule,
            boolean resetAllStagesOnSatisfaction, StageArrays stages) {
        return validatedConfig(alwaysActiveRule, explicitResetRule, resetAllStagesOnSatisfaction, stages.triggerRules(),
                stages.delegateRules(), stages.activationWindowBars(), stages.primeDelegateWhileInactive(),
                stages.resetPolicies());
    }

    private static boolean hasResetPolicy(ResetPolicy[] resetPolicies, ResetPolicy resetPolicy) {
        for (ResetPolicy candidate : resetPolicies) {
            if (candidate == resetPolicy) {
                return true;
            }
        }
        return false;
    }

    private static StageState[] createStageStates(int stageCount) {
        StageState[] states = new StageState[stageCount];
        for (int index = 0; index < stageCount; index++) {
            states[index] = new StageState();
        }
        return states;
    }

    private record StageArrays(Rule[] triggerRules, Rule[] delegateRules, int[] activationWindowBars,
            boolean[] primeDelegateWhileInactive, ResetPolicy[] resetPolicies) {
    }

    private record Config(Rule alwaysActiveRule, Rule explicitResetRule, boolean resetAllStagesOnSatisfaction,
            Rule[] triggerRules, Rule[] delegateRules, int[] activationWindowBars, boolean[] primeDelegateWhileInactive,
            ResetPolicy[] resetPolicies) {
    }

    private static final class StageState {
        private boolean active;
        private boolean awaitingTriggerRelease;
        private int activatedAtIndex = Integer.MIN_VALUE;

        private void activate(int index) {
            this.active = true;
            this.activatedAtIndex = index;
        }

        private void expire(boolean triggerHeld) {
            reset();
            this.awaitingTriggerRelease = triggerHeld;
        }

        private void reset() {
            this.active = false;
            this.awaitingTriggerRelease = false;
            this.activatedAtIndex = Integer.MIN_VALUE;
        }
    }

    private record PositionSnapshot(boolean recordPresent, int positionCount, boolean positionNew,
            boolean positionOpened, int currentEntryIndex, int lastTradeIndex, String lastTradeType) {

        private static PositionSnapshot from(TradingRecord tradingRecord) {
            if (tradingRecord == null) {
                return new PositionSnapshot(false, 0, false, false, Integer.MIN_VALUE, Integer.MIN_VALUE, "");
            }

            Position currentPosition = tradingRecord.getCurrentPosition();
            Trade lastTrade = tradingRecord.getLastTrade();

            int currentEntryIndex = Integer.MIN_VALUE;
            boolean positionNew = false;
            boolean positionOpened = false;
            if (currentPosition != null) {
                positionNew = currentPosition.isNew();
                positionOpened = currentPosition.isOpened();
                if (currentPosition.getEntry() != null) {
                    currentEntryIndex = currentPosition.getEntry().getIndex();
                }
            }

            int lastTradeIndex = lastTrade != null ? lastTrade.getIndex() : Integer.MIN_VALUE;
            String lastTradeType = lastTrade != null && lastTrade.getType() != null ? lastTrade.getType().name() : "";

            return new PositionSnapshot(true, tradingRecord.getPositionCount(), positionNew, positionOpened,
                    currentEntryIndex, lastTradeIndex, lastTradeType);
        }
    }
}
