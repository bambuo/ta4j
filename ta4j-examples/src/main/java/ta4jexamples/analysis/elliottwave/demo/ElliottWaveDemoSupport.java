/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.analysis.elliottwave.demo;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.elliott.ElliottDegree;

import java.time.Duration;
import java.util.List;

/**
 * 用于艾略特波浪图示范点位的共享支持辅助工具。
 * <p>
 * 保存了自动选择度的逻辑，使得每个演示版本都默认采用相同的推荐方案，而不依赖于套件演示的公开界面。
 *
 * @since 0.24.2
 */
public final class ElliottWaveDemoSupport {

    private static final Logger LOG = LogManager.getLogger(ElliottWaveDemoSupport.class);

    /** 自动选择失败时使用默认的艾略特波度。 */
    private static final ElliottDegree DEFAULT_DEGREE = ElliottDegree.PRIMARY;

    private ElliottWaveDemoSupport() {
    }

    /**
     * 自动从 K 线序列的持续时间和历史数据大小中选择一个艾略特度数。
     *
     * @param series 用于推荐的 K 线序列
     * @return 推荐的幅度，或当无法得出推荐值时为 {@link #DEFAULT_DEGREE}
     * @since 0.24.2
     */
    public static ElliottDegree autoSelectDegree(BarSeries series) {
        return selectRecommendedDegree(series);
    }

    private static ElliottDegree selectRecommendedDegree(BarSeries series) {
        if (series == null || series.isEmpty()) {
            LOG.warn("Series unavailable for degree selection, using default: {}", DEFAULT_DEGREE);
            return DEFAULT_DEGREE;
        }

        Duration barDuration = series.getFirstBar().getTimePeriod();
        if (barDuration == null || barDuration.isZero() || barDuration.isNegative()) {
            LOG.warn("Invalid bar duration '{}' for degree selection, using default: {}", barDuration, DEFAULT_DEGREE);
            return DEFAULT_DEGREE;
        }

        int barCount = series.getBarCount();
        try {
            List<ElliottDegree> recommendations = ElliottDegree.getRecommendedDegrees(barDuration, barCount);
            if (recommendations.isEmpty()) {
                LOG.warn("No recommended degrees for {} bars at {}, using default: {}", barCount, barDuration,
                        DEFAULT_DEGREE);
                return DEFAULT_DEGREE;
            }
            ElliottDegree selected = recommendations.get(0);
            String seriesName = series.getName() == null || series.getName().isBlank() ? "<unnamed-series>"
                    : series.getName();
            LOG.info("Auto-selected Elliott degree {} for {} {} bars at {}. Candidates: {}", selected, seriesName,
                    barCount, barDuration, recommendations);
            return selected;
        } catch (Exception ex) {
            LOG.warn("Failed to auto-select degree for {} bars at {}, using default: {}", barCount, barDuration,
                    DEFAULT_DEGREE, ex);
            return DEFAULT_DEGREE;
        }
    }
}
