/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 一个 facade 类，它从单一配置中创建并协调一组完整的艾略特波浪指标。
 *
 * <p>
 * 这个类通过提供工厂方法，简化了艾略特波浪分析指标的创建过程，这些工厂方法可以一次性配置所有必要的组件，确保配置的一致性。所有指标都使用相同的底层波段检测器，从而能够分析相同的波浪结构。
 *
 * <p>
 * <b>进入点</b>：当您希望以指标式方式，按根 K
 * 线获取艾略特波浪的输出时，可以从这里开始使用。这包括阶段、比例、情景集、无效级别以及预测等要素。如果您需要一种能够使用可插件的波段检测器和置信度曲线的一次性分析流程，请选择
 * {@link ElliottWaveAnalysisRunner}。
 *
 * <p>
 * 基本用法：
 *
 * <pre>
 * ElliottWaveFacade facade = ElliottWaveFacade.fractal(series, 5, ElliottDegree.INTERMEDIATE);
 * ElliottPhase phase = facade.phase().getValue(index);
 * ElliottRatio ratio = facade.ratio().getValue(index);
 * boolean confluent = facade.confluence().isConfluent(index);
 * </pre>
 *
 * <p>
 * 具有自定义配置的高级用法：
 *
 * <pre>
 * // 自定义斐波那契容忍度和波段压缩器
 * Num customTolerance = series.numFactory().numOf(0.25);
 * // 便捷构造方法：当前价格的 1%，至少 2 根 K 线
 * ElliottSwingCompressor compressor = new ElliottSwingCompressor(series);
 * // 或者使用带有显式值的主构造方法：
 * // ElliottSwingCompressor compressor = new ElliottSwingCompressor(
 * //         closePrice.getValue(endIndex).multipliedBy(series.numFactory().numOf(0.01)), 2);
 *
 * ElliottWaveFacade facade = ElliottWaveFacade.zigZag(series, degree, Optional.of(customTolerance),
 *         Optional.of(compressor));
 *
 * // 相位指标使用具有自定义容差范围的自定义验证器
 * ElliottPhase phase = facade.phase().getValue(index);
 *
 * // 过滤波数使用压缩器
 * int filteredCount = facade.filteredWaveCount().getValue(index);
 *
 * // 基本波浪计数（不压缩）
 * int basicCount = facade.waveCount().getValue(index);
 * </pre>
 *
 * @since 0.22.0
 */
public final class ElliottWaveFacade {

    private final BarSeries series;
    private final ElliottSwingIndicator swingIndicator;
    private final Indicator<Num> priceIndicator;
    private final Optional<Num> fibTolerance;
    private final Optional<ElliottSwingCompressor> compressor;

    private ElliottPhaseIndicator phaseIndicator;
    private ElliottRatioIndicator ratioIndicator;
    private ElliottChannelIndicator channelIndicator;
    private ElliottWaveCountIndicator waveCountIndicator;
    private ElliottWaveCountIndicator filteredWaveCountIndicator;
    private ElliottConfluenceIndicator confluenceIndicator;
    private ElliottInvalidationIndicator invalidationIndicator;
    private ElliottScenarioIndicator scenarioIndicator;
    private ElliottProjectionIndicator projectionIndicator;
    private ElliottInvalidationLevelIndicator invalidationLevelIndicator;
    private ElliottTrendBiasIndicator trendBiasIndicator;

    private ElliottWaveFacade(final BarSeries series, final ElliottSwingIndicator swingIndicator,
            final Indicator<Num> priceIndicator, final Optional<Num> fibTolerance,
            final Optional<ElliottSwingCompressor> compressor) {
        this.series = Objects.requireNonNull(series, "series cannot be null");
        this.swingIndicator = Objects.requireNonNull(swingIndicator, "swingIndicator cannot be null").copy();
        this.priceIndicator = Objects.requireNonNull(priceIndicator, "priceIndicator cannot be null");
        this.fibTolerance = Objects.requireNonNull(fibTolerance, "fibTolerance cannot be null");
        this.compressor = Objects.requireNonNull(compressor, "compressor cannot be null");
    }

