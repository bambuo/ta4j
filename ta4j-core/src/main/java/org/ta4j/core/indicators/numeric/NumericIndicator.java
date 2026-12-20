/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.numeric;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.Rule;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.ConstantIndicator;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.indicators.helpers.LowestValueIndicator;
import org.ta4j.core.indicators.helpers.PreviousValueIndicator;
import org.ta4j.core.indicators.helpers.VolumeIndicator;
import org.ta4j.core.indicators.statistics.StandardDeviationIndicator;
import org.ta4j.core.num.Num;
import org.ta4j.core.rules.CrossedDownIndicatorRule;
import org.ta4j.core.rules.CrossedUpIndicatorRule;
import org.ta4j.core.rules.OverIndicatorRule;
import org.ta4j.core.rules.UnderIndicatorRule;

import java.util.List;

/**
 * NumericIndicator 是 {@code Indicator<Num>}
 * 的“流畅装饰器”。它提供了创建规则和其他“轻量级”指标的方法，这些方法通过一系列（希望看起来自然且富有表现力的）方法调用来实现。
 *
 * <p>
 * 像 plus()、minus() 和 sqrt() 这样的方法直接对应于 {@code Num}
 * 接口中的方法。这些方法会创建“轻量级”（不缓存）的指标，用于进行加、减等操作。许多方法都进行了重载处理，可以接受
 * {@code Indicator<Num>} 或 {@code Number} 类型的参数。
 *
 * <p>
 * 像 SMA()和 EMA()这样的方法，只是简单地使用"this"作为第一个参数，创建相应的指标对象（例如 SMAIndicator 或
 * EMAIndicator）。这些方法通常会实例化缓存的对象。
 *
 * <p>
 * 另一组方法，如 crossedOver()和 isGreaterThan()，用于创建 Rule 对象。这些方法也被重载，可以接受
 * {@code Indicator<Num>} 和 {@code Number} 两种参数。
 */
public class NumericIndicator implements Indicator<Num> {

    /**
     * 创建一个流畅的 NumericIndicator 包装，围绕一个“常规”指标。
     *
     * @param delegate 指标
     *
     * @return 一个流畅的 NumericIndicator，包裹在参数中
     */
    public static NumericIndicator of(Indicator<Num> delegate) {
        return new NumericIndicator(delegate);
    }

    /**
     * 创建 ClosePriceIndicator 的流畅版本
     *
     * @return a NumericIndicator 缠绕在 ClosePriceIndicator 上
     */
    public static NumericIndicator closePrice(BarSeries bs) {
        return of(new ClosePriceIndicator(bs));
    }

    /**
     * 创建 VolumeIndicator 的流畅版本
     *
     * @return a NumericIndicator 缠绕在 VolumeIndicator 上
     */
    public static NumericIndicator volume(BarSeries bs) {
        return of(new VolumeIndicator(bs));
    }

    protected final Indicator<Num> delegate;

    protected NumericIndicator(Indicator<Num> delegate) {
        this.delegate = delegate;
    }

    public Indicator<Num> delegate() {
        return delegate;
    }

    /**
     * @param other 另一个指标
     * @return {@code this + other}，如有必要则进行四舍五入处理
     */
    public NumericIndicator plus(Indicator<Num> other) {
        return NumericIndicator.of(BinaryOperationIndicator.sum(this, other));
    }

    /**
     * @param n 另一个数值
     * @return {@code this + n}，如有必要则进行四舍五入处理
     */
    public NumericIndicator plus(Number n) {
        return plus(createConstant(n));
    }

    /**
     * @param other 另一个指标
     * @return {@code this - other}，如有必要则进行四舍五入处理
     */
    public NumericIndicator minus(Indicator<Num> other) {
        return NumericIndicator.of(BinaryOperationIndicator.difference(this, other));
    }

    /**
     * @param n 另一个数值
     * @return {@code this - n}，如有必要则进行四舍五入处理
     */
    public NumericIndicator minus(Number n) {
        return minus(createConstant(n));
    }

