/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Consumer;

/**
 * 用于回测执行的默认进度完成回调函数。
 * <p>
 * 提供常见进度报告模式的工厂方法：
 * <ul>
 * <li>{@link #noOp()} - 无操作的回调，不执行任何操作
 * <li>{@link #logging()} - 使用日志记录器记录进度，适用于调用类（具有自动调用者检测的功能的便捷方法）
 * <li>{@link #logging(int)} - 使用记录器按指定间隔记录调用类的进度（具有自动调用者检测功能的便捷方法）
 * <li>{@link #logging(String)} - 将日志记录到由给定名称标识的日志器中。
 * <li>{@link #logging(Class)} - 将进度记录到指定类别的日志中
 * <li>{@link #logging(Logger)} - 将进度记录到指定的记录器中
 * <li>{@link #logging(String, int)} - 按指定时间间隔记录进度
 * <li>{@link #logging(Class, int)} - 按指定时间间隔记录进度
 * <li>{@link #logging(Logger, int)} - 按指定时间间隔记录进度
 * <li>{@link #loggingWithMemory()} -
 * 使用日志记录器记录进度和内存统计信息，该日志记录器是调用类的一个便利功能，能够自动检测调用者
 * <li>{@link #loggingWithMemory(int)} - 使用日志器按指定间隔记录进度和内存统计信息（带有自动调用者检测的功能）
 * <li>{@link #loggingWithMemory(String)} - 将进度和内存统计数据记录到由给定名称标识的日志器中
 * <li>{@link #loggingWithMemory(Class)} - 将进度和内存统计信息记录到给定类的日志中。
 * <li>{@link #loggingWithMemory(Logger)} - 将进度和内存统计数据记录到指定的记录器中
 * <li>{@link #loggingWithMemory(String, int)} - 定期记录进度和内存统计信息
 * <li>{@link #loggingWithMemory(Class, int)} - 定期记录进度和内存统计信息
 * <li>{@link #loggingWithMemory(Logger, int)} - 定期记录进度和内存统计信息
 * </ul>
 * <p>
 * 在使用日志记录回调时，会在里程碑处报告进度（每完成 100 次操作时，在 25%、50%、75%和
 * 100%完成时各报告一次），以避免日志垃圾，同时提供有用的反馈。进度信息以 TRACE 级别记录，即使在禁用跟踪日志记录时，对性能的影响也极小。
 *
 * @since 0.19
 */
public final class ProgressCompletion {

    /**
     * 记录进度更新的默认间隔。每 {@value #DEFAULT_LOG_INTERVAL} 完成一次，会记录一次进度。
     *
     * @since 0.19
     */
    public static final int DEFAULT_LOG_INTERVAL = 100;

    private static final StackWalker CALLER_WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private ProgressCompletion() {
        // 实用类 - 防止实例化
    }

    /**
     * 返回一个无操作的进度完成回调，该回调不执行任何操作。
     *
     * @return 一个无视所有进度更新的消费者。
     * @since 0.19
     */
    public static Consumer<Integer> noOp() {
        return completed -> {
            // 无操作
        };
    }

    /**
     * 返回一个进度完成回调函数，该函数使用调用类的日志器来记录进度。这是一个便捷的方法，能够自动检测调用者类。
     * <p>
     * 进度在里程碑处记录：每个 {@value #DEFAULT_LOG_INTERVAL} 完成，以及在完成里程碑时（25%、50%、75%、100%）。
     * <p>
     * <b>注意：</b>的调用者检测采用堆栈跟踪分析，可能在所有环境中都无法正确工作（例如，在代理环境、AOP 框架或某些 JVM
     * 优化环境下）。为了获得最大的可靠性，请使用 {@link #logging(Class)} 或 {@link #logging(String)}
     * 来显式指定日志器。
     *
     * @return 记录进展更新的消费者
     * @since 0.19
     */
    public static Consumer<Integer> logging() {
        return logging(detectCallerClass());
    }

    /**
     * 返回一个进度完成回调函数，该函数使用调用类的日志器在指定的时间间隔记录进度。这是一个便捷的方法，能够自动检测调用者类。
     * <p>
     * 每 {@code interval} 完成一次进度记录，并在完成里程碑时（25%、50%、75%、100%）进行记录。
     * <p>
     * <b>注意：</b>的调用者检测采用堆栈跟踪分析，可能在所有环境中都无法正确工作（例如，在代理环境、AOP 框架或某些 JVM
     * 优化环境下）。为了获得最大的可靠性，请使用 {@link #logging(Class, int)} 或
     * {@link #logging(String, int)} 来显式指定日志器。
     *
     * @param interval 日志消息之间的完成次数
     * @return 记录进展更新的消费者
     * @since 0.19
     */
    public static Consumer<Integer> logging(int interval) {
        return logging(detectCallerClass(), interval);
    }

