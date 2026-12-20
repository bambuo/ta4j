/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis.forecast;

import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.forecast.EwmaReturnForecastStateIndicator;
import org.ta4j.core.indicators.forecast.OnlineChangePointForecastStateIndicator;
import org.ta4j.core.indicators.forecast.RoughVolatilityForecastStateIndicator;
import org.ta4j.core.indicators.forecast.state.OnlineChangePointForecastState;
import org.ta4j.core.indicators.forecast.state.ReturnForecastState;
import org.ta4j.core.indicators.forecast.state.RoughVolatilityForecastState;
import org.ta4j.core.indicators.helpers.LogReturnIndicator;

import ta4jexamples.datasources.JsonFileBarSeriesDataSource;

/**
 * 比较默认的 EWMA、高波动率以及在线变化点状态在固定的 BTC-USD 日线图上的表现。
 *
 * <p>
 * 该水库阶段再次扩展了这个例子，同时保留了相同的源序列和决策索引。
 *
 * @since 0.23.1
 */
public final class ForecastStateComparisonExample {

    private static final Logger LOG = LogManager.getLogger(ForecastStateComparisonExample.class);
    private static final String BTC_RESOURCE = "Coinbase-BTC-USD-PT1D-20230616_20231020.json";

    private ForecastStateComparisonExample() {
    }

    /**
     * 加载已提交的 BTC 系列数据，并报告最新的估计器状态。
     *
     * @param args 忽略
     * @since 0.23.1
     */
    public static void main(String[] args) {
        BarSeries series = Objects.requireNonNull(JsonFileBarSeriesDataSource.DEFAULT_INSTANCE.loadSeries(BTC_RESOURCE),
                "BTC resource was not available");
        LogReturnIndicator returns = new LogReturnIndicator(series);
        EwmaReturnForecastStateIndicator ewma = new EwmaReturnForecastStateIndicator(returns);
        RoughVolatilityForecastStateIndicator rough = new RoughVolatilityForecastStateIndicator(returns);
        OnlineChangePointForecastStateIndicator changePoint = new OnlineChangePointForecastStateIndicator(returns);

        int index = series.getEndIndex();
        ReturnForecastState ewmaState = ewma.getValue(index);
        RoughVolatilityForecastState roughState = rough.getValue(index);
        OnlineChangePointForecastState changePointState = changePoint.getValue(index);
        LOG.info("BTC EWMA state index={} stable={} observations={} mean={} volatility={}", index, ewmaState.isStable(),
                ewmaState.observationCount(), ewmaState.mean(), ewmaState.volatility());
        LOG.info(
                "BTC rough state index={} stable={} observations={} mean={} volatility={} hurst={} volOfVol={} horizonVariances={}",
                index, roughState.isStable(), roughState.observationCount(), roughState.mean(), roughState.volatility(),
                roughState.roughnessHurst(), roughState.volOfVol(), roughState.horizonVarianceForecasts());
        LOG.info(
                "BTC change-point state index={} stable={} observations={} mean={} volatility={} recentChangeProbability={} mostLikelyRunLength={} topRunLengths={}",
                index, changePointState.isStable(), changePointState.observationCount(), changePointState.mean(),
                changePointState.volatility(), changePointState.recentChangeProbability(),
                changePointState.mostLikelyRunLength(), changePointState.topRunLengths());
    }
}
