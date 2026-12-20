/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import java.util.Objects;
import org.ta4j.core.analysis.EquityCurveMode;
import org.ta4j.core.analysis.OpenPositionHandling;

/**
 * 需要 {@link EquityCurveMode} 和 {@link OpenPositionHandling} 配置的分析指标的共享基础。
 *
 * <p>
 * 请注意，{@link EquityCurveMode#REALIZED} 会忽略未平仓头寸，无论是否要求实现
 * {@link OpenPositionHandling}。当您希望 {@link OpenPositionHandling#MARK_TO_MARKET}
 * 能够反映未平仓头寸时，请使用 {@link EquityCurveMode#MARK_TO_MARKET}。
 *
 * @since 0.22.2
 */
public abstract class AbstractEquityCurveSettingsCriterion extends AbstractAnalysisCriterion {

    protected final EquityCurveMode equityCurveMode;
    protected final OpenPositionHandling openPositionHandling;

    protected AbstractEquityCurveSettingsCriterion() {
        this(EquityCurveMode.MARK_TO_MARKET, OpenPositionHandling.MARK_TO_MARKET);
    }

    protected AbstractEquityCurveSettingsCriterion(EquityCurveMode equityCurveMode) {
        this(equityCurveMode, OpenPositionHandling.MARK_TO_MARKET);
    }

    protected AbstractEquityCurveSettingsCriterion(OpenPositionHandling openPositionHandling) {
        this(EquityCurveMode.MARK_TO_MARKET, openPositionHandling);
    }

    protected AbstractEquityCurveSettingsCriterion(EquityCurveMode equityCurveMode,
            OpenPositionHandling openPositionHandling) {
        this.equityCurveMode = Objects.requireNonNull(equityCurveMode);
        this.openPositionHandling = Objects.requireNonNull(openPositionHandling);
    }
}
