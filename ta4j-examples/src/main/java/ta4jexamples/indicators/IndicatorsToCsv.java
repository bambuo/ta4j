/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.indicators;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.PPOIndicator;
import org.ta4j.core.indicators.ROCIndicator;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.WilliamsRIndicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceRatioIndicator;
import org.ta4j.core.indicators.helpers.TypicalPriceIndicator;
import org.ta4j.core.indicators.statistics.StandardDeviationIndicator;

import ta4jexamples.datasources.BitStampCsvTradesFileBarSeriesDataSource;

/**
 * 这个类会生成一个包含来自指标数据的 CSV 文件。
 */
public class IndicatorsToCsv {

    private static final Logger LOG = LogManager.getLogger(IndicatorsToCsv.class);

    public static void main(String[] args) {

        /*
         * 获取 K 线序列
         */
        BarSeries series = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();

        /*
         * 创建指标
         */
        // 收盘价
        ClosePriceIndicator closePrice = new ClosePriceIndicator(series);
        // 典型价格
        TypicalPriceIndicator typicalPrice = new TypicalPriceIndicator(series);
        // 价格变动
        ClosePriceRatioIndicator closePriceRatioIndicator = new ClosePriceRatioIndicator(series);
        // 简单移动平均线
        SMAIndicator shortSma = new SMAIndicator(closePrice, 8);
        SMAIndicator longSma = new SMAIndicator(closePrice, 20);
        // 指数移动平均线
        EMAIndicator shortEma = new EMAIndicator(closePrice, 8);
        EMAIndicator longEma = new EMAIndicator(closePrice, 20);
        // 百分比价格振荡器
        PPOIndicator ppo = new PPOIndicator(closePrice, 12, 26);
        // 变化率
        ROCIndicator roc = new ROCIndicator(closePrice, 100);
        // 相对强弱指数
        RSIIndicator rsi = new RSIIndicator(closePrice, 14);
        // 威廉斯%R
        WilliamsRIndicator williamsR = new WilliamsRIndicator(series, 20);
        // 平均真实波幅
        ATRIndicator atr = new ATRIndicator(series, 20);
        // 标准差
        StandardDeviationIndicator sd = new StandardDeviationIndicator(closePrice, 14);

        /*
         * 构建标题
         */
        StringBuilder sb = new StringBuilder(
                "timestamp,close,typical,variation,sma8,sma20,ema8,ema20,ppo,roc,rsi,williamsr,atr,sd\n");

        /*
         * 添加指标值
         */
        final int nbBars = series.getBarCount();
        for (int i = 0; i < nbBars; i++) {
            sb.append(series.getBar(i).getEndTime())
                    .append(',')
                    .append(closePrice.getValue(i))
                    .append(',')
                    .append(typicalPrice.getValue(i))
                    .append(',')
                    .append(closePriceRatioIndicator.getValue(i))
                    .append(',')
                    .append(shortSma.getValue(i))
                    .append(',')
                    .append(longSma.getValue(i))
                    .append(',')
                    .append(shortEma.getValue(i))
                    .append(',')
                    .append(longEma.getValue(i))
                    .append(',')
                    .append(ppo.getValue(i))
                    .append(',')
                    .append(roc.getValue(i))
                    .append(',')
                    .append(rsi.getValue(i))
                    .append(',')
                    .append(williamsR.getValue(i))
                    .append(',')
                    .append(atr.getValue(i))
                    .append(',')
                    .append(sd.getValue(i))
                    .append('\n');
        }

        /*
         * 编写 CSV 文件
         */
        Path outputPath = Path.of("target", "indicators.csv");
        try (BufferedWriter writer = Files.newBufferedWriter(outputPath, StandardCharsets.UTF_8)) {
            writer.write(sb.toString());
        } catch (IOException ioe) {
            LOG.error("Unable to write CSV file", ioe);
        }

    }
}
