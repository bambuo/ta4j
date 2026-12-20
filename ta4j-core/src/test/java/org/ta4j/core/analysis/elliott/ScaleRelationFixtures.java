/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis.elliott;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import java.util.function.ToIntFunction;

import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.analysis.elliott.swing.SwingDetector;
import org.ta4j.core.analysis.elliott.swing.SwingDetectorResult;
import org.ta4j.core.analysis.elliott.swing.SwingPivot;
import org.ta4j.core.analysis.elliott.swing.SwingPivotType;

/**
 * 脚本化的双尺度测试夹具在尺度关系测试中被共享。
 *
 * <p>
 * 母波段是一个看涨的五波走势。子波段将每个母波段的走势进一步划分为五个波段和三个反波段。
 * 两个图表在锚点位置上完全一致，因此无需依赖“snapping”机制来确定相关性。
 */
final class ScaleRelationFixtures {

    static final int PARENT_LAG = 2;
    static final int CHILD_LAG = 1;
    /** 最后一个父轴点被确认时的 K 线。 */
    static final int PARENT_COMPLETE = 52;

    static final StudyRunner.Partitions PARTITIONS = new StudyRunner.Partitions(
            List.of(new StudyRunner.Partition("calibration", LocalDate.of(2018, 1, 1), LocalDate.of(2018, 12, 31))),
            LocalDate.of(2024, 1, 1));

    /** 脚本化的枢轴点 */
    record Pt(int index, double price, SwingPivotType type) {
    }

    static final List<Pt> PARENT = List.of(pt(0, 100, 'L'), pt(10, 120, 'H'), pt(15, 110, 'L'), pt(30, 150, 'H'),
            pt(36, 135, 'L'), pt(50, 170, 'H'));

    static final List<Pt> CHILD = List.of(pt(0, 100, 'L'), pt(2, 108, 'H'), pt(3, 104, 'L'), pt(7, 116, 'H'),
            pt(8, 112, 'L'), pt(10, 120, 'H'), pt(11, 114, 'L'), pt(13, 118, 'H'), pt(15, 110, 'L'), pt(18, 120, 'H'),
            pt(20, 114, 'L'), pt(26, 140, 'H'), pt(28, 130, 'L'), pt(30, 150, 'H'), pt(32, 140, 'L'), pt(33, 145, 'H'),
            pt(36, 135, 'L'), pt(40, 150, 'H'), pt(42, 142, 'L'), pt(47, 165, 'H'), pt(48, 158, 'L'), pt(50, 170, 'H'));

    private ScaleRelationFixtures() {
    }

    static Pt pt(final int index, final double price, final char type) {
        return new Pt(index, price, type == 'H' ? SwingPivotType.HIGH : SwingPivotType.LOW);
    }

    /**
     * {@code base} 的副本，用 {@code replacement} 替换了其相同索引的枢轴点。
     */
    static List<Pt> replacing(final List<Pt> base, final int index, final Pt replacement) {
        final List<Pt> copy = new ArrayList<>();
        for (final Pt pivot : base) {
            copy.add(pivot.index() == index ? replacement : pivot);
        }
        return copy;
    }

    /** {@code base} 的副本，不包括 {@code index} 处的枢轴点 */
    static List<Pt> without(final List<Pt> base, final int index) {
        return base.stream().filter(pivot -> pivot.index() != index).toList();
    }

    /** 将 {@code base} 的副本中多余的 pivots 按 K 线顺序合并。 */
    static List<Pt> with(final List<Pt> base, final Pt... extra) {
        final List<Pt> copy = new ArrayList<>(base);
        copy.addAll(List.of(extra));
        copy.sort(java.util.Comparator.comparingInt(Pt::index));
        return copy;
    }

    /** 从 2018-01-01 开始的一系列 {@code count} 平日 K 线图。 */
    static BarSeries series(final int count) {
        final BarSeries series = new BaseBarSeriesBuilder().withName("scale-relation").build();
        final Instant start = Instant.parse("2018-01-01T00:00:00Z");
        for (int index = 0; index < count; index++) {
            series.barBuilder()
                    .timePeriod(Duration.ofDays(1))
                    .endTime(start.plus(Duration.ofDays(index + 1)))
                    .openPrice(100)
                    .highPrice(101)
                    .lowPrice(99)
                    .closePrice(100)
                    .volume(1)
                    .amount(100)
                    .trades(1)
                    .add();
        }
        return series;
    }