    /**
     * 返回一个进度完成回调函数，该函数会将进度记录到由给定名称标识的日志器中。
     * <p>
     * 进度在里程碑处记录：每个 {@value #DEFAULT_LOG_INTERVAL} 完成，以及在完成里程碑时（25%、50%、75%、100%）。
     *
     * @param loggerName 要使用的记录器的名称（例如，类名）
     * @return 记录进展更新的消费者
     * @since 0.19
     */
    public static Consumer<Integer> logging(String loggerName) {
        return logging(LoggerFactory.getLogger(loggerName));
    }

    /**
     * 返回一个进度完成回调函数，该函数会将进度记录到指定类的记录器中。
     * <p>
     * 进度在里程碑处记录：每个 {@value #DEFAULT_LOG_INTERVAL} 完成，以及在完成里程碑时（25%、50%、75%、100%）。
     *
     * @param clazz 需要使用的记录器的类别
     * @return 记录进展更新的消费者
     * @since 0.19
     */
    public static Consumer<Integer> logging(Class<?> clazz) {
        return logging(LoggerFactory.getLogger(clazz));
    }

    /**
     * 返回一个进度完成回调，该回调会将进度记录到提供的记录器中。
     * <p>
     * 进度在里程碑处记录：每个 {@value #DEFAULT_LOG_INTERVAL} 完成，以及在完成里程碑时（25%、50%、75%、100%）。
     *
     * @param logger 用于进度更新的记录器
     * @return 记录进展更新的消费者
     * @since 0.19
     */
    public static Consumer<Integer> logging(Logger logger) {
        return logging(logger, DEFAULT_LOG_INTERVAL);
    }

    /**
     * 返回一个进度完成回调函数，该函数会按照指定的时间间隔将进度记录到由给定名称标识的日志器中。
     * <p>
     * 每 {@code interval} 完成一次进度记录，并在完成里程碑时（25%、50%、75%、100%）进行记录。
     *
     * @param loggerName 要使用的记录器的名称（例如，类名）
     * @param interval   日志消息之间的完成次数
     * @return 记录进展更新的消费者
     * @since 0.19
     */
    public static Consumer<Integer> logging(String loggerName, int interval) {
        return logging(LoggerFactory.getLogger(loggerName), interval);
    }

    /**
     * 返回一个进度完成回调函数，该函数会按照指定的间隔将进度记录到给定类别的日志器中。
     * <p>
     * 每 {@code interval} 完成一次进度记录，并在完成里程碑时（25%、50%、75%、100%）进行记录。
     *
     * @param clazz    需要使用的记录器的类别
     * @param interval 日志消息之间的完成次数
     * @return 记录进展更新的消费者
     * @since 0.19
     */
    public static Consumer<Integer> logging(Class<?> clazz, int interval) {
        return logging(LoggerFactory.getLogger(clazz), interval);
    }

    /**
     * 返回一个进度完成回调函数，该函数会在指定的时间间隔将进度记录到提供的记录器中。
     * <p>
     * 每 {@code interval} 完成一次进度记录，并在完成里程碑时（25%、50%、75%、100%）进行记录。
     *
     * @param logger   用于进度更新的记录器
     * @param interval 日志消息之间的完成次数
     * @return 记录进展更新的消费者
     * @since 0.19
     */
    public static Consumer<Integer> logging(Logger logger, int interval) {
        if (logger == null) {
            throw new IllegalArgumentException("logger must not be null");
        }
        if (interval <= 0) {
            throw new IllegalArgumentException("interval must be positive");
        }

        return new LoggingProgressCallback(logger, interval);
    }

    /**
     * 返回一个进度完成回调函数，该函数通过调用类的日志记录器来记录进度和内存统计信息。这是一个便捷的方法，能够自动检测调用者类。
     * <p>
     * 进度和内存统计会在里程碑处记录：每完成 {@value #DEFAULT_LOG_INTERVAL} 任务时，以及达到
     * 25%、50%、75%、100%的里程碑时。内存统计包括堆内存使用量、空闲堆内存以及堆内存最大值。
     * <p>
     * <b>注意：</b>的调用者检测采用堆栈跟踪分析，可能在所有环境中都无法正确工作（例如，在代理环境、AOP 框架或某些 JVM
     * 优化环境下）。为了获得最大的可靠性，请使用 {@link #loggingWithMemory(Class)} 或
     * {@link #loggingWithMemory(String)} 来显式指定日志器。
     *
     * @return 一个记录进度更新并包含内存统计数据的消费者
     * @since 0.19
     */
    public static Consumer<Integer> loggingWithMemory() {
        return loggingWithMemory(detectCallerClass());
    }

