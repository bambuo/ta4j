/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis.forecast;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.analysis.montecarlo.MonteCarloContext;
import org.ta4j.core.analysis.montecarlo.MonteCarloMethod;
import org.ta4j.core.analysis.montecarlo.NormalInverseGammaForecastMethod;
import org.ta4j.core.analysis.montecarlo.ShockPathMonteCarloMethod;
import org.ta4j.core.indicators.forecast.EwmaReturnForecastStateIndicator;
import org.ta4j.core.indicators.forecast.MonteCarloReturnProjectionIndicator;
import org.ta4j.core.indicators.forecast.MonteCarloReturnProjectionIndicator.ShockModel;
import org.ta4j.core.indicators.forecast.MonteCarloReturnProjectionIndicator.VolatilityUpdateMode;
import org.ta4j.core.indicators.forecast.projection.Forecast;
import org.ta4j.core.indicators.forecast.state.ReturnForecastState;
import org.ta4j.core.indicators.forecast.state.ReturnMoments;
import org.ta4j.core.indicators.helpers.LogReturnIndicator;
import org.ta4j.core.num.Num;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import ta4jexamples.datasources.JsonFileBarSeriesDataSource;

/**
 * 可替换的蒙特卡洛技术及其流畅组合的动态前推校准测试。
 *
 * <p>
 * 每条臂都连接着一个 {@link MonteCarloMethod} 到
 * {@link MonteCarloReturnProjectionIndicator.Builder#monteCarloMethod(MonteCarloMethod)}：
 * 四种 {@link ShockPathMonteCarloMethod} 冲击/波动率组合、Normal-Inverse-Gamma
 * 后验预测方法、后验与平滑残差相结合的方法（{@link NormalInverseGammaForecastMethod#overSmoothedResiduals()}），以及由
 * {@link MonteCarloMethod#pooledWith(MonteCarloMethod)}、{@link MonteCarloMethod#widenedByRecentVolatility()}
 * 和 {@link MonteCarloMethod#withStudentTScaleMixing()} 构建的组合。 每个分支都共享相同的 EWMA
 * 状态、回溯窗口、期限、迭代次数和种子值，因此可以进行比较。 每个臂部都采用了一种捕获方法，因此原始终端累积对数收益率样本仍然可用于基于真实样本的
 * CRPS。
 *
 * <p>
 * 每个起点 {@code i} 的指标根据实现的 {@code h}-K 线对数收益率进行评分：
 * <ul>
 * <li>中心间隔覆盖：在 {@code [q05, q95]} 范围内实现的收益率比例，与 90%名义范围相比；</li>
 * <li>在 {@code q05}、{@code q50} 和 {@code q95} 的分位数处出现下跌；</li>
 * <li>基于样本的周期相关回归散度（CRPS）的终端累计收益率分布；</li>
 * <li>每个策略的不稳定率（该技术未返回稳定结果）。</li>
 * </ul>
 *
 * <p>
 * 起源还被前向实现的波动率三分位数（即预测窗口内单柱状收益率的 RMS）所分割，在这种情况之下，正态-逆伽马 iid 正态似然预计会错过波动率聚集现象。
 *
 * <p>
 * 该实验是确定性的：结果以 JSON 格式增量式呈现，位于 {@code temp/walk-forward-calibration/} 下。
 *
 * @since 0.26.1
 */
public final class WalkForwardCalibrationBakeoffExample {

    /** S&amp;P 500 周历史数据，约 4 千条决策在h=4 时。 */
    static final String SP500_RESOURCE = "YahooFinance-SP500-PT7D-19500103_20260730.json";

    /** Coinbase ETH-USD 日历史数据，约 9.5 年。 */
    static final String ETH_RESOURCE = "Coinbase-ETH-USD-PT1D-20160517_20251028.json";

