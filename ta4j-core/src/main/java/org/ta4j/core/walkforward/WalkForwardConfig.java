/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.walkforward;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.ta4j.core.BarSeries;

/**
 * 不可变的配置，用于滚动前推和调优。
 *
 * <p>
 * 该配置定义了折几何形状、优化和报告范围、排名深度、持有行为以及确定性的种子值。
 *
 * <p>
 * 为了调整治理和公平的候选项比较，为特定的研究选择一个基准配置，并在所有候选者运行中保持不变。
 * 您仍然可以插入自定义配置，但是在不同运行之间更改折几何形状或地平线设置会破坏直接指标的可比性。
 *
 * @param minTrainBars       每个训练前缀中所需的 K 线最小数量。
 * @param testBars           每个测试折中的 K 线数量
 * @param stepBars           用于前进到下一个折的索引步骤
 * @param purgeBars          在每次测试之前排除 K 线
 * @param embargoBars        在训练集和测试集的边界之间排除 K 线
 * @param holdoutBars        预留用于持有者的最后几根 K 线数量
 * @param primaryHorizonBars 主要优化范围在 K 线中表示
 * @param reportingHorizons  额外的报告时域在 K 线中。
 * @param optimizationTopK   用于优化的排名深度
 * @param reportingTopKs     额外的排名深度用于报告。
 * @param seed               确定性的种子，用于候选排序和可重复性
 * @since 0.22.4
 */
