/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.ta4j.core.analysis.elliott.swing.SwingPivotType;
import org.ta4j.core.num.DoubleNum;

class PivotHistoryTest {

    @Test
    void collapsesConsecutiveSameTypePivotsToTheMoreExtremePrice() {
        final PivotHistory history = PivotHistory.of(List.of( //
                new ConfirmedPivot(0, 0, DoubleNum.valueOf(5), SwingPivotType.LOW),
                new ConfirmedPivot(2, 2, DoubleNum.valueOf(3), SwingPivotType.LOW),
                new ConfirmedPivot(4, 4, DoubleNum.valueOf(8), SwingPivotType.HIGH)));

        assertThat(history.size()).isEqualTo(2);
        assertThat(history.pivots().get(0).pivotIndex()).isEqualTo(2);
        assertThat(history.pivots().get(0).price()).isEqualTo(DoubleNum.valueOf(3));
        // 幸存者保留了其自身的确认来源。
        assertThat(history.pivots().get(0).confirmationIndex()).isEqualTo(2);
    }

    @Test
    void collapsesHighsToTheHigherExtreme() {
        final PivotHistory history = PivotHistory.of(List.of( //
                new ConfirmedPivot(1, 1, DoubleNum.valueOf(7), SwingPivotType.HIGH),
                new ConfirmedPivot(3, 3, DoubleNum.valueOf(9), SwingPivotType.HIGH)));

        assertThat(history.size()).isEqualTo(1);
        assertThat(history.pivots().get(0).pivotIndex()).isEqualTo(3);
        assertThat(history.pivots().get(0).price()).isEqualTo(DoubleNum.valueOf(9));
    }

    @Test
    void keepsTheLaterPivotOnEqualExtremes() {
        final PivotHistory history = PivotHistory.of(List.of( //
                new ConfirmedPivot(0, 0, DoubleNum.valueOf(5), SwingPivotType.LOW),
                new ConfirmedPivot(2, 2, DoubleNum.valueOf(5), SwingPivotType.LOW)));

        assertThat(history.size()).isEqualTo(1);
        assertThat(history.pivots().get(0).pivotIndex()).isEqualTo(2);
    }

    @Test
    void rejectsNonIncreasingIndices() {
        final IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> PivotHistory.of(List.of( //
                        new ConfirmedPivot(4, 4, DoubleNum.valueOf(5), SwingPivotType.LOW),
                        new ConfirmedPivot(4, 5, DoubleNum.valueOf(6), SwingPivotType.HIGH))));
        assertTrue(exception.getMessage().contains("strictly increase"), exception.getMessage());
    }

    @Test
    void rejectsNonFinitePivotPrices() {
        for (final double invalidPrice : new double[] { Double.NaN, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY }) {
            final IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                    () -> new ConfirmedPivot(0, 0, DoubleNum.valueOf(invalidPrice), SwingPivotType.LOW));
            assertTrue(exception.getMessage().contains("price must be finite"), exception.getMessage());
        }
    }

    @Test
    void asOfExcludesPivotsConfirmedLaterThanTheObservationPoint() {
        final PivotHistory history = PivotHistory.of(List.of( //
                new ConfirmedPivot(0, 0, DoubleNum.valueOf(5), SwingPivotType.LOW),
                new ConfirmedPivot(3, 10, DoubleNum.valueOf(8), SwingPivotType.HIGH)));

        assertThat(history.asOf(9)).hasSize(1);
        assertThat(history.asOf(10)).hasSize(2);
    }

    @Test
    void keepsLaterConfirmedPivotsVisibleWhenConfirmationsAreNonMonotonic() {
        // 在重新审议后，合法确认了一个较旧的记录
        // 比新的交易时间更晚才进行 pivottrading；因果分析不应仅停留在第一个看不见的开仓上。
        final ConfirmedPivot olderLate = new ConfirmedPivot(0, 10, DoubleNum.valueOf(10), SwingPivotType.LOW);
        final ConfirmedPivot newerEarly = new ConfirmedPivot(5, 5, DoubleNum.valueOf(20), SwingPivotType.HIGH);
        final PivotHistory history = PivotHistory.of(List.of(olderLate, newerEarly));

        assertThat(history.asOf(4)).isEmpty();
        assertThat(history.asOf(5)).extracting(ConfirmedPivot::pivotIndex).containsExactly(5);
        assertThat(history.asOf(9)).extracting(ConfirmedPivot::pivotIndex).containsExactly(5);
        assertThat(history.asOf(10)).extracting(ConfirmedPivot::pivotIndex).containsExactly(0, 5);
    }

    @Test
    void renormalizesAsOfViewsWhenInteriorPivotIsHidden() {
        // 在 HIGH@5 尚未确认的情况下，可见的 LOW@0/LOW@8 状态必须立即关闭，而不是泄漏到消费者端。
        final PivotHistory history = PivotHistory
                .of(List.of(new ConfirmedPivot(0, 1, DoubleNum.valueOf(10), SwingPivotType.LOW),
                        new ConfirmedPivot(5, 10, DoubleNum.valueOf(20), SwingPivotType.HIGH),
                        new ConfirmedPivot(8, 8, DoubleNum.valueOf(5), SwingPivotType.LOW),
                        new ConfirmedPivot(9, 9, DoubleNum.valueOf(25), SwingPivotType.HIGH)));

        final List<ConfirmedPivot> view = history.asOf(9);
        assertThat(view).extracting(ConfirmedPivot::pivotIndex).containsExactly(8, 9);
        assertThat(view).extracting(ConfirmedPivot::type).containsExactly(SwingPivotType.LOW, SwingPivotType.HIGH);
        assertThat(view.get(0).price()).isEqualTo(DoubleNum.valueOf(5));
    }
}
