/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.montecarlo;

import java.util.ArrayList;
import java.util.List;

import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 包级私有的算术运算，由蒙特卡洛装饰器共享。
 *
 * <p>
 * 该仿射操作被特意保留在活跃的 {@link Num} 域中。
 * 当端点差异是安全的时，双背靠背值使用融合乘法加法；而当端点的符号相反时，则使用加权端点，因此它们的差异永远不会先被计算出来。因此，以十进制为基础的值永远不会通过原始的
 * {@code double} 算术运算。
 * </p>
 */
final class MonteCarloArithmetic {

    private MonteCarloArithmetic() {
    }

    /** 强制有限值，但不接受溢出或低于零的情况。 */
    static Num normalize(Num value, NumFactory numFactory) {
        if (!Num.isFinite(value)) {
            return null;
        }
        if (value.getNumFactory() == numFactory) {
            return value;
        }
        Num converted = numFactory.numOf(value.bigDecimalValue());
        return Num.isFinite(converted) && (!converted.isZero() || value.isZero()) ? converted : null;
    }

    /**
     * 将内部技术的结果与 Seam Contract 进行验证，并将每个样本强制转换为上下文工厂。
     *
     * @return 强制生成的样本，或者当结果缺失、尺寸不正确，或者包含缺失、非有限或无法由上下文工厂表示的样本时，其值为 {@code null}
     */
    static List<Num> normalizeSamples(List<Num> samples, MonteCarloContext context) {
        if (samples == null || samples.size() != context.iterationCount()) {
            return null;
        }
        NumFactory numFactory = context.numFactory();
        List<Num> normalized = new ArrayList<>(samples.size());
        for (Num sample : samples) {
            Num value = normalize(sample, numFactory);
            if (value == null) {
                return null;
            }
            normalized.add(value);
        }
        return normalized;
    }

    /**
     * 评估 {@code center + scale * (sample - center)}，避免可避免的中间溢出情况。
     *
     * @return 有限的结果，或者当数学结果无法用当前的数字域表示时，为 {@code null}
     */
    static Num affine(Num center, Num sample, Num scale, NumFactory numFactory) {
        Num result;
        boolean oppositeSigns = center.isNegative() != sample.isNegative();
        if (oppositeSigns) {
            // 两个系数在收缩操作中均为非负，在展开操作中具有相同的符号。无论哪种情况，这都能避免端点差异超过 DoubleNum 范围。
            result = center.multipliedBy(numFactory.one().minus(scale)).plus(sample.multipliedBy(scale));
        } else if (center instanceof DoubleNum && sample instanceof DoubleNum && scale instanceof DoubleNum) {
            double centerValue = center.doubleValue();
            double sampleValue = sample.doubleValue();
            double scaleValue = scale.doubleValue();
            // 同符号的有限端点具有可表示的差异。FMA 还确保在取消操作之前不会使大量数据溢出。
            double value = Math.fma(scaleValue, sampleValue - centerValue, centerValue);
            return Double.isFinite(value) ? numFactory.numOf(value) : null;
        } else {
            result = center.plus(sample.minus(center).multipliedBy(scale));
        }
        return Num.isFinite(result) ? result : null;
    }
}
