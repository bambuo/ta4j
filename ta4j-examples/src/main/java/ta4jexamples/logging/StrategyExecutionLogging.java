/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.logging;

import java.net.URL;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.config.ConfigurationFactory;
import org.apache.logging.log4j.core.config.Configurator;
import org.ta4j.core.BarSeries;
import org.ta4j.core.Strategy;
import org.ta4j.core.backtest.BarSeriesManager;

import ta4jexamples.datasources.BitStampCsvTradesFileBarSeriesDataSource;
import ta4jexamples.strategies.CCICorrectionStrategy;

/**
 * 策略执行日志记录示例。
 */
public class StrategyExecutionLogging {

    private static final Logger LOGGER = LogManager.getLogger(StrategyExecutionLogging.class);
    private static final URL LOG4J_CONFIGURATION = StrategyExecutionLogging.class.getClassLoader()
            .getResource("log4j2-traces.xml");
    private static String previousConfigurationFile;

    /**
     * 从资源文件中加载 Log4j 配置。仅在此处避免在其他示例中因日志而污染。可以通过在资源文件夹中创建一个简单的 log4j2.xml 文件来替代。
     */
    private static void loadLoggerConfiguration() {
        if (LOG4J_CONFIGURATION == null) {
            LOGGER.warn("Unable to locate log4j2-traces.xml on the classpath");
            return;
        }

        if (previousConfigurationFile == null) {
            previousConfigurationFile = System.getProperty(ConfigurationFactory.CONFIGURATION_FILE_PROPERTY);
        }

        System.setProperty(ConfigurationFactory.CONFIGURATION_FILE_PROPERTY, LOG4J_CONFIGURATION.toString());
        try {
            Configurator.reconfigure();
        } catch (RuntimeException exception) {
            LOGGER.error("Unable to load Log4j configuration", exception);
            restorePreviousConfiguration();
        }
    }

    private static void unloadLoggerConfiguration() {
        restorePreviousConfiguration();
    }

    private static void restorePreviousConfiguration() {
        if (previousConfigurationFile == null) {
            System.clearProperty(ConfigurationFactory.CONFIGURATION_FILE_PROPERTY);
        } else {
            System.setProperty(ConfigurationFactory.CONFIGURATION_FILE_PROPERTY, previousConfigurationFile);
        }

        Configurator.reconfigure();
        previousConfigurationFile = null;
    }

    public static void main(String[] args) {
        // 加载 Log4j 配置
        loadLoggerConfiguration();

        // 获取 K 线序列
        BarSeries series = BitStampCsvTradesFileBarSeriesDataSource.loadBitstampSeries();

        // 构建交易策略
        Strategy strategy = CCICorrectionStrategy.buildStrategy(series);

        // 运行策略
        BarSeriesManager seriesManager = new BarSeriesManager(series);
        seriesManager.run(strategy);

        // 卸载 Log4j 配置
        unloadLoggerConfiguration();
    }
}
