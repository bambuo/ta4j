/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import static org.assertj.core.api.Assertions.assertThat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.ta4j.core.BarSeries;
import org.ta4j.core.analysis.elliott.swing.SwingDetector;
import org.ta4j.core.analysis.elliott.swing.SwingDetectors;
import org.ta4j.core.analysis.elliott.swing.SwingDetectorResult;
import org.ta4j.core.analysis.elliott.swing.SwingPivot;
import org.ta4j.core.analysis.elliott.swing.SwingPivotType;
import org.ta4j.core.indicators.elliott.ElliottDegree;
import org.ta4j.core.mocks.MockBarSeriesBuilder;
import org.ta4j.core.num.DoubleNum;
import org.ta4j.core.num.DoubleNumFactory;

class ConfirmationTrackerTest {

    @Test
    void recordsFirstConfirmationIndexPerPivot() {
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        script.put(0, List.of());
        script.put(1, List.of());
        script.put(2, List.of());
        script.put(3, List.of(pivot(1, 20)));
        for (int asOf = 4; asOf <= 6; asOf++) {
            script.put(asOf, List.of(pivot(1, 20), pivot(4, 12)));
        }
        final BarSeries series = seriesWithBars(7);

        final PivotHistory history = new ConfirmationTracker(scripted(script)).observe(series);

        assertThat(history.size()).isEqualTo(2);
        assertThat(history.pivots().get(0).pivotIndex()).isEqualTo(1);
        assertThat(history.pivots().get(0).confirmationIndex()).isEqualTo(3);
        assertThat(history.pivots().get(1).pivotIndex()).isEqualTo(4);
        assertThat(history.pivots().get(1).confirmationIndex()).isEqualTo(4);
    }

    @Test
    void replacesTrailingPivotRevisionsAndMovesConfirmation() {
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        script.put(0, List.of());
        script.put(1, List.of());
        script.put(2, List.of(pivot(0, 10)));
        script.put(3, List.of(pivot(0, 10)));
        // 在指数 3 处的追踪枢轴点在 13 处出现，随后被修正为 11.5。
        script.put(4, List.of(pivot(0, 10), pivot(3, 13)));
        script.put(5, List.of(pivot(0, 10), pivot(3, 11.5)));
        final BarSeries series = seriesWithBars(6);

        final PivotHistory history = new ConfirmationTracker(scripted(script)).observe(series);

        assertThat(history.size()).isEqualTo(2);
        assertThat(history.pivots().get(1).pivotIndex()).isEqualTo(3);
        assertThat(history.pivots().get(1).price()).isEqualTo(DoubleNum.valueOf(11.5));
        assertThat(history.pivots().get(1).confirmationIndex()).isEqualTo(5);
    }

    @Test
    void rejectsRepricedFrozenPredecessorAfterTrailingWithdrawal() {
        final SwingPivot low0 = new SwingPivot(0, DoubleNum.valueOf(10), SwingPivotType.LOW);
        final SwingPivot high1 = new SwingPivot(1, DoubleNum.valueOf(20), SwingPivotType.HIGH);
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        script.put(0, List.of(low0));
        script.put(1, List.of(low0, high1));
        // HIGH@1 是可恢复的，但 LOW@0 已经被其继任者冻结了。
        // 在后续撤回之后，已重新定价的先决条件不得被悄无声息地撤销。
        script.put(2, List.of(new SwingPivot(0, DoubleNum.valueOf(11), SwingPivotType.LOW)));

        final IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> new ConfirmationTracker(scripted(script)).observe(seriesWithBars(3)));

