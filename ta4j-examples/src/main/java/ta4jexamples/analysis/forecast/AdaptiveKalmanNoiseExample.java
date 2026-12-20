/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis.forecast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.AbstractIndicator;
import org.ta4j.core.indicators.KalmanNoiseIndicator;
import org.ta4j.core.indicators.KinematicKalmanFilterIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.forecast.KinematicKalmanForecastStateIndicator;
import org.ta4j.core.indicators.forecast.KinematicKalmanPriceForecastIndicator;
import org.ta4j.core.indicators.forecast.projection.Forecast;
import org.ta4j.core.indicators.forecast.state.KinematicKalmanForecastState;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.LowestValueIndicator;
import org.ta4j.core.indicators.helpers.PreviousValueIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 演示了可选的 ATR/相对成交量卡尔曼噪声组合。
 *
 * <p>
 * ATR 平方提供了一个价格变化幅度指标。在明确的、未经校准的假设下，较高的相对成交量可以减少测量噪声。
 * 这些是自适应代理值，并非真实噪声方差的估计值，也不是新的卡尔曼默认值的体现。请参阅配套的 adaptive-kalman-noise.md 演练文档。
 *
 * @since 0.25.1
 */
public final class AdaptiveKalmanNoiseExample {

    static final int ATR_BAR_COUNT = 14;
    static final int VOLUME_BAR_COUNT = 20;
    static final int WALK_FORWARD_DECISIONS = 520;
    static final double MINIMUM_VARIANCE = 1e-8;
    static final double PROCESS_SCALE = 0.01;
    static final double MEASUREMENT_SCALE = 1;
    static final double MINIMUM_RELATIVE_VOLUME = 0.25;
    static final double MAXIMUM_RELATIVE_VOLUME = 4;
    static final double VOLUME_EXPONENT = 0.5;
    static final String LAST_CLOSE = "Last close";

    private static final Logger LOG = LogManager.getLogger(AdaptiveKalmanNoiseExample.class);

    private AdaptiveKalmanNoiseExample() {
    }

    /**
     * 运行离线、常见样本的一步预测比较。
     *
     * @param args 可选地使用 {@code --lag-noise} 来应用前一根 K 线的动态噪声功能
     * @since 0.25.1
     */
    public static void main(String[] args) {
        if (args.length > 1 || args.length == 1 && !"--lag-noise".equals(args[0])) {
            throw new IllegalArgumentException("Usage: AdaptiveKalmanNoiseExample [--lag-noise]");
        }
        boolean lagNoise = args.length == 1;
        BarSeries snapshot = KinematicKalmanForecastExample.loadSeries();
        // 捆绑的快照以部分周结束；getSubSeries 的结束索引是排他的，因此只有已完成的周仍作为预测目标。
        BarSeries completedWeeks = snapshot.getSubSeries(snapshot.getBeginIndex(), snapshot.getEndIndex());
        List<Model> models = createModels(completedWeeks, ATR_BAR_COUNT, VOLUME_BAR_COUNT, lagNoise);
        Evaluation evaluation = evaluate(models, new ClosePriceIndicator(completedWeeks), WALK_FORWARD_DECISIONS);

        LOG.info("Offline weekly comparison through {}: prior-bar noise={}, common samples={}, skipped origins={}",
                completedWeeks.getLastBar().getEndTime(), lagNoise, evaluation.sampleCount(),
                evaluation.skippedCount());
        Score lastClose = evaluation.scores().getLast();
        for (Score score : evaluation.scores()) {
            // 比率大于 1 意味着模型的预测结果将比当前收盘价更差。
            double relativeMae = score.meanAbsoluteError().doubleValue() / lastClose.meanAbsoluteError().doubleValue();
            LOG.info("{}: one-step MAE={}, RMSE={}, MAE vs last close={}x", score.name(),
                    format(score.meanAbsoluteError()), format(score.rootMeanSquaredError()),
                    String.format(Locale.ROOT, "%.3f", relativeMae));
        }
        for (Model model : models) {
            KinematicKalmanForecastState state = model.state().getValue(completedWeeks.getEndIndex());
            LOG.info("{}: corrected price={}, velocity={}, Q={}, R={}", model.name(), format(state.position()),
                    format(state.velocity()), format(state.processNoise()), format(state.measurementNoise()));
        }
        LOG.info("Parameters are illustrative and were not fitted. Evaluate other periods before accepting a recipe.");
        LOG.info("Scaling both Q and R by ATR squared does not, by itself, change their ratio.");
    }

