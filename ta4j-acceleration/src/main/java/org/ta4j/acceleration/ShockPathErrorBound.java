/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.acceleration;

import static org.ta4j.core.indicators.forecast.MonteCarloKernel.INPUT_DRIFTS;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.INPUT_MEANS;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.INPUT_PRICES;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.INPUT_RETURNS;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.INPUT_VARIANCES;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.SHOCK_HISTORICAL_BOOTSTRAP;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.SHOCK_NORMAL;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.SHOCK_STANDARDIZED_EMPIRICAL;
import static org.ta4j.core.indicators.forecast.MonteCarloKernel.VOLATILITY_CONSTANT;

import java.util.List;

import org.ta4j.core.indicators.forecast.MonteCarloKernel;

/**
 * 具有条件感知的准确率，适用于近似冲击路径车道。
 *
 * <p>
 * Core 不会重新执行标量模拟，因此提供者可能只能接受一个近似的请求，而该请求的可接受性取决于输入数据本身。 根据模拟路径，该类别限定了累积对数收益率
 * {@code C = s_1 + ... + s_H} a lane 的计算中绝对误差的范围；核心将其映射到一个终端价格
 * {@code price * exp(C)}，因此相对价格误差最多为 {@code expm1(bound)}。
 *
 * <p>
 * 该边界涵盖了通道输入舍入（FP32 通道每个输入都有舍入误差）、每一步的算术运算，以及 {@code H} 步的累积值，这些累积值的部分和随着步数增加达到
 * {@code k * B}，每一步的幅度限制为 {@code B}。
 * <ul>
 * <li>历史启动值：{@code s = w}，因此 {@code B = max|w|} 和一步仅继承了 {@code w} 的四舍五入功能；</li>
 * <li>在恒定波动率下对经验数据进行标准化处理：
 * {@code s = d + vol * ((w - m) / vol)}；四舍五入的波动率在四舍五入后会被消除，因此
 * {@code B = max|w| + |m| + |d|} 能够覆盖每一个中间值，而一个步骤所贡献的波动幅度最多为
 * {@code (e + 6u) * B}。</li>
 * <li>正常波动：{@code s = d + vol * z} 采用 Box-Muller 抽样方法，{@code |z| <= 8.58}
 * 也是如此；{@code B = |d| + vol * 8.58}；超越性抽样方法的贡献最多为 {@code 16u * B}。</li>
 * </ul>
 * {@code u} 是通道的算术单位舍入值，而 {@code e}
 * 则是其输入数据的四舍五入单位。该界限是故意设定的，范围较宽（{@code max|w|} 在整个共享返回缓冲区中均被采用），并且与输入数据呈线性关系。
 *
 * <p>
 * 要求那些无法覆盖的边界在标量通道中被拒绝：EWMA 波动率路径，其步长大小取决于模拟路径；FP32 通道上的正常冲击，其单精度 Box-Muller
 * 尾部的范围超过标量抽取量；以及 FP32
 * 输入，其方差的下溢或上溢会导致波动率无声地归零或变得无限大；并且要求，最坏情况下的累积对数收益率，加上其误差界限后，可能达到核心的指数保护值，或者将终端价格推离正常双范围，而平滑的
 * {@code exp(C)} 映射对边界的描述并未描述标量通道的不稳定结果。
 *
 * @since 0.29.1
 */
final class ShockPathErrorBound {

    /** 从 53 位元的均匀分布中，通过 Box-Muller 抽样法获得的 {@code |z|} 的上限。 */
    static final double MAX_ABS_GAUSSIAN = 8.58d;

    /**
     * 在 {@code Math.log} 和 {@code Math.exp} 的舍入边界处，对日志域的防护比较增加了绝对松弛值。
     */
    private static final double GUARD_SLACK = 1e-9d;

    /**
     * 在核心中，对最终价格解码进行相对舍入：{@code Math.exp} 的舍入误差不超过一个 ulp，而价格乘以舍入后的误差不超过半个 ulp。
     */
    private static final double DECODE_ROUNDING = 3d * 0x1.0p-53;

    private static final double LOG_MAX_VALUE = Math.log(Double.MAX_VALUE);

    private static final double LOG_MIN_NORMAL = Math.log(Double.MIN_NORMAL);

    /** 本地通道的算术运算和输入精度。 */
    enum Precision {

        /** 对未修改的双精度输入进行双精度运算。 */
        FP64(0x1.0p-53, 0d),

        /** 单精度算术处理输入时，结果被限制为浮点数。 */
        FP32(0x1.0p-24, 0x1.0p-24);

        private final double unitRoundoff;
        private final double inputRoundoff;

        Precision(double unitRoundoff, double inputRoundoff) {
            this.unitRoundoff = unitRoundoff;
            this.inputRoundoff = inputRoundoff;
        }
    }

    private ShockPathErrorBound() {
    }

