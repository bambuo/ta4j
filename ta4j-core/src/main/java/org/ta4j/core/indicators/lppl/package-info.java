/*
 * SPDX-License-Identifier: MIT
 */
/**
 * 因果逻辑周期幂律（LPPL）拟合及标准化的一步预测残差指标。以
 * {@link org.ta4j.core.indicators.lppl.LPPLResidualIndicator}
 * 为数值构成基础，在需要诊断时复用其基础 {@link org.ta4j.core.indicators.lppl.LPPLFitIndicator}。
 *
 * <p>
 * 对于多窗口气泡检测，构建一个
 * {@link org.ta4j.core.indicators.lppl.LPPLSConfidenceScanIndicator}，并通过
 * {@link org.ta4j.core.indicators.lppl.LPPLSConfidenceIndicator} 和
 * {@link org.ta4j.core.indicators.lppl.LPPLSCriticalTimeProximityIndicator}
 * 进行读取。
 *
 * @since 0.23.1
 */
package org.ta4j.core.indicators.lppl;
