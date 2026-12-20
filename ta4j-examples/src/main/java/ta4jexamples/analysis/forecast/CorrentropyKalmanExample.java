/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis.forecast;

import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.CorrentropyKalmanFilterIndicator;
import org.ta4j.core.indicators.CorrentropyKalmanWeightIndicator;
import org.ta4j.core.indicators.KalmanNoiseIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.num.Num;

import ta4jexamples.datasources.JsonFileBarSeriesDataSource;

/**
 * 展示了对固定的S&amp;P 500 周系列数据的强大相关性卡尔曼平滑处理。
 *
 * <p>
 * 该示例构建了动态过程，并根据 ATR 计算测量噪声方差，使得Q 和R 保持在平方价格单位内：
 *
 * <pre>
 * Q = max(1e-8, 0.0625 * ATR(14)^2)
 * R = max(1e-8, 0.25 * ATR(14)^2)
 * </pre>
 *
 * 这是一份明确的说明性指南，而非关于Q/R 的精确或普遍适用的声明：实际部署应基于数据源自身的规模来生成噪声，并针对一个基准进行测试来验证其准确性。
 *
 * <p>
 * 核心带宽是无量纲的，因为相关熵误差被测量噪声的标准差所消除。 被标为白色的测量误差 {@code e_y = (y_t - x) / sqrt(R_t)}
 * 作为 {@code exp(-e_y^2 / (2 * sigma^2))} 进入内核：其中，{@code sigma = 2.0}
 * 表示接近预测状态的单一测量值，该测量值会被赋予全权重；当偏差达到测量噪声等级时，权重会逐渐下降，而内核在大约十一个标准差之后才会完全拒绝该测量值（即权重为零），而普通噪声则基本不会受到影响。
 *
 * <p>
 * 仅遍历最近 {@value #WALK_BARS} 根周 K 线。滤波器在窗口中首次获得有效 ATR 衍生 Q/R 的 K 线处初始化（ATR
 * 预热完成后），从而以近期价格水平为起点，避免因持续拒绝观测值而停留在 20 世纪 50 年代的初始价格水平。
 *
 *
 * @since 0.24.2
 */
public final class CorrentropyKalmanExample {

    static final String SP500_RESOURCE = "YahooFinance-SP500-PT7D-19500103_20260730.json";
    static final int ATR_BAR_COUNT = 14;
    static final int SUSTAINED_WINDOW = 20;
    static final int WALK_BARS = 520;
    static final double MINIMUM_VARIANCE = 1e-8;
    static final double PROCESS_ATR_VARIANCE_SCALE = 0.0625;
    static final double MEASUREMENT_ATR_VARIANCE_SCALE = 0.25;
    static final double KERNEL_BANDWIDTH = 2.0;

    private static final Logger LOG = LogManager.getLogger(CorrentropyKalmanExample.class);

    private CorrentropyKalmanExample() {
    }

