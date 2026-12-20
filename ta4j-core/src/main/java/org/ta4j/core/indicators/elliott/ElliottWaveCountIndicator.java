/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.elliott;

import java.util.List;
import java.util.Objects;

import org.ta4j.core.indicators.CachedIndicator;

/**
 * 统计由 {@link ElliottSwingIndicator} 实例提供的波动情况。
 *
 * <p>
 * 在需要快速了解当前结构中有多少波动时，可以使用这个指标。它可以选择性地应用 {@link ElliottSwingCompressor}
 * 来过滤掉无用的波动，然后再进行计数。
 *
 * @since 0.22.0
 */
public class ElliottWaveCountIndicator extends CachedIndicator<Integer> {

    private final ElliottSwingIndicator swingIndicator;
    private final ElliottSwingCompressor compressor;

    /**
     * @param swingIndicator 提供波段列表的指标
     * @since 0.22.0
     */
    public ElliottWaveCountIndicator(final ElliottSwingIndicator swingIndicator) {
        this(swingIndicator, null);
    }

    /**
     * @param swingIndicator 提供波段列表的指标
     * @param compressor     可选的压缩器，用于在计数前过滤波动
     * @since 0.22.0
     */
    public ElliottWaveCountIndicator(final ElliottSwingIndicator swingIndicator,
            final ElliottSwingCompressor compressor) {
        this(validatedConfig(swingIndicator, compressor));
    }

    private ElliottWaveCountIndicator(final Config config) {
        super(config.swingIndicator());
        this.swingIndicator = config.swingIndicator();
        this.compressor = config.compressor();
    }

    private static Config validatedConfig(final ElliottSwingIndicator swingIndicator,
            final ElliottSwingCompressor compressor) {
        return new Config(Objects.requireNonNull(swingIndicator, "swingIndicator").copy(), compressor);
    }

    @Override
    protected Integer calculate(final int index) {
        return Integer.valueOf(getSwings(index).size());
    }

    @Override
    public int getCountOfUnstableBars() {
        return swingIndicator.getCountOfUnstableBars();
    }

    /**
     * @return 用于波浪计数的基础波段指标
     * @since 0.22.0
     */
    public ElliottSwingIndicator getSwingIndicator() {
        return swingIndicator.copy();
    }

    /**
     * @param index K 线索引
     * @return 不可更改的波段视图，用于计数
     * @since 0.22.0
     */
    public List<ElliottSwing> getSwings(final int index) {
        final List<ElliottSwing> swings = swingIndicator.getValue(index);
        if (swings.isEmpty() || compressor == null) {
            return swings;
        }
        return compressor.compress(swings);
    }

    ElliottWaveCountIndicator copy() {
        return new ElliottWaveCountIndicator(new Config(swingIndicator.copy(), compressor));
    }

    private record Config(ElliottSwingIndicator swingIndicator, ElliottSwingCompressor compressor) {
    }
}
