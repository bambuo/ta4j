/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.lppl;

/**
 * 一次因果 LPPL 校准和评估的结果。
 *
 * @since 0.23.1
 */
public enum LPPLFitStatus {

    /** 已配置的 trailing window 不可用。 */
    INSUFFICIENT_DATA,

    /** 源窗口中包含的报价缺失、非有限或非正值。 */
    INVALID_INPUT,

    /** 在配置的优化器预算内，未能生成任何有限的模型。 */
    OPTIMIZER_FAILED,

    /** 有限模型参数和评估诊断结果已提供。 */
    VALID
}
