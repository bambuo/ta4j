/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.analysis.event.BinningStrategy;
import org.ta4j.core.analysis.event.EventMutualInformationConfig;
import org.ta4j.core.analysis.event.EventMutualInformationEvaluator;
import org.ta4j.core.analysis.event.EventMutualInformationResult;
import org.ta4j.core.indicators.NetMomentumIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.PreviousValueIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.indicators.statistics.DynamicTimeWarpingDistanceIndicator;
import org.ta4j.core.indicators.statistics.LeadLagCorrelationIndicator;
import org.ta4j.core.indicators.statistics.LeadLagCorrelationIndicator.LagSelectionPolicy;
import org.ta4j.core.indicators.statistics.LeadLagCorrelationIndicator.Profile;
import org.ta4j.core.indicators.zigzag.ZigZagPivotHighIndicator;
import org.ta4j.core.indicators.zigzag.ZigZagPivotLowIndicator;
import org.ta4j.core.indicators.zigzag.ZigZagStateIndicator;
import org.ta4j.core.num.Num;

import ta4jexamples.datasources.JsonFileBarSeriesDataSource;

/**
 * 演示了在一个确定性的数据集上，三个高级的关系分析功能：领先/滞后相关性分析（TLCC）、有界动态时间弯曲（DTW）以及事件感知的互信息。
 *
 * <p>
 * 该测试夹具是一个经过精心设计的、固化的 Coinbase BTC
 * 日常数据集，从示例类路径中加载，因此该演示可以完全重现，无需网络访问。网络动量作为预测因子；收盘价作为比较序列；因果性 ZigZag
 * 波段确认作为布尔事件目标。
 * </p>
 *
 * <p>
 * <strong>确认时间语义：</strong>的 ZigZag 布尔指标在确认先前枢轴点后的 K 线处为 {@code true}。MI
 * 评估针对当前或未来的 K 线窗口中的这些确认索引（偏移量零表示样本自身的 K 线）；它不会读取超出所提供的分析分区之外的目标索引。
 * </p>
 *
 * <p>
 * 该报告描述了现象，但并未声称具有预测性因果关系：相关性、形状距离和互信息描述的是关联，而非因果关系。
 * </p>
 *
 * @see LeadLagCorrelationIndicator
 * @see DynamicTimeWarpingDistanceIndicator
 * @see EventMutualInformationEvaluator
 */
public final class LeadLagDtwEventAnalysisExample {

    private static final Logger LOG = LogManager.getLogger(LeadLagDtwEventAnalysisExample.class);

    /** 来自示例类路径的已承诺的每日 BTC 数据集。 */
    private static final String DATASET_RESOURCE = "Coinbase-BTC-USD-PT1D-20230616_20231011.json";

    private LeadLagDtwEventAnalysisExample() {
    }

    private static BarSeries loadDataset() {
        BarSeries series = JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries(DATASET_RESOURCE);
        if (series == null || series.isEmpty()) {
            throw new IllegalStateException("Required dataset '" + DATASET_RESOURCE + "' is missing or empty");
        }
        return series;
    }

    /**
     * 三个演示工作流的结果。
     *
     * @param profile     净动量与收盘价的 TLCC 图表。
     * @param dtwDistance Net Momentum 与价格波浪之间的 DTW 距离
     * @param swingHighMi 净动量事件与当前或未来高点的确认情况
     * @param swingLowMi  净动量事件与当前或未来的低点确认情况
     */
    record DemoResult(Profile profile, Num dtwDistance, EventMutualInformationResult swingHighMi,
            EventMutualInformationResult swingLowMi) {
    }

    /**
     * 运行演示并返回三个工作流结果
     *
     * @return TLCC 轮廓、DTW 距离以及振幅高值/低值 MI 评估
     */
    static DemoResult run() {
        BarSeries series = loadDataset();
        int lastIndex = series.getEndIndex();

        ClosePriceIndicator close = new ClosePriceIndicator(series);
        NetMomentumIndicator momentum = new NetMomentumIndicator(
                NumericIndicator.of(close).minus(new PreviousValueIndicator(close, 1)), 5, 0);
        ZigZagStateIndicator zigZagState = new ZigZagStateIndicator(close, 60);
        ZigZagPivotHighIndicator swingHighConfirmation = new ZigZagPivotHighIndicator(zigZagState);
        ZigZagPivotLowIndicator swingLowConfirmation = new ZigZagPivotLowIndicator(zigZagState);

        // 能力A：在有限的延迟范围内，领先/滞后相关性分析。
        // 对称便利构造方法搜索区间[-20, 20]；正值滞后意味着第一个指标领先于第二个指标。
        LeadLagCorrelationIndicator leadLag = new LeadLagCorrelationIndicator(momentum, close, 32, 20,
                LagSelectionPolicy.MAXIMUM_ABSOLUTE_CORRELATION);
        Profile profile = leadLag.getProfile(lastIndex);
        LOG.info("TLCC: {} defined lags of {}, best lags {}, selected lag {} with correlation {}",
                profile.points().stream().filter(point -> point.isDefined()).count(), profile.points().size(),
                profile.bestLags(), profile.selectedLag(), profile.selectedCorrelation());

        // 能力B：波之间的有界 DTW 形状距离，采用推荐的简短配置（z 分数归一化、平方局部成本、Sakoe-Chiba 半径 5、路径长度归一化）。
        DynamicTimeWarpingDistanceIndicator dtw = new DynamicTimeWarpingDistanceIndicator(momentum, close, 32,
                DynamicTimeWarpingDistanceIndicator.Config.shapeComparison(5));
        Num dtwDistance = dtw.getValue(lastIndex);
        LOG.info("DTW: z-score shape distance (window 32, Sakoe-Chiba radius 5) = {}", dtwDistance);

        // 能力C：动量状态的事件感知 MI 与当前或未来的确认之间的关系。便捷配置会限制在可用的范围内。
        EventMutualInformationConfig miConfig = new EventMutualInformationConfig(0, 3, 8,
                BinningStrategy.EQUAL_FREQUENCY);
        EventMutualInformationEvaluator miEvaluator = new EventMutualInformationEvaluator();
        EventMutualInformationResult swingHighMi = miEvaluator.evaluate(momentum, swingHighConfirmation, 0, lastIndex,
                miConfig);
        LOG.info("Swing-high MI: samples={} positives={} rate={} MI={} nats, H(Y)={} nats, normalized={}",
                swingHighMi.sampleCount(), swingHighMi.positiveTargetCount(), swingHighMi.positiveTargetRate(),
                swingHighMi.mutualInformationNats(), swingHighMi.targetEntropyNats(),
                swingHighMi.normalizedMutualInformation());
        EventMutualInformationResult swingLowMi = miEvaluator.evaluate(momentum, swingLowConfirmation, 0, lastIndex,
                miConfig);
        LOG.info("Swing-low MI: samples={} positives={} rate={} MI={} nats, H(Y)={} nats, normalized={}",
                swingLowMi.sampleCount(), swingLowMi.positiveTargetCount(), swingLowMi.positiveTargetRate(),
                swingLowMi.mutualInformationNats(), swingLowMi.targetEntropyNats(),
                swingLowMi.normalizedMutualInformation());

        return new DemoResult(profile, dtwDistance, swingHighMi, swingLowMi);
    }

    /**
     * 运行示例。
     *
     * @param args 忽略
     */
    public static void main(String[] args) {
        run();
    }
}
