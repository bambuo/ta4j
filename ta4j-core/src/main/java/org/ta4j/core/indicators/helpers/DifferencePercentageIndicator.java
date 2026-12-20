/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.helpers;

import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.CachedIndicator;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;

/**
 * 差异百分比指标
 *
 * <p>
 * 返回自上次达到 {@link #percentageThreshold threshold}以来的百分比差异。如果阈值等于 {@code 0}
 * 或未指定，则仅返回与之前数值的百分比差异。
 *
 * @deprecated 请使用 {@link PercentageChangeIndicator} 代替。这个类已合并到
 *             {@code PercentageChangeIndicator} 中，它提供了相同的功能，并且还增加了一些特性。
 *             <p>
 *             迁移示例：
 *             <ul>
 *             <li>{@code new DifferencePercentageIndicator(indicator)} →
 *             {@code new PercentageChangeIndicator(indicator)}</li>
 *             <li>{@code new DifferencePercentageIndicator(indicator, threshold)}
 *             →
 *             {@code new PercentageChangeIndicator(indicator, null, threshold)}</li>
 *             <li>{@code new DifferencePercentageIndicator(indicator, previousIndicator)}
 *             →
 *             {@code new PercentageChangeIndicator(indicator, previousIndicator)}</li>
 *             <li>{@code new DifferencePercentageIndicator(indicator, previousIndicator, threshold)}
 *             →
 *             {@code new PercentageChangeIndicator(indicator, previousIndicator, threshold)}</li>
 *             </ul>
 *
 * @since 0.18
 */
@Deprecated
public class DifferencePercentageIndicator extends CachedIndicator<Num> {

    private final Indicator<Num> indicator;
    private final Num percentageThreshold;
    private static final int MAX_REPLAY_ATTEMPTS = 3;

    private final transient Object notificationLock = new Object();
    private Num lastNotification;
    private transient long notificationVersion;

    private final transient NotificationReplay replay;

    /**
     * 构造方法用于获取与前一个值之间的百分比差异。
     *
     * @param indicator 输入指标 {@link Indicator}
     */
    @Deprecated
    public DifferencePercentageIndicator(Indicator<Num> indicator) {
        this(indicator, indicator.getBarSeries().numFactory().zero());
    }

    /**
     * 构造方法。
     *
     * @param indicator           输入指标 {@link Indicator}
     * @param percentageThreshold 阈值百分比
     */
    @Deprecated
    public DifferencePercentageIndicator(Indicator<Num> indicator, Number percentageThreshold) {
        this(indicator, indicator.getBarSeries().numFactory().numOf(percentageThreshold));
    }

    /**
     * 构造方法。
     *
     * @param indicator           输入指标 {@link Indicator}
     * @param percentageThreshold 阈值百分比
     */
    @Deprecated
    public DifferencePercentageIndicator(Indicator<Num> indicator, Num percentageThreshold) {
        super(indicator);
        this.indicator = indicator;
        this.replay = new NotificationReplay(indicator);
        this.percentageThreshold = percentageThreshold;
    }

    @Override
    protected int minimumCacheableIndexAfterHeadAdvance(int firstRetainedIndex) {
        synchronized (notificationLock) {
            lastNotification = null;
            notificationVersion++;
        }
        replay.reset();
        return super.minimumCacheableIndexAfterHeadAdvance(firstRetainedIndex);
    }

    @Override
    protected Num calculate(int index) {
        int beginIndex = getBarSeries().getBeginIndex();
        if (beginIndex > index) {
            return NaN.NaN;
        }

        Num value = indicator.getValue(index);
        if (value.isNaN() || value.isZero()) {
            return NaN.NaN;
        }

        for (int attempt = 0; attempt < MAX_REPLAY_ATTEMPTS; attempt++) {
            Num notification;
            long version;
            synchronized (notificationLock) {
                notification = lastNotification;
                version = notificationVersion;
            }
            try {
                notification = replay.replay(notification, beginIndex, index, this::nextNotification);
            } catch (TransientValueException transientRead) {
                markResultTransient();
                return NaN.NaN;
            }
            if (publishNotification(notification, version)) {
                return notification == null ? NaN.NaN : fractionToPercentage(value.dividedBy(notification));
            }
        }
        // 每次重放操作都会因并发更新而丢失；不应缓存过期的结果。
        markResultTransient();
        return NaN.NaN;
    }

    public void setLastNotification(int index) {
        while (true) {
            Num notification;
            long version;
            synchronized (notificationLock) {
                notification = lastNotification;
                version = notificationVersion;
            }
            try {
                notification = nextNotification(notification, index);
            } catch (TransientValueException transientRead) {
                return;
            }
            if (publishNotification(notification, version)) {
                return;
            }
        }
    }

    // 重放阶段会在本地进行状态处理，并且只有在自快照以来没有其他更新被推送时才会发布结果，因此无论是失败的还是过期的重放都不会删除该状态。
    private boolean publishNotification(Num notification, long version) {
        synchronized (notificationLock) {
            if (notificationVersion != version) {
                return false;
            }
            lastNotification = notification;
            notificationVersion++;
            return true;
        }
    }

    private Num nextNotification(Num notification, int index) {
        Num value = readNonTransient(indicator::getValue, index);
        if (value.isNaN() || value.isZero()) {
            return notification;
        }
        if (notification == null) {
            notification = value;
        }

        Num changeFraction = value.dividedBy(notification);
        Num changePercentage = fractionToPercentage(changeFraction);

        return changePercentage.abs().isGreaterThanOrEqual(percentageThreshold) ? value : notification;
    }

    @Override
    @Deprecated
    public int getCountOfUnstableBars() {
        return indicator.getCountOfUnstableBars() + 1;
    }

    private Num fractionToPercentage(Num changeFraction) {
        final Num hundred = getBarSeries().numFactory().hundred();
        return changeFraction.multipliedBy(hundred).minus(hundred);
    }
}