    /**
     * 说明了为什么在这个通道上根本无法认证一个近似请求，或者在 {@link #maxRelativePriceError} 适用时返回
     * {@code null}。
     *
     * <p>
     * 除了车道限制之外，当某一行的最差累积回撤值超过其误差界限后，该请求也会被拒绝，或者该值会超出正常双倍的允许范围，从而触发
     * {@code abs(C) <= MAX_EXPONENT} 保护机制或使 {@code price * exp(C)} 超出正常范围。 Core 的
     * {@code terminalPrice}
     * 在那里发布了一个不稳定的预测，指数界限仅涵盖平滑映射，因此，在保护范围内，设备样本可以在其误差范围内解码稳定状态，而标量通道则不会。
     */
    static String uncertifiableReason(Precision precision, int shockModel, int volatilityMode, int horizon,
            List<double[]> inputs) {
        if (volatilityMode != VOLATILITY_CONSTANT) {
            return "EWMA volatility paths have no input-derived error bound";
        }
        if (shockModel == SHOCK_NORMAL && precision == Precision.FP32) {
            return "the fp32 Box-Muller draw departs from the scalar normal tail by more than rounding";
        }
        if (precision == Precision.FP32) {
            for (double variance : inputs.get(INPUT_VARIANCES)) {
                float narrowedVariance = (float) variance;
                if (!Float.isFinite(narrowedVariance)) {
                    return "a variance of " + variance + " overflows single precision";
                }
                if (variance > 0d && Math.abs(narrowedVariance) < Float.MIN_NORMAL) {
                    return "a variance of " + variance + " underflows single precision";
                }
            }
        }
        double maxReturn = maxAbsReturn(inputs);
        double[] prices = inputs.get(INPUT_PRICES);
        double[] means = inputs.get(INPUT_MEANS);
        double[] drifts = inputs.get(INPUT_DRIFTS);
        double[] variances = inputs.get(INPUT_VARIANCES);
        for (int row = 0; row < means.length; row++) {
            RowBound bound = rowBound(precision, shockModel, horizon, maxReturn, means[row], drifts[row],
                    variances[row]);
            // 每项比较都以 NaN 或无限界限下降为条件进行描述。
            double reach = horizon * bound.stepBound() + bound.logReturnError() + GUARD_SLACK;
            if (!(reach < MonteCarloKernel.MAX_EXPONENT)) {
                return "a cumulative log-return of up to " + reach + " may reach the +/-"
                        + MonteCarloKernel.MAX_EXPONENT + " exponent guard, where core publishes an unstable forecast";
            }
            double logPrice = Math.log(prices[row]);
            if (!(logPrice + reach < LOG_MAX_VALUE)) {
                return "the terminal price of " + prices[row] + " may overflow within the error of the scalar guard";
            }
            if (!(logPrice - reach > LOG_MIN_NORMAL)) {
                return "the terminal price of " + prices[row]
                        + " may underflow below the normal double range within the error of the scalar guard";
            }
        }
        return null;
    }

    /**
     * 返回任何样本的相对终端价格误差的上限，适用于 {@link #uncertifiableReason}
     * 接受的请求。该结果涵盖了累积对数收益率误差，以及当核心系统将样本解码为价格时，原始样本和标量样本的双重四舍五入处理。
     */
    static double maxRelativePriceError(Precision precision, int shockModel, int horizon, List<double[]> inputs) {
        double maxReturn = maxAbsReturn(inputs);
        double[] means = inputs.get(INPUT_MEANS);
        double[] drifts = inputs.get(INPUT_DRIFTS);
        double[] variances = inputs.get(INPUT_VARIANCES);
        double worst = 0d;
        for (int row = 0; row < means.length; row++) {
            worst = Math.max(worst,
                    rowBound(precision, shockModel, horizon, maxReturn, means[row], drifts[row], variances[row])
                            .logReturnError());
        }
        return Double.isFinite(worst) ? Math.expm1(worst + 2d * DECODE_ROUNDING) : Double.POSITIVE_INFINITY;
    }

    private static double maxAbsReturn(List<double[]> inputs) {
        double maxReturn = 0d;
        for (double value : inputs.get(INPUT_RETURNS)) {
            maxReturn = Math.max(maxReturn, Math.abs(value));
        }
        return maxReturn;
    }

    /**
     * 限制一个决策行：每一步的幅度以及 {@code horizon} 步长内累计对数收益率的绝对误差。
     */
    private static RowBound rowBound(Precision precision, int shockModel, int horizon, double maxReturn, double mean,
            double drift, double variance) {
        double u = precision.unitRoundoff;
        double e = precision.inputRoundoff;
        double stepBound;
        double stepError;
        if (shockModel == SHOCK_HISTORICAL_BOOTSTRAP) {
            stepBound = maxReturn;
            stepError = e * maxReturn;
        } else if (shockModel == SHOCK_STANDARDIZED_EMPIRICAL) {
            stepBound = maxReturn + Math.abs(mean) + Math.abs(drift);
            stepError = (e + 6d * u) * stepBound;
        } else {
            double volatility = variance > 0d ? Math.sqrt(variance) : 0d;
            stepBound = Math.abs(drift) + volatility * MAX_ABS_GAUSSIAN;
            stepError = e * Math.abs(drift) + 16d * u * stepBound;
        }
        double accumulationSteps = horizon * (horizon + 1d) / 2d;
        return new RowBound(stepBound, horizon * stepError + u * stepBound * accumulationSteps);
    }

    private record RowBound(double stepBound, double logReturnError) {
    }
}
