/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.frequency;

/**
 * 描述采样间隔的索引对。
 *
 * @param previousIndex 区间起始索引
 * @param currentIndex  区间结束索引
 * @since 0.22.2
 */
public record IndexPair(int previousIndex, int currentIndex) {
}