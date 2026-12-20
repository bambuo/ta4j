/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.serialization;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.Indicator;
import org.ta4j.core.analysis.InvestedInterval;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.ChopIndicator;
import org.ta4j.core.indicators.IndicatorConstructorSelectionTestIndicator;
import org.ta4j.core.indicators.KalmanFilterIndicator;
import org.ta4j.core.indicators.ParabolicSarIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.FixedIndicator;
import org.ta4j.core.indicators.macd.MACDVIndicator;
import org.ta4j.core.indicators.orderbook.OrderBookIndicator;
import org.ta4j.core.indicators.orderbook.OrderBookSpreadIndicator;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class IndicatorSerializationTest {
    @Test
    void rejectsExternalOrderBookHistoryInsteadOfDroppingItsDataset() {
        BarSeries series = new MockBarSeriesBuilder().withData(1).build();
        OrderBookIndicator books = new OrderBookIndicator(series, List.of(), Duration.ZERO,
                OrderBookIndicator.BarTime.END);
        assertThrows(IndicatorSerializationException.class, books::toDescriptor);
        assertThrows(IndicatorSerializationException.class, books::toJson);
        assertThrows(IndicatorSerializationException.class, books::toExpression);
        assertThrows(IndicatorSerializationException.class, new OrderBookSpreadIndicator(books)::toDescriptor);
        ComponentDescriptor unbound = ComponentDescriptor.builder().withType("OrderBookIndicator").build();
        assertThrows(IndicatorSerializationException.class,
                () -> IndicatorSerialization.fromDescriptor(series, unbound));
    }

    @Test
    public void fromDescriptorWrapsMissingConstructorDependency() throws Exception {
        try (MissingDependencyFixture fixture = new MissingDependencyFixture()) {
            RuntimeException exception = assertThrows(RuntimeException.class,
                    () -> fixture.invoke("deserializeIndicator"));
            assertThat(exception.getClass().getName()).isEqualTo(IndicatorSerializationException.class.getName());
            assertThat(exception).hasCauseInstanceOf(NoClassDefFoundError.class);
        }
    }

    @Test
    public void toJsonRejectsUnresolvableIndicatorType() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5).build();
        Indicator<Boolean> indicator = new InvestedInterval(series, new BaseTradingRecord());

        IndicatorSerializationException exception = assertThrows(IndicatorSerializationException.class,
                indicator::toJson);
        assertThat(exception.getMessage()).contains("Unknown indicator type: InvestedInterval");
    }

    @Test
    public void toDescriptorRejectsSimpleNameCollisionWithBuiltInType() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5).build();
        RSIIndicator thirdPartyCollision = new RSIIndicator(series);

        // 这个简单名称对应的是内置的
        // RSIIndicator，因此进行写入操作时，会尝试将内置类型与这个类的字段进行序列化，但结果会是错误的指标，因此写入操作应该会失败。
        IndicatorSerializationException exception = assertThrows(IndicatorSerializationException.class,
                thirdPartyCollision::toDescriptor);
        assertThat(exception.getMessage()).contains("collides with the built-in simple name: RSIIndicator");
    }

    /**
     * 第三个第三方指标，其简单名称与内置的 {@code RSIIndicator} 相冲突。
     */
    private static final class RSIIndicator extends CachedIndicator<Num> {

        private RSIIndicator(BarSeries series) {
            super(series);
        }

        @Override
        protected Num calculate(int index) {
            return getBarSeries().numFactory().one();
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }
    }

    @Test
    public void toJsonRejectsNonFiniteNumericParameter() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5).build();
        Num nan = NaN.NaN;
        Indicator<Num> indicator = new FixedIndicator<>(series, nan, series.numFactory().numOf(2));

        IndicatorSerializationException exception = assertThrows(IndicatorSerializationException.class,
                indicator::toJson);
        assertThat(exception.getMessage()).contains("Non-finite numeric parameter");
    }

    @Test
    public void serializeIndicator() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5).build();
        Indicator<Num> closePriceIndicator = new ClosePriceIndicator(series);

        String json = closePriceIndicator.toJson();
        assertEquals("{\"type\":\"ClosePriceIndicator\"}", json);
    }

    @Test
    public void serializeCompositeIndicator() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5).build();
        Indicator<Num> base = new ClosePriceIndicator(series);
        Indicator<Num> indicator = new SMAIndicator(base, 3);

        ComponentDescriptor descriptor = indicator.toDescriptor();

        assertThat(descriptor.getType()).isEqualTo("SMAIndicator");
        assertThat(descriptor.getParameters()).containsEntry("barCount", 3);
        assertThat(descriptor.getComponents()).hasSize(1).anySatisfy(child -> {
            assertThat(child.getLabel()).isNull();
            assertThat(child.getType()).isEqualTo("ClosePriceIndicator");
        });

        String json = indicator.toJson();
        assertEquals(
                "{\"type\":\"SMAIndicator\",\"parameters\":{\"barCount\":3},\"components\":[{\"type\":\"ClosePriceIndicator\"}]}",
                json);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void deserializeRoundTrip() {
        BarSeries series = new MockBarSeriesBuilder().withData(2, 4, 6, 8, 10).build();
        Indicator<Num> base = new ClosePriceIndicator(series);
        Indicator<Num> original = new SMAIndicator(base, 2);

        String json = original.toJson();
        Indicator<Num> restored = (Indicator<Num>) Indicator.fromJson(series, json);
        assertThat(restored.toDescriptor()).isEqualTo(original.toDescriptor());

        assertThat(restored).isInstanceOf(SMAIndicator.class);
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertThat(restored.getValue(i)).isEqualTo(original.getValue(i));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void deserializeMacdIndicatorPrefersNonDeprecatedTypeWhenSimpleNameCollides() {
        BarSeries series = new MockBarSeriesBuilder().withData(10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20).build();
        Indicator<Num> price = new ClosePriceIndicator(series);
        Indicator<Num> original = new MACDVIndicator(price, 12, 26, 9);

        Indicator<Num> restored = (Indicator<Num>) Indicator.fromJson(series, original.toJson());

        assertThat(restored).isInstanceOf(MACDVIndicator.class);
        assertThat(restored.getClass().isAnnotationPresent(Deprecated.class)).isFalse();
        assertThat(restored.toDescriptor()).isEqualTo(original.toDescriptor());
    }

    @Test
    public void serializeBooleanFixedIndicator() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3).build();
        FixedIndicator<Boolean> indicator = new FixedIndicator<>(series, true, false, true);

        ComponentDescriptor descriptor = indicator.toDescriptor();
        assertThat(descriptor.getParameters()).containsEntry("values", List.of(true, false, true));

        Indicator<?> restored = IndicatorSerialization.fromDescriptor(series, descriptor);
        assertThat(restored).isInstanceOf(FixedIndicator.class);
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertThat(restored.getValue(i)).isEqualTo(indicator.getValue(i));
        }

        Indicator<?> fromJson = IndicatorSerialization.fromJson(series, indicator.toJson());
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertThat(fromJson.getValue(i)).isEqualTo(indicator.getValue(i));
        }
    }

    @Test
    public void describeRejectsNullIndicator() {
        IndicatorSerializationException exception = assertThrows(IndicatorSerializationException.class,
                () -> IndicatorSerialization.describe(null));

        assertThat(exception).hasMessage("Indicator cannot be null").hasNoCause();
    }

    @Test
    public void fromDescriptorRejectsNullInputs() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3).build();
        ComponentDescriptor descriptor = ComponentDescriptor.builder().withType("ClosePriceIndicator").build();

        IndicatorSerializationException nullSeriesException = assertThrows(IndicatorSerializationException.class,
                () -> IndicatorSerialization.fromDescriptor(null, descriptor));
        assertThat(nullSeriesException).hasMessage("Series and descriptor cannot be null").hasNoCause();

        IndicatorSerializationException nullDescriptorException = assertThrows(IndicatorSerializationException.class,
                () -> IndicatorSerialization.fromDescriptor(series, null));
        assertThat(nullDescriptorException).hasMessage("Series and descriptor cannot be null").hasNoCause();
    }

    @Test
    public void fromJsonRejectsMalformedJsonSyntax() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3).build();
        String json = "{\"type\":\"SMAIndicator\"";

        IndicatorSerializationException exception = assertThrows(IndicatorSerializationException.class,
                () -> Indicator.fromJson(series, json));

        assertThat(exception).hasMessage("Failed to deserialize indicator from JSON")
                .hasCauseInstanceOf(com.google.gson.JsonParseException.class);
    }

    @Test
    public void fromJsonRejectsFractionalIntegerParameter() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3).build();
        String json = """
                {"type":"SMAIndicator","parameters":{"barCount":1.9},"components":[{"type":"ClosePriceIndicator"}]}""";

        IndicatorSerializationException exception = assertThrows(IndicatorSerializationException.class,
                () -> Indicator.fromJson(series, json));

        assertThat(exception).hasMessageContaining("no suitable constructor");
    }

    @Test
    public void fromJsonRejectsOverflowingIntegerParameter() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3).build();
        String json = """
                {"type":"SMAIndicator","parameters":{"barCount":2147483648},"components":[{"type":"ClosePriceIndicator"}]}""";

        IndicatorSerializationException exception = assertThrows(IndicatorSerializationException.class,
                () -> Indicator.fromJson(series, json));

        assertThat(exception).hasMessageContaining("no suitable constructor");
    }

    @Test
    public void deserializeIndicatorWithSameTypedParameters() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5, 6, 7).build();
        Num accelerationStart = series.numFactory().numOf("0.03");
        Num maxAcceleration = series.numFactory().numOf("0.27");
        Num accelerationIncrement = series.numFactory().numOf("0.09");
        ParabolicSarIndicator original = new ParabolicSarIndicator(series, accelerationStart, maxAcceleration,
                accelerationIncrement);

        ComponentDescriptor descriptor = original.toDescriptor();
        assertThat(descriptor.getParameters()).containsEntry("accelerationStart", "0.03");
        assertThat(descriptor.getParameters()).containsEntry("maxAcceleration", "0.27");
        assertThat(descriptor.getParameters()).containsEntry("accelerationIncrement", "0.09");

        String json = original.toJson();
        Indicator<?> reconstructed = Indicator.fromJson(series, json);

        assertThat(reconstructed).isInstanceOf(ParabolicSarIndicator.class);
        assertThat(reconstructed.toDescriptor()).isEqualTo(descriptor);
    }

    @Test
    public void deserializePrefersConstructorThatConsumesAllComponents() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5).build();
        Indicator<Num> base = new ClosePriceIndicator(series);
        Indicator<Num> extra = new SMAIndicator(base, 2);
        Num scale = series.numFactory().numOf("1.5");
        Num offset = series.numFactory().numOf("2.5");
        Num bias = series.numFactory().numOf("0.75");

        IndicatorConstructorSelectionTestIndicator original = new IndicatorConstructorSelectionTestIndicator(base,
                extra, scale, offset, bias);

        String json = original.toJson();
        Indicator<?> reconstructed = Indicator.fromJson(series, json);

        assertThat(reconstructed).isInstanceOf(IndicatorConstructorSelectionTestIndicator.class);
        assertThat(reconstructed.toDescriptor()).isEqualTo(original.toDescriptor());
    }

    @SuppressWarnings("deprecation")
    @Test
    public void deserializeSkipsSameArityConstructorWithIncompatibleEnumParameter() {
        BarSeries series = new MockBarSeriesBuilder().withData(10, 11, 9, 12, 10, 13, 11, 14).build();
        ChopIndicator original = new ChopIndicator(series, 4, 37);

        Indicator<?> reconstructed = Indicator.fromJson(series, original.toJson());

        assertThat(reconstructed).isInstanceOf(ChopIndicator.class);
        assertThat(reconstructed.toDescriptor()).isEqualTo(original.toDescriptor());
    }

    @Test
    public void deserializeRejectsDescriptorsWithUnconsumedComponentsOrParameters() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5).build();
        ComponentDescriptor extraComponentDescriptor = ComponentDescriptor.builder()
                .withType("ClosePriceIndicator")
                .addComponent(ComponentDescriptor.builder().withType("ClosePriceIndicator").build())
                .build();

        IndicatorSerializationException componentException = assertThrows(IndicatorSerializationException.class,
                () -> IndicatorSerialization.fromDescriptor(series, extraComponentDescriptor));
        assertThat(componentException).hasMessageContaining("no suitable constructor");

        ComponentDescriptor extraParameterDescriptor = ComponentDescriptor.builder()
                .withType("ClosePriceIndicator")
                .withParameters(Map.of("unusedBarCount", 3))
                .build();

        IndicatorSerializationException parameterException = assertThrows(IndicatorSerializationException.class,
                () -> IndicatorSerialization.fromDescriptor(series, extraParameterDescriptor));
        assertThat(parameterException).hasMessageContaining("no suitable constructor");
    }

    @Test
    public void transientFieldsNotSerialized() {
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5, 6, 7, 8, 9, 10).build();
        Indicator<Num> base = new ClosePriceIndicator(series);
        KalmanFilterIndicator indicator = new KalmanFilterIndicator(base, 1e-4, 1e-3);

        // 使用指标填充状态字段（过滤和 lastProcessedIndex）
        indicator.getValue(series.getEndIndex());

        ComponentDescriptor descriptor = indicator.toDescriptor();

        // 请验证指标类型是否正确
        assertThat(descriptor.getType()).isEqualTo("KalmanFilterIndicator");

        // 验证瞬态字段不会被序列化
        assertThat(descriptor.getParameters()).doesNotContainKey("lastProcessedIndex");
        assertThat(descriptor.getParameters()).doesNotContainKey("filter");
        assertThat(descriptor.getParameters()).doesNotContainKey("stateIndicator");

        // 动态噪声现在成为构造方法的组成部分，而不是可变的过滤状态。具有恒定噪声的构造方法通过相同的图进行序列化。
        assertThat(descriptor.getParameters()).isEmpty();
        assertThat(descriptor.getComponents()).hasSize(3);
        assertThat(descriptor.getComponents().get(1).getType()).isEqualTo("KalmanNoiseIndicator");
        assertThat(descriptor.getComponents().get(2).getType()).isEqualTo("KalmanNoiseIndicator");

        // 验证往返反序列化功能是否正常工作
        String json = indicator.toJson();
        Indicator<?> reconstructed = Indicator.fromJson(series, json);

        assertThat(reconstructed).isInstanceOf(KalmanFilterIndicator.class);
        assertThat(reconstructed.toDescriptor()).isEqualTo(descriptor);

        // 验证重建的指标产生的数值是否相同
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertThat(reconstructed.getValue(i)).isEqualTo(indicator.getValue(i));
        }
    }

    @Test
    public void serializeCircularIndicatorReferenceFailsLoudForUnresolvableType() {
        // 在反序列化过程中无法解析 Test-local 指标类型。根据严格的序列化契约，toDescriptor
        // 必须在类型遍历过程中拒绝该类型，而不是输出无法再次读取的 JSON 数据。
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5).build();
        Indicator<Num> base = new ClosePriceIndicator(series);

        CircularTestIndicator indicatorA = new CircularTestIndicator(series, base, "A", 5);
        CircularTestIndicator indicatorB = new CircularTestIndicator(series, base, "B", 10);
        indicatorA.setReferencedIndicator(indicatorB);
        indicatorB.setReferencedIndicator(indicatorA);

        IndicatorSerializationException exception = assertThrows(IndicatorSerializationException.class,
                indicatorA::toDescriptor);
        assertThat(exception.getMessage()).contains("Unknown indicator type: CircularTestIndicator");
    }

    @Test
    public void serializeSelfReferencingIndicatorFailsLoudForUnresolvableType() {
        // 与上述相同的不容失败的合同：自引用的测试本地指标在遍历前被拒绝。访问占位符机制仍然适用于可解析的指标图（由于子节点在构建时已固定，因此第一方指标无法形成循环）。
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5).build();
        Indicator<Num> base = new ClosePriceIndicator(series);

        CircularTestIndicator indicator = new CircularTestIndicator(series, base, "SelfRef", 7);
        indicator.setReferencedIndicator(indicator);

        IndicatorSerializationException exception = assertThrows(IndicatorSerializationException.class,
                indicator::toJson);
        assertThat(exception.getMessage()).contains("Unknown indicator type: CircularTestIndicator");
    }

    @Test
    public void deserializeIndicatorWithNoComponents() {
        // 测试没有子组件的指标是否能够正确反序列化。
        // 这执行了代码路径，其中组件列表为空，这与 tryInvoke 中的空值检查具有类似的防御性逻辑。tryInvoke
        // 中的空值检查是一种防御性编程，旨在防止错误或未来的变更，但在正常操作中，组件列表总是被初始化为空列表（永远不会为空）。
        // 没有儿童相关的指标。由于无法通过公共 API 传递空组件（instantiate 总是将其初始化为新的
        // ArrayList<>()），因此此测试会验证相关的边缘情况。
        BarSeries series = new MockBarSeriesBuilder().withData(1, 2, 3, 4, 5).build();
        Indicator<Num> original = new ClosePriceIndicator(series);

        // 手动创建一个无组件的描述符（空列表）
        ComponentDescriptor descriptor = ComponentDescriptor.builder().withType("ClosePriceIndicator").build();

        // 验证描述符没有组件
        assertThat(descriptor.getComponents()).isEmpty();

        // 通过公共 API 反序列化 - 这执行了组件为空列表时的代码路径（不是因为为 null，而是执行类似的防御逻辑）
        Indicator<?> reconstructed = IndicatorSerialization.fromDescriptor(series, descriptor);

        // 验证指标是否被正确重建
        assertThat(reconstructed).isInstanceOf(ClosePriceIndicator.class);
        assertThat(reconstructed.toDescriptor()).isEqualTo(descriptor);

        // 验证它产生相同的值
        for (int i = series.getBeginIndex(); i <= series.getEndIndex(); i++) {
            assertThat(reconstructed.getValue(i)).isEqualTo(original.getValue(i));
        }

        // 同时通过 JSON 往返方式进行测试
        String json = original.toJson();
        Indicator<?> fromJson = IndicatorSerialization.fromJson(series, json);
        assertThat(fromJson).isInstanceOf(ClosePriceIndicator.class);
        assertThat(fromJson.toDescriptor()).isEqualTo(descriptor);
    }

    /**
     * 用于测试目的测试指标类，允许循环引用。 这个类有一个字段，可以引用另一个指标，从而支持循环引用场景。
     */
    private static class CircularTestIndicator extends CachedIndicator<Num> {
        @SuppressWarnings("unused")
        private final Indicator<Num> base;
        @SuppressWarnings("unused")
        private final String name;
        @SuppressWarnings("unused")
        private final int value;
        private Indicator<Num> referencedIndicator;

        public CircularTestIndicator(BarSeries series, Indicator<Num> base, String name, int value) {
            super(series);
            this.base = base;
            this.name = name;
            this.value = value;
        }

        public void setReferencedIndicator(Indicator<Num> referencedIndicator) {
            this.referencedIndicator = referencedIndicator;
        }

        @Override
        public int getCountOfUnstableBars() {
            return 0;
        }

        @Override
        protected Num calculate(int index) {
            Num baseValue = base.getValue(index);
            if (referencedIndicator != null) {
                Num refValue = referencedIndicator.getValue(index);
                Num two = getBarSeries().numFactory().numOf(2);
                return baseValue.plus(refValue).dividedBy(two);
            }
            return baseValue;
        }
    }

    @Test
    @org.junit.jupiter.api.Timeout(value = 10, unit = java.util.concurrent.TimeUnit.SECONDS)
    public void extremeNumericParametersKeepScientificNotation() {
        BarSeries series = new MockBarSeriesBuilder().withNumFactory(org.ta4j.core.num.DecimalNumFactory.getInstance())
                .withData(1, 2, 3)
                .build();
        Indicator<org.ta4j.core.num.Num> huge = new org.ta4j.core.indicators.helpers.ConstantIndicator<>(series,
                series.numFactory().numOf(new java.math.BigDecimal("1e999999999")));

        String json = IndicatorSerialization.toJson(huge);
        Indicator<?> restored = IndicatorSerialization.fromJson(series, json);

        org.assertj.core.api.Assertions.assertThat(json.length()).isLessThan(1_000);
        org.assertj.core.api.Assertions.assertThat(IndicatorSerialization.toJson(restored)).isEqualTo(json);
    }
}