    /**
     * 返回一个进度完成回调函数，该函数会使用调用类的日志记录器，在指定的时间间隔记录进度和内存统计信息。 这是一种便捷的方法，可以自动检测调用者类。
     * <p>
     * 每 {@code interval}
     * 完成一次，以及完成里程碑时（25%、50%、75%、100%），会记录进度和内存使用情况统计。内存统计包括堆内存使用量、空闲堆内存以及堆内存最大值。
     * <p>
     * <b>注意：</b>的调用者检测采用堆栈跟踪分析，可能在所有环境中都无法正确工作（例如，在代理环境、AOP 框架或某些 JVM
     * 优化环境下）。为了获得最大的可靠性，请使用 {@link #loggingWithMemory(Class, int)} 或
     * {@link #loggingWithMemory(String, int)} 来显式指定日志器。
     *
     * @param interval 日志消息之间的完成次数
     * @return 一个记录进度更新并包含内存统计数据的消费者
     * @since 0.19
     */
    public static Consumer<Integer> loggingWithMemory(int interval) {
        return loggingWithMemory(detectCallerClass(), interval);
    }

    /**
     * 返回一个进度完成回调函数，该函数会将进度和内存统计信息记录到由给定名称标识的日志器中。
     * <p>
     * 进度和内存统计会在里程碑处记录：每完成 {@value #DEFAULT_LOG_INTERVAL} 任务时，以及达到
     * 25%、50%、75%、100%的里程碑时。内存统计包括堆内存使用量、空闲堆内存以及堆内存最大值。
     *
     * @param loggerName 要使用的记录器的名称（例如，类名）
     * @return 一个记录进度更新并包含内存统计数据的消费者
     * @since 0.19
     */
    public static Consumer<Integer> loggingWithMemory(String loggerName) {
        return loggingWithMemory(LoggerFactory.getLogger(loggerName));
    }

    /**
     * 返回一个进度完成回调函数，该函数会将进度和内存统计数据记录到给定类的记录器中。
     * <p>
     * 进度和内存统计会在里程碑处记录：每完成 {@value #DEFAULT_LOG_INTERVAL} 任务时，以及达到
     * 25%、50%、75%、100%的里程碑时。内存统计包括堆内存使用量、空闲堆内存以及堆内存最大值。
     *
     * @param clazz 需要使用的记录器的类别
     * @return 一个记录进度更新并包含内存统计数据的消费者
     * @since 0.19
     */
    public static Consumer<Integer> loggingWithMemory(Class<?> clazz) {
        return loggingWithMemory(LoggerFactory.getLogger(clazz));
    }

    /**
     * 返回一个进度完成回调函数，该函数会将进度和内存统计信息记录到提供的记录器中。
     * <p>
     * 进度和内存统计会在里程碑处记录：每完成 {@value #DEFAULT_LOG_INTERVAL} 任务时，以及达到
     * 25%、50%、75%、100%的里程碑时。内存统计包括堆内存使用量、空闲堆内存以及堆内存最大值。
     *
     * @param logger 用于进度更新的记录器
     * @return 一个记录进度更新并包含内存统计数据的消费者
     * @since 0.19
     */
    public static Consumer<Integer> loggingWithMemory(Logger logger) {
        return loggingWithMemory(logger, DEFAULT_LOG_INTERVAL);
    }

    /**
     * 返回一个进度完成回调函数，该函数会按照指定的时间间隔将进度和内存统计数据记录到由给定名称标识的日志器中。
     * <p>
     * 每 {@code interval}
     * 完成一次，以及完成里程碑时（25%、50%、75%、100%），会记录进度和内存使用情况统计。内存统计包括堆内存使用量、空闲堆内存以及堆内存最大值。
     *
     * @param loggerName 要使用的记录器的名称（例如，类名）
     * @param interval   日志消息之间的完成次数
     * @return 一个记录进度更新并包含内存统计数据的消费者
     * @since 0.19
     */
    public static Consumer<Integer> loggingWithMemory(String loggerName, int interval) {
        return loggingWithMemory(LoggerFactory.getLogger(loggerName), interval);
    }

