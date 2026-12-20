/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Position;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.num.Num;

import java.util.Objects;
import java.util.Optional;

/**
 * 在两个收益率分析指标之间确定主动收益率。
 *
 * <p>
 * 主动收益率是指主要收益率与基准收益率之间的算术差异：
 *
 * <pre>
 * activeReturn = primaryReturn - benchmarkReturn
 * </pre>
 *
 * <p>
 * 两个包裹的分析指标都必须是 {@link ReturnCriterion return criteria}，并且必须包含
 * {@link ReturnRepresentation}。 他们计算出的数值在减去之前被转换为以 0
 * 为基础的收益率，然后，实际收益率结果按照配置的输出格式进行格式化。 在 {@link ReturnRepresentation#PERCENTAGE}
 * 中，当 {@link ReturnRepresentation#DECIMAL} 或 {@code 0.0} 的 {@code 0.0}
 * 值表示主要分析指标与基准分析指标相匹配时。 正值表示业绩优于预期，而负值则表示业绩低于预期。
 *
 * <p>
 * <b>何时使用：</b>
 * 当问题为“主要指标与基准相比增加了或减少了多少百分点”时，可以使用此分析指标。这是用于基准相对绩效报告的常见主动收益率解释：如果某个策略的收益率为
 * {@code 15%}，而基准的收益率为 {@code 10%}，则产生的主动收益率为 {@code +5} 个百分点。
 * 当基准可以任意作为收益率分析指标时，这种方法也非常有用，而不只是以“开仓并持有”的基准为准。
 *
 * <p>
 * 这与 {@link VersusEnterAndHoldCriterion}
 * 不同，后者通过用收益率差异除以基准收益率的幅度，来回答“相对于绝对买入并持有收益率，超额收益率有多大？”这个问题。
 * 当您特别希望获得“开仓并持有”收益率的倍数时，这个标准化比率可能会很有用，但当基准收益率很小、为零或为负时，该比率可能会变得很大或难以解释。
 * 当您希望获得加性收益率差异时，使用此分析指标；当您希望获得现有的标准化进入-持有比较时，使用
 * {@link VersusEnterAndHoldCriterion}。
 *
 * @see ActiveReturnVersusEnterAndHoldCriterion
 * @see ReturnCriterion
 * @see ReturnRepresentation
 * @since 0.22.7
 */
public class ActiveReturnCriterion extends AbstractAnalysisCriterion {

    private final AnalysisCriterion primaryCriterion;
    private final AnalysisCriterion benchmarkCriterion;
    private final ReturnRepresentation primaryReturnRepresentation;
    private final ReturnRepresentation benchmarkReturnRepresentation;
    private final ReturnRepresentation returnRepresentation;

    /**
     * {@link ReturnRepresentation#DECIMAL} 输出的构造方法。
     *
     * @param primaryCriterion   待比较的收益率分析指标
     * @param benchmarkCriterion 用作基准的收益率分析指标
     * @throws IllegalArgumentException 如果任一分析指标未能满足
     *                                  {@link ReturnRepresentation}，或者任一分析指标不是收益分析指标，或者该分析指标本身是一个相对收益分析指标
     * @throws NullPointerException     如果任一分析指标等于 {@code null}
     * @since 0.22.7
     */
    public ActiveReturnCriterion(AnalysisCriterion primaryCriterion, AnalysisCriterion benchmarkCriterion) {
        this(validatedConfig(primaryCriterion, benchmarkCriterion, ReturnRepresentation.DECIMAL));
    }

    /**
     * 具有明确输出表示的构造方法。
     *
     * @param primaryCriterion     待比较的收益率分析指标
     * @param benchmarkCriterion   用作基准的收益率分析指标
     * @param returnRepresentation 主动收益率的输出表示方式
     * @throws IllegalArgumentException 如果任一分析指标未能满足
     *                                  {@link ReturnRepresentation}，或者任一分析指标不是收益分析指标，或者该分析指标本身是一个相对收益分析指标
     * @throws NullPointerException     如果任何参数为 {@code null}
     * @since 0.22.7
     */
    public ActiveReturnCriterion(AnalysisCriterion primaryCriterion, AnalysisCriterion benchmarkCriterion,
            ReturnRepresentation returnRepresentation) {
        this(validatedConfig(primaryCriterion, benchmarkCriterion, returnRepresentation));
    }

    private ActiveReturnCriterion(Config config) {
        this.primaryCriterion = config.primaryCriterion();
        this.benchmarkCriterion = config.benchmarkCriterion();
        this.primaryReturnRepresentation = config.primaryReturnRepresentation();
        this.benchmarkReturnRepresentation = config.benchmarkReturnRepresentation();
        this.returnRepresentation = config.returnRepresentation();
    }

