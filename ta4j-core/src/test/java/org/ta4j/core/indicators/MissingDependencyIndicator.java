/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import org.ta4j.core.BarSeries;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;

/**
 * 一种指标测试夹具，其构造方法依赖关系可以通过加载器来隐藏。
 */
public class MissingDependencyIndicator extends ClosePriceIndicator {

    public MissingDependencyIndicator(BarSeries series, Dependency dependency) {
        super(series);
    }

    public static class Dependency {
    }
}
