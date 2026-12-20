/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import static org.ta4j.core.num.NaN.NaN;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.averages.SMMAIndicator;
import org.ta4j.core.indicators.helpers.MedianPriceIndicator;
import org.ta4j.core.num.Num;

/**
 * 比尔·威廉姆斯鳄鱼线指标。
 * <p>
 * “鳄鱼图”由三个经过平滑处理的移动平均线组成，这些平均线是根据中位数价格计算得出的：
 * <ul>
 * <li>Jaw：SMMA(13) 偏移 8 根 K 线</li>
 * <li>牙齿：SMMA(8) 偏移 5 根 K 线</li>
 * <li>Lips：SMMA(5) 偏移 3 根 K 线</li>
 * </ul>
 * 这个类别代表一行数据。可以使用静态工厂方法 {@link #jaw(BarSeries)}、{@link #teeth(BarSeries)} 和
 * {@link #lips(BarSeries)} 来设置规范格式。
 * <p>
 * 位移的实现没有前视偏差：索引 {@code i} 的值是从 {@code i - shift} 的平滑值中读取的。预热前的 K 线返回
 * {@code NaN}。
 * <p>
 * 互动说明：比尔·威廉姆斯的 fractal 突破逻辑通常检查已确认的
 * fractal（{@link FractalHighIndicator}、{@link FractalLowIndicator}）是否形成在“鳄鱼牙齿”之外。
 *
 * @see GatorOscillatorIndicator
 * @see FractalHighIndicator
 * @see FractalLowIndicator
 * @see <a href=
 *      "https://www.investopedia.com/terms/a/alligatorindicator.asp">Investopedia:
 *      鳄鱼指标</a>
 * @since 0.22.3
 */
public class AlligatorIndicator extends CachedIndicator<Num> {

    public static final int JAW_BAR_COUNT = 13;
    public static final int JAW_SHIFT = 8;
    public static final int TEETH_BAR_COUNT = 8;
    public static final int TEETH_SHIFT = 5;
    public static final int LIPS_BAR_COUNT = 5;
    public static final int LIPS_SHIFT = 3;

    private final int barCount;
    private final int shift;
    private final Indicator<Num> indicator;
    private final transient SMMAIndicator smoothedIndicator;

    /**
     * 构造方法。
     *
     * @param indicator 源指标（通常为中位数价格）。
     * @param barCount  平滑窗口
     * @param shift     向前位移（表示为 {@code i - shift}）
     * @throws IllegalArgumentException 如果 {@code indicator} 等于
     *                                  {@code null}、{@code barCount < 1} 或
     *                                  {@code shift < 0}，
     * @since 0.22.3
     */
    public AlligatorIndicator(Indicator<Num> indicator, int barCount, int shift) {
        this(validatedConfig(indicator, barCount, shift));
    }

    private AlligatorIndicator(Config config) {
        super(config.smoothedIndicator());
        this.barCount = config.barCount();
        this.shift = config.shift();
        this.indicator = config.indicator();
        this.smoothedIndicator = config.smoothedIndicator();
    }

    private static Config validatedConfig(Indicator<Num> indicator, int barCount, int shift) {
        Indicator<Num> validatedIndicator = IndicatorUtils.requireIndicator(indicator, "indicator");
        if (barCount < 1) {
            throw new IllegalArgumentException("barCount must be greater than 0");
        }
        if (shift < 0) {
            throw new IllegalArgumentException("shift must be 0 or greater");
        }
        SMMAIndicator smoothedIndicator = new SMMAIndicator(validatedIndicator, barCount);
        return new Config(validatedIndicator, smoothedIndicator, barCount, shift);
    }

    /**
     * 以序列中位价为参数的构造方法。
     *
     * @param series   序列
     * @param barCount 平滑窗口
     * @param shift    向前位移
     * @since 0.22.3
     */
    public AlligatorIndicator(BarSeries series, int barCount, int shift) {
        this(validatedConfig(series, barCount, shift));
    }

    private static Config validatedConfig(BarSeries series, int barCount, int shift) {
        return validatedConfig(new MedianPriceIndicator(series), barCount, shift);
    }

    /**
     * 创建默认的鳄鱼颌线。
     *
     * @param indicator 来源指标
     * @return 颚线
     * @since 0.22.3
     */
    public static AlligatorIndicator jaw(Indicator<Num> indicator) {
        return new AlligatorIndicator(indicator, JAW_BAR_COUNT, JAW_SHIFT);
    }

    /**
     * 从序列的中值价格中创建默认的“鳄鱼颌线”。
     *
     * @param series 序列
     * @return 颚线
     * @since 0.22.3
     */
    public static AlligatorIndicator jaw(BarSeries series) {
        return jaw(new MedianPriceIndicator(series));
    }

    /**
     * 创建默认的“鳄鱼牙”线。
     *
     * @param indicator 来源指标
     * @return 牙齿线
     * @since 0.22.3
     */
    public static AlligatorIndicator teeth(Indicator<Num> indicator) {
        return new AlligatorIndicator(indicator, TEETH_BAR_COUNT, TEETH_SHIFT);
    }

    /**
     * 从序列的中值价格中创建默认的“鳄鱼牙齿线”。
     *
     * @param series 序列
     * @return 牙齿线
     * @since 0.22.3
     */
    public static AlligatorIndicator teeth(BarSeries series) {
        return teeth(new MedianPriceIndicator(series));
    }

    /**
     * 创建默认的“鳄鱼唇线”指标。
     *
     * @param indicator 来源指标
     * @return 趋势线
     * @since 0.22.3
     */
    public static AlligatorIndicator lips(Indicator<Num> indicator) {
        return new AlligatorIndicator(indicator, LIPS_BAR_COUNT, LIPS_SHIFT);
    }

    /**
     * 从序列中位数创建默认的 Alligator 嘴唇线。
     *
     * @param series 序列
     * @return 趋势线
     * @since 0.22.3
     */
    public static AlligatorIndicator lips(BarSeries series) {
        return lips(new MedianPriceIndicator(series));
    }

    @Override
    protected Num calculate(int index) {
        final int displacedIndex = index - shift;
        if (displacedIndex < getBarSeries().getBeginIndex()) {
            return NaN;
        }
        final Num value = smoothedIndicator.getValue(displacedIndex);
        if (index < getCountOfUnstableBars()) {
            return NaN;
        }
        return !Num.isFinite(value) ? NaN : value;
    }

    /**
     * 位移后的输出保留了平滑链的历史状态。
     *
     * @return {@code true}
     * @since 0.27.1
     */
    @Override
    protected boolean hasRecursiveDependencies() {
        return true;
    }

    /**
     * @return 在平滑/位移之前使用的源指标。
     * @since 0.22.3
     */
    public Indicator<Num> getPriceIndicator() {
        return indicator;
    }

    /**
     * @return 平滑窗口
     * @since 0.22.3
     */
    public int getBarCount() {
        return barCount;
    }

    /**
     * @return 位移量
     * @since 0.22.3
     */
    public int getShift() {
        return shift;
    }

    @Override
    public int getCountOfUnstableBars() {
        return smoothedIndicator.getCountOfUnstableBars() + shift;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + " barCount: " + barCount + " shift: " + shift;
    }

    private record Config(Indicator<Num> indicator, SMMAIndicator smoothedIndicator, int barCount, int shift) {
    }
}
