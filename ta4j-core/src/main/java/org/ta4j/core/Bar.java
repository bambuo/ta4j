/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.function.Function;

import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@code Bar} 汇总一个周期内的开盘价、最高价、最低价、收盘价、成交量等数据，以周期结束时间标识这根 K 线。
 */
public interface Bar extends Serializable {

    /**
     * @return K 线周期
     */
    Duration getTimePeriod();

    /**
     * @return K 线周期的起始时间戳（UTC）
     */
    Instant getBeginTime();

    /**
     * @return K 线周期的结束时间戳（UTC）
     */
    Instant getEndTime();

    /**
     * @return 该周期的开盘价
     */
    Num getOpenPrice();

    /**
     * @return 该周期的最高价
     */
    Num getHighPrice();

    /**
     * @return 该周期的最低价
     */
    Num getLowPrice();

    /**
     * @return 该周期的收盘价
     */
    Num getClosePrice();

    /**
     * @return 该周期的总成交量
     */
    Num getVolume();

    /**
     * @return 该周期的总成交额（逐笔累加 tradePrice × tradeVolume）
     */
    Num getAmount();

    /**
     * @return 该周期的成交笔数
     */
    long getTrades();

    /**
     * @param timestamp 待判断的时间戳
     * @return 若时间戳落在当前周期内则返回 true，否则返回 false
     */
    default boolean inPeriod(Instant timestamp) {
        return timestamp != null && !timestamp.isBefore(getBeginTime()) && timestamp.isBefore(getEndTime());
    }

    /**
     * @return 以 {@link ZonedDateTime} 表示的 K 线起始时间（UTC）
     */
    default ZonedDateTime getZonedBeginTime() {
        return getBeginTime().atZone(ZoneOffset.UTC);
    }

    /**
     * @return 以 {@link ZonedDateTime} 表示的 K 线结束时间（UTC）
     */
    default ZonedDateTime getZonedEndTime() {
        return getEndTime().atZone(ZoneOffset.UTC);
    }

    /**
     * 将 K 线起始时间转换为系统时区的时间。
     *
     * <p>
     * <b>注意：</b>使用 {@link ZoneId#systemDefault()}
     * 时，结果受系统默认时区影响。尤其在切换夏令时（DST）时，时间计算和比较可能出现不一致。为确保准确，建议使用
     * {@link #getBeginTime()} 或 {@link #getZonedBeginTime()}。
     *
     * @return 转换为系统时区的 K 线起始时间
     */
    default ZonedDateTime getSystemZonedBeginTime() {
        return getBeginTime().atZone(ZoneId.systemDefault());
    }

    /**
     * 将 K 线结束时间转换为系统时区的时间。
     *
     * <p>
     * <b>注意：</b>使用 {@link ZoneId#systemDefault()}
     * 时，结果受系统默认时区影响。尤其在切换夏令时（DST）时，时间计算和比较可能出现不一致。为确保准确，建议使用 {@link #getEndTime()}
     * 或 {@link #getZonedEndTime()}。
     *
     * @return 转换为系统时区的 K 线结束时间
     */
    default ZonedDateTime getSystemZonedEndTime() {
        return getEndTime().atZone(ZoneId.systemDefault());
    }

    /**
     * @return 以系统时区显示的易读结束时间
     */
    default String getDateName() {
        return getSystemZonedEndTime().format(DateTimeFormatter.ISO_DATE_TIME);
    }

    /**
     * @return 以系统时区显示的更简洁的结束时间
     */
    default String getSimpleDateName() {
        return getSystemZonedEndTime().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }

    /**
     * @return 若为阴线则返回 true，否则返回 false
     */
    default boolean isBearish() {
        Num openPrice = getOpenPrice();
        Num closePrice = getClosePrice();
        return (openPrice != null) && (closePrice != null) && closePrice.isLessThan(openPrice);
    }

    /**
     * @return 若为阳线则返回 true，否则返回 false
     */
    default boolean isBullish() {
        Num openPrice = getOpenPrice();
        Num closePrice = getClosePrice();
        return (openPrice != null) && (closePrice != null) && openPrice.isLessThan(closePrice);
    }

    /**
     * 添加一笔成交，并更新本周期的收盘价。
     *
     * @param tradeVolume 成交量
     * @param tradePrice  每单位资产的实际成交价
     */
    void addTrade(Num tradeVolume, Num tradePrice);

    /**
     * 更新本周期的收盘价，必要时同时更新开盘价、最高价和最低价。
     *
     * @param price       每单位资产的实际成交价
     * @param numFunction 数值精度
     */
    default void addPrice(String price, Function<Number, Num> numFunction) {
        addPrice(numFunction.apply(new BigDecimal(price)));
    }

    /**
     * 更新本周期的收盘价，必要时同时更新开盘价、最高价和最低价。
     *
     * @param price       每单位资产的实际成交价
     * @param numFunction 数值精度
     */
    default void addPrice(Number price, Function<Number, Num> numFunction) {
        addPrice(numFunction.apply(price));
    }

    /**
     * 更新本周期的收盘价，必要时同时更新开盘价、最高价和最低价。
     *
     * @param price 每单位资产的实际成交价
     */
    void addPrice(Num price);

    /**
     * 返回与本根 K 线中第一个可用价格字段关联的 {@link NumFactory}。
     *
     * @return 根据 K 线数值确定的 {@link NumFactory}
     * @throws IllegalArgumentException 没有可用于确定数值工厂的价格字段时抛出
     *
     * @since 0.22.1
     */
    default NumFactory numFactory() {
        var open = getOpenPrice();
        if (open != null) {
            return open.getNumFactory();
        }
        var close = getClosePrice();
        if (close != null) {
            return close.getNumFactory();
        }
        var high = getHighPrice();
        if (high != null) {
            return high.getNumFactory();
        }
        var low = getLowPrice();
        if (low != null) {
            return low.getNumFactory();
        }
        var volume = getVolume();
        if (volume != null) {
            return volume.getNumFactory();
        }
        var amount = getAmount();
        if (amount != null) {
            return amount.getNumFactory();
        }
        throw new IllegalArgumentException("Cannot select a NumFactory: no price fields are available on the bar.");
    }

}
