/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.strategy.named;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.named.conflict.ConflictingStrategies;
import org.ta4j.core.rules.FixedRule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NamedStrategyTest {

    @Test
    void buildLabelRejectsUnderscoreParameters() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> NamedStrategy.buildLabel(NamedStrategyFixture.class, "fast", "slow_value", "u3"));

        assertEquals("Named strategy parameters cannot contain underscores: parameters[1]", ex.getMessage());
    }

    @Test
    void buildLabelRejectsNullParameters() {
        assertThrows(NullPointerException.class,
                () -> NamedStrategy.buildLabel(NamedStrategyFixture.class, "fast", null));
    }

    @Test
    void fromLabelRebuildsTheStrategyThatPrintedTheLabel() {
        var series = new MockBarSeriesBuilder().withData(1d, 2d, 3d).build();
        NamedStrategyFixture original = NamedStrategyFixture.create(series, series.numFactory().numOf(2), 3);

        NamedStrategy rebuilt = NamedStrategy.fromLabel(series, original.getName());

        NamedStrategyFixture fixture = assertInstanceOf(NamedStrategyFixture.class, rebuilt);
        assertEquals(original.getName(), fixture.getName());
        assertEquals(3, fixture.getUnstableBars());
        assertEquals(original.getThreshold(), fixture.getThreshold());
    }

    @Test
    void fromLabelReportsTheLabelWhenTheStrategyRejectsItsParameters() {
        var series = new MockBarSeriesBuilder().withData(1d).build();
        NamedStrategyFixture.create(series, series.numFactory().numOf(2), 3);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> NamedStrategy.fromLabel(series, "NamedStrategyFixture_2"));

        assertTrue(ex.getMessage().contains("NamedStrategyFixture_2"), ex.getMessage());
        assertThrows(IllegalArgumentException.class, () -> NamedStrategy.fromLabel(series, "MissingStrategy"));
    }

    @Test
    void varargsConstructorStillAcceptedWithDelimiterFreeParameters() {
        var series = new MockBarSeriesBuilder().withData(1d).build();

        new NamedStrategyFixture(series, "1.0", "u3");
    }

    @Test
    void splitLabelBlankThrows() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> NamedStrategy.splitLabel(""));
        assertEquals("Named strategy label cannot be blank", ex.getMessage());

        assertThrows(IllegalArgumentException.class, () -> NamedStrategy.splitLabel("   "));
    }

    @Test
    void splitLabelLeadingUnderscoreProducesEmptyFirstToken() {
        var tokens = NamedStrategy.splitLabel("_param");
        assertEquals(2, tokens.size());
        assertEquals("", tokens.get(0));
        assertEquals("param", tokens.get(1));
    }

    @Test
    void splitLabelTrailingUnderscoreProducesEmptyLastToken() {
        var tokens = NamedStrategy.splitLabel("StrategyName_");
        assertEquals(2, tokens.size());
        assertEquals("StrategyName", tokens.get(0));
        assertEquals("", tokens.get(1));
    }

    @Test
    void splitLabelNullThrows() {
        assertThrows(NullPointerException.class, () -> NamedStrategy.splitLabel(null));
    }

    @AfterEach
    void tearDown() {
        // 在每次测试后清理测试设备。
        NamedStrategy.unregisterImplementation(TestUnregisterStrategy.class);
        NamedStrategy.unregisterImplementation(ConflictingStrategies.First.ConflictingStrategy.class);
        NamedStrategy.unregisterImplementation(ConflictingStrategies.Second.ConflictingStrategy.class);
    }

    @Test
    void packageScanFailsOnSimpleNameConflictsEveryTime() {
        String conflictPackage = "org.ta4j.core.named.conflict";

        IllegalStateException first = assertThrows(IllegalStateException.class,
                () -> NamedStrategy.initializeRegistry(conflictPackage));
        IllegalStateException retry = assertThrows(IllegalStateException.class,
                () -> NamedStrategy.initializeRegistry(conflictPackage));

        assertTrue(first.getMessage().contains("ConflictingStrategy"));
        assertTrue(retry.getMessage().contains("ConflictingStrategy"));
    }

    @Test
    void unregisterRegisteredStrategyReturnsTrue() {
        NamedStrategy.registerImplementation(TestUnregisterStrategy.class);

        boolean result = NamedStrategy.unregisterImplementation(TestUnregisterStrategy.class);

        assertTrue(result);
    }

    @Test
    void unregisterNonRegisteredStrategyReturnsFalse() {
        // 确保它未被注册
        NamedStrategy.unregisterImplementation(TestUnregisterStrategy.class);

        boolean result = NamedStrategy.unregisterImplementation(TestUnregisterStrategy.class);

        assertFalse(result);
    }

    @Test
    void unregisterRemovesStrategyFromLookup() {
        NamedStrategy.registerImplementation(TestUnregisterStrategy.class);
        assertTrue(NamedStrategy.lookup("TestUnregisterStrategy").isPresent());

        NamedStrategy.unregisterImplementation(TestUnregisterStrategy.class);

        assertFalse(NamedStrategy.lookup("TestUnregisterStrategy").isPresent());
    }

    @Test
    void unregisterAllowsReRegistration() {
        NamedStrategy.registerImplementation(TestUnregisterStrategy.class);
        NamedStrategy.unregisterImplementation(TestUnregisterStrategy.class);

        // 应能够再次注册
        NamedStrategy.registerImplementation(TestUnregisterStrategy.class);
        assertTrue(NamedStrategy.lookup("TestUnregisterStrategy").isPresent());
    }

    @Test
    void unregisterWithNullThrowsNullPointerException() {
        assertThrows(NullPointerException.class, () -> NamedStrategy.unregisterImplementation(null));
    }

    @Test
    void unregisterOnlyRemovesExactMatch() {
        NamedStrategy.registerImplementation(TestUnregisterStrategy.class);
        assertTrue(NamedStrategy.lookup("TestUnregisterStrategy").isPresent());

        // 只有在完全相同的类别中，才应执行取消注册操作
        boolean result = NamedStrategy.unregisterImplementation(TestUnregisterStrategy.class);
        assertTrue(result);
        assertFalse(NamedStrategy.lookup("TestUnregisterStrategy").isPresent());
    }

    @Test
    void unregisterMultipleTimesReturnsFalseAfterFirst() {
        NamedStrategy.registerImplementation(TestUnregisterStrategy.class);

        assertTrue(NamedStrategy.unregisterImplementation(TestUnregisterStrategy.class));
        assertFalse(NamedStrategy.unregisterImplementation(TestUnregisterStrategy.class));
        assertFalse(NamedStrategy.unregisterImplementation(TestUnregisterStrategy.class));
    }

    @Test
    void unregisterSameSimpleNameFromOtherPackageLeavesRegistrationIntact() {
        NamedStrategy.registerImplementation(TestUnregisterStrategy.class);
        assertTrue(NamedStrategy.lookup("TestUnregisterStrategy").isPresent());

        boolean result = NamedStrategy.unregisterImplementation(org.ta4j.core.strategy.TestUnregisterStrategy.class);

        assertFalse(result);
        assertTrue(NamedStrategy.lookup("TestUnregisterStrategy").isPresent());
        assertEquals(TestUnregisterStrategy.class, NamedStrategy.lookup("TestUnregisterStrategy").get());
    }

    @Test
    void lookupInitializesDefaultRegistryScan() {
        NamedStrategy.resetRegistryStateForTests();
        NamedStrategy.unregisterImplementation(ScanOnlyStrategyProbe.class);

        assertTrue(NamedStrategy.lookup("ScanOnlyStrategyProbe").isPresent());
    }

    @Test
    void registryScanSkipsInvalidStrategyClassesAndContinues() {
        NamedStrategy.resetRegistryStateForTests();
        NamedStrategy.unregisterImplementation(ScanOnlyStrategyProbe.class);

        NamedStrategy.initializeRegistry("org.ta4j.core.strategy.named");

        assertTrue(NamedStrategy.lookup("ScanOnlyStrategyProbe").isPresent());
    }

    @Test
    void buildLabelRejectsUnderscoreClassNames() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> NamedStrategy.buildLabel(Invalid_Strategy.class, "ABOVE"));

        assertEquals("Named strategy class names cannot contain underscores: Invalid_Strategy", exception.getMessage());
    }

    @Test
    void registerImplementationRejectsUnderscoreClassNames() {
        assertThrows(IllegalArgumentException.class,
                () -> NamedStrategy.registerImplementation(Invalid_Strategy.class));
    }

    /**
     * 测试未注册功能的测试夹具策略。此类没有静态初始化器，以避免自动注册。
     */
    private static final class TestUnregisterStrategy extends NamedStrategy {

        private TestUnregisterStrategy(BarSeries series) {
            super("TestUnregisterStrategy", new FixedRule(1), new FixedRule(2), 0);
        }

        public TestUnregisterStrategy(BarSeries series, String... parameters) {
            this(series);
        }
    }

    /**
     * 仅扫描探针策略，没有静态初始化器：只有默认的包扫描会注册它，并且它永远不会被实例化。
     */
    private static final class ScanOnlyStrategyProbe extends NamedStrategy {

        private ScanOnlyStrategyProbe() {
            super("ScanOnlyStrategyProbe", new FixedRule(1), new FixedRule(2), 0);
        }
    }

    /**
     * 策略配置项，其下划线的类名称违反了简洁标签的规范。包扫描时必须跳过该配置项，继续注册有效的类。该配置项永远不会被实例化。
     */
    private static final class Invalid_Strategy extends NamedStrategy {

        private Invalid_Strategy() {
            super("unreachable", new FixedRule(1), new FixedRule(2), 0);
        }
    }
}