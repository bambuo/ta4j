/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.num.NumFactory;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 表示一个具有上下边界的价格通道，并且可以有一个可选的中位数。在中位数未定义的情况下，实现可能会返回 {@code NaN}。
 *
 * <p>
 * 常见的实现包括：
 * <ul>
 * <li>{@link org.ta4j.core.indicators.elliott.ElliottChannel} -
 * 艾略特波浪价格通道用于波浪验证</li>
 * <li>布林带 - 基于标准差的统计通道</li>
 * <li>Keltner 通道 - 基于波动率的通道，使用 ATR</li>
 * </ul>
 *
 * <p>
 * 该接口为常见操作提供了默认实现：
 * <ul>
 * <li>{@link #isValid()} - 检查通道边界是否为有效的数字</li>
 * <li>{@link #width()} - 计算上下边界之间的距离</li>
 * <li>{@link #contains(Num, Num)} - 测试价格是否处于通道内，可选项地设置容忍度</li>
 * </ul>
 *
 * @since 0.22.0
 */
public interface PriceChannel {

    /**
     * 用标准标签标识通道边界角色
     *
     * @since 0.22.0
     */
    enum Boundary {
        /** 上通道边界（阻力位）。 */
        UPPER("upper"),
        /** 较低的通道边界（支撑位）。 */
        LOWER("lower"),
        /** 中位数通道边界（中线）。 */
        MEDIAN("median");

        private final String label;

        Boundary(String label) {
            this.label = label;
        }

        /**
         * 返回该边界的规范标签。
         *
         * @return 标签（例如：“上方”）
         */
        public String label() {
            return label;
        }
    }

    /**
     * 返回上通道边界
     *
     * @return 上限
     */
    Num upper();

    /**
     * 返回下通道边界
     *
     * @return 下限
     */
    Num lower();

    /**
     * 如果定义了中位通道边界，则返回该边界。
     *
     * @return 中位数边界（或 NaN，当不可用时）
     */
    Num median();

    /**
     * 当两个通道边界都是有效数值时，返回 {@code true}。
     *
     * @return {@code true}：如果上下限值有效
     * @since 0.22.0
     */
    default boolean isValid() {
        return Num.isValid(upper()) && Num.isValid(lower());
    }

    /**
     * 返回通道宽度（即上下边界之间的距离）。
     *
     * @return {@code upper - lower}，或者如果通道无效则使用 NaN。
     * @since 0.22.0
     */
    default Num width() {
        if (!isValid()) {
            return NaN.NaN;
        }
        return upper().minus(lower());
    }

    /**
     * 检查某个价格是否处于通道内，可选地通过对称的容忍度进行扩展。
     *
     * @param price     价格测试
     * @param tolerance 在边界处设置对称的容差参数。
     * @return {@code true} 如果价格位于 {@code lower - tolerance} 和
     *         {@code upper + tolerance} 之间
     * @since 0.22.0
     */
    default boolean contains(final Num price, final Num tolerance) {
        if (!isValid() || Num.isNaNOrNull(price)) {
            return false;
        }
        final NumFactory factory = lower().getNumFactory();
        final Num effectiveTolerance = tolerance == null ? factory.zero() : tolerance;
        if (Num.isNaNOrNull(effectiveTolerance)) {
            return false;
        }
        final Num min = lower().minus(effectiveTolerance);
        final Num max = upper().plus(effectiveTolerance);
        return price.isGreaterThanOrEqual(min) && price.isLessThanOrEqual(max);
    }
}
