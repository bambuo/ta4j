/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.lppl;

import java.util.SplittableRandom;

import org.ta4j.core.BarSeries;
import org.ta4j.core.mocks.MockBarSeriesBuilder;

/**
 * 具有已知参数的确定性合成 LPPLS 价格路径，加上初始化的高斯对数价格噪声。时间以 K 线表示；关键时间位于最后一根 K 线之后的
 * {@code criticalOffset} 根 K 线上。
 */
final class LPPLSTestFixtures {

    static final double M = 0.5;
    static final double OMEGA = 9.0;
    /** 每根 K 线的功率律负载值；正气泡对应的负载值为负。 */
    static final double B = -0.08;
    static final double C1 = 0.0035;
    static final double C2 = 0.0020;
    static final double NOISE = 0.005;
    static final long SEED = 1246L;

    private LPPLSTestFixtures() {
    }

    /**
     * @param length         K 线
     * @param criticalOffset 关键时间减去最后一根 K 线的索引，以 K 线表示
     * @param sign           {@code 1} 表示正泡沫，{@code -1} 表示其镜像（负泡沫）
     * @return 价格
     */
    static double[] bubblePrices(int length, double criticalOffset, int sign) {
        SplittableRandom random = new SplittableRandom(SEED);
        double criticalTime = length - 1 + criticalOffset;
        double[] prices = new double[length];
        for (int i = 0; i < length; i++) {
            double dt = criticalTime - i;
            double power = Math.pow(dt, M);
            double logDt = Math.log(dt);
            double logPrice = B * power + C1 * power * Math.cos(OMEGA * logDt) + C2 * power * Math.sin(OMEGA * logDt);
            prices[i] = Math.exp(4.0 + sign * logPrice + NOISE * gaussian(random));
        }
        return prices;
    }

    /** 几何随机游走，无泡沫结构。 */
    static double[] randomWalkPrices(int length) {
        SplittableRandom random = new SplittableRandom(SEED);
        double[] prices = new double[length];
        double logPrice = 4.0;
        for (int i = 0; i < length; i++) {
            logPrice += 0.02 * gaussian(random);
            prices[i] = Math.exp(logPrice);
        }
        return prices;
    }

    static BarSeries series(double[] prices) {
        return new MockBarSeriesBuilder().withData(prices).build();
    }

    static double[] logWindow(double[] prices, int window) {
        double[] logPrices = new double[window];
        double reference = Math.log(prices[prices.length - 1]);
        for (int i = 0; i < window; i++) {
            logPrices[i] = Math.log(prices[prices.length - window + i]) - reference;
        }
        return logPrices;
    }

    private static double gaussian(SplittableRandom random) {
        // Box-Muller 仅由 SplittableRandom 定义序列。
        double u1 = random.nextDouble();
        double u2 = random.nextDouble();
        return Math.sqrt(-2.0 * Math.log(1.0 - u1)) * Math.cos(2.0 * Math.PI * u2);
    }
}
