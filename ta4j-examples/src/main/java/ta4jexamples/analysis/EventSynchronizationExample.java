/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis;

import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator;
import org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator.Result;
import org.ta4j.core.indicators.statistics.event.EventSynchronizationIndicator.Result.Match;
import org.ta4j.core.indicators.NetMomentumIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.indicators.helpers.CrossIndicator;
import org.ta4j.core.indicators.helpers.PreviousValueIndicator;
import org.ta4j.core.indicators.numeric.NumericIndicator;
import org.ta4j.core.indicators.zigzag.ZigZagPivotHighIndicator;
import org.ta4j.core.indicators.zigzag.ZigZagPivotLowIndicator;
import org.ta4j.core.indicators.zigzag.ZigZagStateIndicator;

import ta4jexamples.datasources.JsonFileBarSeriesDataSource;

/**
 * 展示将净动量零交叉与因果 ZigZag 确认事件以及 {@link EventSynchronizationIndicator} 进行对比的评分方法。
 *
 * <p>
 * 该测试夹具是一个经过精心设计的、固定的 Coinbase BTC
 * 日常数据集，从示例类路径中加载，因此该演示可以完全重现，且不需要网络访问。有两个工作流被评估：
 * </p>
 * <ul>
 * <li>波段高点：累积动量<em>下穿</em>零轴时，为预测事件；{@link ZigZagPivotHighIndicator} 转向
 * {@code true} 时，为参考事件</li>
 * <li>Swing 低点：累积动量<em>上穿</em>零轴的现象是预测事件；{@link ZigZagPivotLowIndicator} 转向
 * {@code true} 则是参考事件。</li>
 * </ul>
 *
 * <p>
 * 每个工作流都会生成一个滚动指标，其 {@code getValue(index)} 为关闭的后验窗口
 * {@code [index - barCount + 1, index]} 的F1 分数； 该演示程序会评估覆盖整个历史数据窗口的终端窗口，并通过
 * {@code getResult(index)} 打印出完整的匹配诊断信息。由于交叉指标显示了 6
 * 个不稳定窗口，因此终端窗口的起始位置位于交叉边界，而不是 0 位置；包含不可用历史数据的窗口会指向 {@code NaN}，而不是默默地缩小。
 *
 * <p>
 * <strong>确认时间语义：</strong>的 ZigZag 布尔指标在确认先前枢轴点变化的 K 线处呈现 {@code true}
 * 状态——即第一个能够确定反转的 K 线。 历史枢轴点可能比实际时间提前几根 K 线；F1 计算及所有匹配操作均基于确认索引进行。
 * 这个示例仅将历史转折点指数作为诊断工具进行打印；将确认信号追溯到其转折点指数属于未来预测信息，绝不应用于拟合计算。
 *
 * @see EventSynchronizationIndicator
 */
final class EventSynchronizationExample {

    private static final Logger LOG = LogManager.getLogger(EventSynchronizationExample.class);

    /** 来自示例类路径的已承诺的每日 BTC 数据集。 */
    private static final String DATASET_RESOURCE = "Coinbase-BTC-USD-PT1D-20230616_20231011.json";

    private EventSynchronizationExample() {
    }

    private static BarSeries loadDataset() {
        BarSeries series = JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries(DATASET_RESOURCE);
        if (series == null || series.isEmpty()) {
            throw new IllegalStateException("Required dataset '" + DATASET_RESOURCE + "' is missing or empty");
        }
        return series;
    }

    /**
     * 两个演示工作流的得分
     *
     * @param swingHighs 波段高值工作流结果
     * @param swingLows  Swing-low 工作流结果
     */
    record DemoResult(Result swingHighs, Result swingLows) {
    }

    /**
     * 运行演示并返回两个工作流的结果。
     *
     * @return Swing-high 和 Swing-low 终端窗口结果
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

        // CrossIndicator 是一个布尔指标，其 getCountOfUnstableBars()的值为 max(child unstable bars)
        // + 1，因此交叉点的预热边界会被遵守，而不是借用累积动量的边界。
        Indicator<Boolean> belowZeroCrosses = new CrossIndicator(momentum,
                new ConstantIndicator<>(series, series.numFactory().zero()));
        Indicator<Boolean> aboveZeroCrosses = new CrossIndicator(
                new ConstantIndicator<>(series, series.numFactory().zero()), momentum);

        // 终端窗口是指最后一个 Bars 结束、以交叉边界为起点的封闭后验范围：包含不稳定前缀的窗口将显示为 NaN，不会被静默截断。
        int stableStart = Math.max(series.getBeginIndex(),
                Math.max(belowZeroCrosses.getCountOfUnstableBars(), swingHighConfirmation.getCountOfUnstableBars()));
        int barCount = lastIndex - stableStart + 1;

        EventSynchronizationIndicator swingHighs = new EventSynchronizationIndicator(belowZeroCrosses,
                swingHighConfirmation, barCount, 12, 12);
        EventSynchronizationIndicator swingLows = new EventSynchronizationIndicator(aboveZeroCrosses,
                swingLowConfirmation, barCount, 12, 12);
        Result highResult = swingHighs.getResult(lastIndex);
        Result lowResult = swingLows.getResult(lastIndex);

        LOG.info("Swing highs: predicted={} reference={} matched={} precision={} recall={} F1={} meanOffset={}",
                highResult.predictedCount(), highResult.referenceCount(), highResult.matchedCount(),
                highResult.precision(), highResult.recall(), highResult.f1Score(), highResult.meanSignedOffset());
        logMatchDiagnostics(highResult, swingHighConfirmation, swingLowConfirmation, true);

        LOG.info("Swing lows: predicted={} reference={} matched={} precision={} recall={} F1={} meanOffset={}",
                lowResult.predictedCount(), lowResult.referenceCount(), lowResult.matchedCount(), lowResult.precision(),
                lowResult.recall(), lowResult.f1Score(), lowResult.meanSignedOffset());
        logMatchDiagnostics(lowResult, swingHighConfirmation, swingLowConfirmation, false);

        return new DemoResult(highResult, lowResult);
    }

    private static void logMatchDiagnostics(Result result, ZigZagPivotHighIndicator swingHighConfirmation,
            ZigZagPivotLowIndicator swingLowConfirmation, boolean swingHighs) {
        List<String> diagnostics = new ArrayList<>();
        for (Match match : result.matches()) {
            int confirmationIndex = match.referenceIndex();
            int pivotIndex = swingHighs ? swingHighConfirmation.getLatestSwingHighIndex(confirmationIndex)
                    : swingLowConfirmation.getLatestSwingLowIndex(confirmationIndex);
            // 枢轴索引仅用于诊断目的；评分则保留在确认索引中（即第一个可获取的数据条）。
            diagnostics.add("predicted@" + match.predictedIndex() + " -> confirmed@" + confirmationIndex + " (pivot@"
                    + pivotIndex + ", offset " + match.offsetBars() + ")");
        }
        LOG.info("Swing {} matches (confirmation indexes; pivot indexes are diagnostics): {}",
                swingHighs ? "high" : "low", diagnostics);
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
