/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.portfolio;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

import org.ta4j.core.Bar;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBar;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * 由多个按时间对齐且各有名称的 {@link BarSeries} 组成的不可变集合，用作投资组合回测的输入。
 * <p>
 * 对齐时取各源序列 K 线结束时间的交集。若某个时刻有任一序列缺少 K 线，就排除该时刻，不用前值填充。 如需按交易所日历合并数据或用前值补齐 K
 * 线，请在构造序列前处理。所有价格都必须以同一货币报价，并按研究需要处理拆股和分红。
 * </p>
 * <p>
 * 构造时一次性为每根源 K 线创建独立副本。之后修改源序列或其中的 K 线（例如调用
 * {@link BarSeries#addPrice(Num)}）不会影响投资组合。 {@link #getBar(String, int)} 和
 * {@link #getBarSeries(String)} 返回的 K 线也是新副本，调用方可以自由修改。因此同一实例可用于重复回测。
 * </p>
 * <p>
 * 单个序列也可构成投资组合（例如 60% 股票、40% 现金的基准组合）。简化构造方法以各序列的 {@link BarSeries#getName()}
 * 作为资产名称， 也可通过 {@link #PortfolioSeries(Map)} 指定别名。投资组合层面的核算使用第一个序列的
 * {@link NumFactory}。
 * </p>
 *
 * @since 0.25.1
 */
public final class PortfolioSeries {

    private final List<String> assets;
    private final Map<String, Integer> assetPositions;
    private final BarSeries[] ownedSeries;
    private final List<Instant> endTimes;
    private final int[][] sourceIndexes;
    private final Num[][] closePrices;
    private final NumFactory numFactory;

    /**
     * 从 K 线序列中创建投资组合，每个序列的名称作为资产名称。
     *
     * @param series 投资组合顺序中的非空源 K 线序列
     * @since 0.25.1
     */
    public PortfolioSeries(BarSeries... series) {
        this(Arrays.asList(Objects.requireNonNull(series, "series")));
    }

    /**
     * 从 K 线序列中创建投资组合，每个序列的名称作为资产名称。
     *
     * @param series 投资组合顺序中的非空源 K 线序列
     * @since 0.25.1
     */
    public PortfolioSeries(List<BarSeries> series) {
        this(seriesByName(series));
    }

    /**
     * 根据明确的资产名称与 K 线序列的关联来创建投资组合。
     *
     * <p>
     * 在快照、权重和常规迭代中，会保留 Encounter 订单，因此建议使用有序映射，例如 {@link LinkedHashMap}。
     * </p>
     *
     * @param seriesByAsset 以非空白资产名称为键的非空源系列
     * @since 0.25.1
     */
    public PortfolioSeries(Map<String, BarSeries> seriesByAsset) {
        Objects.requireNonNull(seriesByAsset, "seriesByAsset");
        if (seriesByAsset.isEmpty()) {
            throw new IllegalArgumentException("portfolio series must contain at least one asset");
        }

        List<String> assetNames = new ArrayList<>(seriesByAsset.size());
        Map<String, Integer> positions = new HashMap<>();
        BarSeries[] owned = new BarSeries[seriesByAsset.size()];
        for (Map.Entry<String, BarSeries> entry : seriesByAsset.entrySet()) {
            String asset = requireAssetName(entry.getKey());
            BarSeries source = Objects.requireNonNull(entry.getValue(), "series must not be null for asset " + asset);
            if (source.isEmpty()) {
                throw new IllegalArgumentException("series must not be empty for asset " + asset);
            }
            if (positions.putIfAbsent(asset, assetNames.size()) != null) {
                throw new IllegalArgumentException("duplicate portfolio asset: " + asset);
            }
            owned[assetNames.size()] = detachedCopy(source);
            assetNames.add(asset);
        }

        this.assets = List.copyOf(assetNames);
        this.assetPositions = Map.copyOf(positions);
        this.ownedSeries = owned;
        this.numFactory = owned[0].numFactory();

        List<Map<Instant, Integer>> indexesByEndTime = new ArrayList<>(owned.length);
        for (int position = 0; position < owned.length; position++) {
            indexesByEndTime.add(indexesByEndTime(assets.get(position), owned[position]));
        }
        TreeSet<Instant> commonEndTimes = new TreeSet<>(indexesByEndTime.getFirst().keySet());
        for (Map<Instant, Integer> currentIndexes : indexesByEndTime) {
            commonEndTimes.retainAll(currentIndexes.keySet());
        }
        if (commonEndTimes.isEmpty()) {
            throw new IllegalArgumentException("portfolio series do not share any common bar end times");
        }

        this.endTimes = List.copyOf(commonEndTimes);
        this.sourceIndexes = new int[owned.length][endTimes.size()];
        this.closePrices = new Num[owned.length][endTimes.size()];
        for (int position = 0; position < owned.length; position++) {
            Map<Instant, Integer> currentIndexes = indexesByEndTime.get(position);
            for (int index = 0; index < endTimes.size(); index++) {
                int sourceIndex = currentIndexes.get(endTimes.get(index));
                sourceIndexes[position][index] = sourceIndex;
                closePrices[position][index] = toPortfolioNum(owned[position].getBar(sourceIndex).getClosePrice());
            }
        }
    }

    /**
     * @return 投资组合中的资产名称
     * @since 0.25.1
     */
    public List<String> getAssets() {
        return assets;
    }

    /**
     * @return 用于投资组合级会计的量化工厂
     * @since 0.25.1
     */
    public NumFactory numFactory() {
        return numFactory;
    }

    /**
     * @return 第一个对齐的投资组合索引（始终为 {@code 0}）
     * @since 0.25.1
     */
    public int getBeginIndex() {
        return 0;
    }

    /**
     * @return 最近一次调整后的投资组合指数
     * @since 0.25.1
     */
    public int getEndIndex() {
        return endTimes.size() - 1;
    }

    /**
     * @return 在严格结束时间交叉后，对 K 线的计数进行对齐
     * @since 0.25.1
     */
    public int getBarCount() {
        return endTimes.size();
    }

    /**
     * @return 按时间顺序对齐的 K 线。
     * @since 0.25.1
     */
    public List<Instant> getEndTimes() {
        return endTimes;
    }

    /**
     * 返回资产完整保留的源历史数据的全新、独立副本，包括不属于对齐时间线中的 K 线。源索引被保留下来，因此
     * {@link #getSourceIndex(String, int)} 会创建这个副本，并且该副本与调用者原始的系列数据保持一致。
     *
     * @param asset 资产名称
     * @return 分离的源系列副本
     * @since 0.25.1
     */
    public BarSeries getBarSeries(String asset) {
        return detachedCopy(ownedSeries[position(asset)]);
    }

    /**
     * 返回对齐后的投资组合 K 线的源系列索引。用于查找在原始每资产系列上计算出的指标。
     *
     * @param asset 资产名称
     * @param index 投资组合序列对齐后的索引
     * @return 源系列索引
     * @since 0.25.1
     */
    public int getSourceIndex(String asset, int index) {
        int position = position(asset);
        requireIndex(index);
        return sourceIndexes[position][index];
    }

    /**
     * 返回资产在对齐索引处的 K 线的最新、独立副本。
     *
     * @param asset 资产名称
     * @param index 投资组合序列对齐后的索引
     * @return 与源数据相互独立的 K 线副本
     * @since 0.25.1
     */
    public Bar getBar(String asset, int index) {
        int position = position(asset);
        requireIndex(index);
        return detachedCopy(ownedSeries[position].getBar(sourceIndexes[position][index]));
    }

    /**
     * 返回资产在指定索引日的收盘价，转换为 {@link #numFactory()} 格式。
     *
     * @param asset 资产名称
     * @param index 投资组合序列对齐后的索引
     * @return 收盘价
     * @since 0.25.1
     */
    public Num getClosePrice(String asset, int index) {
        int position = position(asset);
        requireIndex(index);
        return closePrices[position][index];
    }

    /**
     * @return 资产相关的简略描述、对齐的 K 线计数以及日期范围
     */
    @Override
    public String toString() {
        return "PortfolioSeries{assets=" + assets + ", bars=" + endTimes.size() + ", from=" + endTimes.getFirst()
                + ", to=" + endTimes.getLast() + '}';
    }

    Num closePrice(int assetPosition, int index) {
        return closePrices[assetPosition][index];
    }

    Duration timePeriod(int index) {
        return ownedSeries[0].getBar(sourceIndexes[0][index]).getTimePeriod();
    }

    Num toPortfolioNum(Num value) {
        Objects.requireNonNull(value, "value");
        if (!Num.isFinite(value)) {
            return NaN.NaN;
        }
        return numFactory.numOf(value.bigDecimalValue());
    }

    private int position(String asset) {
        Objects.requireNonNull(asset, "asset");
        Integer position = assetPositions.get(asset);
        if (position == null) {
            throw new IllegalArgumentException("asset is not in this portfolio series: " + asset);
        }
        return position;
    }

    private void requireIndex(int index) {
        if (index < 0 || index >= endTimes.size()) {
            throw new IndexOutOfBoundsException("index must be between 0 and " + getEndIndex() + " but was " + index);
        }
    }

    private static Map<String, BarSeries> seriesByName(List<BarSeries> series) {
        Objects.requireNonNull(series, "series");
        Map<String, BarSeries> seriesByAsset = new LinkedHashMap<>();
        for (BarSeries barSeries : series) {
            BarSeries source = Objects.requireNonNull(barSeries, "series must not contain null entries");
            String asset = requireAssetName(source.getName());
            if (seriesByAsset.putIfAbsent(asset, source) != null) {
                throw new IllegalArgumentException("duplicate portfolio asset: " + asset);
            }
        }
        return seriesByAsset;
    }

    private static String requireAssetName(String asset) {
        Objects.requireNonNull(asset, "asset");
        if (asset.isBlank()) {
            throw new IllegalArgumentException("asset must not be blank");
        }
        return asset;
    }

    private static Map<Instant, Integer> indexesByEndTime(String asset, BarSeries source) {
        List<Bar> bars = source.getBarData();
        int beginIndex = source.getBeginIndex();
        Map<Instant, Integer> indexesByEndTime = new HashMap<>();
        // 当保留的结束索引为整数 MAX_VALUE 时，偏移迭代仍然保持溢出安全。
        for (int offset = 0; offset < bars.size(); offset++) {
            Instant endTime = bars.get(offset).getEndTime();
            if (indexesByEndTime.putIfAbsent(endTime, beginIndex + offset) != null) {
                throw new IllegalArgumentException("duplicate bar end time for asset " + asset + ": " + endTime);
            }
        }
        return indexesByEndTime;
    }

    private static BarSeries detachedCopy(BarSeries source) {
        List<Bar> sourceBars = source.getBarData();
        List<Bar> bars = new ArrayList<>(sourceBars.size());
        for (Bar bar : sourceBars) {
            bars.add(detachedCopy(bar));
        }
        return new BaseBarSeriesBuilder().withName(source.getName())
                .withNumFactory(source.numFactory())
                .withBeginIndex(source.getBeginIndex())
                .withBars(bars)
                .withMaxBarCount(source.getMaximumBarCount())
                .build();
    }

    private static Bar detachedCopy(Bar bar) {
        return new BaseBar(bar.getTimePeriod(), bar.getBeginTime(), bar.getEndTime(), bar.getOpenPrice(),
                bar.getHighPrice(), bar.getLowPrice(), bar.getClosePrice(), bar.getVolume(), bar.getAmount(),
                bar.getTrades());
    }
}