    /**
     * @param other 另一个指标
     * @return {@code this * other}，如有必要则进行四舍五入处理
     */
    public NumericIndicator multipliedBy(Indicator<Num> other) {
        return NumericIndicator.of(BinaryOperationIndicator.product(this, other));
    }

    /**
     * @param n 另一个数值
     * @return {@code this * n}，如有必要则进行四舍五入处理
     */
    public NumericIndicator multipliedBy(Number n) {
        return multipliedBy(createConstant(n));
    }

    /**
     * @param other 另一个指标
     * @return {@code this / other}，如有必要则进行四舍五入处理
     */
    public NumericIndicator dividedBy(Indicator<Num> other) {
        return NumericIndicator.of(BinaryOperationIndicator.quotient(this, other));
    }

    /**
     * @param n 另一个数值
     * @return {@code this / n}，如有必要则进行四舍五入处理
     */
    public NumericIndicator dividedBy(Number n) {
        return dividedBy(createConstant(n));
    }

    /**
     * @param other 另一个指标
     * @return {@code this} 和 {@code other} 中较小的一个；如果它们相等，则返回 {@code this}。
     */
    public NumericIndicator min(Indicator<Num> other) {
        return NumericIndicator.of(BinaryOperationIndicator.min(this, other));
    }

    /**
     * @param n 另一个数值
     * @return {@code this} 和 {@code n} 中较小的一个；如果它们相等，则返回 {@code this}。
     */
    public NumericIndicator min(Number n) {
        return min(createConstant(n));
    }

    /**
     * @param other 另一个指标
     * @return 取 {@code this} 和 {@code other} 中较大的一个；如果它们相等，则返回 {@code this}。
     */
    public NumericIndicator max(Indicator<Num> other) {
        return NumericIndicator.of(BinaryOperationIndicator.max(this, other));
    }

    /**
     * @param n 另一个数值
     * @return 取 {@code this} 和 {@code n} 中较大的一个；如果它们相等，则返回 {@code this}。
     */
    public NumericIndicator max(Number n) {
        return max(createConstant(n));
    }

    /**
     * 返回一个指标，其数值为 {@code this} 的绝对值。
     *
     * @return {@code abs(this)}
     */
    public NumericIndicator abs() {
        return NumericIndicator.of(UnaryOperationIndicator.abs(this));
    }

    /**
     * 返回一个指标，其数值为√(this)。
     *
     * @return {@code √(this)}
     */
    public NumericIndicator sqrt() {
        return NumericIndicator.of(UnaryOperationIndicator.sqrt(this));
    }

    /**
     * 返回一个值为 {@code this * this} 的指标。
     *
     * @return {@code this * this}
     */
    public NumericIndicator squared() {
        return this.multipliedBy(this);
    }

    /**
     * 返回一个指标，其数值为 {@code this} 的恒定指数次方，例如
     * {@code relativeVolume.pow(0.5)}，作为减弱的信心权重。不可用的输入将被保留为不可用状态；数值域遵循
     * {@link Num#pow(Num)} 的规则，因此当指数为分数时，数值保持非负。
     *
     * @param exponent 恒定指数
     * @return {@code this^exponent}
     * @see UnaryOperationIndicator#pow(Indicator, Number)
     * @since 0.25.1
     */
    public NumericIndicator pow(Number exponent) {
        return NumericIndicator.of(UnaryOperationIndicator.pow(this, exponent));
    }

    /**
     * @param barCount 计算周期
     * @return {@link SMAIndicator} 的 {@code this}
     */
    public NumericIndicator sma(int barCount) {
        return NumericIndicator.of(new SMAIndicator(this, barCount));
    }

    /**
     * @param barCount 计算周期
     * @return {@link EMAIndicator} 的 {@code this}
     */
    public NumericIndicator ema(int barCount) {
        return NumericIndicator.of(new EMAIndicator(this, barCount));
    }