    static NoiseInputs createNoise(Indicator<Num> atr, Indicator<Num> volume, int volumeWindow) {
        NumericIndicator variance = NumericIndicator.of(atr).squared().max(MINIMUM_VARIANCE);
        NumericIndicator relativeVolume = NumericIndicator.of(new RelativeVolumeIndicator(volume, volumeWindow))
                .max(MINIMUM_RELATIVE_VOLUME)
                .min(MAXIMUM_RELATIVE_VOLUME);
        KalmanNoiseIndicator processNoise = new KalmanNoiseIndicator(variance, PROCESS_SCALE);
        KalmanNoiseIndicator measurementNoise = new KalmanNoiseIndicator(
                variance.dividedBy(relativeVolume.pow(VOLUME_EXPONENT)), MEASUREMENT_SCALE);
        return new NoiseInputs(variance, relativeVolume, processNoise, measurementNoise);
    }

    static List<Model> createModels(BarSeries series, int atrWindow, int volumeWindow, boolean lagNoise) {
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        NoiseInputs noise = createNoise(new ATRIndicator(series, atrWindow), new VolumeIndicator(series), volumeWindow);
        KalmanNoiseIndicator fixedQ = KalmanNoiseIndicator.constant(series, PROCESS_SCALE);
        KalmanNoiseIndicator fixedR = KalmanNoiseIndicator.constant(series, MEASUREMENT_SCALE);
        KalmanNoiseIndicator dynamicQ = atDecisionTime(noise.processNoise(), lagNoise);
        KalmanNoiseIndicator dynamicR = atDecisionTime(noise.measurementNoise(), lagNoise);
        return List.of(model("Fixed Q/R", close, fixedQ, fixedR),
                model("ATR squared Q / fixed R", close, dynamicQ, fixedR),
                model("ATR squared Q / volume-adjusted R", close, dynamicQ, dynamicR));
    }

    private static KalmanNoiseIndicator atDecisionTime(KalmanNoiseIndicator noise, boolean lagNoise) {
        return lagNoise ? new KalmanNoiseIndicator(new PreviousValueIndicator(noise)) : noise;
    }

    private static Model model(String name, ClosePriceIndicator close, KalmanNoiseIndicator processNoise,
            KalmanNoiseIndicator measurementNoise) {
        KinematicKalmanForecastStateIndicator state = new KinematicKalmanForecastStateIndicator(close, processNoise,
                measurementNoise);
        return new Model(name, state, new KinematicKalmanFilterIndicator(state).forecast());
    }