public record WalkForwardConfig(int minTrainBars, int testBars, int stepBars, int purgeBars, int embargoBars,
        int holdoutBars, int primaryHorizonBars, List<Integer> reportingHorizons, int optimizationTopK,
        List<Integer> reportingTopKs, long seed) {

    private static final int DEFAULT_MIN_TRAIN_BARS = 120;
    private static final int DEFAULT_TEST_BARS = 40;
    private static final int DEFAULT_STEP_BARS = 20;
    private static final int DEFAULT_PURGE_BARS = 1;
    private static final int DEFAULT_EMBARGO_BARS = 1;
    private static final int DEFAULT_HOLDOUT_BARS = 40;
    private static final int DEFAULT_PRIMARY_HORIZON_BARS = 15;
    private static final List<Integer> DEFAULT_REPORTING_HORIZONS = List.of(7, 30);
    private static final int DEFAULT_OPTIMIZATION_TOP_K = 3;
    private static final List<Integer> DEFAULT_REPORTING_TOP_KS = List.of(1, 5);
    private static final long DEFAULT_SEED = 42L;

    /**
     * 创建一个经过验证的滚动前推配置。
     */
    public WalkForwardConfig {
        if (minTrainBars <= 0) {
            throw new IllegalArgumentException("minTrainBars must be > 0");
        }
        if (testBars <= 0) {
            throw new IllegalArgumentException("testBars must be > 0");
        }
        if (stepBars <= 0) {
            throw new IllegalArgumentException("stepBars must be > 0");
        }
        if (purgeBars < 0) {
            throw new IllegalArgumentException("purgeBars must be >= 0");
        }
        if (embargoBars < 0) {
            throw new IllegalArgumentException("embargoBars must be >= 0");
        }
        if (holdoutBars < 0) {
            throw new IllegalArgumentException("holdoutBars must be >= 0");
        }
        if (primaryHorizonBars <= 0) {
            throw new IllegalArgumentException("primaryHorizonBars must be > 0");
        }
        if (optimizationTopK <= 0) {
            throw new IllegalArgumentException("optimizationTopK must be > 0");
        }

        reportingHorizons = normalizePositiveIntegers(reportingHorizons, "reportingHorizons");
        reportingTopKs = normalizePositiveIntegers(reportingTopKs, "reportingTopKs");
    }

    public List<Integer> reportingHorizons() {
        return List.copyOf(reportingHorizons);
    }

    public List<Integer> reportingTopKs() {
        return List.copyOf(reportingTopKs);
    }

    /**
     * 创建一个从所提供的系列中自动派生的滚动前推配置。
     *
     * <p>
     * 该构造方法适用于用于通用滚动前推研究的系列尺寸启发式方法。生成的几何形状在给定系列长度时是确定性的。
     *
     * @param series 用于推导几何形状和时区的输入序列
     * @since 0.22.4
     */
    public WalkForwardConfig(BarSeries series) {
        this(deriveForSeries(series));
    }

    /**
     * 创建默认的全局滚动前推配置。
     *
     * <p>
     * 这些默认设置是出于通用目的而设定的，并不与任何特定资产的相关调整配置文件相关联。
     *
     * @return 默认配置
     * @since 0.22.4
     */
    public static WalkForwardConfig defaultConfig() {
        return new WalkForwardConfig(DEFAULT_MIN_TRAIN_BARS, DEFAULT_TEST_BARS, DEFAULT_STEP_BARS, DEFAULT_PURGE_BARS,
                DEFAULT_EMBARGO_BARS, DEFAULT_HOLDOUT_BARS, DEFAULT_PRIMARY_HORIZON_BARS, DEFAULT_REPORTING_HORIZONS,
                DEFAULT_OPTIMIZATION_TOP_K, DEFAULT_REPORTING_TOP_KS, DEFAULT_SEED);
    }

    /**
     * 创建一个具有系列意识的默认滚动前推配置。
     *
     * <p>
     * 生成的值源自 K 线计数启发式方法：大约 60%为训练用 K 线，15%为测试用 K 线，10%为保留用 K 线，而水平线深度则根据测试用 K 线来设定。
     *
     * <p>
     * 将生成的配置视为锁定状态，用于比较周期。如果重新运行候选研究，请避免对同一数据集的生成的数值进行重复赋值。
     *
     * @param series 用于推导几何形状和时区的输入序列
     * @return 衍生配置
     * @since 0.22.4
     */
    public static WalkForwardConfig defaultConfig(BarSeries series) {
        return new WalkForwardConfig(deriveForSeries(series));
    }

    /**
     * @return 所有时间范围（先列出主要的时间范围，然后列出其他独特的报告时间范围）
     * @since 0.22.4
     */
    public List<Integer> allHorizons() {
        Set<Integer> ordered = new LinkedHashSet<>();
        ordered.add(primaryHorizonBars);
        ordered.addAll(reportingHorizons);
        return List.copyOf(ordered);
    }

    /**
     * @return 所有用于优化和报告的排名深度（{@code k}）
     * @since 0.22.4
     */
    public List<Integer> allTopKs() {
        Set<Integer> ordered = new LinkedHashSet<>();
        ordered.add(optimizationTopK);
        ordered.addAll(reportingTopKs);
        return List.copyOf(ordered);
    }

    /**
     * 创建一个具有确定性的、可避免冲突的配置文件哈希值，该哈希值适用于清单文件。
     *
     * <p>
     * 哈希值是对规范配置序列化结果进行 SHA-256 散列后得到的十六进制小写编码（共 64
     * 个字符）。因此，语义上相同的配置会产生相同的哈希值，而不同的配置则几乎不会发生冲突。 以前，这种方法返回的是 32 位的
     * {@link String#hashCode()} 值，该值会被截断为 8 个十六进制字符；那些继续使用旧格式的应用程序必须重新生成其存储的身份密钥。
     *
     * @return 此配置的稳定哈希字符串
     * @since 0.22.4
     */
    public String configHash() {
        String canonical = minTrainBars + "|" + testBars + "|" + stepBars + "|" + purgeBars + "|" + embargoBars + "|"
                + holdoutBars + "|" + primaryHorizonBars + "|" + reportingHorizons + "|" + optimizationTopK + "|"
                + reportingTopKs + "|" + seed;
        return HexFormat.of().formatHex(digest(canonical));
    }

    private static byte[] digest(String canonical) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 digest unavailable", e);
        }
    }

    private WalkForwardConfig(AutoDerivedConfig derived) {
        this(derived.minTrainBars(), derived.testBars(), derived.stepBars(), derived.purgeBars(), derived.embargoBars(),
                derived.holdoutBars(), derived.primaryHorizonBars(), derived.reportingHorizons(),
                derived.optimizationTopK(), derived.reportingTopKs(), derived.seed());
    }

    private static AutoDerivedConfig deriveForSeries(BarSeries series) {
        Objects.requireNonNull(series, "series");
        int totalBars = series.getBarCount();
        if (totalBars <= 0) {
            throw new IllegalArgumentException("series must contain at least one bar");
        }

        int holdoutBars = clamp(totalBars / 10, 0, Math.max(0, totalBars / 4));
        int purgeBars = totalBars >= 200 ? 2 : totalBars >= 80 ? 1 : 0;
        int embargoBars = purgeBars;

        int evaluationBars = Math.max(1, totalBars - holdoutBars);
        int maxTrainBars = Math.max(1, evaluationBars - purgeBars - embargoBars - 1);
        int minTrainBars = clamp((evaluationBars * 3) / 5, 20, maxTrainBars);

        int maxTestBars = Math.max(1, evaluationBars - minTrainBars - purgeBars - embargoBars);
        int testBars = clamp(evaluationBars / 6, 10, maxTestBars);
        int stepBars = Math.max(1, testBars / 2);

        int primaryHorizonBars = clamp(testBars / 3, 5, testBars);
        int shortHorizon = Math.max(1, primaryHorizonBars / 2);
        int longHorizon = Math.min(testBars, Math.max(1, primaryHorizonBars * 2));
        List<Integer> reportingHorizons = normalizePositiveIntegers(List.of(shortHorizon, longHorizon),
                "reportingHorizons").stream().filter(value -> value != primaryHorizonBars).toList();

        return new AutoDerivedConfig(minTrainBars, testBars, stepBars, purgeBars, embargoBars, holdoutBars,
                primaryHorizonBars, reportingHorizons, DEFAULT_OPTIMIZATION_TOP_K, DEFAULT_REPORTING_TOP_KS,
                DEFAULT_SEED);
    }

    private static int clamp(int value, int min, int max) {
        return Math.min(Math.max(value, min), max);
    }

    private record AutoDerivedConfig(int minTrainBars, int testBars, int stepBars, int purgeBars, int embargoBars,
            int holdoutBars, int primaryHorizonBars, List<Integer> reportingHorizons, int optimizationTopK,
            List<Integer> reportingTopKs, long seed) {
    }

    private static List<Integer> normalizePositiveIntegers(List<Integer> values, String fieldName) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<Integer> normalized = new ArrayList<>();
        for (Integer value : values) {
            Objects.requireNonNull(value, fieldName + " must not contain null values");
            if (value <= 0) {
                throw new IllegalArgumentException(fieldName + " values must be > 0");
            }
            normalized.add(value);
        }
        return List.copyOf(new LinkedHashSet<>(normalized));
    }
}
