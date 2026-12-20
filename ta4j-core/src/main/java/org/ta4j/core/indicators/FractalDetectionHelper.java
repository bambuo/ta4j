/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.Indicator;
import org.ta4j.core.num.Num;

/**
 * 用于共享分形窗口检测逻辑的内部效用。
 */
final class FractalDetectionHelper {

    enum Direction {
        HIGH {
            @Override
            boolean isCandidateDominant(Num candidate, Num comparison) {
                return candidate.isGreaterThan(comparison);
            }
        },
        LOW {
            @Override
            boolean isCandidateDominant(Num candidate, Num comparison) {
                return candidate.isLessThan(comparison);
            }
        };

        abstract boolean isCandidateDominant(Num candidate, Num comparison);
    }

    private FractalDetectionHelper() {
    }

    /**
     * 从最新的可确认候选指数开始向后扫描，并返回最新的确认分形枢轴点。
     *
     * @param indicator         来源指标
     * @param series            支持系列
     * @param maxAvailableIndex 可获取的未来上下文中的最高索引
     * @param precedingBars     在候选者出现之前所需的主导 K 线数量
     * @param followingBars     在候选者之后所需的主导 K 线
     * @param allowedEqualBars  高原区的最大额外 K 线
     * @param direction         分形方向
     * @return 最新的确认 pivote 指数，或在没有该指数时使用的 {@code -1}
     */
    static int findLatestConfirmedFractalIndex(Indicator<Num> indicator, BarSeries series, int maxAvailableIndex,
            int precedingBars, int followingBars, int allowedEqualBars, Direction direction) {
        if (indicator == null || series == null || direction == null) {
            return -1;
        }
        if (precedingBars < 0 || followingBars < 0 || allowedEqualBars < 0) {
            return -1;
        }
        final int beginIndex = series.getBeginIndex();
        final int endIndex = series.getEndIndex();
        if (maxAvailableIndex < beginIndex || maxAvailableIndex > endIndex) {
            return -1;
        }
        final long earliestCandidate = (long) beginIndex + precedingBars;
        if ((long) maxAvailableIndex < earliestCandidate) {
            return -1;
        }
        for (long candidateIndex = maxAvailableIndex; candidateIndex >= earliestCandidate; candidateIndex--) {
            final int candidate = (int) candidateIndex;
            if (isConfirmedFractal(indicator, series, candidate, precedingBars, followingBars, maxAvailableIndex,
                    allowedEqualBars, direction)) {
                return candidate;
            }
        }
        return -1;
    }

    /**
     * 评估特定候选指标是否为确认的 fractal 转折点。
     *
     * @param indicator         来源指标
     * @param series            支持系列
     * @param candidateIndex    候选枢轴指数
     * @param precedingBars     在候选者出现之前所需的主导 K 线数量
     * @param followingBars     在候选者之后所需的主导 K 线
     * @param maxAvailableIndex 可获取的未来上下文中的最高索引
     * @param allowedEqualBars  高原区的最大额外 K 线
     * @param direction         分形方向
     * @return {@code true} 在确认时，否则为 {@code false}
     */
    static boolean isConfirmedFractal(Indicator<Num> indicator, BarSeries series, int candidateIndex, int precedingBars,
            int followingBars, int maxAvailableIndex, int allowedEqualBars, Direction direction) {
        if (indicator == null || series == null || direction == null) {
            return false;
        }
        if (precedingBars < 0 || followingBars < 0 || allowedEqualBars < 0) {
            return false;
        }
        final int beginIndex = series.getBeginIndex();
        final int endIndex = series.getEndIndex();
        if (candidateIndex < beginIndex || candidateIndex > maxAvailableIndex || candidateIndex > endIndex) {
            return false;
        }

        final Num candidateValue = indicator.getValue(candidateIndex);
        if (!Num.isFinite(candidateValue)) {
            return false;
        }

        final int plateauStart = findPlateauStart(indicator, beginIndex, candidateIndex, candidateValue,
                allowedEqualBars);
        if (plateauStart < 0) {
            return false;
        }
        final int plateauEnd = findPlateauEnd(indicator, candidateIndex, maxAvailableIndex, candidateValue,
                allowedEqualBars);
        if (plateauEnd < 0) {
            return false;
        }

        final int plateauLength = plateauEnd - plateauStart + 1;
        final int canonicalIndex = plateauStart + (plateauLength - 1) / 2;
        return candidateIndex == canonicalIndex && plateauLength - 1 <= allowedEqualBars
                && hasDominatedPrecedingBars(indicator, beginIndex, plateauStart, precedingBars, candidateValue,
                        direction)
                && hasDominatedFollowingBars(indicator, plateauEnd, maxAvailableIndex, followingBars, candidateValue,
                        direction);
    }

    private static int findPlateauStart(Indicator<Num> indicator, int beginIndex, int candidateIndex,
            Num candidateValue, int allowedEqualBars) {
        int index = candidateIndex;
        int equalBars = 0;
        while (index > beginIndex) {
            final Num previousValue = indicator.getValue(index - 1);
            if (!Num.isFinite(previousValue)) {
                return -1;
            }
            if (!previousValue.isEqual(candidateValue)) {
                break;
            }
            if (++equalBars > allowedEqualBars) {
                return -1;
            }
            index--;
        }
        return index;
    }

    private static int findPlateauEnd(Indicator<Num> indicator, int candidateIndex, int maxAvailableIndex,
            Num candidateValue, int allowedEqualBars) {
        int index = candidateIndex;
        int equalBars = 0;
        while (index < maxAvailableIndex) {
            final Num nextValue = indicator.getValue(index + 1);
            if (!Num.isFinite(nextValue)) {
                return -1;
            }
            if (!nextValue.isEqual(candidateValue)) {
                break;
            }
            if (++equalBars > allowedEqualBars) {
                return -1;
            }
            index++;
        }
        return index;
    }

    private static boolean hasDominatedPrecedingBars(Indicator<Num> indicator, int beginIndex, int plateauStartIndex,
            int precedingBars, Num candidateValue, Direction direction) {
        if (precedingBars == 0) {
            return true;
        }
        if (plateauStartIndex - precedingBars < beginIndex) {
            return false;
        }
        for (int i = plateauStartIndex - 1; i >= plateauStartIndex - precedingBars; i--) {
            final Num value = indicator.getValue(i);
            if (!Num.isFinite(value) || !direction.isCandidateDominant(candidateValue, value)) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasDominatedFollowingBars(Indicator<Num> indicator, int plateauEndIndex,
            int maxAvailableIndex, int followingBars, Num candidateValue, Direction direction) {
        if (followingBars == 0) {
            return true;
        }
        if (maxAvailableIndex - plateauEndIndex < followingBars) {
            return false;
        }
        for (int i = plateauEndIndex + 1; i <= plateauEndIndex + followingBars; i++) {
            if (i > maxAvailableIndex) {
                return false;
            }
            final Num value = indicator.getValue(i);
            if (!Num.isFinite(value) || !direction.isCandidateDominant(candidateValue, value)) {
                return false;
            }
        }
        return true;
    }
}
