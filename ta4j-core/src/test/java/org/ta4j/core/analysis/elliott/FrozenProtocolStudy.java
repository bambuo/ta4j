/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.analysis.elliott.swing.SwingDetector;
import org.ta4j.core.analysis.elliott.swing.SwingDetectors;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 执行已验证的 {@link ElliottStudyProtocol} 端到端流程。
 *
 * <p>
 * 这是冻结协议的包私有测试路径：经过类路径验证的 JSON 被转换为 {@link StudyRunner}
 * 配置，每个协议数据集都将被评估，并且每个报告都写在 {@code build/study-reports/}
 * 下。在运行时无法选择任何数据集、检测器、语法、规则、动量指标、空参数或种子； 任何未被协议编码的内容都无法加载或解析。
 * </p>
 *
 * @since 0.25.1
 */
final class FrozenProtocolStudy {

    private static final Logger LOG = LogManager.getLogger(FrozenProtocolStudy.class);
    private static final String FROZEN_PROTOCOL_FINGERPRINT = "320d6be02a7459e93ff91a5c3583f275472c3adbeb340a157754c717c7535deb";
    private static final List<String> FROZEN_COMPETING_MODES = List.of("3+3", "5+5", "change-point-baseline");
    private static final List<String> FROZEN_METRICS = List.of("completeOccupancyRate", "ambiguousRate", "noMatchRate",
            "confirmationLagBars", "labelStabilityJaccard", "evidencePassRate", "jointPassRate");

    private FrozenProtocolStudy() {
    }

    /**
     * 在所有数据集中运行内置的 CF-525 协议。
     *
     * @param args 忽略
     * @throws IOException 当报告无法写入时。
     */
    public static void main(String[] args) throws IOException {
        ElliottStudyProtocol protocol = ElliottStudyProtocol.load();
        run(protocol, Path.of("build", "study-reports"));
    }

    /**
     * 对提供的验证协议中的每个数据集进行评估，并为每个数据集生成一份 JSON 报告。
     *
     * @param protocol  已验证的研究方案
     * @param reportDir 目录接收 {@code <dataset>.json} 报告
     * @throws IOException 当报告无法写入时。
     */
    static void run(final ElliottStudyProtocol protocol, final Path reportDir) throws IOException {
        run(protocol, reportDir, DatasetListener.NONE);
    }

    /**
     * 对提供的验证过的协议中的每个数据集进行评估，为每个数据集生成一份 JSON 报告，并将每个数据集的结果报告给听众。
     *
     * <p>
     * 监听器可以附加一个观察者，并接收每个完成的报告；它永远无法更改协议的分析配置。 在观察、加载、评估或报告编写过程中出现失败的数据集将交给
     * {@link DatasetListener#failed} 处理；默认情况下，监听器会重新抛出异常，保留快速失败机制以及已检查的I/O 失败情况。
     * 当监听器处理失败时，任何过时的或部分报告文件在继续处理下一个数据集之前会被删除；报告路径下的目录则保持不变。
     * </p>
     *
     * @param protocol  已验证的研究方案
     * @param reportDir 目录接收 {@code <dataset>.json} 报告
     * @param listener  数据集结果监听器
     * @throws IOException 当无法编写报告或已失败的报告无法被删除时。
     * @since 0.25.1
     */
    static void run(final ElliottStudyProtocol protocol, final Path reportDir, final DatasetListener listener)
            throws IOException {
        run(protocol, reportDir, listener, DatasetExecution.DEFAULT);
    }

