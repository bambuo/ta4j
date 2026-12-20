/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.ta4j.core.Rule;
import org.ta4j.core.TradingRecord;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class RuleNameTest {

    @Test
    public void defaultNameFallsBackToClassSimpleName() {
        Rule rule = new FixedRule(1);

        assertEquals("FixedRule", rule.getName());
        assertEquals("FixedRule", rule.toString());
    }

    @Test
    public void customNameCanBeSetAndReset() {
        Rule rule = new FixedRule(1);

        rule.setName("My Custom Rule");
        assertEquals("My Custom Rule", rule.getName());
        assertEquals("My Custom Rule", rule.toString());

        rule.setName(null);
        assertEquals("FixedRule", rule.getName());

        rule.setName("   ");
        assertEquals("FixedRule", rule.getName());
    }

    @Test
    public void compositeRulesCombineChildNames() {
        Rule entryRule = new FixedRule(1);
        entryRule.setName("Entry");
        Rule exitRule = new FixedRule(2);
        exitRule.setName("Exit");

        Rule andRule = new AndRule(entryRule, exitRule);
        assertEquals("AndRule(Entry,Exit)", andRule.getName());

        Rule orRule = new OrRule(entryRule, exitRule);
        assertEquals("OrRule(Entry,Exit)", orRule.getName());

        Rule xorRule = new XorRule(entryRule, exitRule);
        assertEquals("XorRule(Entry,Exit)", xorRule.getName());

        Rule notRule = new NotRule(entryRule);
        assertEquals("NotRule(Entry)", notRule.getName());
    }

    @Test
    public void customNameOnCompositeRuleOverridesGeneratedJson() {
        Rule entryRule = new FixedRule(1);
        entryRule.setName("Entry");
        Rule exitRule = new FixedRule(2);
        exitRule.setName("Exit");

        AndRule andRule = new AndRule(entryRule, exitRule);
        String originalEntryName = entryRule.getName();
        String originalExitName = exitRule.getName();
        String originalCompositeName = andRule.getName();

        // 验证初始状态：复合体已生成简单名称
        assertEquals("AndRule(Entry,Exit)", originalCompositeName);

        // 在复合对象上设置自定义名称
        andRule.setName("My Custom Composite Rule");

        // 验证复合名称现在为自定义名称
        assertEquals("My Custom Composite Rule", andRule.getName());

        // 验证子规则名称保持不变。
        assertEquals(originalEntryName, entryRule.getName());
        assertEquals(originalExitName, exitRule.getName());
        assertEquals("Entry", entryRule.getName());
        assertEquals("Exit", exitRule.getName());

        // 通过复合方式访问的子规则也具有不变的名称
        assertEquals(originalEntryName, andRule.getRule1().getName());
        assertEquals(originalExitName, andRule.getRule2().getName());
    }

    @Test
    public void nestedCompositeRulesAreSerializedRecursively() {
        Rule entryRule = new FixedRule(1);
        entryRule.setName("Entry");
        Rule exitRule = new FixedRule(2);
        exitRule.setName("Exit");

        Rule innerAnd = new AndRule(entryRule, exitRule);
        Rule notExit = new NotRule(exitRule);

        Rule outerOr = new OrRule(innerAnd, notExit);

        assertEquals("OrRule(AndRule(Entry,Exit),NotRule(Exit))", outerOr.getName());
    }

    @Test
    public void defaultNameIsRecomputedWhenNeeded() {
        CountingRule rule = new CountingRule();

        assertEquals("CountingRule", rule.getName());
        assertEquals("CountingRule", rule.getName());
        assertEquals(2, rule.getCreateDefaultNameCalls());

        rule.setName("Custom");
        assertEquals("Custom", rule.getName());
        assertEquals(2, rule.getCreateDefaultNameCalls());

        rule.setName(null);
        assertEquals("CountingRule", rule.getName());
        assertEquals(3, rule.getCreateDefaultNameCalls());
    }

    @Test
    public void defaultNameComputationIsSynchronized() throws InterruptedException {
        CountingRule rule = new CountingRule();
        int threads = 32;
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);

        Runnable task = () -> {
            try {
                start.await();
                rule.getName();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        };
        for (int i = 0; i < threads; i++) {
            Thread t = new Thread(task, "rule-name-sync-" + i);
            t.start();
        }
        start.countDown();
        boolean finished = done.await(10, TimeUnit.SECONDS);
        assertTrue(finished, "Threads did not finish in time");
        assertEquals("CountingRule", rule.getName());
        assertEquals(threads + 1, rule.getCreateDefaultNameCalls(),
                "Default name should be built once per call under contention plus final read");
    }

    @Test
    public void customNameVisibleAcrossThreadsWithoutExplicitSync() throws Exception {
        CountingRule rule = new CountingRule();
        String customName = "CustomName-" + System.nanoTime();
        CountDownLatch readerStarted = new CountDownLatch(1);
        CountDownLatch readerDone = new CountDownLatch(1);
        AtomicInteger seenCustom = new AtomicInteger(0);

        Thread reader = new Thread(() -> {
            // 在作者发布名称之前，已发出 polls 开始的信号。
            readerStarted.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (System.nanoTime() < deadline) {
                if (customName.equals(rule.getName())) {
                    seenCustom.incrementAndGet();
                    break;
                }
                Thread.yield();
            }
            readerDone.countDown();
        }, "custom-name-reader");

        reader.start();
        // 锁机制仅规定了对数据的轮询开始的顺序；写入者的 setName()调用和读取者的后续
        // getName()调用并未同步，因此该断言仍然具有真正的跨线程可见性。
        Thread writer = new Thread(() -> {
            try {
                readerStarted.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            rule.setName(customName);
        }, "custom-name-writer");
        writer.start();

        writer.join(1000);
        readerDone.await(3, TimeUnit.SECONDS);

        assertTrue(seenCustom.get() > 0, "Custom name should become visible to reader thread");
        assertEquals(customName, rule.getName());
    }

    private static final class CountingRule extends AbstractRule {

        private final AtomicInteger createDefaultNameCalls = new AtomicInteger();

        @Override
        protected String createDefaultName() {
            createDefaultNameCalls.incrementAndGet();
            return super.createDefaultName();
        }

        @Override
        public boolean isSatisfied(int index, TradingRecord tradingRecord) {
            return false;
        }

        int getCreateDefaultNameCalls() {
            return createDefaultNameCalls.get();
        }
    }
}