    /**
     * 返回一个进度完成回调函数，该函数会将给定的类、指定的间隔将进度和内存统计数据记录到日志器中。
     * <p>
     * 每 {@code interval}
     * 完成一次，以及完成里程碑时（25%、50%、75%、100%），会记录进度和内存使用情况统计。内存统计包括堆内存使用量、空闲堆内存以及堆内存最大值。
     *
     * @param clazz    需要使用的记录器的类别
     * @param interval 日志消息之间的完成次数
     * @return 一个记录进度更新并包含内存统计数据的消费者
     * @since 0.19
     */
    public static Consumer<Integer> loggingWithMemory(Class<?> clazz, int interval) {
        return loggingWithMemory(LoggerFactory.getLogger(clazz), interval);
    }

    /**
     * 返回一个进度完成回调函数，该函数会按照指定的间隔将进度和内存统计数据记录到提供的记录器中。
     * <p>
     * 每 {@code interval}
     * 完成一次，以及完成里程碑时（25%、50%、75%、100%），会记录进度和内存使用情况统计。内存统计包括堆内存使用量、空闲堆内存以及堆内存最大值。
     *
     * @param logger   用于进度更新的记录器
     * @param interval 日志消息之间的完成次数
     * @return 一个记录进度更新并包含内存统计数据的消费者
     * @since 0.19
     */
    public static Consumer<Integer> loggingWithMemory(Logger logger, int interval) {
        if (logger == null) {
            throw new IllegalArgumentException("logger must not be null");
        }
        if (interval <= 0) {
            throw new IllegalArgumentException("interval must be positive");
        }

        return new LoggingWithMemoryProgressCallback(logger, interval);
    }

