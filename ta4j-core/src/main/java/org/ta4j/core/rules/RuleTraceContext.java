/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.BooleanSupplier;

import org.ta4j.core.Rule;

/**
 * 规则执行的评估范围相关的追踪策略。
 *
 * <p>
 * 一个跟踪上下文被存储在一个线程本地堆栈中，用于一个规则或策略评估的整个过程中。复合规则使用它来传递跟踪模式、路径和深度信息给子节点，而不会改变共享的规则实例。
 *
 * @since 0.22.7
 */
final class RuleTraceContext {

    private static final ThreadLocal<Deque<Frame>> FRAMES = ThreadLocal.withInitial(ArrayDeque::new);

    private RuleTraceContext() {
    }

    /**
     * 使用根追踪框架执行提供的评估。
     *
     * @param traceMode      应用于评估的追踪模式
     * @param path           根路径标签
     * @param parentRuleName 可选的父名称，例如策略名称
     * @param supplier       评估回调函数
     * @return 回调结果
     * @since 0.22.7
     */
    static boolean evaluate(Rule.TraceMode traceMode, String path, String parentRuleName, BooleanSupplier supplier) {
        Objects.requireNonNull(supplier, "supplier");
        push(new Frame(normalize(traceMode), normalizePath(path), 0, parentRuleName));
        try {
            return supplier.getAsBoolean();
        } finally {
            pop();
        }
    }

    static Rule.TraceMode activeMode() {
        Frame frame = currentFrame();
        if (frame != null) {
            return frame.traceMode();
        }
        return Rule.TraceMode.VERBOSE;
    }

    static Frame currentFrame() {
        return FRAMES.get().peek();
    }

    static Scope openChild(String parentRuleName, String relation) {
        Frame currentFrame = currentFrame();
        Rule.TraceMode parentMode = activeMode();
        Rule.TraceMode childMode = parentMode == Rule.TraceMode.VERBOSE ? Rule.TraceMode.VERBOSE : null;
        int childDepth = currentFrame == null ? 1 : currentFrame.depth() + 1;
        String parentPath = currentFrame == null ? "root" : currentFrame.path();
        String childPath = parentPath + "." + normalizePath(relation);

        push(new Frame(childMode, childPath, childDepth, parentRuleName));
        return RuleTraceContext::pop;
    }

    private static void push(Frame frame) {
        FRAMES.get().push(frame);
    }

    private static void pop() {
        Deque<Frame> frames = FRAMES.get();
        frames.pop();
        if (frames.isEmpty()) {
            FRAMES.remove();
        }
    }

    private static Rule.TraceMode normalize(Rule.TraceMode traceMode) {
        return traceMode == null ? Rule.TraceMode.VERBOSE : traceMode;
    }

    private static String normalizePath(String path) {
        if (path == null || path.isBlank()) {
            return "root";
        }
        return path.trim().replace(' ', '_');
    }

    record Frame(Rule.TraceMode traceMode, String path, int depth, String parentRuleName) {
    }

    interface Scope extends AutoCloseable {

        @Override
        void close();
    }
}
