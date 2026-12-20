/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.WriterAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.layout.PatternLayout;

/**
 * 在黑盒测试中捕获跟踪日志的共享支持。虽然保持开放，但所有根适配器（测试配置中的控制台，或 CLI
 * 运行中安装的错误日志适配器）都被分离，因此捕获的日志不会进入构建输出。
 */
public final class TraceTestLogger {

    private final Set<String> configuredLoggerNames = new HashSet<>();
    private final List<Appender> detachedAppenders = new ArrayList<>();
    private final Map<String, LoggerConfig> originalLoggerConfigs = new HashMap<>();
    private LoggerContext loggerContext;
    private StringWriter logOutput;
    private Appender appender;
    private Level originalLevel;
    private LoggerConfig rootLoggerConfig;

    public void open() {
        open("%msg%n");
    }

    /**
     * 使用自定义的 Log4j 模式开始捕获，例如 {@code "%c %msg%n"}，在捕获的每一行中包含日志器名称。
     */
    public void open(String layoutPattern) {
        loggerContext = (LoggerContext) LogManager.getContext(false);
        Configuration config = loggerContext.getConfiguration();
        rootLoggerConfig = config.getLoggerConfig(LogManager.ROOT_LOGGER_NAME);
        originalLevel = rootLoggerConfig.getLevel();

        detachedAppenders.addAll(rootLoggerConfig.getAppenders().values());
        for (Appender detached : detachedAppenders) {
            rootLoggerConfig.removeAppender(detached.getName());
        }

        rootLoggerConfig.setLevel(Level.TRACE);
        loggerContext.updateLoggers();

        logOutput = new StringWriter();
        PatternLayout layout = PatternLayout.newBuilder().withPattern(layoutPattern).build();
        appender = WriterAppender.newBuilder().setTarget(logOutput).setLayout(layout).setName("TestAppender").build();
        appender.start();
        rootLoggerConfig.addAppender(appender, Level.TRACE, null);
        loggerContext.updateLoggers();
    }

    public void close() {
        if (loggerContext == null) {
            return;
        }

        if (appender != null) {
            appender.stop();
            Configuration config = loggerContext.getConfiguration();
            LoggerConfig loggerConfig = config.getLoggerConfig(LogManager.ROOT_LOGGER_NAME);
            loggerConfig.removeAppender(appender.getName());
        }

        Configuration config = loggerContext.getConfiguration();
        for (String loggerName : new ArrayList<>(configuredLoggerNames)) {
            restoreLoggerConfig(loggerName);
        }

        for (Appender detached : detachedAppenders) {
            rootLoggerConfig.addAppender(detached, null, null);
        }
        detachedAppenders.clear();

        if (originalLevel != null) {
            LoggerConfig loggerConfig = config.getLoggerConfig(LogManager.ROOT_LOGGER_NAME);
            loggerConfig.setLevel(originalLevel);
        }
        loggerContext.updateLoggers();
    }

    public void setLoggerLevel(Class<?> loggerClass, Level level) {
        String loggerName = loggerClass.getName();
        Configuration config = loggerContext.getConfiguration();
        if (!originalLoggerConfigs.containsKey(loggerName)) {
            originalLoggerConfigs.put(loggerName, config.getLoggers().get(loggerName));
        }
        config.removeLogger(loggerName);
        config.addLogger(loggerName, new LoggerConfig(loggerName, level, true));
        configuredLoggerNames.add(loggerName);
        loggerContext.updateLoggers();
    }

    public void clearLoggerLevel(Class<?> loggerClass) {
        restoreLoggerConfig(loggerClass.getName());
        loggerContext.updateLoggers();
    }

    private void restoreLoggerConfig(String loggerName) {
        if (!originalLoggerConfigs.containsKey(loggerName)) {
            return;
        }
        Configuration config = loggerContext.getConfiguration();
        config.removeLogger(loggerName);
        LoggerConfig originalConfig = originalLoggerConfigs.remove(loggerName);
        if (originalConfig != null) {
            config.addLogger(loggerName, originalConfig);
        }
        configuredLoggerNames.remove(loggerName);
    }

    public void clear() {
        logOutput.getBuffer().setLength(0);
    }

    public String getLogOutput() {
        return logOutput.toString();
    }
}