    private static Config validatedConfig(AnalysisCriterion primaryCriterion, AnalysisCriterion benchmarkCriterion,
            ReturnRepresentation returnRepresentation) {
        AnalysisCriterion validatedPrimaryCriterion = Objects.requireNonNull(primaryCriterion, "primaryCriterion");
        AnalysisCriterion validatedBenchmarkCriterion = Objects.requireNonNull(benchmarkCriterion,
                "benchmarkCriterion");
        ReturnRepresentation primaryReturnRepresentation = validateReturnCriterion("primaryCriterion",
                validatedPrimaryCriterion);
        ReturnRepresentation benchmarkReturnRepresentation = validateReturnCriterion("benchmarkCriterion",
                validatedBenchmarkCriterion);
        ReturnRepresentation validatedReturnRepresentation = Objects.requireNonNull(returnRepresentation,
                "returnRepresentation");
        return new Config(validatedPrimaryCriterion, validatedBenchmarkCriterion, primaryReturnRepresentation,
                benchmarkReturnRepresentation, validatedReturnRepresentation);
    }

    @Override
    public Num calculate(BarSeries series, Position position) {
        Num primaryValue = primaryCriterion.calculate(series, position);
        Num benchmarkValue = benchmarkCriterion.calculate(series, position);
        return calculateActiveReturn(primaryValue, benchmarkValue);
    }

    @Override
    public Num calculate(BarSeries series, TradingRecord tradingRecord) {
        Num primaryValue = primaryCriterion.calculate(series, tradingRecord);
        Num benchmarkValue = benchmarkCriterion.calculate(series, tradingRecord);
        return calculateActiveReturn(primaryValue, benchmarkValue);
    }

    @Override
    public Optional<ReturnRepresentation> getReturnRepresentation() {
        return Optional.of(returnRepresentation);
    }

    /** 主动收益率越高越好。 */
    @Override
    public boolean betterThan(Num criterionValue1, Num criterionValue2) {
        return criterionValue1.isGreaterThan(criterionValue2);
    }

    private Num calculateActiveReturn(Num primaryValue, Num benchmarkValue) {
        Num primaryRate = primaryReturnRepresentation.toRateOfReturn(primaryValue);
        Num benchmarkRate = benchmarkReturnRepresentation.toRateOfReturn(benchmarkValue);
        Num activeReturn = primaryRate.minus(benchmarkRate);
        return returnRepresentation.toRepresentationFromRateOfReturn(activeReturn);
    }

    private static ReturnRepresentation validateReturnCriterion(String role, AnalysisCriterion criterion) {
        rejectRelativeReturnCriterion(role, criterion);
        if (!isReturnCriterion(criterion)) {
            throw new IllegalArgumentException(role + " must be a ReturnCriterion.");
        }
        Optional<ReturnRepresentation> representation = getReturnRepresentation(criterion);
        if (representation.isEmpty()) {
            throw new IllegalArgumentException(role + " must expose a ReturnRepresentation.");
        }
        return representation.get();
    }

    private static boolean isReturnCriterion(AnalysisCriterion criterion) {
        if (criterion instanceof ReturnCriterion) {
            return true;
        }
        if (criterion instanceof EnterAndHoldCriterion) {
            return isReturnCriterion(((EnterAndHoldCriterion) criterion).getCriterion());
        }
        return false;
    }

    private static void rejectRelativeReturnCriterion(String role, AnalysisCriterion criterion) {
        if (criterion instanceof ActiveReturnCriterion) {
            throw new IllegalArgumentException(role + " cannot be an instance of ActiveReturnCriterion.");
        }
        if (criterion instanceof ActiveReturnVersusEnterAndHoldCriterion) {
            throw new IllegalArgumentException(
                    role + " cannot be an instance of ActiveReturnVersusEnterAndHoldCriterion.");
        }
        if (criterion instanceof VersusEnterAndHoldCriterion) {
            throw new IllegalArgumentException(role + " cannot be an instance of VersusEnterAndHoldCriterion.");
        }
    }

    private static Optional<ReturnRepresentation> getReturnRepresentation(AnalysisCriterion criterion) {
        if (criterion instanceof AbstractAnalysisCriterion) {
            AbstractAnalysisCriterion abstractCriterion = (AbstractAnalysisCriterion) criterion;
            return abstractCriterion.getReturnRepresentation();
        }
        return Optional.empty();
    }

    private record Config(AnalysisCriterion primaryCriterion, AnalysisCriterion benchmarkCriterion,
            ReturnRepresentation primaryReturnRepresentation, ReturnRepresentation benchmarkReturnRepresentation,
            ReturnRepresentation returnRepresentation) {
    }
}
