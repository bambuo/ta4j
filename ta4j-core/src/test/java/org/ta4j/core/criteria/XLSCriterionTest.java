/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.criteria;

import org.ta4j.core.BarSeries;
import org.ta4j.core.ExternalCriterionTest;
import org.ta4j.core.TradingRecord;
import org.ta4j.core.XlsTestsUtils;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class XLSCriterionTest implements ExternalCriterionTest {

    private final Class<?> clazz;
    private final String fileName;
    private final int criterionColumn;
    private final int statesColumn;
    private BarSeries cachedSeries = null;
    private final NumFactory numFactory;

    /**
     * 构造方法。
     *
     * @param clazz           包含文件资源的类
     * @param fileName        包含工作簿的文件名
     * @param criterionColumn 包含计算出的指标值的列号
     * @param statesColumn    包含交易记录的列编号
     */
    public XLSCriterionTest(Class<?> clazz, String fileName, int criterionColumn, int statesColumn,
            NumFactory numFactory) {
        this.clazz = clazz;
        this.fileName = fileName;
        this.criterionColumn = criterionColumn;
        this.statesColumn = statesColumn;
        this.numFactory = numFactory;
    }

    /**
     * 从 XLS 文件中获取 BarSeries。BarSeries 被缓存，以便后续调用无需执行 getSeries。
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
     * 从给定的参数中从 XLS 文件中获取最终的指标值。
     *
     * @param params 分析指标参数
     * @return 最终指标值
     * @throws Exception 如果 getFinalCriterionValue 抛出 IOException 或
     *                   DataFormatException
     */
    @Override
    public Num getFinalCriterionValue(Object... params) throws Exception {
        return XlsTestsUtils.getFinalCriterionValue(clazz, fileName, criterionColumn, getSeries().numFactory(), params);
    }

    /**
     * 从 XLS 文件中获取交易记录。
     *
     * @return TradingRecord 来自该文件
     */
    @Override
    public TradingRecord getTradingRecord() throws Exception {
        return XlsTestsUtils.getTradingRecord(clazz, fileName, statesColumn, getSeries().numFactory());
    }

}
