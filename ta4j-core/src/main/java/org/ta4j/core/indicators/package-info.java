/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 技术指标。
 *
 * <p>
 * 市场指标是一种数学变换。它们用于评估某个资产是否处于趋势中，如果是，则用于判断其趋势方向和持续性的概率。
 *
 * <p>
 * 通过 {@link org.ta4j.core.indicators.KalmanFilterIndicator}
 * 可以实现对收盘价进行卡尔曼滤波处理，适用于普通的高斯尺度噪声；而当测量异常值可能影响估计结果时，则需要通过
 * {@link org.ta4j.core.indicators.CorrentropyKalmanFilterIndicator} 来实现。此外，配套的
 * {@link org.ta4j.core.indicators.CorrentropyKalmanWeightIndicator}
 * 还提供了关于测量误差鲁棒性的信息，其取值范围为[0, 1]。 当前相关性核的带宽是无量纲的，因为定点更新会消除其误差，而Q/R
 * 噪声方差以源单位的平方表示。
 *
 * @see <a href=
 *      "http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators">http://stockcharts.com/school/doku.php?id=chart_school:technical_indicators</a>
 */
package org.ta4j.core.indicators;