    /**
     * @param barCount 计算周期
     * @return {@link StandardDeviationIndicator} 的 {@code this}
     */
    public NumericIndicator stddev(int barCount) {
        return NumericIndicator.of(new StandardDeviationIndicator(this, barCount));
    }

    /**
     * @param barCount 计算周期
     * @return {@link HighestValueIndicator} 的 {@code this}
     */
    public NumericIndicator highest(int barCount) {
        return NumericIndicator.of(new HighestValueIndicator(this, barCount));
    }

    /**
     * @param barCount 计算周期
     * @return {@link LowestValueIndicator} 的 {@code this}
     */
    public NumericIndicator lowest(int barCount) {
        return NumericIndicator.of(new LowestValueIndicator(this, barCount));
    }

    /**
     * @param barCount 计算周期
     * @return {@link PreviousValueIndicator} 的 {@code this}
     */
    public NumericIndicator previous(int barCount) {
        return NumericIndicator.of(new PreviousValueIndicator(this, barCount));
    }

    /**
     * @return {@code this} 的 {@link PreviousValueIndicator} 与 {@code barCount=1}
     */
    public NumericIndicator previous() {
        return previous(1);
    }

    /**
     * @param other 另一个指标
     * @return {@link CrossedUpIndicatorRule} 的 {@code this} 和 {@code other} 阶段
     */
    public Rule crossedOver(Indicator<Num> other) {
        return new CrossedUpIndicatorRule(this, other);
    }

    /**
     * @param n 另一个数值
     * @return {@link CrossedUpIndicatorRule} 的 {@code this} 和 {@code n} 阶段
     */
    public Rule crossedOver(Number n) {
        return crossedOver(createConstant(n));
    }

    /**
     * @param other 另一个指标
     * @return {@link CrossedDownIndicatorRule} 的 {@code this} 和 {@code other} 阶段
     */
    public Rule crossedUnder(Indicator<Num> other) {
        return new CrossedDownIndicatorRule(this, other);
    }

    /**
     * @param n 另一个数值
     * @return {@link CrossedDownIndicatorRule} 的 {@code this} 和 {@code n} 阶段
     */
    public Rule crossedUnder(Number n) {
        return crossedUnder(createConstant(n));
    }

    /**
     * @param other 另一个指标
     * @return {@link OverIndicatorRule} 的 {@code this} 和 {@code other} 阶段
     */
    public Rule isGreaterThan(Indicator<Num> other) {
        return new OverIndicatorRule(this, other);
    }

    /**
     * @param n 另一个数值
     * @return {@link OverIndicatorRule} 的 {@code this} 和 {@code n} 阶段
     */
    public Rule isGreaterThan(Number n) {
        return isGreaterThan(createConstant(n));
    }

    /**
     * @param other 另一个指标
     * @return {@link UnderIndicatorRule} 的 {@code this} 和 {@code other} 阶段
     */
    public Rule isLessThan(Indicator<Num> other) {
        return new UnderIndicatorRule(this, other);
    }

    /**
     * @param n 另一个数值
     * @return {@link UnderIndicatorRule} 的 {@code this} 和 {@code n} 阶段
     */
    public Rule isLessThan(Number n) {
        return isLessThan(createConstant(n));
    }

    private Indicator<Num> createConstant(Number n) {
        return new ConstantIndicator<>(getBarSeries(), getBarSeries().numFactory().numOf(n));
    }

    @Override
    public Num getValue(int index) {
        return delegate.getValue(index);
    }

    @Override
    public List<Indicator<?>> getDependencies() {
        return List.of(delegate);
    }

    @Override
    public int getCountOfUnstableBars() {
        return delegate.getCountOfUnstableBars();
    }

    @Override
    public BarSeries getBarSeries() {
        return delegate.getBarSeries();
    }

    @Override
    public String toString() {
        return delegate.toString();
    }

}
