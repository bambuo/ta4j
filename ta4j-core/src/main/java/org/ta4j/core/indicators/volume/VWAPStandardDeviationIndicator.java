/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import java.util.Objects;

import org.ta4j.core.num.Num;
import org.ta4j.core.serialization.ComponentDescriptor;
import org.ta4j.core.serialization.ComponentSerialization;

/**
 * 在 VWAP 窗口内，价格的标准差加权值。
 * <p>
 * 该指标有助于构建 VWAP 带，以突出价值区域以及远离固定或滚动 VWAP 的延伸部分。其使用的 VWAP 窗口/锚点定义与所提供的参考指标相同。
 *
 * @since 0.19
 */
public class VWAPStandardDeviationIndicator extends AbstractVWAPIndicator {

    private final AbstractVWAPIndicator reference;

    /**
     * 构造方法。
     *
     * @param reference 具有相同价格、成交量和窗口定义的 VWAP 指标
     *
     * @since 0.19
     */
    public VWAPStandardDeviationIndicator(AbstractVWAPIndicator reference) {
        this(validatedConfig(reference));
    }

    private VWAPStandardDeviationIndicator(Config config) {
        super(config.reference().priceIndicator, config.reference().volumeIndicator);
        this.reference = config.reference();
    }

    private static Config validatedConfig(AbstractVWAPIndicator reference) {
        AbstractVWAPIndicator ownedReference = Objects.requireNonNull(reference, "reference must not be null").copy();
        return new Config(ownedReference);
    }

    @Override
    AbstractVWAPIndicator copy() {
        return new VWAPStandardDeviationIndicator(reference);
    }

    /**
     * 解决窗口开始索引。
     */
    @Override
    protected int resolveWindowStartIndex(int index) {
        return reference.getWindowStartIndex(index);
    }

    /**
     * 将中间 VWAP 值映射到已公开的指标值上。
     */
    @Override
    protected Num map(VWAPValues values) {
        Num mean = values.mean();
        Num expectedSquare = values.weightedSquareMean();
        Num variance = expectedSquare.minus(mean.multipliedBy(mean));
        if (variance.isNegative()) {
            variance = values.getFactory().zero();
        }
        return variance.sqrt();
    }

    /**
     * 返回在数值变得可靠之前所需的不稳定 K 线的数量。
     */
    @Override
    public int getCountOfUnstableBars() {
        return reference.getCountOfUnstableBars();
    }

    /**
     * 实现到描述符。
     */
    @Override
    public ComponentDescriptor toDescriptor() {
        return ComponentDescriptor.builder()
                .withType(getClass().getSimpleName())
                .addComponent(reference.toDescriptor())
                .build();
    }

    /**
     * 返回此组件的 JSON 表示形式。
     */
    @Override
    public String toJson() {
        return ComponentSerialization.toJson(toDescriptor());
    }

    /**
     * 返回此组件的字符串表示形式。
     */
    @Override
    public String toString() {
        return getClass().getSimpleName() + " reference: " + reference;
    }

    private record Config(AbstractVWAPIndicator reference) {
    }
}
