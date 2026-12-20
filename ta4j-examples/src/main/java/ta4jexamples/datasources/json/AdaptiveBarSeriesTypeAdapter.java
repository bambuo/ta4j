/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.datasources.json;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A TypeAdapter 实现用于将 JSON 数据反序列化为 BarSeries 对象。该适配器通过检测输入数据的结构来支持多种 JSON
 * 格式。目前它支持两种格式：
 * <ul>
 * <li><strong>Coinbase 格式：</strong>由“K 线图”数组标识。其中，“开始”字段表示 K
 * 线图时期的起始时间，结束时间则计算为起始时间加上持续时间。此适配器可用于 Coinbase API 的响应（其中时间间隔是已知的），也可用于
 * Coinbase JSON 文件（其中时间间隔可以从数据中推断出来）。</li>
 * <li><strong>币安格式：</strong> 通过包含 "ohlc" 数组进行识别</li>
 * </ul>
 * <p>
 * 该适配器解析 JSON 输入，并将其转换为一个 BaseBarSeries 实例，该实例包含相应的 K 线数据。K 线数据按照时间戳进行排序，以便符合
 * Coinbase 的格式要求，从而确保时间顺序的合理性。
 * <p>
 * 对于 Coinbase 格式，适配器提供了一个静态辅助方法
 * {@link #parseCoinbaseFormat(JsonObject, String, Duration)}，在解析 Coinbase
 * 数据时可以直接使用该方法，允许您指定一个已知的间隔（用于 API 响应）或让系统自动推断（用于 JSON 文件）。
 * <p>
 * 此适配器不支持写入操作，将会抛出异常。
 * <p>
 * 该适配器使用内部轻量级数据类来临时存储解析后的 JSON 数据，然后再将其转换为最终的 BarSeries 格式。
 * <p>
 * 实现了日志记录功能，以跟踪在反序列化过程中正在解析的格式。
 *
 * @since 0.19
 */
public class AdaptiveBarSeriesTypeAdapter extends TypeAdapter<BarSeries> {

    private static final Logger LOG = LogManager.getLogger(AdaptiveBarSeriesTypeAdapter.class);

    @Override
    public void write(JsonWriter out, BarSeries value) throws IOException {
        // 对于此用例，该功能尚未实现。
        throw new UnsupportedOperationException("Write operation not supported");
    }

    /**
     * 通过检测提供的 JsonReader 中的 BarSeries 格式来读取它。该方法解析 JSON
     * 输入，并根据根对象包含“candles”或“ohlc”字段，将任务委托给相应的解析方法。
     *
     * @param in 读取 JSON 数据的范围从 JsonReader 开始
     * @return 解析后的 BarSeries 对象
     * @throws JsonParseException 如果 JSON 格式未知，或者没有发现“candles”或“ohlc”字段
     * @since 0.19
     */
    @Override
    public BarSeries read(JsonReader in) {
        JsonElement json = JsonParser.parseReader(in);
        JsonObject root = json.getAsJsonObject();

        // 根据可用字段检测格式
        if (root.has("candles")) {
            return parseCoinbaseFormat(root);
        } else if (root.has("ohlc")) {
            return parseBinanceFormat(root);
        } else {
            throw new JsonParseException("Unknown format - neither 'candles' nor 'ohlc' found");
        }
    }

    /**
     * 将 Coinbase 格式中的 JSON 对象解析为 BarSeries 格式。输入的 JSON 应包含“candles”数组，其中每个元素代表一根 K
     * 线，包含开始时间、开盘价、最高价、最低价、收盘价和成交量值。
     * <p>
     * 注意：Coinbase API 的“start”字段表示 K
     * 线图的时间间隔的起始时间。结束时间则通过起始时间加上持续时间来计算。此方法根据数据推断出持续时间。如果已知时间间隔，请使用
     * {@link #parseCoinbaseFormat(JsonObject, String, Duration)}。
     *
     * @param root JsonObject 代表 Coinbase 格式中 JSON 数据的根节点
     * @return a BarSeries 包含从 Coinbase 格式 JSON 中解析出的数据
     */
    private BarSeries parseCoinbaseFormat(JsonObject root) {
        return parseCoinbaseFormat(root, "CoinbaseData", null);
    }

    /**
     * 将 Coinbase 格式的 JSON 对象解析为 BarSeries 格式，并指定已知的间隔和序列名称。输入的 JSON
     * 应包含“candles”数组，其中每个元素代表一根 K 线，包含开始时间、开盘价、最高价、最低价、收盘价和成交量值。
     * <p>
     * 注意：Coinbase API 的“start”字段表示 K
     * 线图的时间间隔的起始时间。结束时间则通过起始时间加上持续时间来计算。此方法直接使用提供的间隔，而不是从数据中推断出来。
     * <p>
     * 这种方法可以用于 API 响应（其中间隔是已知的）和 JSON 文件（其中间隔可以推断或提供）。
     *
     * @param root          JsonObject 代表 Coinbase 格式中 JSON 数据的根节点
     * @param seriesName    BarSeries 使用的名称
     * @param knownInterval 已知的 K 线间隔（如果为空，则通过计算连续开始时间之间的差值来从数据中推断出来）
     * @return a BarSeries 包含从 Coinbase 格式 JSON 中解析出的数据
     */
    public static BarSeries parseCoinbaseFormat(JsonObject root, String seriesName, Duration knownInterval) {
        LOG.trace("Parsing Coinbase format");

        JsonArray candles = root.getAsJsonArray("candles");
        if (candles == null || candles.isEmpty()) {
            return new BaseBarSeriesBuilder().withName(seriesName).build();
        }

        List<CoinbaseBar> barList = new ArrayList<>();

        for (JsonElement candle : candles) {
            JsonObject candleObj = candle.getAsJsonObject();

            // 跳过具有空或缺失必要字段的 K 线图
            if (candleObj.get("start") == null || candleObj.get("start").isJsonNull() || candleObj.get("open") == null
                    || candleObj.get("open").isJsonNull() || candleObj.get("high") == null
                    || candleObj.get("high").isJsonNull() || candleObj.get("low") == null
                    || candleObj.get("low").isJsonNull() || candleObj.get("close") == null
                    || candleObj.get("close").isJsonNull()) {
                continue;
            }

            // 默认情况下将成交量设置为“0”，以处理零成交量情况
            String volume = "0";
            if (candleObj.get("volume") != null && !candleObj.get("volume").isJsonNull()) {
                volume = candleObj.get("volume").getAsString();
            }

            // 在创建 CoinbaseBar 之前验证时间戳格式
            String startStr = candleObj.get("start").getAsString();
            try {
                Long.parseLong(startStr);
            } catch (NumberFormatException nfe) {
                LOG.warn("Invalid timestamp format in Coinbase data, skipping candle: {}", startStr, nfe);
                continue;
            }

            barList.add(
                    new CoinbaseBar(startStr, candleObj.get("open").getAsString(), candleObj.get("high").getAsString(),
                            candleObj.get("low").getAsString(), candleObj.get("close").getAsString(), volume));
        }

        // 按时间戳排序（升序）
        barList.sort(Comparator.comparingLong(CoinbaseBar::getStartTime));

        // 构建系列
        BaseBarSeries series = new BaseBarSeriesBuilder().withName(seriesName).build();
        Duration lastDuration = knownInterval;
        for (int i = 0; i < barList.size(); i++) {
            CoinbaseBar bar = barList.get(i);
            // Coinbase 的“开始”字段表示 K 线图的起始时间
            Instant startTime = bar.getStartInstant();
            Duration duration;
            if (knownInterval != null) {
                duration = knownInterval;
            } else {
                // 通过计算连续开始时间之间的差值来推断持续时间
                Instant previousStart = i > 0 ? barList.get(i - 1).getStartInstant() : null;
                Instant currentStart = bar.getStartInstant();
                Instant nextStart = i + 1 < barList.size() ? barList.get(i + 1).getStartInstant() : null;
                duration = inferDuration(previousStart, currentStart, nextStart, lastDuration);
                lastDuration = duration;
            }
            // 结束时间等于开始时间加上持续时间。
            Instant endTime = startTime.plus(duration);
            bar.addToSeries(series, endTime, duration);
        }

        return series;
    }

    /**
     * 将 Binance 格式的 JSON 对象解析为 BarSeries 格式。输入的 JSON 应包含“ohlc”数组，其中每个元素代表一根 K
     * 线，包含结束时间、开盘价、最高价、最低价、收盘价、成交量以及数量值。
     *
     * @param root JsonObject 代表 Binance 格式 JSON 数据的根节点
     * @return a BarSeries 包含从 Binance 格式 JSON 中解析出的数据
     */
    private BarSeries parseBinanceFormat(JsonObject root) {
        LOG.trace("Parsing Binance format");

        JsonArray ohlc = root.getAsJsonArray("ohlc");
        String seriesName = root.has("name") ? root.get("name").getAsString() : "BinanceData";

        BaseBarSeries series = new BaseBarSeriesBuilder().withName(seriesName).build();

        List<BinanceBar> bars = new ArrayList<>();
        for (JsonElement barElement : ohlc) {
            JsonObject barObj = barElement.getAsJsonObject();
            BinanceBar bar = new BinanceBar(barObj.get("endTime").getAsLong(), barObj.get("openPrice").getAsNumber(),
                    barObj.get("highPrice").getAsNumber(), barObj.get("lowPrice").getAsNumber(),
                    barObj.get("closePrice").getAsNumber(), barObj.get("volume").getAsNumber(),
                    barObj.get("amount").getAsNumber());
            bars.add(bar);
        }

        bars.sort(Comparator.comparingLong(BinanceBar::endTime));

        Duration lastDuration = null;
        for (int i = 0; i < bars.size(); i++) {
            BinanceBar bar = bars.get(i);
            Instant previousEnd = i > 0 ? bars.get(i - 1).getEndInstant() : null;
            Instant currentEnd = bar.getEndInstant();
            Instant nextEnd = i + 1 < bars.size() ? bars.get(i + 1).getEndInstant() : null;
            Duration duration = inferDuration(previousEnd, currentEnd, nextEnd, lastDuration);
            lastDuration = duration;
            bar.addToSeries(series, currentEnd, duration);
        }

        return series;
    }

    private static Duration inferDuration(Instant previous, Instant current, Instant next, Duration fallback) {
        Duration candidate = null;
        if (next != null) {
            candidate = Duration.between(current, next);
        } else if (previous != null) {
            candidate = Duration.between(previous, current);
        }

        if (candidate != null) {
            if (candidate.isNegative()) {
                candidate = candidate.negated();
            }
            if (!candidate.isZero()) {
                return candidate;
            }
        }

        if (fallback != null && !fallback.isZero() && !fallback.isNegative()) {
            return fallback;
        }

        return Duration.ofSeconds(1);
    }

    // 仅用于内部使用的轻量级数据类别
    private record CoinbaseBar(String start, String open, String high, String low, String close, String volume) {

        public long getStartTime() {
            return Long.parseLong(start);
        }

        public Instant getStartInstant() {
            return Instant.ofEpochSecond(getStartTime());
        }

        public void addToSeries(BaseBarSeries series, Instant endTime, Duration timePeriod) {
            series.barBuilder()
                    .timePeriod(timePeriod)
                    .endTime(endTime)
                    .openPrice(open)
                    .highPrice(high)
                    .lowPrice(low)
                    .closePrice(close)
                    .volume(volume)
                    .add();
        }
    }

    private record BinanceBar(long endTime, Number openPrice, Number highPrice, Number lowPrice, Number closePrice,
            Number volume, Number amount) {

        public Instant getEndInstant() {
            return Instant.ofEpochMilli(endTime);
        }

        public void addToSeries(BaseBarSeries series, Instant endTimeInstant, Duration timePeriod) {
            series.barBuilder()
                    .timePeriod(timePeriod)
                    .endTime(endTimeInstant)
                    .openPrice(openPrice)
                    .highPrice(highPrice)
                    .lowPrice(lowPrice)
                    .closePrice(closePrice)
                    .volume(volume)
                    .amount(amount)
                    .add();
        }
    }
}
