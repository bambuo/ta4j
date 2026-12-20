/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.volume;

import java.util.Objects;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.indicators.statistics.ZScoreIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.serialization.ComponentDescriptor;
import org.ta4j.core.serialization.ComponentSerialization;

/**
 * 基于 VWAP 的价格相对值，使用成交量加权标准差进行Z 评分。 使用与提供的 VWAP 指标相同的 VWAP 窗口/锚点定义。
 *
 * @since 0.22.3
 */
public class VWAPZScoreIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> deviationIndicator;
    private final Indicator<Num> standardDeviationIndicator;
    private transient ZScoreIndicator zScore;

    /**
     * 构造方法。
     *
     * @param deviationIndicator         指标测量价格 - VWAP
     * @param standardDeviationIndicator 提供 VWAP 标准差的指标
     *
     * @since 0.22.3
     */
    public VWAPZScoreIndicator(Indicator<Num> deviationIndicator, Indicator<Num> standardDeviationIndicator) {
        super(deviationIndicator, standardDeviationIndicator);
        this.deviationIndicator = Objects.requireNonNull(deviationIndicator, "deviationIndicator must not be null");
        this.standardDeviationIndicator = Objects.requireNonNull(standardDeviationIndicator,
                "standardDeviationIndicator must not be null");
        this.zScore = new ZScoreIndicator(deviationIndicator, standardDeviationIndicator);
    }

    /**
     * 在请求的索引处计算指标值。
     */
    @Override
    protected Num calculate(int index) {
        return zScore().getValue(index);
    }

    /**
     * 返回在数值变得可靠之前所需的不稳定 K 线的数量。
     */
    @Override
    public int getCountOfUnstableBars() {
        return Math.max(deviationIndicator.getCountOfUnstableBars(),
                standardDeviationIndicator.getCountOfUnstableBars());
    }

    /**
     * 实现到描述符。
     */
    @Override
    public ComponentDescriptor toDescriptor() {
        return ComponentDescriptor.builder()
                .withType(getClass().getSimpleName())
                .addComponent(deviationIndicator.toDescriptor())
                .addComponent(standardDeviationIndicator.toDescriptor())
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
     * 实现z 分数。
     */
    private ZScoreIndicator zScore() {
        if (zScore == null) {
            zScore = new ZScoreIndicator(deviationIndicator, standardDeviationIndicator);
        }
        return zScore;
    }
}