    /** 一种能够每过 {@code lag} 根 K 线就报告一次枢轴点的检测器。 */
    static SwingDetector scripted(final List<Pt> pivots, final int lag) {
        return scripted(visibleAfter(pivots, pivot -> lag));
    }

    /** 可见性函数：从 {@code index + lag} 开始报告一个枢轴点。 */
    static IntFunction<List<Pt>> visibleAfter(final List<Pt> pivots, final ToIntFunction<Pt> lag) {
        return asOf -> pivots.stream().filter(pivot -> pivot.index() + lag.applyAsInt(pivot) <= asOf).toList();
    }

    /**
     * 检测器的报告枢轴点是一个任意函数，取决于当前 K 线的状态。
     */
    static SwingDetector scripted(final IntFunction<List<Pt>> visibleAt) {
        return (series, index, degree) -> {
            final List<SwingPivot> pivots = new ArrayList<>();
            for (final Pt pivot : visibleAt.apply(index)) {
                if (pivot.index() <= series.getEndIndex()) {
                    pivots.add(new SwingPivot(pivot.index(), series.numFactory().numOf(pivot.price()), pivot.type()));
                }
            }
            return new SwingDetectorResult(pivots, List.of());
        };
    }

    static ScaleRelationStudy.ScaleInput input(final String name, final SwingDetector detector) {
        return new ScaleRelationStudy.ScaleInput(name, () -> detector);
    }

    static ScaleRelationStudy.ScaleInput input(final String name, final List<Pt> pivots, final int lag) {
        return input(name, scripted(pivots, lag));
    }

    static ScaleRelationExtractor.Identity identity() {
        return new ScaleRelationExtractor.Identity() {
            @Override
            public String key(final TopologyCandidate candidate) {
                return ElliottResearchTrace.candidateKey(candidate);
            }

            @Override
            public String version(final TopologyCandidate candidate, final List<RuleEvidence> evidence) {
                return ElliottResearchTrace.candidateVersion(candidate, evidence);
            }
        };
    }

    static RelationshipRule rule(final String id, final boolean passes) {
        return new RelationshipRule() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public RuleEvidence evaluate(final TopologyCandidate candidate) {
                return passes ? RuleEvidence.pass(id, List.of("synthetic"), "synthetic pass")
                        : RuleEvidence.fail(id, List.of("synthetic"), "synthetic fail");
            }
        };
    }

    static List<RelationshipRule> passingRules() {
        return List.of(rule("synthetic-pass", true));
    }

    static ScaleRelationStudy study(final List<ScaleRelationStudy.ScaleInput> inputs,
            final ScaleRelation.Policy policy) {
        return new ScaleRelationStudy(inputs, policy, passingRules(), identity(), PARTITIONS);
    }

    static List<ScaleRelationStudy.Frame> run(final ScaleRelationStudy study, final int bars, final int end) {
        final List<ScaleRelationStudy.Frame> frames = new ArrayList<>();
        study.run(series(bars), 0, end, frames::add);
        return frames;
    }

    /**
     * {@code frames} 的活跃边缘：所有持续到 {@code asOf} 的活跃事件都被重新播放。
     */
    static List<ScaleRelation.Edge> activeAt(final List<ScaleRelationStudy.Frame> frames, final int asOf) {
        final java.util.Map<String, ScaleRelation.Edge> active = new java.util.TreeMap<>();
        for (final ScaleRelationStudy.Frame frame : frames) {
            if (frame.asOfIndex() > asOf) {
                break;
            }
            for (final ScaleRelation.Event event : frame.events()) {
                if (event.lifecycle() == ScaleRelation.Lifecycle.ACTIVE) {
                    active.put(event.edge().key(), event.edge());
                } else {
                    active.remove(event.edge().key());
                }
            }
        }
        return List.copyOf(active.values());
    }

    static List<ScaleRelation.Event> events(final List<ScaleRelationStudy.Frame> frames) {
        return frames.stream().flatMap(frame -> frame.events().stream()).toList();
    }
}
