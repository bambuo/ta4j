/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.numeric.BinaryOperationIndicator;
import org.ta4j.core.num.Num;

/**
 * 比尔·威廉姆斯鳄鱼振荡器。
 * <p>
 * Gator Oscillator 从 {@link AlligatorIndicator} 线条中得出两个直方图：
 * <ul>
 * <li>上直方图：{@code |jaw - teeth|}</li>
 * <li>较低的直方图：{@code -|teeth - lips|}</li>
 * </ul>
 * 使用 {@link #upper(BarSeries)} 和 {@link #lower(BarSeries)} 作为 Bill Williams
 * 的默认配置。
 * <p>
 * 此类一次仅表示一个直方图分支。
 *
 * @see AlligatorIndicator
 * @see <a href=
 *      "https://www.investopedia.com/terms/g/gatoroscillator.asp">Investopedia:
 *      Gator 振荡器</a>
 * @since 0.22.3
 */
public class GatorOscillatorIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> jaw;
    private final Indicator<Num> teeth;
    private final Indicator<Num> lips;
    private final transient Indicator<Num> jawMinusTeeth;
    private final transient Indicator<Num> teethMinusLips;
    private final boolean upperHistogram;
    private final transient int unstableBars;

    /**
     * 构造方法。
     *
     * @param jaw            鳄鱼颌线
     * @param teeth          鳄鱼牙齿线
     * @param lips           鳄鱼唇线
     * @param upperHistogram {@code true} 代表上分支，{@code false} 代表下分支
     * @throws IllegalArgumentException 当任何指标为 null 时，或者当指标不属于同一系列时
     * @since 0.22.3
     */
    public GatorOscillatorIndicator(Indicator<Num> jaw, Indicator<Num> teeth, Indicator<Num> lips,
            boolean upperHistogram) {
        super(IndicatorUtils.requireIndicator(jaw, "jaw indicator"),
                IndicatorUtils.requireIndicator(teeth, "teeth indicator"),
                IndicatorUtils.requireIndicator(lips, "lips indicator"));
        this.jaw = jaw;
        this.teeth = teeth;
        this.lips = lips;
        this.jawMinusTeeth = BinaryOperationIndicator.difference(jaw, teeth);
        this.teethMinusLips = BinaryOperationIndicator.difference(teeth, lips);
        this.upperHistogram = upperHistogram;
        this.unstableBars = upperHistogram ? Math.max(jaw.getCountOfUnstableBars(), teeth.getCountOfUnstableBars())
                : Math.max(teeth.getCountOfUnstableBars(), lips.getCountOfUnstableBars());
    }

    /**
     * 构造方法使用中位数价格中的典型“鳄鱼线”指标。
     *
     * @param series         序列
     * @param upperHistogram {@code true} 代表上分支，{@code false} 代表下分支
     * @since 0.22.3
     */
    public GatorOscillatorIndicator(BarSeries series, boolean upperHistogram) {
        this(AlligatorIndicator.jaw(series), AlligatorIndicator.teeth(series), AlligatorIndicator.lips(series),
                upperHistogram);
    }

    /**
     * 创建上直方图分支
     *
     * @param jaw   鳄鱼颌线
     * @param teeth 鳄鱼牙齿线
     * @param lips  鳄鱼唇线
     * @return 上直方图指标
     * @since 0.22.3
     */
    public static GatorOscillatorIndicator upper(Indicator<Num> jaw, Indicator<Num> teeth, Indicator<Num> lips) {
        return new GatorOscillatorIndicator(jaw, teeth, lips, true);
    }

    /**
     * 创建下直方图分支
     *
     * @param jaw   鳄鱼颌线
     * @param teeth 鳄鱼牙齿线
     * @param lips  鳄鱼唇线
     * @return 下直方图指标
     * @since 0.22.3
     */
    public static GatorOscillatorIndicator lower(Indicator<Num> jaw, Indicator<Num> teeth, Indicator<Num> lips) {
        return new GatorOscillatorIndicator(jaw, teeth, lips, false);
    }

    /**
     * 从默认的“鳄鱼线”中创建上直方图分支。
     *
     * @param series 序列
     * @return 上直方图指标
     * @since 0.22.3
     */
    public static GatorOscillatorIndicator upper(BarSeries series) {
        return new GatorOscillatorIndicator(series, true);
    }

    /**
     * 从默认的“鳄鱼线”中创建下直方图分支。
     *
     * @param series 序列
     * @return 下直方图指标
     * @since 0.22.3
     */
    public static GatorOscillatorIndicator lower(BarSeries series) {
        return new GatorOscillatorIndicator(series, false);
    }

    @Override
    protected Num calculate(int index) {
        final Num rawSpread = upperHistogram ? jawMinusTeeth.getValue(index) : teethMinusLips.getValue(index);
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }

        if (!Num.isFinite(rawSpread)) {
            return NaN;
        }

        final Num spread = rawSpread.abs();
        if (!Num.isFinite(spread)) {
            return NaN;
        }

        if (upperHistogram) {
            return spread;
        }
        if (spread.isZero()) {
            return getBarSeries().numFactory().zero();
        }
        return spread.multipliedBy(getBarSeries().numFactory().minusOne());
    }

    /**
     * @return {@code true} 代表上分支，{@code false} 代表下分支
     * @since 0.22.3
     */
    public boolean isUpperHistogram() {
        return upperHistogram;
    }

    /**
     * @return 鳄鱼颌线
     * @since 0.22.3
     */
    public Indicator<Num> getJawIndicator() {
        return jaw;
    }

    /**
     * @return 鳄鱼牙齿线
     * @since 0.22.3
     */
    public Indicator<Num> getTeethIndicator() {
        return teeth;
    }

    /**
     * @return 鳄鱼唇线
     * @since 0.22.3
     */
    public Indicator<Num> getLipsIndicator() {
        return lips;
    }

    @Override
    public int getCountOfUnstableBars() {
        return unstableBars;
    }

}