    static final int HORIZON = 4;
    static final int LOOKBACK = 252;
    static final int ITERATION_COUNT = 1000;
    static final long SEED = 42L;
    static final double EWMA_DECAY = 0.94d;
    static final double NOMINAL_COVERAGE = 0.90d;
    static final double[] PINBALL_QUANTILES = new double[] { 0.05d, 0.5d, 0.95d };
    static final int CHECKPOINT_EVERY = 250;
    private static final Logger LOG = LogManager.getLogger(WalkForwardCalibrationBakeoffExample.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();
    private static final List<DatasetSpec> DATASETS = List.of(new DatasetSpec(SP500_RESOURCE, "SP500-weekly", "sp500"),
            new DatasetSpec(ETH_RESOURCE, "ETH-USD-daily", "eth"));

    private WalkForwardCalibrationBakeoffExample() {
    }

    /**
     * 在已提交的固化数据集中进行校准测试。
     *
     * @param args 第一个可选参数是一个正整数，用于限制向前推进的时间段（默认：所有可用的时间段）
     */
    public static void main(String[] args) {
        int decisionCap = decisionCapFromArgs(args);
        for (DatasetSpec dataset : DATASETS) {
            runBakeoff(dataset, decisionCap);
        }
        LOG.info("Bake-off complete for {} datasets; results under temp/walk-forward-calibration/.", DATASETS.size());
    }

    static void runBakeoff(DatasetSpec dataset, int decisionCap) {
        BarSeries series = loadSeries(dataset.resource());
        LogReturnIndicator returns = new LogReturnIndicator(series);
        EwmaReturnForecastStateIndicator state = new EwmaReturnForecastStateIndicator(returns);
        List<ArmSpec> arms = arms();

        int endIndex = series.getEndIndex();
        int lastDecision = endIndex - HORIZON;
        int firstDecision = Math.max(LOOKBACK, state.getCountOfUnstableBars());
        if (decisionCap > 0) {
            firstDecision = Math.max(firstDecision, lastDecision - decisionCap + 1);
        }
        if (firstDecision > lastDecision) {
            LOG.warn("{}: empty decision range [{}, {}]; nothing to evaluate", dataset.label(), firstDecision,
                    lastDecision);
            return;
        }

        LOG.info("{}: bars={}, decisions=[{}, {}], horizon={}, lookback={}, iterations={}, seed={}", dataset.label(),
                series.getBarCount(), firstDecision, lastDecision, HORIZON, LOOKBACK, ITERATION_COUNT, SEED);

        List<Double> forwardVols = new ArrayList<>();
        List<Integer> usableOrigins = new ArrayList<>();
        for (int index = firstDecision; index <= lastDecision; index++) {
            Double forwardVol = forwardVolatilityRMS(returns, index, HORIZON);
            if (forwardVol == null) {
                continue;
            }
            ReturnMoments moments = stableMoments(state, index);
            if (moments == null || !validWindow(returns, index, LOOKBACK)) {
                continue;
            }
            forwardVols.add(forwardVol);
            usableOrigins.add(index);
        }

        if (usableOrigins.isEmpty()) {
            LOG.warn("{}: no usable origins after state/window gating", dataset.label());
            return;
        }
        double[] tercileBounds = tercileBounds(forwardVols);

        List<ArmResult> results = new ArrayList<>();
        for (ArmSpec arm : arms) {
            Path checkpoint = outputDirectory().resolve(dataset.token() + "-" + arm.token() + ".json");
            Accumulator acc = evaluateArm(arm, returns, state, usableOrigins, tercileBounds, checkpoint);
            results.add(acc.toResult(arm.name()));
            if (acc.sampleCount == 0) {
                LOG.warn("{} {}: no stable samples; unstable={} (100%)", dataset.label(), arm.name(),
                        acc.unstableCount);
                continue;
            }
            LOG.info(
                    "{} {}: samples={}, unstable={} ({}%), coverage={}% (nominal {}%), "
                            + "crps={}, pinball q05={} q50={} q95={}",
                    dataset.label(), arm.name(), acc.sampleCount, acc.unstableCount,
                    100d * acc.unstableCount / usableOrigins.size(), 100d * acc.coverageHits / acc.sampleCount,
                    100d * NOMINAL_COVERAGE, String.format("%.5f", acc.crps / acc.sampleCount),
                    String.format("%.5f", acc.pinball05 / acc.sampleCount),
                    String.format("%.5f", acc.pinball50 / acc.sampleCount),
                    String.format("%.5f", acc.pinball95 / acc.sampleCount));
        }

        BakeoffResult aggregate = new BakeoffResult(dataset.label(), dataset.resource(), HORIZON, LOOKBACK,
                ITERATION_COUNT, SEED, usableOrigins.size(), results);
        writeJson(outputDirectory().resolve(dataset.token() + "-bakeoff.json"), aggregate);
        LOG.info("{}: wrote aggregate {}", dataset.label(),
                outputDirectory().resolve(dataset.token() + "-bakeoff.json"));
    }

    private static List<ArmSpec> arms() {
        MonteCarloMethod posteriorOverSmoothed = NormalInverseGammaForecastMethod.withEmpiricalPriors()
                .overSmoothedResiduals();
        MonteCarloMethod posteriorOverNormal = NormalInverseGammaForecastMethod.withEmpiricalPriors()
                .overResiduals(
                        new ShockPathMonteCarloMethod(ShockModel.NORMAL, VolatilityUpdateMode.CONSTANT, EWMA_DECAY));
        MonteCarloMethod bootstrapEwma = new ShockPathMonteCarloMethod(ShockModel.HISTORICAL_BOOTSTRAP,
                VolatilityUpdateMode.EWMA, EWMA_DECAY);
        return List.of(
                new ArmSpec("standardized-empirical-ewma", "STANDARDIZED_EMPIRICAL+EWMA",
                        new ShockPathMonteCarloMethod(ShockModel.STANDARDIZED_EMPIRICAL, VolatilityUpdateMode.EWMA,
                                EWMA_DECAY)),
                new ArmSpec("normal-constant", "NORMAL+CONSTANT",
                        new ShockPathMonteCarloMethod(ShockModel.NORMAL, VolatilityUpdateMode.CONSTANT, EWMA_DECAY)),
                new ArmSpec("historical-bootstrap-ewma", "HISTORICAL_BOOTSTRAP+EWMA", bootstrapEwma),
                new ArmSpec("smoothed-empirical-ewma", "SMOOTHED_EMPIRICAL+EWMA",
                        new ShockPathMonteCarloMethod(ShockModel.SMOOTHED_EMPIRICAL, VolatilityUpdateMode.EWMA,
                                EWMA_DECAY)),
                new ArmSpec("nig-empirical-priors", "NI-GAMMA", NormalInverseGammaForecastMethod.withEmpiricalPriors()),
                new ArmSpec("posterior-smoothed-empirical", "NIG-COMPOSED", posteriorOverSmoothed),
                new ArmSpec("nig-composed-recentvol", "NIG-COMPOSED+RECENTVOL",
                        posteriorOverSmoothed.widenedByRecentVolatility()),
                new ArmSpec("nig-composed-ttail", "NIG-COMPOSED+TTAIL",
                        posteriorOverSmoothed.withStudentTScaleMixing()),
                new ArmSpec("nig-composed-recentvol-ttail", "NIG-COMPOSED+RECENTVOL+TTAIL",
                        posteriorOverSmoothed.widenedByRecentVolatility().withStudentTScaleMixing()),
                new ArmSpec("nig-normal-composed-recentvol-ttail", "NIG-NORMAL+RECENTVOL+TTAIL",
                        posteriorOverNormal.widenedByRecentVolatility().withStudentTScaleMixing()),
                new ArmSpec("ensemble-boot-nig-recentvol-ttail", "ENSEMBLE-BOOT+NIG+RECENTVOL+TTAIL",
                        bootstrapEwma.pooledWith(posteriorOverSmoothed)
                                .widenedByRecentVolatility()
                                .withStudentTScaleMixing()));
    }

    /**
     * 在可用的原始数据上评估一个臂，并持续进行每个原始数据的脏写操作，以确保进程在中断后仍能继续运行。
     */
    private static Accumulator evaluateArm(ArmSpec arm, LogReturnIndicator returns,
            EwmaReturnForecastStateIndicator state, List<Integer> usableOrigins, double[] tercileBounds,
            Path checkpoint) {
        SampleCapture capture = new SampleCapture(arm.method());
        MonteCarloReturnProjectionIndicator projection = MonteCarloReturnProjectionIndicator.builder(state)
                .horizon(HORIZON)
                .iterationCount(ITERATION_COUNT)
                .lookbackBarCount(LOOKBACK)
                .seed(SEED)
                .monteCarloMethod(capture)
                .build();
        Accumulator acc = new Accumulator();
        List<OriginRow> rows = new ArrayList<>();
        int logged = 0;
        for (int index : usableOrigins) {
            Num realizedReturn = realizedReturn(returns, index, HORIZON);
            Forecast forecast = projection.getValue(index);
            List<Num> terminalSamples = capture.take();
            if (!forecast.isStable() || terminalSamples == null) {
                acc.unstableCount++;
            } else {
                double[] samples = toPrimitiveDoubles(terminalSamples);
                java.util.Arrays.sort(samples);
                double q05 = percentile(samples, 0.05d);
                double q50 = percentile(samples, 0.50d);
                double q95 = percentile(samples, 0.95d);
                double realized = realizedReturn.doubleValue();
                double coverageHit = realized >= q05 && realized <= q95 ? 1d : 0d;
                double pinball05 = pinball(0.05d, q05, realized);
                double pinball50 = pinball(0.50d, q50, realized);
                double pinball95 = pinball(0.95d, q95, realized);
                double crps = crps(samples, realized);

                acc.sampleCount++;
                acc.coverageHits += coverageHit;
                acc.pinball05 += pinball05;
                acc.pinball50 += pinball50;
                acc.pinball95 += pinball95;
                acc.crps += crps;
                rows.add(new OriginRow(index,
                        tercileBucket(forwardVolatilityRMS(returns, index, HORIZON).doubleValue(), tercileBounds),
                        coverageHit, pinball05, pinball50, pinball95, crps));
            }

            if (++logged % CHECKPOINT_EVERY == 0) {
                LOG.info("  {}: {} origins evaluated, {} unstable", arm.name(), acc.sampleCount + acc.unstableCount,
                        acc.unstableCount);
                // 在长时间的运行过程中持续进行进度测试（包括行数和不稳定的运行次数），并在中断后保留逐渐丰富的证据（根据 AGENTS.md 分析规则）。
                writeJson(checkpoint, new ArmCheckpoint(arm.name(), acc.unstableCount, List.copyOf(rows)));
            }
        }
        if (!rows.isEmpty() || acc.unstableCount > 0) {
            writeJson(checkpoint, new ArmCheckpoint(arm.name(), acc.unstableCount, List.copyOf(rows)));
        }
        acc.rows = rows;
        return acc;
    }

    private static ReturnMoments stableMoments(EwmaReturnForecastStateIndicator state, int index) {
        ReturnForecastState value = state.getValue(index);
        if (value == null) {
            return null;
        }
        ReturnMoments moments = value.moments();
        return moments != null && moments.index() == index && moments.isStable() ? moments : null;
    }

    private static boolean validWindow(LogReturnIndicator returns, int index, int lookback) {
        for (int i = index - lookback + 1; i <= index; i++) {
            if (!Num.isFinite(returns.getValue(i))) {
                return false;
            }
        }
        return true;
    }

    private static Num realizedReturn(LogReturnIndicator returns, int index, int horizon) {
        Num sum = returns.getBarSeries().numFactory().zero();
        for (int i = index + 1; i <= index + horizon; i++) {
            Num value = returns.getValue(i);
            if (!Num.isFinite(value)) {
                return null;
            }
            sum = sum.plus(value);
        }
        return sum;
    }

    /**
     * 未来已实现波动率的代理值，取预测窗口 {@code (index, index+horizon]} 内各根 K 线对数收益率的均方根。
     */
    private static Double forwardVolatilityRMS(LogReturnIndicator returns, int index, int horizon) {
        double sumSquares = 0d;
        for (int i = index + 1; i <= index + horizon; i++) {
            Num value = returns.getValue(i);
            if (!Num.isFinite(value)) {
                return null;
            }
            double r = value.doubleValue();
            sumSquares += r * r;
        }
        return Math.sqrt(sumSquares / horizon);
    }

    private static double[] toPrimitiveDoubles(List<Num> samples) {
        double[] out = new double[samples.size()];
        for (int i = 0; i < samples.size(); i++) {
            out[i] = samples.get(i).doubleValue();
        }
        return out;
    }

    private static double percentile(double[] sorted, double probability) {
        int n = sorted.length;
        if (n == 1) {
            return sorted[0];
        }
        double rank = probability * (n - 1);
        int lo = (int) Math.floor(rank);
        int hi = (int) Math.ceil(rank);
        if (lo == hi) {
            return sorted[lo];
        }
        double weight = rank - lo;
        return sorted[lo] * (1d - weight) + sorted[hi] * weight;
    }

    private static double pinball(double probability, double quantile, double realized) {
        double diff = realized - quantile;
        return Math.max(probability * diff, (probability - 1d) * diff);
    }

    /**
     * 基于样本的 CRPS，用于描述从排序后的样本出发，以线性时间计算出的实际收益率与累计收益率之间的关系。
     */
    static double crps(double[] sorted, double realized) {
        int n = sorted.length;
        double meanAbs = 0d;
        double weighted = 0d;
        for (int k = 1; k <= n; k++) {
            double sample = sorted[k - 1];
            meanAbs += Math.abs(sample - realized);
            weighted += (2.0 * k - n - 1) * sample;
        }
        return meanAbs / n - weighted / ((double) n * n);
    }

    private static double[] tercileBounds(List<Double> values) {
        double[] sorted = values.stream().mapToDouble(Double::doubleValue).toArray();
        java.util.Arrays.sort(sorted);
        int low = (int) Math.floor(sorted.length / 3.0);
        int high = (int) Math.floor(2.0 * sorted.length / 3.0);
        return new double[] { sorted[low], sorted[high] };
    }

    private static int tercileBucket(double value, double[] bounds) {
        if (value < bounds[0]) {
            return 0;
        }
        return value < bounds[1] ? 1 : 2;
    }

    private static BarSeries loadSeries(String resource) {
        return Objects.requireNonNull(JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries(resource),
                resource + " resource was not available");
    }

    private static Path outputDirectory() {
        Path dir = Path.of("temp", "walk-forward-calibration");
        try {
            Files.createDirectories(dir);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException("Failed to create output directory " + dir, e);
        }
        return dir;
    }

    private static void writeJson(Path path, Object value) {
        // 将内容写入一个临时文件，并原子性地替换目标文件，以防止在写入过程中中断时导致之前保存的持久化检查点变成不完整、无效的 JSON 格式（AGENTS.md
        // 增量证据规则）。
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp" + System.nanoTime());
        try {
            Files.writeString(tmp, GSON.toJson(value));
            try {
                Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException | java.nio.file.FileAlreadyExistsException e) {
                Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException("Failed to write " + path, e);
        }
    }

    private static int decisionCapFromArgs(String[] args) {
        if (args.length == 0) {
            return 0;
        }
        int cap = Integer.parseInt(args[0]);
        if (cap < 1) {
            throw new IllegalArgumentException("decision cap must be >= 1");
        }
        return cap;
    }

    private record DatasetSpec(String resource, String label, String token) {
    }

    private record ArmSpec(String token, String name, MonteCarloMethod method) {
    }

    /**
     * 记录最近一次调用的样本，以便引擎的播种和窗口组装保持准确性，同时原始数据仍可用于 CRPS。
     */
    private static final class SampleCapture implements MonteCarloMethod {

        private final MonteCarloMethod delegate;
        private List<Num> samples;

        private SampleCapture(MonteCarloMethod delegate) {
            this.delegate = delegate;
        }

        @Override
        public List<Num> terminalReturns(MonteCarloContext context) {
            samples = delegate.terminalReturns(context);
            return samples;
        }

        /** 返回并清除自上次调用以来记录的样本数据。 */
        private List<Num> take() {
            List<Num> taken = samples;
            samples = null;
            return taken;
        }
    }

    /** 增量每支股票的证据，写入到支股票检查点文件中。 */
    private record ArmCheckpoint(String arm, int unstableCount, List<OriginRow> rows) {
    }

    private record OriginRow(int index, int regime, double coverageHit, double pinball05, double pinball50,
            double pinball95, double crps) {
    }

    static final class Accumulator {
        int sampleCount;
        int unstableCount;
        double coverageHits;
        double pinball05;
        double pinball50;
        double pinball95;
        double crps;
        List<OriginRow> rows = List.of();

        double coverageRate() {
            return sampleCount == 0 ? Double.NaN : coverageHits / sampleCount;
        }

        double meanPinball05() {
            return sampleCount == 0 ? Double.NaN : pinball05 / sampleCount;
        }

        double meanPinball50() {
            return sampleCount == 0 ? Double.NaN : pinball50 / sampleCount;
        }

        double meanPinball95() {
            return sampleCount == 0 ? Double.NaN : pinball95 / sampleCount;
        }

        double meanCrps() {
            return sampleCount == 0 ? Double.NaN : crps / sampleCount;
        }

        ArmResult toResult(String armName) {
            Double[] overall = new Double[] { box(coverageRate()), box(meanPinball05()), box(meanPinball50()),
                    box(meanPinball95()), box(meanCrps()) };
            return new ArmResult(armName, sampleCount, unstableCount, overall,
                    new RegimeResult[] { regimeResult(0), regimeResult(1), regimeResult(2) });
        }

        private static Double box(double value) {
            return Double.isNaN(value) ? null : value;
        }

        private RegimeResult regimeResult(int regime) {
            int count = 0;
            double coverageHits = 0d;
            double pinball05 = 0d;
            double pinball50 = 0d;
            double pinball95 = 0d;
            double crps = 0d;
            for (OriginRow row : rows) {
                if (row.regime() != regime) {
                    continue;
                }
                count++;
                coverageHits += row.coverageHit();
                pinball05 += row.pinball05();
                pinball50 += row.pinball50();
                pinball95 += row.pinball95();
                crps += row.crps();
            }
            return new RegimeResult(regimeName(regime), count, count == 0 ? null : coverageHits / count,
                    count == 0 ? null : pinball05 / count, count == 0 ? null : pinball50 / count,
                    count == 0 ? null : pinball95 / count, count == 0 ? null : crps / count);
        }

        private static String regimeName(int regime) {
            return switch (regime) {
            case 0 -> "low";
            case 1 -> "mid";
            default -> "high";
            };
        }
    }

    /**
     * 当某个政权没有稳定的起源时（例如，在较小的决策上限下），该政团的指标为 {@code null}，因此 JSON 格式保持良好，不会输出非有限数字。
     *
     * @param regime    低 | 中 | 高
     * @param count     制度中的稳定起源
     * @param coverage  制度下的覆盖率，或为空时为零
     * @param pinball05 在q05 级别的平均球戏，或者为空时为零
     * @param pinball50 在Q50 处进行的平均弹球游戏，或者为空时为零
     * @param pinball95 在q95 处进行平均弹球游戏，或者为空时为零
     * @param crps      当为空时，平均 CRPS 为 null
     */
    record RegimeResult(String regime, int count, Double coverage, Double pinball05, Double pinball50, Double pinball95,
            Double crps) {
    }

    /**
     * {@code metrics} 在所有稳定来源上等于
     * {@code [coverage, pinball05, pinball50, pinball95, crps]}；当没有稳定来源时，进入点为
     * {@code null}。
     */
    record ArmResult(String name, int stableCount, int unstableCount, Double[] metrics, RegimeResult[] regimes) {
    }

    record BakeoffResult(String dataset, String resource, int horizon, int lookback, int iterations, long seed,
            int usableOrigins, List<ArmResult> arms) {
    }
}