    static void run(final ElliottStudyProtocol protocol, final Path reportDir, final DatasetListener listener,
            final DatasetExecution execution) throws IOException {
        validateExecutableProtocol(protocol);
        Supplier<SwingDetector> primaryDetector = resolveDetector(protocol, protocol.primaryDetector());
        List<DetectorRobustnessMatrix.DetectorSpec> robustness = new ArrayList<>();
        for (ElliottStudyProtocol.DetectorConfiguration detector : protocol.detectorConfigurations()) {
            String name = detector.name();
            Supplier<SwingDetector> resolved = resolveDetector(protocol, name);
            robustness.add(new DetectorRobustnessMatrix.DetectorSpec(name, resolved));
        }
        Function<BarSeries, Indicator<Num>> momentumFactory = momentumFactory(protocol.momentumIndicator());

        Files.createDirectories(reportDir);
        for (ElliottStudyProtocol.DatasetSpec dataset : protocol.datasets()) {
            // 冻结的协议会严格执行其声明中的竞争规则。
            // 未声明的内核实验不计入报告范围。
            List<String> competingModes = protocol.competingGrammars();
            StudyRunner.Configuration configuration = configuration(protocol, robustness);
            StudyRunner runner = StudyRunner.frozenPreregistered(primaryDetector, momentumFactory, configuration,
                    protocol.ablationSet());
            BarSeries series;
            StudyReport report;
            Path target = reportDir.resolve(dataset.id() + ".json");
            try {
                StudyObserver observer = openObserver(listener, dataset.id());
                series = OssifiedElliottWaveSeriesLoader.loadSeries(FrozenProtocolStudy.class, dataset.resource(),
                        dataset.asset(), dataset.sha256(), LOG);
                if (series == null) {
                    throw new IllegalStateException("protocol dataset could not be loaded: " + dataset.id());
                }
                LOG.info(
                        "evaluating dataset {} ({}): study design {}, ensemble {} members per block length {}, competing modes {}",
                        dataset.id(), dataset.asset(), protocol.studyDesign(), protocol.nullEnsemble().ensembleSize(),
                        protocol.nullEnsemble().blockLengths(), competingModes);
                report = execution.evaluate(runner, dataset.asset(), series, observer);
                writeReport(target, report, execution);
            } catch (RuntimeException failure) {
                listener.failed(dataset.id(), failure);
                if (!Files.isDirectory(target)) {
                    Files.deleteIfExists(target);
                }
                continue;
            }
            LOG.info("wrote study report {} for {}", target, dataset.asset());
            listener.completed(dataset.id(), runner, series, report, target);
        }
    }

    /**
     * 打开数据集的观察器，将I/O 失败错误忽略，因此仅针对该数据集出现失败。
     */
    private static StudyObserver openObserver(final DatasetListener listener, final String datasetId) {
        try {
            return listener.observer(datasetId);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot open study observer for " + datasetId + ": " + e.getMessage(), e);
        }
    }

    /**
     * 编写一个数据集的报告，将I/O 失败的错误类型重新抛出，以便仅影响该数据集。
     */
    private static void writeReport(final Path target, final StudyReport report, final DatasetExecution execution) {
        try {
            execution.write(target, report.toJson());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write study report " + target + ": " + e.getMessage(), e);
        }
    }

    /**
     * 真实数据集执行，仅能在有限的生命周期和I/O 测试中替换。
     */
    interface DatasetExecution {
        DatasetExecution DEFAULT = new DatasetExecution() {
        };

        default StudyReport evaluate(final StudyRunner runner, final String assetId, final BarSeries series,
                final StudyObserver observer) {
            return runner.evaluate(assetId, series, series.getBeginIndex(), series.getEndIndex(), observer);
        }

        default void write(final Path target, final String contents) throws IOException {
            Files.writeString(target, contents);
        }
    }

    /**
     * 构建被冻结协议执行的锁定运行器配置。
     *
     * @param protocol   已验证的研究方案
     * @param robustness 解决鲁棒性检测矩阵问题。
     * @return 冻结运行配置
     */
    private static StudyRunner.Configuration configuration(final ElliottStudyProtocol protocol,
            final List<DetectorRobustnessMatrix.DetectorSpec> robustness) {
        return new StudyRunner.Configuration(partitions(protocol), protocol.fingerprintSha256(),
                protocol.nullEnsemble().seed(), protocol.nullEnsemble().blockLengths(),
                protocol.nullEnsemble().ensembleSize(), List.copyOf(robustness), protocol.primaryDetector(),
                protocol.competingGrammars());
    }

    /**
     * 接收每个数据集运行后的冻结协议结果。
     *
     * @since 0.25.1
     */
    interface DatasetListener {

        /** 未观测的监听器捕获并重新抛出数据集失败。 */
        DatasetListener NONE = new DatasetListener() {
        };