    /**
     * 从实时堆栈中检测调用类。框架会保留其类引用，因此可以直接返回调用者，而无需通过名称重新解析（这可能会导致类初始化错误或遗漏由其他类加载器加载的调用者）。默认情况下，反射框架是隐藏的。
     *
     * @return ProgressCompletion 以外的头等舱，或者 ProgressCompletion 等级作为备选
     */
    private static Class<?> detectCallerClass() {
        return CALLER_WALKER.walk(frames -> frames.<Class<?>>map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type -> type != ProgressCompletion.class)
                .findFirst()
                .orElse(ProgressCompletion.class));
    }

    /**
     * 将内存大小以字节为单位格式化为人类可读的字符串（例如，“512 MB”）。
     *
     * @param bytes 字节大小
     * @return 格式化字符串
     */
    private static String formatMemory(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        } else if (bytes < 1024 * 1024) {
            return String.format("%.1f KB", bytes / 1024.0);
        } else if (bytes < 1024 * 1024 * 1024) {
            return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
        } else {
            return String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
        }
    }

    /**
     * 日志进度回调的内部实现。
     */
    private static final class LoggingProgressCallback implements Consumer<Integer> {

        private final Logger logger;
        private final int interval;
        private volatile int totalStrategies = -1;

        private LoggingProgressCallback(Logger logger, int interval) {
            this.logger = logger;
            this.interval = interval;
        }

        @Override
        public void accept(Integer completed) {
            // 如果未启用跟踪日志记录，则提前平仓，以避免不必要的计算
            if (!logger.isTraceEnabled()) {
                return;
            }

            int total = totalStrategies;

            // 如果我们还不知道总数，只需在间隔里程碑处记录
            if (total < 0) {
                if (completed % interval == 0) {
                    logger.trace("Progress: {} strategies completed", completed);
                }
                return;
            }

            // 在关键里程碑时记录日志
            if (completed % interval == 0) {
                int percentComplete = (int) (completed * 100.0) / total;
                logger.trace("Progress: {}/{} strategies completed ({}%)", completed, total, percentComplete);
                return;
            }

            // 在完成里程碑时记录（25%、50%、75%、100%）
            int percentComplete = (int) (completed * 100.0) / total;
            int prevPercent = completed > 1 ? (int) ((completed - 1) * 100.0) / total : 0;

            if (percentComplete >= 25 && prevPercent < 25) {
                logger.trace("Progress: {}/{} strategies completed (25%)", completed, total);
            } else if (percentComplete >= 50 && prevPercent < 50) {
                logger.trace("Progress: {}/{} strategies completed (50%)", completed, total);
            } else if (percentComplete >= 75 && prevPercent < 75) {
                logger.trace("Progress: {}/{} strategies completed (75%)", completed, total);
            } else if (completed == total) {
                logger.trace("Progress: {}/{} strategies completed (100%)", completed, total);
            }
        }

        /**
         * 设置用于百分比计算的策略总数。这一操作在内部由 BacktestExecutor 调用。
         *
         * @param total 策略总数
         */
        void setTotalStrategies(int total) {
            this.totalStrategies = total;
        }
    }

    /**
     * 具有内存统计信息的日志记录进度回调的内部实现。
     */
    private static final class LoggingWithMemoryProgressCallback implements Consumer<Integer> {

        private final Logger logger;
        private final int interval;
        private volatile int totalStrategies = -1;

        private LoggingWithMemoryProgressCallback(Logger logger, int interval) {
            this.logger = logger;
            this.interval = interval;
        }

        @Override
        public void accept(Integer completed) {
            // 如果未启用跟踪日志记录，则提前平仓，以避免不必要的计算
            if (!logger.isTraceEnabled()) {
                return;
            }

            int total = totalStrategies;
            Runtime runtime = Runtime.getRuntime();
            long totalMemory = runtime.totalMemory();
            long freeMemory = runtime.freeMemory();
            long usedMemory = totalMemory - freeMemory;
            long maxMemory = runtime.maxMemory();

            String memoryInfo = String.format("Heap: %s/%s used (%.1f%%)", formatMemory(usedMemory),
                    formatMemory(maxMemory), (usedMemory * 100.0) / maxMemory);

            // 如果我们还不知道总数，只需在间隔里程碑处记录
            if (total < 0) {
                if (completed % interval == 0) {
                    logger.trace("Progress: {} strategies completed | {}", completed, memoryInfo);
                }
                return;
            }

            // 在关键里程碑时记录日志
            if (completed % interval == 0) {
                int percentComplete = (int) (completed * 100.0) / total;
                logger.trace("Progress: {}/{} strategies completed ({}%) | {}", completed, total, percentComplete,
                        memoryInfo);
                return;
            }

            // 在完成里程碑时记录（25%、50%、75%、100%）
            int percentComplete = (int) (completed * 100.0) / total;
            int prevPercent = completed > 1 ? (int) ((completed - 1) * 100.0) / total : 0;

            if (percentComplete >= 25 && prevPercent < 25) {
                logger.trace("Progress: {}/{} strategies completed (25%) | {}", completed, total, memoryInfo);
            } else if (percentComplete >= 50 && prevPercent < 50) {
                logger.trace("Progress: {}/{} strategies completed (50%) | {}", completed, total, memoryInfo);
            } else if (percentComplete >= 75 && prevPercent < 75) {
                logger.trace("Progress: {}/{} strategies completed (75%) | {}", completed, total, memoryInfo);
            } else if (completed == total) {
                logger.trace("Progress: {}/{} strategies completed (100%) | {}", completed, total, memoryInfo);
            }
        }

        /**
         * 设置用于百分比计算的策略总数。这一操作在内部由 BacktestExecutor 调用。
         *
         * @param total 策略总数
         */
        void setTotalStrategies(int total) {
            this.totalStrategies = total;
        }
    }

    /**
     * 配置一个进度回调，其中包含策略的总数。这允许基于百分比的日志记录在日志记录回调中正常工作。
     * <p>
     * 此方法仅影响日志记录回调（{@link LoggingProgressCallback} 和
     * {@link LoggingWithMemoryProgressCallback}）。对于其他类型的回调，回调会被原封不动地返回，而
     * {@code totalStrategies} 参数将被忽略。
     *
     * @param callback        用于配置的进度回调（不得为 null）
     * @param totalStrategies 策略总数
     * @return 相同的回调实例（如果它是日志记录回调，则需要进行配置）
     * @throws IllegalArgumentException 如果 callback 为 null
     */
    static Consumer<Integer> withTotalStrategies(Consumer<Integer> callback, int totalStrategies) {
        if (callback == null) {
            throw new IllegalArgumentException("callback must not be null");
        }
        if (callback instanceof LoggingProgressCallback) {
            ((LoggingProgressCallback) callback).setTotalStrategies(totalStrategies);
        } else if (callback instanceof LoggingWithMemoryProgressCallback) {
            ((LoggingWithMemoryProgressCallback) callback).setTotalStrategies(totalStrategies);
        }
        // 对于其他回调类型，请返回原始值（totalStrategies 将被忽略）
        return callback;
    }
}