    static Evaluation evaluate(List<Model> models, ClosePriceIndicator close, int decisionCount) {
        if (decisionCount < 1) {
            throw new IllegalArgumentException("decisionCount must be positive");
        }
        BarSeries series = close.getBarSeries();
        NumFactory numFactory = series.numFactory();
        int baseline = models.size();
        Num[] absoluteErrors = new Num[baseline + 1];
        Num[] squaredErrors = new Num[baseline + 1];
        Arrays.fill(absoluteErrors, numFactory.zero());
        Arrays.fill(squaredErrors, numFactory.zero());
        int sampleCount = 0;
        int skippedCount = 0;
        int firstOrigin = Math.max(series.getBeginIndex(), series.getEndIndex() - decisionCount);
        for (int origin = firstOrigin; origin < series.getEndIndex(); origin++) {
            Num[] predictions = new Num[baseline + 1];
            predictions[baseline] = close.getValue(origin);
            Num realized = close.getValue(origin + 1);
            boolean available = Num.isFinite(realized) && Num.isFinite(predictions[baseline]);
            for (int modelIndex = 0; available && modelIndex < baseline; modelIndex++) {
                Forecast forecast = models.get(modelIndex).forecast().getValue(origin);
                predictions[modelIndex] = forecast.mean();
                available = forecast.isStable() && Num.isFinite(predictions[modelIndex]);
            }
            if (!available) {
                skippedCount++;
                continue;
            }
            // 每个模型以及最后成交价的基准都使用相同的公认来源。
            for (int modelIndex = 0; modelIndex < predictions.length; modelIndex++) {
                Num error = realized.minus(predictions[modelIndex]);
                absoluteErrors[modelIndex] = absoluteErrors[modelIndex].plus(error.abs());
                squaredErrors[modelIndex] = squaredErrors[modelIndex].plus(error.multipliedBy(error));
            }
            sampleCount++;
        }
        List<Score> scores = new ArrayList<>();
        for (int modelIndex = 0; modelIndex <= baseline; modelIndex++) {
            String name = modelIndex == baseline ? LAST_CLOSE : models.get(modelIndex).name();
            Num mae = sampleCount == 0 ? NaN.NaN : absoluteErrors[modelIndex].dividedBy(numFactory.numOf(sampleCount));
            Num rmse = sampleCount == 0 ? NaN.NaN
                    : squaredErrors[modelIndex].dividedBy(numFactory.numOf(sampleCount)).sqrt();
            scores.add(new Score(name, mae, rmse));
        }
        return new Evaluation(sampleCount, skippedCount, List.copyOf(scores));
    }

    private static String format(Num value) {
        // 仅显示；评估本身则保留在序列的 Num 精度中。
        return String.format(Locale.ROOT, "%.4f", value.doubleValue());
    }

    // 唯一的自定义策略：缺失成交量视为中性，实际零成交量不计入统计。
    // 将此特定示例中的选择排除在 KalmanNoiseIndicator 和核心默认设置之外。
    private static final class RelativeVolumeIndicator extends AbstractIndicator<Num> {

        private final Indicator<Num> volume;
        private final SMAIndicator averageVolume;
        private final LowestValueIndicator lowestVolume;

        private RelativeVolumeIndicator(Indicator<Num> volume, int volumeWindow) {
            super(volume.getBarSeries());
            if (volumeWindow < 1) {
                throw new IllegalArgumentException("volumeWindow must be positive");
            }
            this.volume = volume;
            this.averageVolume = new SMAIndicator(volume, volumeWindow);
            this.lowestVolume = new LowestValueIndicator(volume, volumeWindow);
        }

        @Override
        public Num getValue(int index) {
            Num current = volume.getValue(index);
            if (Num.isFinite(current) && current.isNegative()) {
                return NaN.NaN;
            }
            // SMA 显示部分窗口；需要等待其指定的预热时间。
            if (!Num.isFinite(current)
                    || index - getBarSeries().getBeginIndex() < averageVolume.getCountOfUnstableBars()) {
                return getBarSeries().numFactory().one();
            }
            Num average = averageVolume.getValue(index);
            // 一份损坏的历史记录会削弱其可信度，直到其过期为止。
            if (!Num.isFinite(average) || !average.isPositive() || lowestVolume.getValue(index).isNegative()) {
                return getBarSeries().numFactory().one();
            }
            return current.dividedBy(average);
        }

        @Override
        public List<Indicator<?>> getDependencies() {
            return List.of(volume, averageVolume, lowestVolume);
        }

        @Override
        public int getCountOfUnstableBars() {
            // 与 ATR 方差不同，在成交量上升期间会定义中立的置信度。
            return 0;
        }
    }

    record NoiseInputs(Indicator<Num> priceVariance, Indicator<Num> relativeVolume, KalmanNoiseIndicator processNoise,
            KalmanNoiseIndicator measurementNoise) {
    }

    record Model(String name, KinematicKalmanForecastStateIndicator state,
            KinematicKalmanPriceForecastIndicator forecast) {
    }

    record Score(String name, Num meanAbsoluteError, Num rootMeanSquaredError) {
    }

    record Evaluation(int sampleCount, int skippedCount, List<Score> scores) {
    }
}