        /**
         * 为可选的观察器提供某个数据集的实态数据评估功能。
         *
         * @param datasetId 协议数据集 ID
         * @return 观察者，或 {@code null} 表示未捕获
         * @throws IOException 当无法打开观察者时
         */
        default StudyObserver observer(final String datasetId) throws IOException {
            return null;
        }

        /**
         * 在报告完成后会收到一个已完成的数据集评估。
         *
         * @param datasetId  协议数据集 ID
         * @param runner     生成报告的执行者
         * @param series     评估的源序列
         * @param report     已完成报告
         * @param reportFile 撰写报告文件
         * @throws IOException 当后续的文件无法生成时
         */
        default void completed(final String datasetId, final StudyRunner runner, final BarSeries series,
                final StudyReport report, final Path reportFile) throws IOException {
        }

        /**
         * 接收到一份在观察、加载、评估或报告撰写过程中出现失败的数据集。默认的监听器会重新抛出I/O 错误，导致已检查的代码和其他运行时错误保持不变。
         *
         * @param datasetId 协议数据集 ID
         * @param failure   观测、加载、评估或报告撰写失败。
         * @throws IOException 当数据集的读写出现故障时，或者无法写入故障的残差时。
         */
        default void failed(final String datasetId, final RuntimeException failure) throws IOException {
            if (failure instanceof UncheckedIOException ioFailure) {
                throw ioFailure.getCause();
            }
            throw failure;
        }
    }

    private static StudyRunner.Partitions partitions(ElliottStudyProtocol protocol) {
        List<StudyRunner.Partition> entries = new ArrayList<>();
        entries.add(new StudyRunner.Partition("calibration", protocol.partitions().calibrationStart(),
                protocol.partitions().calibrationEnd()));
        entries.add(new StudyRunner.Partition("validation", protocol.partitions().validationStart(),
                protocol.partitions().validationEnd()));
        entries.add(new StudyRunner.Partition("holdout", protocol.partitions().holdoutStart(),
                protocol.partitions().holdoutEnd()));
        return new StudyRunner.Partitions(entries, protocol.partitions().forbiddenCalibrationStart());
    }

    private static Supplier<SwingDetector> resolveDetector(ElliottStudyProtocol protocol, String name) {
        for (ElliottStudyProtocol.DetectorConfiguration detector : protocol.detectorConfigurations()) {
            if (!detector.name().equals(name)) {
                continue;
            }
            List<Integer> params = detector.params();
            return switch (detector.factory()) {
            case "fractal" -> {
                yield () -> SwingDetectors.fractal(requiredParam(detector, params));
            }
            case "slopeChange" -> {
                yield () -> SwingDetectors.slopeChange(requiredParam(detector, params));
            }
            case "prominence" -> SwingDetectors::prominence;
            default ->
                throw new IllegalStateException("protocol detector factory is not executable: " + detector.factory());
            };
        }
        throw new IllegalArgumentException("unknown detector configuration: " + name);
    }

