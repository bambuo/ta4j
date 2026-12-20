/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.ta4j.core.BarSeries;
import org.ta4j.core.ExternalIndicatorTest;
import org.ta4j.core.Indicator;
import org.ta4j.core.XlsTestsUtils;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class XLSIndicatorTest implements ExternalIndicatorTest {

    private final Class<?> clazz;
    private final String fileName;
    private final int column;
    private BarSeries cachedSeries = null;
    private final Map<List<Object>, Indicator<Num>> cachedIndicators = new HashMap<>();
    private final NumFactory numFactory;

    /**
     * 构造方法。
     *
     * @param clazz    包含文件资源的类
     * @param fileName 包含工作簿的文件名
     * @param column   包含计算出的指标值的列号
     */
    public XLSIndicatorTest(Class<?> clazz, String fileName, int column, NumFactory numFactory) {
        this.clazz = clazz;
        this.fileName = fileName;
        this.column = column;
        this.numFactory = numFactory;
    }

    /**
     * 从 XLS 文件中获取 BarSeries。
     *
     * @return BarSeries 来自该文件
     * @throws Exception 如果 getSeries 抛出 IOException 或 DataFormatException
     */
    @Override
    public BarSeries getSeries() throws Exception {
        if (cachedSeries == null) {
            cachedSeries = XlsTestsUtils.getSeries(clazz, fileName, numFactory);
        }
        return cachedSeries;
    }

    /**
     * 根据提供的参数，从 XLS 文件中获取指标。
     *
     * @param params 指标参数
     * @return 给定文件中使用的指标具有指定的参数。
     * @throws Exception 如果 getIndicator 抛出 IOException 或 DataFormatException
     */
    @Override
    public Indicator<Num> getIndicator(Object... params) throws Exception {
        List<Object> cacheKey = Arrays.asList(Arrays.copyOf(params, params.length));
        Indicator<Num> cachedIndicator = cachedIndicators.get(cacheKey);
        if (cachedIndicator == null) {
            BarSeries series = getSeries();
            cachedIndicator = XlsTestsUtils.getIndicator(series, clazz, fileName, column, series.numFactory(), params);
            cachedIndicators.put(cacheKey, cachedIndicator);
        }
        return cachedIndicator;
    }

}
