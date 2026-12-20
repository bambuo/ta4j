/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.backtest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.ta4j.core.TraceTestLogger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ProgressCompletionTest {

    @Test
    public void noOpDoesNothing() {
        Consumer<Integer> callback = ProgressCompletion.noOp();
        assertNotNull(callback);

        // 不应出现任何异常
        callback.accept(1);
        callback.accept(100);
        callback.accept(1000);
    }

    @Test
    public void autoDetectionLogsUnderTheCallingClass() {
        TestHelper helper = new TestHelper();
        MemoryTestHelper memoryHelper = new MemoryTestHelper();
        TraceTestLogger traceLogger = new TraceTestLogger();
        traceLogger.open("%c %msg%n");
        try {
            assertLoggedBy(ProgressCompletionTest.class, ProgressCompletion.logging(), 100, traceLogger);
            assertLoggedBy(ProgressCompletionTest.class, createCallbackFromNestedMethod(), 100, traceLogger);
            assertLoggedBy(TestHelper.class, helper.createCallback(), 100, traceLogger);
            assertLoggedBy(TestHelper.class, helper.createCallbackWithInterval(25), 25, traceLogger);
            assertLoggedBy(MemoryTestHelper.class, memoryHelper.createCallback(), 100, traceLogger);
            assertLoggedBy(MemoryTestHelper.class, memoryHelper.createCallbackWithInterval(25), 25, traceLogger);
        } finally {
            traceLogger.close();
        }
    }

    private static void assertLoggedBy(Class<?> expectedCaller, Consumer<Integer> callback, int completed,
            TraceTestLogger traceLogger) {
        traceLogger.clear();
        callback.accept(completed);
        String output = traceLogger.getLogOutput();
        assertTrue(output.startsWith(expectedCaller.getName() + " Progress: " + completed), output);
    }

    @Test
    public void loggingWithAutoDetection() {
        Consumer<Integer> callback = ProgressCompletion.logging();
        assertNotNull(callback);

        // 不应抛出异常 - 应检测 ProgressCompletionTest 作为调用者
        callback.accept(1);
        callback.accept(100);
    }

    @Test
    public void loggingWithAutoDetectionAndCustomInterval() {
        Consumer<Integer> callback = ProgressCompletion.logging(50);
        assertNotNull(callback);

        // 不应抛出异常 - 应检测 ProgressCompletionTest 作为调用者
        callback.accept(50);
        callback.accept(100);
    }

    @Test
    public void loggingWithAutoDetectionDetectsCorrectCaller() {
        // 测试自动检测是否正确识别调用类
        Consumer<Integer> callback = ProgressCompletion.logging();
        assertNotNull(callback);

        // 验证其是否正常工作（不会抛出异常）
        callback.accept(100);
    }

    @Test
    public void loggingWithAutoDetectionFromNestedMethod() {
        // 测试当从嵌套方法调用时，自动检测是否能正常工作
        Consumer<Integer> callback = createCallbackFromNestedMethod();
        assertNotNull(callback);
        callback.accept(100);
    }

    @Test
    public void loggingWithAutoDetectionAndCustomIntervalDetectsCorrectCaller() {
        Consumer<Integer> callback = ProgressCompletion.logging(75);
        assertNotNull(callback);

        // 验证其适用于自定义间隔。
        callback.accept(75);
        callback.accept(150);
    }

    @Test
    public void loggingWithAutoDetectionWorksWithTotalStrategies() {
        Consumer<Integer> callback = ProgressCompletion.logging();
        assertNotNull(callback);

        // 应适用于 withTotalStrategies
        Consumer<Integer> wrapped = ProgressCompletion.withTotalStrategies(callback, 500);
        assertNotNull(wrapped);

        // 不应出现异常
        wrapped.accept(100);
        wrapped.accept(250); // 50% 里程碑
        wrapped.accept(500); // 100%里程碑
    }

    @Test
    public void loggingWithAutoDetectionAndIntervalWorksWithTotalStrategies() {
        Consumer<Integer> callback = ProgressCompletion.logging(50);
        assertNotNull(callback);

        // 应适用于 withTotalStrategies
        Consumer<Integer> wrapped = ProgressCompletion.withTotalStrategies(callback, 200);
        assertNotNull(wrapped);

        // 不应抛出异常——日志在 50、100、150、200 的间隔处记录，并且还有里程碑。
        wrapped.accept(50); // 间隔
        wrapped.accept(100); // 间隔和 50% 里程碑
        wrapped.accept(150); // 间隔和 75% 里程碑
        wrapped.accept(200); // 间隔和 100%的里程碑
    }

    @Test
    public void loggingWithAutoDetectionInvalidIntervalThrowsException() {
        // 请验证，无效的区间在自动检测时是否仍然会抛出异常。
        assertThrows(IllegalArgumentException.class, () -> ProgressCompletion.logging(0));
        assertThrows(IllegalArgumentException.class, () -> ProgressCompletion.logging(-1));
    }

    @Test
    public void loggingWithAutoDetectionFromHelperClass() {
        // 测试当从辅助类调用时，自动检测功能是否正常工作；
        TestHelper helper = new TestHelper();
        Consumer<Integer> callback = helper.createCallback();
        assertNotNull(callback);
        callback.accept(100);
    }

    @Test
    public void loggingWithAutoDetectionFromHelperClassWithInterval() {
        // 测试当从辅助类调用时，自动检测功能是否能以间隔方式正常工作。
        TestHelper helper = new TestHelper();
        Consumer<Integer> callback = helper.createCallbackWithInterval(25);
        assertNotNull(callback);
        callback.accept(25);
        callback.accept(50);
    }

    /**
     * 辅助方法用于测试从嵌套方法调用中的自动检测功能。
     */
    private Consumer<Integer> createCallbackFromNestedMethod() {
        return ProgressCompletion.logging();
    }

    /**
     * 辅助类用于从不同的调用上下文进行自动检测。
     */
    private static class TestHelper {
        Consumer<Integer> createCallback() {
            return ProgressCompletion.logging();
        }

        Consumer<Integer> createCallbackWithInterval(int interval) {
            return ProgressCompletion.logging(interval);
        }
    }

    @Test
    public void loggingWithMemoryWithAutoDetection() {
        Consumer<Integer> callback = ProgressCompletion.loggingWithMemory();
        assertNotNull(callback);

        // 不应抛出异常 - 应检测 ProgressCompletionTest 作为调用者
        callback.accept(1);
        callback.accept(100);
    }

    @Test
    public void loggingWithMemoryWithAutoDetectionAndCustomInterval() {
        Consumer<Integer> callback = ProgressCompletion.loggingWithMemory(50);
        assertNotNull(callback);

        // 不应抛出异常 - 应检测 ProgressCompletionTest 作为调用者
        callback.accept(50);
        callback.accept(100);
    }

    @Test
    public void loggingWithMemoryWithStringLoggerName() {
        Consumer<Integer> callback = ProgressCompletion.loggingWithMemory("test.logger");
        assertNotNull(callback);

        // 不应出现异常
        callback.accept(1);
        callback.accept(100);
    }

    @Test
    public void loggingWithMemoryWithClass() {
        Consumer<Integer> callback = ProgressCompletion.loggingWithMemory(ProgressCompletionTest.class);
        assertNotNull(callback);

        // 不应出现异常
        callback.accept(1);
        callback.accept(100);
    }

    @Test
    public void loggingWithMemoryWithLogger() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.loggingWithMemory(logger);
        assertNotNull(callback);

        // 不应出现异常
        callback.accept(100);
    }

    @Test
    public void loggingWithMemoryWithNullLoggerThrowsException() {
        assertThrows(IllegalArgumentException.class, () -> ProgressCompletion.loggingWithMemory((Logger) null));
    }

    @Test
    public void loggingWithMemoryWithInvalidIntervalThrowsException() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        assertThrows(IllegalArgumentException.class, () -> ProgressCompletion.loggingWithMemory(logger, 0));
        assertThrows(IllegalArgumentException.class, () -> ProgressCompletion.loggingWithMemory(logger, -1));
    }

    @Test
    public void loggingWithMemoryWithCustomInterval() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.loggingWithMemory(logger, 50);
        assertNotNull(callback);

        // 不应出现异常
        callback.accept(50);
        callback.accept(100);
    }

    @Test
    public void loggingWithMemoryLogsAtIntervalMilestones() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.loggingWithMemory(logger, 100);
        ProgressCompletion.withTotalStrategies(callback, 500);

        // 在 100%、200%、300%等百分比时不应产生错误日志，同时需要查看内存统计信息
        callback.accept(100);
        callback.accept(200);
        callback.accept(300);
    }

    @Test
    public void loggingWithMemoryLogsAtPercentageMilestones() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.loggingWithMemory(logger, 1000); // 大间隔
        ProgressCompletion.withTotalStrategies(callback, 400);

        // 在 25%、50%、75%、100%等百分比时也不应产生错误日志，同样需要查看内存统计信息
        callback.accept(100); // 25%
        callback.accept(200); // 50%
        callback.accept(300); // 75%
        callback.accept(400); // 100%
    }

    @Test
    public void loggingWithMemoryWithoutTotalStrategiesLogsOnlyCount() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.loggingWithMemory(logger, 100);

        // 如果没有总数，则应该仅以间隔方式记录计数，同时还需要进行内存统计。
        callback.accept(100);
        callback.accept(200);
        callback.accept(250); // 不应记录（非区间）
    }

    @Test
    public void loggingWithMemoryWithTotalStrategiesLogsPercentage() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.loggingWithMemory(logger, 100);
        ProgressCompletion.withTotalStrategies(callback, 1000);

        // 不应抛出异常 - 日志百分比与内存统计
        callback.accept(100);
    }

    @Test
    public void loggingWithMemoryWorksWithTotalStrategies() {
        Consumer<Integer> callback = ProgressCompletion.loggingWithMemory();
        assertNotNull(callback);

        // 应适用于 withTotalStrategies
        Consumer<Integer> wrapped = ProgressCompletion.withTotalStrategies(callback, 500);
        assertNotNull(wrapped);

        // 不应产生异常 - 包含内存统计信息的日志
        wrapped.accept(100);
        wrapped.accept(250); // 50% 里程碑
        wrapped.accept(500); // 100%里程碑
    }

    @Test
    public void loggingWithMemoryAndIntervalWorksWithTotalStrategies() {
        Consumer<Integer> callback = ProgressCompletion.loggingWithMemory(50);
        assertNotNull(callback);

        // 应适用于 withTotalStrategies
        Consumer<Integer> wrapped = ProgressCompletion.withTotalStrategies(callback, 200);
        assertNotNull(wrapped);

        // 不应抛出异常 - 在间隔时记录日志，并带有内存统计的里程碑。
        wrapped.accept(50); // 间隔
        wrapped.accept(100); // 间隔和 50% 里程碑
        wrapped.accept(150); // 间隔和 75% 里程碑
        wrapped.accept(200); // 间隔和 100%的里程碑
    }

    @Test
    public void loggingWithMemoryFromHelperClass() {
        // 测试内存记录自动检测功能在从辅助类调用时是否正常工作。
        MemoryTestHelper helper = new MemoryTestHelper();
        Consumer<Integer> callback = helper.createCallback();
        assertNotNull(callback);
        callback.accept(100);
    }

    @Test
    public void loggingWithMemoryFromHelperClassWithInterval() {
        // 测试内存日志记录自动检测功能在辅助类的间隔设置下的效果
        MemoryTestHelper helper = new MemoryTestHelper();
        Consumer<Integer> callback = helper.createCallbackWithInterval(25);
        assertNotNull(callback);
        callback.accept(25);
        callback.accept(50);
    }

    /**
     * 辅助类，用于测试不同调用上下文下的内存日志记录自动检测功能。
     */
    private static class MemoryTestHelper {
        Consumer<Integer> createCallback() {
            return ProgressCompletion.loggingWithMemory();
        }

        Consumer<Integer> createCallbackWithInterval(int interval) {
            return ProgressCompletion.loggingWithMemory(interval);
        }
    }

    @Test
    public void loggingWithStringLoggerName() {
        Consumer<Integer> callback = ProgressCompletion.logging("test.logger");
        assertNotNull(callback);

        // 不应出现异常
        callback.accept(1);
        callback.accept(100);
    }

    @Test
    public void loggingWithClass() {
        Consumer<Integer> callback = ProgressCompletion.logging(ProgressCompletionTest.class);
        assertNotNull(callback);

        // 不应出现异常
        callback.accept(1);
        callback.accept(100);
    }

    @Test
    public void loggingWithLogger() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.logging(logger);
        assertNotNull(callback);

        // 不应出现异常
        callback.accept(100);
    }

    @Test
    public void loggingWithNullLoggerThrowsException() {
        assertThrows(IllegalArgumentException.class, () -> ProgressCompletion.logging((Logger) null));
    }

    @Test
    public void loggingWithInvalidIntervalThrowsException() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        assertThrows(IllegalArgumentException.class, () -> ProgressCompletion.logging(logger, 0));
        assertThrows(IllegalArgumentException.class, () -> ProgressCompletion.logging(logger, -1));
    }

    @Test
    public void loggingWithCustomInterval() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.logging(logger, 50);
        assertNotNull(callback);

        // 不应出现异常
        callback.accept(50);
        callback.accept(100);
    }

    @Test
    public void loggingLogsAtIntervalMilestones() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.logging(logger, 100);
        ProgressCompletion.withTotalStrategies(callback, 500);

        // 不应在 100、200、300 等位置产生日志错误。
        callback.accept(100);
        callback.accept(200);
        callback.accept(300);
    }

    @Test
    public void loggingLogsAtPercentageMilestones() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.logging(logger, 1000); // 大间隔
        ProgressCompletion.withTotalStrategies(callback, 400);

        // 不应抛出异常 - 日志在 25%、50%、75%、100%处记录
        callback.accept(100); // 25%
        callback.accept(200); // 50%
        callback.accept(300); // 75%
        callback.accept(400); // 100%
    }

    @Test
    public void loggingWithoutTotalStrategiesLogsOnlyCount() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.logging(logger, 100);

        // 如果没有总数，则只应定期记录计数。
        callback.accept(100);
        callback.accept(200);
        callback.accept(250); // 不应记录（非区间）
    }

    @Test
    public void loggingWithTotalStrategiesLogsPercentage() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.logging(logger, 100);
        ProgressCompletion.withTotalStrategies(callback, 1000);

        // 不应出现异常
        callback.accept(100);
    }

    @Test
    public void withTotalStrategiesThrowsForNullCallback() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> ProgressCompletion.withTotalStrategies(null, 100));
        assertEquals("callback must not be null", ex.getMessage());
    }

    @Test
    public void withTotalStrategiesReturnsSameCallbackForNonLoggingCallback() {
        AtomicInteger count = new AtomicInteger(0);
        Consumer<Integer> originalCallback = completed -> count.incrementAndGet();

        Consumer<Integer> result = ProgressCompletion.withTotalStrategies(originalCallback, 100);
        assertNotNull(result);

        // 应该仍然可以正常工作
        result.accept(1);
        assertEquals(1, count.get());
    }

    @Test
    public void loggingHandlesEdgeCases() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.logging(logger, 100);
        ProgressCompletion.withTotalStrategies(callback, 1);

        // 单一策略 - 不应出现异常
        callback.accept(1);
    }

    @Test
    public void loggingHandlesExactIntervalAndMilestoneOverlap() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.logging(logger, 250);
        ProgressCompletion.withTotalStrategies(callback, 1000);

        // 250 既是一个区间（250 % 250 == 0），也是 25%的里程碑。
        // 不应出现异常
        callback.accept(250);
    }

    @Test
    public void loggingDoesNotLogBetweenMilestones() {
        Logger logger = LoggerFactory.getLogger("test.logger");
        Consumer<Integer> callback = ProgressCompletion.logging(logger, 1000); // 大间隔
        ProgressCompletion.withTotalStrategies(callback, 400);

        // 不应出现异常
        callback.accept(100); // 25%
        callback.accept(150); // 在里程碑之间
        callback.accept(199); // 在里程碑之间
        callback.accept(200); // 50%
    }

}