    /**
     * 使用基于分形技术的波动检测来创建艾略特波形态。
     *
     * @param series 源 K 线序列
     * @param window 在枢轴点前后要检查的 K 线数量
     * @param degree 波段级别元数据
     * @return 配置艾略特波浪面板
     * @since 0.22.0
     */
    public static ElliottWaveFacade fractal(final BarSeries series, final int window, final ElliottDegree degree) {
        return fractal(series, window, degree, Optional.empty(), Optional.empty());
    }

    /**
     * 使用基于分形的波段检测来创建艾略特波形态，并支持可选的自定义配置。
     *
     * @param series       源 K 线序列
     * @param window       在枢轴点前后要检查的 K 线数量
     * @param degree       波段级别元数据
     * @param fibTolerance 为相位和场景验证提供可选的自定义斐波那契容差（默认值为 0.05）。如果提供此容差，相位和场景指标将使用自定义的
     *                     {@link ElliottFibonacciValidator} 来替代默认的验证器。
     * @param compressor   可选的波段压缩器，用于过滤波计数。 当提供时，{@link #filteredWaveCount()}
     *                     将使用此压缩器在计数之前过滤波动。如果为空，{@link #filteredWaveCount()} 返回的内容与
     *                     {@link #waveCount()} 相同。
     * @return 配置艾略特波浪面板
     * @since 0.22.0
     */
    public static ElliottWaveFacade fractal(final BarSeries series, final int window, final ElliottDegree degree,
            final Optional<Num> fibTolerance, final Optional<ElliottSwingCompressor> compressor) {
        Objects.requireNonNull(series, "series cannot be null");
        Objects.requireNonNull(degree, "degree cannot be null");
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, window, degree);
        ClosePriceIndicator priceIndicator = new ClosePriceIndicator(series);
        return new ElliottWaveFacade(series, swingIndicator, priceIndicator, fibTolerance, compressor);
    }

    /**
     * 使用基于分形的波段检测来创建艾略特波浪的接口，并采用非对称的回顾/前瞻方式。
     *
     * @param series            源 K 线序列
     * @param lookbackLength    在候选点之前检查了 K 线
     * @param lookforwardLength 在候选枢轴点之后检查的 K 线
     * @param degree            波段级别元数据
     * @return 配置艾略特波浪面板
     * @since 0.22.0
     */
    public static ElliottWaveFacade fractal(final BarSeries series, final int lookbackLength,
            final int lookforwardLength, final ElliottDegree degree) {
        return fractal(series, lookbackLength, lookforwardLength, degree, Optional.empty(), Optional.empty());
    }

    /**
     * 使用基于分形技术的波动检测来创建艾略特波形态，该检测具有非对称的历史数据回顾/未来数据回顾功能，并支持可选的自定义配置。
     *
     * @param series            源 K 线序列
     * @param lookbackLength    在候选点之前检查了 K 线
     * @param lookforwardLength 在候选枢轴点之后检查的 K 线
     * @param degree            波段级别元数据
     * @param fibTolerance      为相位和场景验证提供可选的自定义斐波那契容差（默认值为
     *                          0.05）。如果提供此容差，相位和场景指标将使用自定义的
     *                          {@link ElliottFibonacciValidator} 来替代默认的验证器。
     * @param compressor        可选的波段压缩器，用于过滤波数统计。如果提供此选项，{@link #filteredWaveCount()}
     *                          将使用该压缩器在计数前过滤波段。如果此选项为空，{@link #filteredWaveCount()}
     *                          将返回与 {@link #waveCount()} 相同的结果。
     * @return 配置艾略特波浪面板
     * @since 0.22.0
     */
    public static ElliottWaveFacade fractal(final BarSeries series, final int lookbackLength,
            final int lookforwardLength, final ElliottDegree degree, final Optional<Num> fibTolerance,
            final Optional<ElliottSwingCompressor> compressor) {
        Objects.requireNonNull(series, "series cannot be null");
        Objects.requireNonNull(degree, "degree cannot be null");
        ElliottSwingIndicator swingIndicator = new ElliottSwingIndicator(series, lookbackLength, lookforwardLength,
                degree);
        ClosePriceIndicator priceIndicator = new ClosePriceIndicator(series);
        return new ElliottWaveFacade(series, swingIndicator, priceIndicator, fibTolerance, compressor);
    }

    /**
     * 使用基于 ZigZag 的波段检测，结合 ATR(14)反转阈值，创建一个艾略特波形态界面。
     *
     * @param series 源 K 线序列
     * @param degree 波段级别元数据
     * @return 配置艾略特波浪面板
     * @since 0.22.0
     */
    public static ElliottWaveFacade zigZag(final BarSeries series, final ElliottDegree degree) {
        return zigZag(series, degree, Optional.empty(), Optional.empty());
    }

    /**
     * 使用基于 ZigZag 的波段检测，结合 ATR(14)反转阈值，以及可选的自定义配置，创建一个艾略特波形态界面。
     *
     * @param series       源 K 线序列
     * @param degree       波段级别元数据
     * @param fibTolerance 为相位和场景验证提供可选的自定义斐波那契容差（默认值为 0.05）。如果提供此容差，相位和场景指标将使用自定义的
     *                     {@link ElliottFibonacciValidator} 来替代默认的验证器。
     * @param compressor   可选的波段压缩器，用于过滤波计数。 当提供时，{@link #filteredWaveCount()}
     *                     将使用此压缩器在计数之前过滤波动。如果为空，{@link #filteredWaveCount()} 返回的内容与
     *                     {@link #waveCount()} 相同。
     * @return 配置艾略特波浪面板
     * @since 0.22.0
     */
    public static ElliottWaveFacade zigZag(final BarSeries series, final ElliottDegree degree,
            final Optional<Num> fibTolerance, final Optional<ElliottSwingCompressor> compressor) {
        Objects.requireNonNull(series, "series cannot be null");
        Objects.requireNonNull(degree, "degree cannot be null");
        ElliottSwingIndicator swingIndicator = ElliottSwingIndicator.zigZag(series, degree);
        ClosePriceIndicator priceIndicator = new ClosePriceIndicator(series);
        return new ElliottWaveFacade(series, swingIndicator, priceIndicator, fibTolerance, compressor);
    }

    /**
     * 从自定义的波段指标中创建一个艾略特波浪界面。
     *
     * @param swingIndicator 自定义波浪指标
     * @param priceIndicator 用于汇合分析的价格参考
     * @return 配置艾略特波浪面板
     * @since 0.22.0
     */
    public static ElliottWaveFacade from(final ElliottSwingIndicator swingIndicator,
            final Indicator<Num> priceIndicator) {
        return from(swingIndicator, priceIndicator, Optional.empty(), Optional.empty());
    }

    /**
     * 从具有可选自定义配置的自定义波段指标中创建艾略特波浪外观。
     *
     * @param swingIndicator 自定义波浪指标
     * @param priceIndicator 用于汇合分析的价格参考
     * @param fibTolerance   为相位和场景验证提供可选的自定义斐波那契容差（默认值为
     *                       0.05）。如果提供此容差，相位和场景指标将使用自定义的
     *                       {@link ElliottFibonacciValidator} 来替代默认的验证器。
     * @param compressor     可选的波段压缩器，用于过滤波计数。 当提供时，{@link #filteredWaveCount()}
     *                       将使用此压缩器在计数之前过滤波动。如果为空，{@link #filteredWaveCount()}
     *                       返回的内容与 {@link #waveCount()} 相同。
     * @return 配置艾略特波浪面板
     * @since 0.22.0
     */
    public static ElliottWaveFacade from(final ElliottSwingIndicator swingIndicator,
            final Indicator<Num> priceIndicator, final Optional<Num> fibTolerance,
            final Optional<ElliottSwingCompressor> compressor) {
        Objects.requireNonNull(swingIndicator, "swingIndicator cannot be null");
        Objects.requireNonNull(priceIndicator, "priceIndicator cannot be null");
        return new ElliottWaveFacade(swingIndicator.getBarSeries(), swingIndicator, priceIndicator, fibTolerance,
                compressor);
    }

    /**
     * @return 底层 K 线序列
     * @since 0.22.0
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP", justification = "Returns the borrowed caller series by contract; "
            + "wave analysis reads the live series the indicators are bound to.")
    public BarSeries series() {
        return series;
    }

    /**
     * @return 所有界面组件所使用的波段指标
     * @since 0.22.0
     */
    public ElliottSwingIndicator swing() {
        return swingIndicator.copy();
    }

    /**
     * 返回相位指标，首次访问时动态生成
     * <p>
     * 如果在构建界面时提供了自定义的斐波那契容差，相位指标将使用该容差的自定义
     * {@link ElliottFibonacciValidator}。否则，它将使用默认验证器，其容差为 0.05。
     *
     * @return 相位指标（延迟创建）
     * @since 0.22.0
     */
    public ElliottPhaseIndicator phase() {
        return phaseInternal().copy();
    }

    private ElliottPhaseIndicator phaseInternal() {
        if (phaseIndicator == null) {
            if (fibTolerance.isPresent()) {
                phaseIndicator = new ElliottPhaseIndicator(swingIndicator, customFibValidator());
            } else {
                phaseIndicator = new ElliottPhaseIndicator(swingIndicator);
            }
        }
        return phaseIndicator;
    }

    /**
     * @return 一个斐波那契验证器，带有配置的自定义容忍度；仅在存在 {@code fibTolerance} 时才能调用
     */
    private ElliottFibonacciValidator customFibValidator() {
        return new ElliottFibonacciValidator(series.numFactory(), fibTolerance.get());
    }

    /**
     * @return 比例指标（延迟创建）
     * @since 0.22.0
     */
    public ElliottRatioIndicator ratio() {
        return ratioInternal().copy();
    }

    private ElliottRatioIndicator ratioInternal() {
        if (ratioIndicator == null) {
            ratioIndicator = new ElliottRatioIndicator(swingIndicator);
        }
        return ratioIndicator;
    }

    /**
     * @return 通道指标（延迟创建）
     * @since 0.22.0
     */
    public ElliottChannelIndicator channel() {
        return channelInternal().copy();
    }

    private ElliottChannelIndicator channelInternal() {
        if (channelIndicator == null) {
            channelIndicator = new ElliottChannelIndicator(swingIndicator);
        }
        return channelIndicator;
    }

    /**
     * @return 波形计数指标（懒散创建，未压缩）
     * @since 0.22.0
     */
    public ElliottWaveCountIndicator waveCount() {
        return waveCountInternal().copy();
    }

    private ElliottWaveCountIndicator waveCountInternal() {
        if (waveCountIndicator == null) {
            waveCountIndicator = new ElliottWaveCountIndicator(swingIndicator);
        }
        return waveCountIndicator;
    }

    /**
     * 在首次访问时，会延迟创建并返回过滤后的波形计数指标。
     * <p>
     * 如果在 facade
     * 建设过程中提供了波段压缩器，这种方法会返回一个波动计数指标，该指标在计数之前使用压缩器过滤掉不规范的波动。压缩器会移除不符合最小振幅和/或长度阈值的波动。
     * <p>
     * 如果未提供压缩器，此方法将返回与 {@link #waveCount()} 相同的指标，该指标未经过过滤，仅统计了所有的波动。
     *
     * @return 过滤波数指标（创建较晚，如有压缩工具则进行压缩处理）
     * @see ElliottSwingCompressor
     * @since 0.22.0
     */
    public ElliottWaveCountIndicator filteredWaveCount() {
        return filteredWaveCountInternal().copy();
    }

    private ElliottWaveCountIndicator filteredWaveCountInternal() {
        if (filteredWaveCountIndicator == null) {
            if (compressor.isPresent()) {
                filteredWaveCountIndicator = new ElliottWaveCountIndicator(swingIndicator, compressor.get());
            } else {
                // 如果未配置压缩器，则返回基本波数
                filteredWaveCountIndicator = waveCountInternal();
            }
        }
        return filteredWaveCountIndicator;
    }

    /**
     * @return 汇聚指标（延迟创建）
     * @since 0.22.0
     */
    public ElliottConfluenceIndicator confluence() {
        return confluenceInternal().copy();
    }

    private ElliottConfluenceIndicator confluenceInternal() {
        if (confluenceIndicator == null) {
            confluenceIndicator = new ElliottConfluenceIndicator(priceIndicator, ratioInternal(), channelInternal());
        }
        return confluenceIndicator;
    }

    /**
     * @return 无效指标（临时创建）
     * @since 0.22.0
     */
    public ElliottInvalidationIndicator invalidation() {
        return invalidationInternal().copy();
    }

    private ElliottInvalidationIndicator invalidationInternal() {
        if (invalidationIndicator == null) {
            invalidationIndicator = new ElliottInvalidationIndicator(phaseInternal());
        }
        return invalidationIndicator;
    }

    /**
     * @return 场景指标提供了替代的波动解释（临时创建的）
     * @since 0.22.0
     */
    public ElliottScenarioIndicator scenarios() {
        return scenariosInternal().copy();
    }

    private ElliottScenarioIndicator scenariosInternal() {
        if (scenarioIndicator == null) {
            if (fibTolerance.isPresent()) {
                final ElliottScenarioGenerator generator = new ElliottScenarioGenerator(series.numFactory(),
                        customFibValidator());
                scenarioIndicator = new ElliottScenarioIndicator(swingIndicator, channelInternal(), generator);
            } else {
                scenarioIndicator = new ElliottScenarioIndicator(swingIndicator, channelInternal());
            }
        }
        return scenarioIndicator;
    }

    /**
     * @return 斐波那契目标点的预测指标（已创建）
     * @since 0.22.0
     */
    public ElliottProjectionIndicator projection() {
        return projectionInternal().copy();
    }

    private ElliottProjectionIndicator projectionInternal() {
        if (projectionIndicator == null) {
            projectionIndicator = new ElliottProjectionIndicator(scenariosInternal());
        }
        return projectionIndicator;
    }

    /**
     * @return 无效级别指标（临时创建的）
     * @since 0.22.0
     */
    public ElliottInvalidationLevelIndicator invalidationLevel() {
        return invalidationLevelInternal().copy();
    }

    private ElliottInvalidationLevelIndicator invalidationLevelInternal() {
        if (invalidationLevelIndicator == null) {
            invalidationLevelIndicator = new ElliottInvalidationLevelIndicator(scenariosInternal());
        }
        return invalidationLevelIndicator;
    }

    /**
     * @return 从场景方向衍生出的趋势偏差指标。
     * @since 0.22.2
     */
    public ElliottTrendBiasIndicator trendBias() {
        return trendBiasInternal().copy();
    }

    private ElliottTrendBiasIndicator trendBiasInternal() {
        if (trendBiasIndicator == null) {
            trendBiasIndicator = new ElliottTrendBiasIndicator(scenariosInternal());
        }
        return trendBiasIndicator;
    }

    /**
     * 获取指定索引下的最高置信度基础情况场景。
     *
     * @param index K 线索引
     * @return 基础情况场景，或者如果没有场景存在则为空
     * @since 0.22.0
     */
    public Optional<ElliottScenario> primaryScenario(final int index) {
        return scenariosInternal().primaryScenario(index);
    }

    /**
     * 获取指定索引下的替代情景（不包括基础情景）。
     *
     * @param index K 线索引
     * @return 按置信度排序的替代场景列表
     * @since 0.22.0
     */
    public List<ElliottScenario> alternativeScenarios(final int index) {
        return scenariosInternal().alternatives(index);
    }

    /**
     * 获取指定索引处特定阶段的置信度评分。
     *
     * @param index K 线索引
     * @param phase 需要检查的信心阶段
     * @return 置信度评分（0.0 - 1.0），如果没有匹配的场景则显示为 0.0
     * @since 0.22.0
     */
    public Num confidenceForPhase(final int index, final ElliottPhase phase) {
        final ElliottScenarioSet scenarioSet = scenariosInternal().getValue(index);
        return scenarioSet.byPhase(phase)
                .base()
                .map(ElliottScenario::confidenceScore)
                .orElse(series.numFactory().zero());
    }

    /**
     * 检查所有高置信度情景在当前阶段是否一致。
     *
     * @param index K 线索引
     * @return {@code true} 如果情景显示强烈的一致性
     * @since 0.22.0
     */
    public boolean hasScenarioConsensus(final int index) {
        return scenariosInternal().hasStrongConsensus(index);
    }

    /**
     * 在高置信度场景下，获取共识阶段的结果。
     *
     * @param index K 线索引
     * @return 共识阶段，或如果没有共识则选为 NONE
     * @since 0.22.0
     */
    public ElliottPhase scenarioConsensus(final int index) {
        return scenariosInternal().consensus(index);
    }

    /**
     * 获取指定索引下场景的简要描述。
     *
     * @param index K 线索引
     * @return 人类可理解的情景概述
     * @since 0.22.0
     */
    public String scenarioSummary(final int index) {
        return scenariosInternal().getValue(index).summary();
    }
}