    private static void validateExecutableProtocol(final ElliottStudyProtocol protocol) {
        if (protocol == null) {
            throw new IllegalArgumentException("protocol must not be null");
        }
        if (!FROZEN_PROTOCOL_FINGERPRINT.equals(protocol.fingerprintSha256())
                || !"cf525-elliott-hypothesis-study".equals(protocol.protocolId())
                || !"1.0.0".equals(protocol.version()) || !"retrospective-exploratory".equals(protocol.studyDesign())
                || !"H1".equals(protocol.h1().id()) || !"MOTIVE_5".equals(protocol.h1().grammar())
                || !"H2".equals(protocol.h2().id()) || !"CYCLE_5_3".equals(protocol.h2().grammar())) {
            throw new IllegalArgumentException(
                    "protocol fingerprint, hypotheses, or study design are not the frozen CF-525 path");
        }
        if (!FROZEN_COMPETING_MODES.equals(protocol.competingGrammars()) || !FROZEN_METRICS.equals(protocol.metrics())
                || !RuleAblation.frozenModeNames().equals(protocol.ablationSet())) {
            throw new IllegalArgumentException("protocol grammar, metric, or ablation set is not frozen");
        }
        if (!"fractal-w5".equals(protocol.primaryDetector()) || !"RSI".equals(protocol.momentumIndicator().type())
                || protocol.momentumIndicator().barCount() != 14
                || !"stationary-block-bootstrap".equals(protocol.nullEnsemble().type())
                || !List.of(20, 60).equals(protocol.nullEnsemble().blockLengths())
                || protocol.nullEnsemble().ensembleSize() != 200 || protocol.nullEnsemble().seed() != 5_252_026L) {
            throw new IllegalArgumentException("protocol executable specifications are not the frozen CF-525 path");
        }
        final ElliottStudyProtocol.Partitions partitions = protocol.partitions();
        if (!LocalDate.of(2010, 1, 1).equals(partitions.calibrationStart())
                || !LocalDate.of(2019, 12, 31).equals(partitions.calibrationEnd())
                || !LocalDate.of(2020, 1, 1).equals(partitions.validationStart())
                || !LocalDate.of(2023, 6, 15).equals(partitions.validationEnd())
                || !LocalDate.of(2023, 6, 16).equals(partitions.holdoutStart())
                || !LocalDate.of(2026, 3, 6).equals(partitions.holdoutEnd())
                || !LocalDate.of(2024, 1, 1).equals(partitions.forbiddenCalibrationStart())) {
            throw new IllegalArgumentException("protocol partitions are not the frozen CF-525 windows");
        }
        final List<ElliottStudyProtocol.DetectorConfiguration> detectors = protocol.detectorConfigurations();
        if (detectors.size() != 4 || !detectorMatches(detectors.get(0), "fractal-w3", "fractal", List.of(3))
                || !detectorMatches(detectors.get(1), "fractal-w5", "fractal", List.of(5))
                || !detectorMatches(detectors.get(2), "prominence-default", "prominence", List.of())
                || !detectorMatches(detectors.get(3), "slope-change-w5", "slopeChange", List.of(5))) {
            throw new IllegalArgumentException("protocol detector matrix is not the frozen CF-525 matrix");
        }
        if (protocol.datasets().size() != 2
                || !datasetMatches(protocol.datasets().get(0), "primary",
                        "/TradingView-INDEX_BTCUSD-PT1D-20091005_20260306.json", "primary", "BTC-USD", "PT1D",
                        "19621e98cb310fce9bf013d4963da0f6c7ab7f26f89a42af16a1a2408254e2fe")
                || !datasetMatches(protocol.datasets().get(1), "transfer-portability",
                        "/Coinbase-ETH-USD-PT1D-20160517_20251028.json", "transfer-portability", "ETH-USD", "PT1D",
                        "11f81500ef33b08fb6fe8d03c75b4afa343668521448afe345611ee83171a384")) {
            throw new IllegalArgumentException("protocol datasets are not the frozen CF-525 assets");
        }
    }

    private static boolean detectorMatches(final ElliottStudyProtocol.DetectorConfiguration configuration,
            final String name, final String factory, final List<Integer> params) {
        return name.equals(configuration.name()) && factory.equals(configuration.factory())
                && params.equals(configuration.params());
    }

    private static boolean datasetMatches(final ElliottStudyProtocol.DatasetSpec dataset, final String id,
            final String resource, final String role, final String asset, final String barSize, final String sha256) {
        return id.equals(dataset.id()) && resource.equals(dataset.resource()) && role.equals(dataset.role())
                && asset.equals(dataset.asset()) && barSize.equals(dataset.barSize())
                && sha256.equals(dataset.sha256());
    }

    private static int requiredParam(ElliottStudyProtocol.DetectorConfiguration detector, List<Integer> params) {
        if (params.isEmpty()) {
            throw new IllegalStateException("protocol detector requires one parameter: " + detector.name());
        }
        return params.get(0);
    }

    private static Function<BarSeries, Indicator<Num>> momentumFactory(ElliottStudyProtocol.MomentumSpec momentum) {
        if (!"RSI".equals(momentum.type())) {
            throw new IllegalStateException("unsupported momentum type: " + momentum.type());
        }
        int barCount = momentum.barCount();
        return series -> new RSIIndicator(new ClosePriceIndicator(series), barCount);
    }
}
