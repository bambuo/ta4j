/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.ta4j.core.BarSeries;

/**
 * 默认情况下，使用锚定扩展训练窗口和滚动测试窗口进行分割。
 *
 * <p>
 * 每个周期将 {@code trainStart} 固定在第一个系列索引处，同时随着时间推移逐渐增加 {@code trainEnd}。测试窗口以
 * {@code stepBars} 为间隔推进，并且分割边界同时适用于清除和禁令的偏移。
 *
 * @since 0.22.4
 */
public final class AnchoredExpandingWalkForwardSplitter implements WalkForwardSplitter {

    @Override
    public List<WalkForwardSplit> split(BarSeries series, WalkForwardConfig config) {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(config, "config");
        if (series.isEmpty()) {
            return List.of();
        }

        int begin = series.getBeginIndex();
        int end = series.getEndIndex();
        int evaluationEnd = end - config.holdoutBars();
        if (evaluationEnd <= begin) {
            return List.of();
        }

        List<WalkForwardSplit> folds = new ArrayList<>();

        int testStart = begin + config.minTrainBars() + config.purgeBars() + config.embargoBars();
        int foldNumber = 1;

        while (testStart <= evaluationEnd) {
            int trainEnd = testStart - config.purgeBars() - config.embargoBars() - 1;
            if (trainEnd - begin + 1 < config.minTrainBars()) {
                break;
            }

            int testEnd = Math.min(testStart + config.testBars() - 1, evaluationEnd);
            folds.add(new WalkForwardSplit("fold-" + foldNumber, begin, trainEnd, testStart, testEnd,
                    config.purgeBars(), config.embargoBars(), false));

            foldNumber++;
            testStart += config.stepBars();
        }

        if (config.holdoutBars() > 0) {
            int holdoutStart = evaluationEnd + 1;
            int holdoutEnd = end;
            if (holdoutStart <= holdoutEnd) {
                int holdoutTrainEnd = holdoutStart - config.purgeBars() - config.embargoBars() - 1;
                if (holdoutTrainEnd - begin + 1 >= config.minTrainBars()) {
                    folds.add(new WalkForwardSplit("holdout", begin, holdoutTrainEnd, holdoutStart, holdoutEnd,
                            config.purgeBars(), config.embargoBars(), true));
                }
            }
        }

        return List.copyOf(folds);
    }
}