    /**
     * 执行离线相关性卡尔曼滤波算法。
     *
     * @param args 忽略
     */
    public static void main(String[] args) {
        BarSeries series = loadSeries();
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        ATRIndicator atr = new ATRIndicator(series, ATR_BAR_COUNT);

        NumericIndicator atrVariance = NumericIndicator.of(atr).squared();
        KalmanNoiseIndicator processNoise = new KalmanNoiseIndicator(
                atrVariance.multipliedBy(PROCESS_ATR_VARIANCE_SCALE).max(MINIMUM_VARIANCE));
        KalmanNoiseIndicator measurementNoise = new KalmanNoiseIndicator(
                atrVariance.multipliedBy(MEASUREMENT_ATR_VARIANCE_SCALE).max(MINIMUM_VARIANCE));

        CorrentropyKalmanFilterIndicator filter = new CorrentropyKalmanFilterIndicator(close, processNoise,
                measurementNoise, series.numFactory().numOf(KERNEL_BANDWIDTH));
        CorrentropyKalmanWeightIndicator weight = filter.measurementWeight();
        Indicator<Num> residual = filter.residual();
        Indicator<Num> rejectionWeightedResidual = rejectionWeightedResidual(residual, weight);
        SMAIndicator smoothedResidualMagnitude = new SMAIndicator(NumericIndicator.of(residual).abs(),
                SUSTAINED_WINDOW);

        int endIndex = series.getEndIndex();
        int firstIndex = Math.max(filter.getCountOfUnstableBars(), atr.getCountOfUnstableBars());
        LOG.info("Ossified ^GSPC weekly series: bars={}, first={}, last={}, resource={}", series.getBarCount(),
                series.getFirstBar().getEndTime(), series.getLastBar().getEndTime(), SP500_RESOURCE);
        LOG.info(
                "Noise recipe (illustrative, not calibrated): Q=max({}, {}*ATR^2); R=max({}, {}*ATR^2). Bandwidth sigma={} (dimensionless).",
                MINIMUM_VARIANCE, PROCESS_ATR_VARIANCE_SCALE, MINIMUM_VARIANCE, MEASUREMENT_ATR_VARIANCE_SCALE,
                KERNEL_BANDWIDTH);
        LOG.info("Latest bar: close={}, robustEstimate={}, residual={}, measurementWeight={}", close.getValue(endIndex),
                filter.getValue(endIndex), residual.getValue(endIndex), weight.getValue(endIndex));

        int wickIndex = largestSingleBarMoveIndex(close, firstIndex, endIndex);
        LOG.info("Isolated wick at index {} (one-bar move {}): inspecting estimate/weight/residual around it",
                wickIndex, String.format("%.2f", oneBarMove(close, wickIndex)));
        for (int i = Math.max(firstIndex, wickIndex - 1); i <= Math.min(endIndex, wickIndex + 1); i++) {
            LOG.info("  index {}: close={}, estimate={}, weight={}, residual={}", i, close.getValue(i),
                    filter.getValue(i), weight.getValue(i), residual.getValue(i));
        }

        int sustainedStart = largestCumulativeMoveStart(close, firstIndex, endIndex - SUSTAINED_WINDOW + 1);
        LOG.info(
                "Sustained move: {} bars starting at index {} (cumulative move {}); weight stays low while the "
                        + "source outruns the state",
                SUSTAINED_WINDOW, sustainedStart,
                String.format("%.2f", cumulativeMove(close, sustainedStart, sustainedStart + SUSTAINED_WINDOW - 1)));
        for (int i = sustainedStart; i <= Math.min(endIndex, sustainedStart + SUSTAINED_WINDOW - 1); i++) {
            LOG.info("  index {}: close={}, estimate={}, weight={}, residual={}", i, close.getValue(i),
                    filter.getValue(i), weight.getValue(i), residual.getValue(i));
        }

        LOG.info(
                "Downstream evidence composition (no trading strategy): rejection-factor-weighted residual={} at {}, "
                        + "SMA({}) of |residual|={} at {}, latest close={}",
                rejectionWeightedResidual.getValue(endIndex), endIndex, SUSTAINED_WINDOW,
                smoothedResidualMagnitude.getValue(endIndex), endIndex, close.getValue(endIndex));
    }

    static BarSeries loadSeries() {
        BarSeries full = Objects.requireNonNull(JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries(SP500_RESOURCE),
                "S&P 500 resource was not available");
        int endExclusive = full.getEndIndex() + 1;
        int start = Math.max(full.getBeginIndex(), endExclusive - WALK_BARS);
        return full.getSubSeries(start, endExclusive);
    }

    /**
     * 通过每个测量中未被接受的份额来计算残差。
     *
     * @param residual          过滤残差
     * @param measurementWeight 在 {@code [0, 1]} 中接受的测量份额
     * @return {@code residual * (1 - measurementWeight)}
     */
    static Indicator<Num> rejectionWeightedResidual(Indicator<Num> residual, Indicator<Num> measurementWeight) {
        NumericIndicator rejectionFactor = NumericIndicator.of(measurementWeight).multipliedBy(-1).plus(1);
        return NumericIndicator.of(residual).multipliedBy(rejectionFactor);
    }

    private static int largestSingleBarMoveIndex(ClosePriceIndicator close, int fromIndex, int toIndex) {
        int best = fromIndex;
        double bestMove = Math.abs(oneBarMove(close, fromIndex));
        for (int i = fromIndex + 1; i <= toIndex; i++) {
            double move = Math.abs(oneBarMove(close, i));
            if (move > bestMove) {
                bestMove = move;
                best = i;
            }
        }
        return best;
    }

    private static double oneBarMove(ClosePriceIndicator close, int index) {
        return close.getValue(index).doubleValue() - close.getValue(index - 1).doubleValue();
    }

    private static int largestCumulativeMoveStart(ClosePriceIndicator close, int fromIndex, int toIndex) {
        int best = fromIndex;
        double bestMove = Math.abs(cumulativeMove(close, fromIndex, fromIndex + SUSTAINED_WINDOW - 1));
        for (int i = fromIndex + 1; i <= toIndex; i++) {
            double move = Math.abs(cumulativeMove(close, i, i + SUSTAINED_WINDOW - 1));
            if (move > bestMove) {
                bestMove = move;
                best = i;
            }
        }
        return best;
    }

    private static double cumulativeMove(ClosePriceIndicator close, int startIndex, int endIndex) {
        return close.getValue(endIndex).doubleValue() - close.getValue(startIndex).doubleValue();
    }
}