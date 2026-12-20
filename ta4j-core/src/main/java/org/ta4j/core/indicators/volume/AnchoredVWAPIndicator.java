/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.IndicatorUtils;
import org.ta4j.core.indicators.helpers.TypicalPriceIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.serialization.ComponentDescriptor;
import org.ta4j.core.serialization.ComponentSerialization;

/**
 * 基于成交量加权平均价（AVWAP）的指标。
 * <p>
 * 当锚定条件评估为 {@code true} 时，该指标会重置其 VWAP 窗口。锚点通常对应于诸如收益报告、重大波段高点/低点或政策公告等重要事件。
 *
 * @since 0.19
 */
public class AnchoredVWAPIndicator extends AbstractVWAPIndicator {

    private final Indicator<Boolean> anchorSignal;
    private final int defaultAnchorIndex;
    private final transient int baseAnchorIndex;
    private final transient int baseIndex;
    private final transient List<Integer> anchorIndexCache = new ArrayList<>();

    /**
     * 使用提供的序列中的典型价格和成交量以及一个固定的锚定指数，创建一个锚定式 VWAP。
     *
     * @param series      K 线序列
     * @param anchorIndex 开始累积的包含索引
     *
     * @since 0.19
     */
    public AnchoredVWAPIndicator(BarSeries series, int anchorIndex) {
        this(new TypicalPriceIndicator(series), new VolumeIndicator(series), anchorIndex);
    }

    /**
     * 使用自定义的价格和成交量指标以及一个固定的锚定指数，来创建一个锚定式 VWAP。
     *
     * @param priceIndicator  价格指标
     * @param volumeIndicator 成交量指标
     * @param anchorIndex     开始累积的包含索引
     *
     * @since 0.19
     */
    public AnchoredVWAPIndicator(Indicator<Num> priceIndicator, Indicator<Num> volumeIndicator, int anchorIndex) {
        this(priceIndicator, volumeIndicator, null, anchorIndex);
    }

    /**
     * 创建一个锚定 VWAP，其锚点会在 {@code anchorSignal} 变为 {@code true} 时重置。
     *
     * @param series       K 线序列
     * @param anchorSignal 在锚定 K 线上返回 {@code true} 的指标
     *
     * @since 0.19
     */
    public AnchoredVWAPIndicator(BarSeries series, Indicator<Boolean> anchorSignal) {
        this(new TypicalPriceIndicator(series), new VolumeIndicator(series), anchorSignal, series.getBeginIndex());
    }

    /**
     * 创建一个锚定 VWAP，其锚点会在 {@code anchorSignal} 评估为 {@code true} 时重置。如果尚未触发锚点，则锚定从
     * {@code defaultAnchorIndex} 开始。
     *
     * @param priceIndicator     价格指标
     * @param volumeIndicator    成交量指标
     * @param anchorSignal       在锚定 K 线上返回 {@code true} 的指标
     * @param defaultAnchorIndex 如果信号尚未触发，则使用默认锚点索引
     *
     * @since 0.19
     */
    public AnchoredVWAPIndicator(Indicator<Num> priceIndicator, Indicator<Num> volumeIndicator,
            Indicator<Boolean> anchorSignal, int defaultAnchorIndex) {
        super(priceIndicator, volumeIndicator);
        if (anchorSignal != null) {
            IndicatorUtils.requireSameSeries(priceIndicator, anchorSignal);
        }
        this.anchorSignal = anchorSignal;
        this.defaultAnchorIndex = defaultAnchorIndex;
        this.baseIndex = getBarSeries().getBeginIndex();
        int clampedDefault = Math.max(defaultAnchorIndex, baseIndex);
        this.baseAnchorIndex = clampedDefault;
    }

    /**
     * 解决窗口开始索引。
     */
    @Override
    protected int resolveWindowStartIndex(int index) {
        return resolveAnchorIndex(index);
    }

    /**
     * 返回所提供 K 线对应的当前活跃锚点索引。
     *
     * @param index K 线索引
     * @return 该 K 线的锚定索引
     *
     * @since 0.19
     */
    public int getAnchorIndex(int index) {
        return resolveAnchorIndex(index);
    }

    @Override
    AbstractVWAPIndicator copy() {
        return new AnchoredVWAPIndicator(priceIndicator, volumeIndicator, anchorSignal, defaultAnchorIndex);
    }

    /**
     * 解析锚点索引
     */
    private int resolveAnchorIndex(int index) {
        synchronized (anchorIndexCache) {
            int offset = index - baseIndex;
            if (offset < 0) {
                return baseAnchorIndex;
            }
            if (ensureAnchorCacheLocked(index)) {
                return anchorIndexCache.get(offset);
            }
            // A transient 信号阻止了扫描的继续；无需缓存即可完成操作。
            markResultTransient();
            int size = anchorIndexCache.size();
            int anchor = size == 0 ? baseAnchorIndex : anchorIndexCache.get(size - 1);
            for (int i = size; i <= offset; i++) {
                anchor = nextAnchor(anchor, baseIndex + i, anchorSignal.getValue(baseIndex + i));
            }
            return anchor;
        }
    }

    /**
     * 通过 {@code index} 扩展锚点缓存
     *
     * @return {@code false} 当临时信号提前终止扫描时
     */
    private boolean ensureAnchorCacheLocked(int index) {
        int offset = index - baseIndex;
        int currentSize = anchorIndexCache.size();
        if (offset < currentSize) {
            return true;
        }

        int lastAnchor = currentSize == 0 ? baseAnchorIndex : anchorIndexCache.get(currentSize - 1);
        for (int i = currentSize; i <= offset; i++) {
            int seriesIndex = baseIndex + i;
            Boolean signal = null;
            if (anchorSignal != null) {
                try {
                    signal = readNonTransient(anchorSignal::getValue, seriesIndex);
                } catch (TransientValueException transientRead) {
                    return false;
                }
            }
            int anchor = nextAnchor(lastAnchor, seriesIndex, signal);
            anchorIndexCache.add(anchor);
            lastAnchor = anchor;
        }
        return true;
    }

    private int nextAnchor(int lastAnchor, int seriesIndex, Boolean signal) {
        int anchor = Boolean.TRUE.equals(signal) ? seriesIndex : lastAnchor;
        return Math.max(anchor, baseAnchorIndex);
    }

    /**
     * 返回在数值变得可靠之前所需的不稳定 K 线的数量。
     */
    @Override
    public int getCountOfUnstableBars() {
        int unstableBars = Math.max(priceIndicator.getCountOfUnstableBars(), volumeIndicator.getCountOfUnstableBars());
        if (anchorSignal != null) {
            unstableBars = Math.max(unstableBars, anchorSignal.getCountOfUnstableBars());
        }
        return unstableBars;
    }

    /**
     * 实现到描述符。
     */
    @Override
    public ComponentDescriptor toDescriptor() {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("defaultAnchorIndex", defaultAnchorIndex);
        ComponentDescriptor.Builder builder = ComponentDescriptor.builder()
                .withType(getClass().getSimpleName())
                .withParameters(parameters);
        builder.addComponent(priceIndicator.toDescriptor());
        builder.addComponent(volumeIndicator.toDescriptor());
        if (anchorSignal != null) {
            builder.addComponent(anchorSignal.toDescriptor());
        }
        return builder.build();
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
        return getClass().getSimpleName() + " defaultAnchorIndex: " + defaultAnchorIndex;
    }
}
