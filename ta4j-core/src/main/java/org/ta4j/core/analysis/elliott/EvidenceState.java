/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

/**
 * 结构化证据状态与某一关系规则评估相关。
 *
 * <p>
 * 每个状态都是明确的：缺失输入会导致 {@code UNAVAILABLE}，而不是通过；与未来相关的检查会导致
 * {@code PENDING}；不适用的形状会导致 {@code NOT_APPLICABLE}。失败仍然属于失败。
 */
enum EvidenceState {
    PASS, FAIL, PENDING, UNAVAILABLE, NOT_APPLICABLE
}
