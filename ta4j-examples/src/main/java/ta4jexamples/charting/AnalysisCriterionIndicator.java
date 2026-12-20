/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting;

import org.ta4j.core.AnalysisCriterion;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Trade;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.Num;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 一个通过计算每根 K 线指标值来可视化 {@link AnalysisCriterion} 随时间变化的指标，该指标值基于部分交易记录。
 *
 * <p>
 * 对于每根 K 线索引，该指标会创建一个部分交易记录，其中仅包含截至该索引为止已进入（以及可选择平仓的）持仓，然后为该部分记录计算指标值。
 * 这允许将分析指标以时间序列的形式在图表中可视化呈现。
 * </p>
 *
 * @since 0.19
 */
public class AnalysisCriterionIndicator extends CachedIndicator<Num> {

    private final AnalysisCriterion criterion;
    private final TradingRecord fullTradingRecord;
    private final List<Trade> allTrades;
    private final String label;

    /**
     * 构建 AnalysisCriterionIndicator。
     *
     * @param series        K 线序列
     * @param criterion     用于可视化的分析指标
     * @param tradingRecord 完整的交易记录
     * @throws NullPointerException 如果任何参数为空
     */
    public AnalysisCriterionIndicator(BarSeries series, AnalysisCriterion criterion, TradingRecord tradingRecord) {
        super(series);
        this.criterion = Objects.requireNonNull(criterion, "Criterion cannot be null");
        this.fullTradingRecord = Objects.requireNonNull(tradingRecord, "Trading record cannot be null");
        this.allTrades = new ArrayList<>(tradingRecord.getTrades());
        this.label = deriveLabel(criterion);
    }

    @Override
    protected Num calculate(int index) {
        // 创建部分交易记录，交易额最高可达该指数。
        TradingRecord partialRecord = createPartialTradingRecord(index);

        // 计算部分记录的指标值
        return criterion.calculate(getBarSeries(), partialRecord);
    }

    @Override
    public int getCountOfUnstableBars() {
        // 分析指标没有不稳定的 K 线——它们是根据交易记录进行计算的
        return 0;
    }

    /**
     * 还会创建一个部分交易记录，其中仅包含截至指定索引为止发生的交易。
     *
     * @param upToIndex 需要包含的最大 K 线索引
     * @return 部分交易记录
     */
    private TradingRecord createPartialTradingRecord(int upToIndex) {
        // 筛选交易条件，即交易索引小于等于 upToIndex 的交易
        List<Trade> partialTrades = new ArrayList<>();
        for (Trade trade : allTrades) {
            if (trade.getIndex() <= upToIndex) {
                partialTrades.add(trade);
            }
        }

        // 从筛选后的交易记录中创建新的交易记录
        if (partialTrades.isEmpty()) {
            // 返回具有相同成本模型和起始类型的空记录
            return new BaseTradingRecord(fullTradingRecord.getStartingType(),
                    fullTradingRecord.getTransactionCostModel(), fullTradingRecord.getHoldingCostModel());
        }

        Trade[] tradesArray = partialTrades.toArray(new Trade[0]);
        return new BaseTradingRecord(fullTradingRecord.getTransactionCostModel(),
                fullTradingRecord.getHoldingCostModel(), tradesArray);
    }

    @Override
    public String toString() {
        return label;
    }

    private static String deriveLabel(AnalysisCriterion criterion) {
        String simpleName = criterion.getClass().getSimpleName();
        if (simpleName.endsWith("Criterion") && simpleName.length() > "Criterion".length()) {
            simpleName = simpleName.substring(0, simpleName.length() - "Criterion".length());
        }
        return simpleName.isEmpty() ? criterion.getClass().getSimpleName() : simpleName;
    }
}