        assertTrue(exception.getMessage().contains("contradicted frozen pivot history"), exception.getMessage());
    }

    @Test
    void replaysAHighestPossibleBarIndexWithoutWrapping() {
        final int lastIndex = Integer.MAX_VALUE;
        final SwingPivot pivot = new SwingPivot(lastIndex, DoubleNum.valueOf(20), SwingPivotType.HIGH);
        final Map<Integer, List<SwingPivot>> script = Map.of(lastIndex, List.of(pivot));

        final PivotHistory history = new ConfirmationTracker(scripted(script))
                .observe(indexedSeries(seriesWithBars(1), lastIndex));

        assertThat(history.pivots()).extracting(ConfirmedPivot::pivotIndex).containsExactly(lastIndex);
    }

    @Test
    void reconcilesWhenDetectorMutatesAReusedPivotList() {
        final List<SwingPivot> reused = new ArrayList<>();
        final SwingDetector detector = new SwingDetector() {
            @Override
            public SwingDetectorResult detect(final BarSeries series, final int index, final ElliottDegree degree) {
                throw new UnsupportedOperationException("mutable detector only supports detectPivots");
            }

            @Override
            public List<SwingPivot> detectPivots(final BarSeries series, final int index) {
                reused.clear();
                if (index >= 1) {
                    reused.add(pivot(0, 10));
                }
                if (index >= 2) {
                    reused.add(pivot(1, 20));
                }
                return reused;
            }
        };

        final ConfirmationTracker.CausalReplay replay = new ConfirmationTracker(detector)
                .observeReplay(seriesWithBars(3));

        assertThat(replay.history().pivots()).extracting(ConfirmedPivot::pivotIndex).containsExactly(0, 1);
    }

    @Test
    void dropsTrailingPivotsThatDisappearBeforeAnySuccessorIsConfirmed() {
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        script.put(0, List.of());
        script.put(1, List.of(pivot(0, 10)));
        // 检测器完全撤回其临时跟踪枢轴点。
        script.put(2, List.of());
        for (int asOf = 3; asOf <= 4; asOf++) {
            script.put(asOf, List.of(pivot(1, 15)));
        }
        final BarSeries series = seriesWithBars(5);

        final PivotHistory history = new ConfirmationTracker(scripted(script)).observe(series);

        assertThat(history.size()).isEqualTo(1);
        assertThat(history.pivots().get(0).pivotIndex()).isEqualTo(1);
        assertThat(history.pivots().get(0).confirmationIndex()).isEqualTo(3);
    }

    @Test
    void failsClosedWhenAFrozenNonTrailingPivotIsContradicted() {
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        for (int asOf = 0; asOf <= 3; asOf++) {
            script.put(asOf, asOf < 3 ? List.of() : List.of(pivot(0, 10), pivot(3, 14)));
        }
        // 非 trailing 枢轴点 0 在存在后续值后进行了修改：矛盾。
        script.put(4, List.of(pivot(0, 9.5), pivot(3, 14)));
        final BarSeries series = seriesWithBars(5);

        final IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> new ConfirmationTracker(scripted(script)).observe(series));
        assertTrue(exception.getMessage().contains("contradicted"), exception.getMessage());
    }

    @Test
    void failsClosedWhenOneUpdateSuppliesContradictoryPivotsAtSameIndex() {
        final Map<Integer, List<SwingPivot>> repriced = new HashMap<>();
        repriced.put(0, List.of());
        repriced.put(1, List.of());
        repriced.put(2, List.of(pivot(1, 20)));
        // 有一份更新报告称， pivot 1 出现了两次价格冲突的情况；因此，追踪工具应该关闭而不是继续接受第一个输入。
        repriced.put(3, List.of(pivot(1, 20), pivot(1, 22)));

        final ConfirmationTracker repricedTracker = new ConfirmationTracker(rawDetector(repriced));
        final IllegalStateException repricedFailure = assertThrows(IllegalStateException.class,
                () -> repricedTracker.observeReplay(seriesWithBars(4)));
        assertThat(repricedFailure).hasMessageContaining("contradictory pivots at index 1");

        final Map<Integer, List<SwingPivot>> retyped = new HashMap<>();
        retyped.put(0, List.of());
        retyped.put(1, List.of());
        retyped.put(2, List.of(pivot(1, 20)));
        retyped.put(3, List.of(pivot(1, 20), new SwingPivot(1, DoubleNum.valueOf(20), SwingPivotType.LOW)));
        final ConfirmationTracker retypedTracker = new ConfirmationTracker(rawDetector(retyped));

        final IllegalStateException retypedFailure = assertThrows(IllegalStateException.class,
                () -> retypedTracker.observeReplay(seriesWithBars(4)));
        assertThat(retypedFailure).hasMessageContaining("contradictory pivots at index 1");

        // 未被拒绝的更新不会泄露部分历史数据：仅重放之前的 K 线，就能保持已明确确认的转折点。
        final ConfirmationTracker.CausalReplay before = repricedTracker.observeReplay(seriesWithBars(4), 2);
        assertThat(before.history().pivots()).extracting(ConfirmedPivot::pivotIndex).containsExactly(1);
        assertThat(before.history().pivots().get(0).confirmationIndex()).isEqualTo(2);
    }

    @Test
    void toleratesIdenticalDuplicateEntriesInOneUpdate() {
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        script.put(0, List.of());
        script.put(1, List.of());
        for (int asOf = 2; asOf <= 3; asOf++) {
            script.put(asOf, List.of(pivot(1, 20), pivot(1, 20)));
        }

        final ConfirmationTracker.CausalReplay replay = new ConfirmationTracker(rawDetector(script))
                .observeReplay(seriesWithBars(4));

        assertThat(replay.history().pivots()).extracting(ConfirmedPivot::pivotIndex).containsExactly(1);
        assertThat(replay.history().pivots().get(0).confirmationIndex()).isEqualTo(2);
        // 相同的表述不会导致每 K 线数据的变化。
        assertEquals(1, replay.versionAsOf().length);
    }

    @Test
    void failsClosedWhenAFrozenNonTrailingPivotIsWithdrawn() {
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        for (int asOf = 0; asOf <= 3; asOf++) {
            script.put(asOf, asOf < 3 ? List.of() : List.of(pivot(0, 10), pivot(3, 14)));
        }
        // 当存在枢轴点 3 时，内部枢轴点 0 会完全消失：撤回，而非矛盾。严格的因果关系必须无效。
        script.put(4, List.of(pivot(3, 14)));
        final BarSeries series = seriesWithBars(5);

        final IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> new ConfirmationTracker(scripted(script)).observe(series));
        assertTrue(exception.getMessage().contains("withdrew non-trailing pivot"), exception.getMessage());
    }

    @Test
    void rejectsReadmissionThatWouldNormalizeAwayFrozenDominator() {
        final SwingPivot low0 = new SwingPivot(0, DoubleNum.valueOf(10), SwingPivotType.LOW);
        final SwingPivot low1 = new SwingPivot(1, DoubleNum.valueOf(9), SwingPivotType.LOW);
        final SwingPivot high2 = new SwingPivot(2, DoubleNum.valueOf(20), SwingPivotType.HIGH);
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        script.put(0, List.of(low0));
        // LOW@1 崩溃，LOW@0 随后崩溃，而 HIGH@2 则冻结了 LOW@1，作为内部枢轴点。
        script.put(1, List.of(low0, low1));
        script.put(2, List.of(low0, low1, high2));
        // 当它的前任主导者和继任者都仍然被报告时，LOW@0 将重新成为主导。重新接纳操作不得修改 LOW@1 的值。
        script.put(3, List.of(new SwingPivot(0, DoubleNum.valueOf(8), SwingPivotType.LOW), low1, high2));

        final IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> new ConfirmationTracker(scripted(script)).observeReplay(seriesWithBars(4)));

        assertTrue(exception.getMessage().contains("normalize away frozen pivot 1"), exception.getMessage());
    }

    @Test
    void repeatedlyReportedDominatedPivotStaysCollapsed() {
        final SwingPivot low1 = new SwingPivot(1, DoubleNum.valueOf(10), SwingPivotType.LOW);
        final SwingPivot high3 = new SwingPivot(3, DoubleNum.valueOf(20), SwingPivotType.HIGH);
        final SwingPivot high5 = new SwingPivot(5, DoubleNum.valueOf(25), SwingPivotType.HIGH);
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        script.put(0, List.of());
        script.put(1, List.of(low1));
        script.put(3, List.of(low1, high3));
        script.put(5, List.of(low1, high3, high5));
        script.put(6, List.of(low1, high3, high5));

        final ConfirmationTracker.CausalReplay replay = new ConfirmationTracker(scripted(script))
                .observeReplay(seriesWithBars(7));

        // asOf=5 将受支配的高点在索引 3 处合并到更极端的位置
        // 索引 5 处为“HIGH”。检测器持续报告这一状态；折叠后的枢轴绝不能重新进入被跟踪的序列中（否则会在一个较旧的索引后面添加一个新的索引，从而破坏
        // PivotHistory）。
        assertThat(replay.at(4)).extracting(ConfirmedPivot::pivotIndex).containsExactly(1, 3);
        assertThat(replay.at(5)).extracting(ConfirmedPivot::pivotIndex).containsExactly(1, 5);
        assertThat(replay.at(6)).extracting(ConfirmedPivot::pivotIndex).containsExactly(1, 5);
    }

    @Test
    void withdrawingDominatorReconsidersCollapsedPivot() {
        final SwingPivot low1 = new SwingPivot(1, DoubleNum.valueOf(10), SwingPivotType.LOW);
        final SwingPivot high3 = new SwingPivot(3, DoubleNum.valueOf(20), SwingPivotType.HIGH);
        final SwingPivot high5 = new SwingPivot(5, DoubleNum.valueOf(25), SwingPivotType.HIGH);
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        script.put(0, List.of());
        script.put(1, List.of(low1));
        script.put(3, List.of(low1, high3));
        script.put(5, List.of(low1, high3, high5));
        script.put(6, List.of(low1, high3, high5));
        // 赢家 5 号在主导的枢轴点 3 持续被报告期间撤出：
        // 历史记录必须重新考虑 3 这个数字，而不是永远保持空白。
        script.put(7, List.of(low1, high3));

        final ConfirmationTracker.CausalReplay replay = new ConfirmationTracker(scripted(script))
                .observeReplay(seriesWithBars(8));

        assertThat(replay.at(6)).extracting(ConfirmedPivot::pivotIndex).containsExactly(1, 5);
        assertThat(replay.at(7)).extracting(ConfirmedPivot::pivotIndex).containsExactly(1, 3);
    }

    @Test
    void lateInterveningPivotRestoresCollapsedAlternatingHistory() {
        final SwingPivot high0 = new SwingPivot(0, DoubleNum.valueOf(10), SwingPivotType.HIGH);
        final SwingPivot low1 = new SwingPivot(1, DoubleNum.valueOf(5), SwingPivotType.LOW);
        final SwingPivot high2 = new SwingPivot(2, DoubleNum.valueOf(20), SwingPivotType.HIGH);
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        script.put(0, List.of());
        script.put(1, List.of());
        // 连续同类型高点逐渐下降至更极端的高点。
        script.put(2, List.of(high0, high2));
        script.put(3, List.of(high0, high2));
        // 最后的报告中插入了缺失的 LOW，将其插入两个高电平之间：它们不再是一个连续的高电平段，因此快照标准化会保留这两个电平，而被抑制的 HIGH@0 必须在
        // LOW@1 之前恢复，而不是永远消失。
        script.put(4, List.of(high0, low1, high2));

        final ConfirmationTracker.CausalReplay replay = new ConfirmationTracker(scripted(script))
                .observeReplay(seriesWithBars(5));

        assertThat(replay.at(3)).extracting(ConfirmedPivot::pivotIndex).containsExactly(2);
        assertThat(replay.at(4)).extracting(ConfirmedPivot::pivotIndex).containsExactly(0, 1, 2);
        assertThat(replay.history().pivots()).extracting(ConfirmedPivot::pivotIndex).containsExactly(0, 1, 2);
    }

    @Test
    void revisedDominatorHandsDominanceBackToCollapsedPivot() {
        // HIGH@1=10 在 HIGH@3=12 之后被折叠；然后，检测器将仍然保留的枢轴 3 降低至 9，同时继续报告枢轴 1 的状态。
        // 压制措施必须根据当前价格进行判断：枢轴点 1 再次达到极端高点，并重新进入历史记录。
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        script.put(0, List.of());
        script.put(1, List.of(new SwingPivot(1, DoubleNum.valueOf(10), SwingPivotType.HIGH)));
        script.put(3, List.of(new SwingPivot(1, DoubleNum.valueOf(10), SwingPivotType.HIGH),
                new SwingPivot(3, DoubleNum.valueOf(12), SwingPivotType.HIGH)));
        script.put(4, List.of(new SwingPivot(1, DoubleNum.valueOf(10), SwingPivotType.HIGH),
                new SwingPivot(3, DoubleNum.valueOf(9), SwingPivotType.HIGH)));

        final ConfirmationTracker.CausalReplay replay = new ConfirmationTracker(scripted(script))
                .observeReplay(seriesWithBars(5));

        assertThat(replay.at(3)).extracting(ConfirmedPivot::pivotIndex).containsExactly(3);
        assertThat(replay.at(4)).extracting(ConfirmedPivot::pivotIndex).containsExactly(1);
    }

    @Test
    void rejectsMultiPivotWithdrawalPastFrozenBoundary() {
        final SwingPivot low1 = new SwingPivot(1, DoubleNum.valueOf(10), SwingPivotType.LOW);
        final SwingPivot high3 = new SwingPivot(3, DoubleNum.valueOf(20), SwingPivotType.HIGH);
        final SwingPivot low5 = new SwingPivot(5, DoubleNum.valueOf(5), SwingPivotType.LOW);
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        script.put(0, List.of());
        script.put(1, List.of(low1));
        script.put(3, List.of(low1, high3));
        script.put(5, List.of(low1, high3, low5));
        // 在一次更新中撤出两个 trailing pivots，会改写历史记录
        // 被枢轴点 5 确认冻结；只有枢轴点 5 本身是可以回缩的。
        script.put(6, List.of(low1));

        final ConfirmationTracker tracker = new ConfirmationTracker(scripted(script));

        final IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> tracker.observeReplay(seriesWithBars(7)));
        assertTrue(exception.getMessage().contains("withdrew frozen pivot"), exception.getMessage());
    }

    @Test
    void rejectsReplacementThatWouldNormalizeAwayFrozenPredecessorAfterTrailingWithdrawal() {
        final SwingPivot low0 = new SwingPivot(0, DoubleNum.valueOf(10), SwingPivotType.LOW);
        final SwingPivot high1 = new SwingPivot(1, DoubleNum.valueOf(20), SwingPivotType.HIGH);
        final SwingPivot low2 = new SwingPivot(2, DoubleNum.valueOf(5), SwingPivotType.LOW);
        final SwingPivot high3 = new SwingPivot(3, DoubleNum.valueOf(25), SwingPivotType.HIGH);
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        script.put(0, List.of(low0));
        script.put(1, List.of(low0, high1));
        script.put(2, List.of(low0, high1, low2));
        // LOW@2 是可伸缩的尾部；用 HIGH@3 替换它后，原本冻结的 HIGH@1 前驱状态就会恢复正常。
        script.put(3, List.of(low0, high1, high3));

        final IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> new ConfirmationTracker(scripted(script)).observeReplay(seriesWithBars(4)));

        assertTrue(exception.getMessage().contains("normalize away frozen pivot 1"), exception.getMessage());
    }

    @Test
    void withdrawingDominatedSameTypePivotKeepsNormalizedHistory() {
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        for (int asOf = 0; asOf <= 2; asOf++) {
            script.put(asOf, List.of());
        }
        for (int asOf = 3; asOf <= 4; asOf++) {
            script.put(asOf, List.of(pivot(0, 10), pivot(3, 20)));
        }
        // 连续出现两个相同类型的峰值时，快照标准化只会保留更极端的峰值，因此位于索引 3 处的主导枢轴在任何输出版本中都不会被显示出来。
        script.put(5, List.of(pivot(0, 10), pivot(3, 20), pivot(5, 25)));
        // 检测器在保持其归一化获胜者的同时，撤回被支配的内部高点：每个发出的视图都保持在[L0, H25]范围内，且不会触发任何冻结历史违规。
        script.put(6, List.of(pivot(0, 10), pivot(5, 25)));
        final BarSeries series = seriesWithBars(7);

        final ConfirmationTracker.CausalReplay replay = new ConfirmationTracker(scripted(script)).observeReplay(series);

        assertThat(replay.at(4).stream().map(ConfirmedPivot::pivotIndex).toList()).containsExactly(0, 3);
        assertThat(replay.at(5).stream().map(ConfirmedPivot::pivotIndex).toList()).containsExactly(0, 5);
        assertThat(replay.at(6).stream().map(ConfirmedPivot::pivotIndex).toList()).containsExactly(0, 5);
        assertThat(replay.history().pivots().stream().map(ConfirmedPivot::pivotIndex).toList()).containsExactly(0, 5);
    }

    @Test
    void replayViewsPreserveEarlierCausalState() {
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        for (int asOf = 0; asOf <= 4; asOf++) {
            script.put(asOf, asOf < 3 ? List.of() : List.of(pivot(1, 20), pivot(2, 12)));
        }
        // 在 asOf=4 的后续修订中，枢轴点 2 的价格会发生变化；之前的视图仍必须显示修订前的状态。
        script.put(4, List.of(pivot(1, 20), pivot(2, 13)));
        final BarSeries series = seriesWithBars(5);

        final ConfirmationTracker.CausalReplay replay = new ConfirmationTracker(scripted(script)).observeReplay(series);

        assertThat(replay.at(2)).isEmpty();
        assertThat(replay.at(3).stream().map(ConfirmedPivot::pivotIndex).toList()).containsExactly(1, 2);
        // 最终的历史记录反映了最后一次对账后的状态（修正后的价格）。
        assertThat(replay.history().pivots().get(1).price().doubleValue()).isEqualTo(13.0d);
        assertThat(replay.versionAsOf()).isSortedAccordingTo(Integer::compareTo);
    }

    @Test
    void producesIdenticalHistoriesForIdenticalScripts() {
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        for (int asOf = 0; asOf <= 4; asOf++) {
            script.put(asOf, asOf < 3 ? List.of() : List.of(pivot(1, 20), pivot(3, 12)));
        }
        final BarSeries series = seriesWithBars(5);

        final PivotHistory first = new ConfirmationTracker(scripted(script)).observe(series);
        final PivotHistory second = new ConfirmationTracker(scripted(script)).observe(series);

        assertThat(second).isEqualTo(first);
    }

    @Test
    void tracksRealFractalDetectorCausallyOverAZigZagSeries() {
        final double[] closes = { 1, 3, 5, 7, 5, 3, 2, 4, 6, 8, 10, 8, 6 };
        final BarSeries series = ohlcSeriesAround(closes);
        final SwingDetector fractal = SwingDetectors.fractal(2);

        final PivotHistory history = new ConfirmationTracker(fractal).observe(series);

        assertThat(history.size()).isGreaterThanOrEqualTo(3);
        for (int i = 0; i < history.pivots().size(); i++) {
            final ConfirmedPivot pivot = history.pivots().get(i);
            assertThat(pivot.confirmationIndex()).isGreaterThanOrEqualTo(pivot.pivotIndex());
            if (i > 0) {
                assertThat(pivot.pivotIndex()).isGreaterThan(history.pivots().get(i - 1).pivotIndex());
                assertThat(pivot.type()).isNotEqualTo(history.pivots().get(i - 1).type());
            }
        }
        // 在确认之前没有状态显示：在最新的转折点确认之前有一根 K 线，但那个转折点在视图中仍然不存在。
        final ConfirmedPivot newest = history.pivots().get(history.pivots().size() - 1);
        if (newest.pivotIndex() < newest.confirmationIndex()) {
            assertThat(history.asOf(newest.confirmationIndex() - 1)
                    .stream()
                    .noneMatch(pivot -> pivot.pivotIndex() == newest.pivotIndex())).isTrue();
        }
    }

    private static ScriptedDetector scripted(final Map<Integer, List<SwingPivot>> script) {
        return new ScriptedDetector(script);
    }

    /**
     * 检测器，其 {@code detect} 部分逐条重复固定的每 K 线枢轴列表，包括重复某个索引的更新内容——在两者之间没有归一化处理。
     */
    private static SwingDetector rawDetector(final Map<Integer, List<SwingPivot>> script) {
        return (series, index, degree) -> new SwingDetectorResult(script.get(index), List.of());
    }

    private static SwingPivot pivot(final int index, final double price) {
        final SwingPivotType type = index % 2 == 0 ? SwingPivotType.LOW : SwingPivotType.HIGH;
        return new SwingPivot(index, DoubleNum.valueOf(price), type);
    }

    /**
     * 构建那些高低点都位于收盘价附近的 K 线，因此分形检测能够在两个价格通道中都发现锯齿形走势（仅收盘价数据的模拟器会为每根 K 线赋予相同的零起点）。
     */
    private static BarSeries ohlcSeriesAround(final double[] closes) {
        final BarSeries series = new MockBarSeriesBuilder().withNumFactory(DoubleNumFactory.getInstance()).build();
        for (int i = 0; i < closes.length; i++) {
            final double close = closes[i];
            series.barBuilder()
                    .endTime(Instant.EPOCH.plus(Duration.ofMinutes(i + 1)))
                    .openPrice(close)
                    .highPrice(close + 0.5)
                    .lowPrice(close - 0.5)
                    .closePrice(close)
                    .add();
        }
        return series;
    }

    private static BarSeries seriesWithBars(final int count) {
        final double[] closes = new double[count];
        for (int i = 0; i < count; i++) {
            closes[i] = 100.0 + i;
        }
        return new MockBarSeriesBuilder().withData(closes).build();
    }

    private static BarSeries indexedSeries(final BarSeries delegate, final int index) {
        return (BarSeries) Proxy.newProxyInstance(BarSeries.class.getClassLoader(), new Class<?>[] { BarSeries.class },
                (proxy, method, args) -> {
                    return switch (method.getName()) {
                    case "getBeginIndex", "getEndIndex" -> index;
                    case "getBar" -> delegate.getBar(0);
                    default -> method.invoke(delegate, args);
                    };
                });
    }

    private static final class ScriptedDetector implements SwingDetector {

        private final Map<Integer, List<SwingPivot>> script;

        private ScriptedDetector(final Map<Integer, List<SwingPivot>> script) {
            this.script = Map.copyOf(script);
        }

        @Override
        public SwingDetectorResult detect(final BarSeries series, final int index, final ElliottDegree degree) {
            throw new UnsupportedOperationException("scripted detector only supports detectPivots");
        }

        @Override
        public List<SwingPivot> detectPivots(final BarSeries series, final int index) {
            return script.getOrDefault(index,
                    script.getOrDefault(
                            script.keySet().stream().filter(key -> key <= index).max(Integer::compareTo).orElseThrow(),
                            List.of()));
        }
    }

    @Test
    void equalRetainedExtremeSuppressesOlderEqualPivotWithoutChurn() {
        final SwingPivot high1 = new SwingPivot(1, DoubleNum.valueOf(10), SwingPivotType.HIGH);
        final SwingPivot high3 = new SwingPivot(3, DoubleNum.valueOf(10), SwingPivotType.HIGH);
        final Map<Integer, List<SwingPivot>> script = new HashMap<>();
        script.put(0, List.of());
        script.put(1, List.of(high1));
        // 累积检测器持续显示两个相等的高值；归一化处理后，较晚的那个高值仍然被保留，现在它也开始主导较早的相等值。
        for (int bar = 3; bar <= 6; bar++) {
            script.put(bar, List.of(high1, high3));
        }

        final ConfirmationTracker tracker = new ConfirmationTracker(scripted(script));
        final ConfirmationTracker.CausalReplay replay = tracker.observeReplay(seriesWithBars(7));

        assertThat(replay.at(3)).extracting(ConfirmedPivot::pivotIndex).containsExactly(3);
        assertThat(replay.at(6)).extracting(ConfirmedPivot::pivotIndex).containsExactly(3);
        // 恰好有两个变化（在 1 处确认，在 3 处合并）；无每根 K 线的变动。
        assertEquals(2, replay.versionAsOf().length);
        // 访问器返回一个副本；修改它后，后续的查找操作不会受到影响。
        replay.versionAsOf()[0] = Integer.MAX_VALUE;
        assertThat(replay.at(6)).extracting(ConfirmedPivot::pivotIndex).containsExactly(3);
    }
}
