/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.zip.DataFormatException;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.CellValue;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.ta4j.core.mocks.MockIndicator;
import org.ta4j.core.mocks.MockTradingRecord;
import org.ta4j.core.num.NaN;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

public class XlsTestsUtils {

    /**
     * 从工作簿中返回第一个具有指定文件名的 Sheet（可修改的 Sheet），该工作簿位于测试类的资源中。
     *
     * @param clazz    包含文件资源的类
     * @param fileName 包含工作簿的文件名
     * @return 工作簿中的第零张表（可修改）
     * @throws IOException 如果 inputStream 由 getResourceAsStream 返回的结果为 null，或者如果
     *                     HSSFWorkBook 的构造方法抛出 IOException，或者如果 close 抛出
     *                     IOException。
     */
    private static Sheet getSheet(Class<?> clazz, String fileName) throws IOException {
        InputStream inputStream = clazz.getResourceAsStream(fileName);
        if (inputStream == null) {
            throw new IOException("Null InputStream for file " + fileName);
        }
        HSSFWorkbook workbook = new HSSFWorkbook(inputStream);
        Sheet sheet = workbook.getSheetAt(0);
        workbook.close();
        return sheet;
    }

    /**
     * 将参数写入到可修改工作表的参数部分的第二列中。参数部分在参数部分标题之后开始。参数部分标题与数据部分标题之间必须至少有
     * params.size()行，否则部分数据将被覆盖。
     *
     * @param sheet  可编辑表格
     * @param params 要写入的参数
     * @throws DataFormatException 如果未找到参数部分标题
     */
    private static void setParams(Sheet sheet, Num... params) throws DataFormatException {
        FormulaEvaluator evaluator = sheet.getWorkbook().getCreationHelper().createFormulaEvaluator();
        Iterator<Row> iterator = sheet.rowIterator();
        while (iterator.hasNext()) {
            Row row = iterator.next();
            // 跳过第一列为空的行
            if (row.getCell(0) == null) {
                continue;
            }
            // 参数部分标题为第一行，第一个单元格中写有"Param"。
            if (evaluator.evaluate(row.getCell(0)).formatAsString().contains("Param")) {
                // 将参数流到后续行的第二列中，如果间隔不够大，则覆盖数据部分
                Arrays.stream(params)
                        .mapToDouble(Num::doubleValue)
                        .forEach(d -> iterator.next().getCell(1).setCellValue(d));
                return;
            }
        }
        // 参数部分标题未找到
        throw new DataFormatException("\"Param\" header row not found");
    }

    /**
     * 从文件中获取 BarSeries。
     *
     * @param clazz      包含文件资源的类
     * @param fileName   文件资源文件的名称
     * @param numFactory
     *
     * @return 数据的 BarSeries
     *
     * @throws IOException         如果 getSheet 抛出 IOException
     * @throws DataFormatException 如果 getSeries 引发了 DataFormatException
     */
    public static BarSeries getSeries(Class<?> clazz, String fileName, NumFactory numFactory)
            throws IOException, DataFormatException {
        Sheet sheet = getSheet(clazz, fileName);
        return getSeries(sheet, numFactory);
    }

    /**
     * 从可修改工作表的数据区获取一个 BarSeries。数据遵循一个数据部分头，并出现在文件的前六列至文件末尾。数据中的空单元格是禁止存在的。
     *
     * @param sheet      可编辑表格
     * @param numFactory
     *
     * @return 数据的 BarSeries
     *
     * @throws DataFormatException 如果 getData 抛出 DataFormatException，或者数据中包含空单元格
     */
    private static BarSeries getSeries(Sheet sheet, NumFactory numFactory) throws DataFormatException {
        BarSeries series = new BaseBarSeriesBuilder().withNumFactory(numFactory).build();
        FormulaEvaluator evaluator = sheet.getWorkbook().getCreationHelper().createFormulaEvaluator();
        List<Row> rows = getData(sheet);
        int minInterval = Integer.MAX_VALUE;
        int previousNumber = Integer.MAX_VALUE;
        // 找出以天为单位的最小间隔
        for (Row row : rows) {
            int currentNumber = (int) evaluator.evaluate(row.getCell(0)).getNumberValue();
            if (previousNumber != Integer.MAX_VALUE) {
                int interval = currentNumber - previousNumber;
                if (interval < minInterval) {
                    minInterval = interval;
                }
            }
            previousNumber = currentNumber;
        }
        Duration duration = Duration.ofDays(minInterval);
        // 从数据部分解析 K 线
        for (Row row : rows) {
            CellValue[] cellValues = new CellValue[6];
            for (int i = 0; i < 6; i++) {
                // 数据部分中的空白单元格是被禁止的
                if (row.getCell(i) == null) {
                    throw new DataFormatException("empty cell in xls bar series data");
                }
                cellValues[i] = evaluator.evaluate(row.getCell(i));
            }
            // 在系列中添加一根 K 线
            Date endDate = DateUtil.getJavaDate(cellValues[0].getNumberValue());
            Instant endDateTime = Instant.ofEpochMilli(endDate.getTime());

            series.addBar(series.barBuilder()
                    .timePeriod(duration)
                    .endTime(endDateTime)
                    .openPrice(new BigDecimal(cellValues[1].formatAsString()))
                    .highPrice(new BigDecimal(cellValues[2].formatAsString()))
                    .lowPrice(new BigDecimal(cellValues[3].formatAsString()))
                    .closePrice(new BigDecimal(cellValues[4].formatAsString()))
                    .volume(new BigDecimal(cellValues[5].formatAsString()))
                    .amount(0)
                    .build());
        }
        return series;
    }

    /**
     * 将对象参数转换为 Num 参数，并调用 getValues，作用于可修改工作表的一列中。
     *
     * @param sheet  可编辑表格
     * @param column 要获取的值所在的列编号
     * @param params 需要转换为 Num 的对象参数
     * @return 从列中列出<Num>个值
     * @throws DataFormatException 如果 getValues 返回 DataFormatException
     */
    private static List<Num> getValues(Sheet sheet, int column, NumFactory numFactory, Object... params)
            throws DataFormatException {
        Num[] NumParams = Arrays.stream(params)
                .map(p -> numFactory.numOf(new BigDecimal(p.toString())))
                .toArray(Num[]::new);
        return getValues(sheet, column, numFactory, NumParams);
    }

    /**
     * 将参数写入一个可修改的表格中，然后从该列获取相应的值。
     *
     * @param sheet  可编辑表格
     * @param column 要获取的值所在的列编号
     * @param params 要写入到工作表中的参数数量
     * @return 在参数被写入后，列中的第<Num>个值将被列出。
     * @throws DataFormatException 如果 setParams 或 getValues 导致 DataFormatException
     *                             的发生
     */
    private static List<Num> getValues(Sheet sheet, int column, NumFactory numFactory, Num... params)
            throws DataFormatException {
        setParams(sheet, params);
        return getValues(sheet, column, numFactory);
    }

    /**
     * 获取数据部分中某一列的值。如果第一列为空，则忽略该行。
     *
     * @param sheet  可编辑表格
     * @param column 要获取的值所在的列编号
     * @return 从列中列出<Num>个值
     * @throws DataFormatException 如果 getData 引发了 DataFormatException
     */
    private static List<Num> getValues(Sheet sheet, int column, NumFactory numFactory) throws DataFormatException {
        List<Num> values = new ArrayList<>();
        FormulaEvaluator evaluator = sheet.getWorkbook().getCreationHelper().createFormulaEvaluator();
        // 从表格的数据部分获取所有数据。
        List<Row> rows = getData(sheet);
        for (Row row : rows) {
            // 跳过第一个单元格为空的行
            if (row.getCell(column) == null) {
                continue;
            }
            String s = evaluator.evaluate(row.getCell(column)).formatAsString();
            if (s.startsWith("\"") && s.endsWith("\"")) {
                s = s.substring(1, s.length() - 1);
            }
            if (s.equals("#DIV/0!") || s.equalsIgnoreCase("NaN") || s.isBlank()) {
                values.add(NaN.NaN);
            } else {
                values.add(numFactory.numOf(new BigDecimal(s)));
            }
        }
        return values;
    }

    /**
     * 获取数据部分中的所有数据行，从数据部分头开始直到工作表的末尾。跳过以“//”开头的行，因为这些是数据注释。
     *
     * @param sheet 可编辑表格
     * @return 数据行列表<Row>
     * @throws DataFormatException 如果找不到数据部分头。
     */
    private static List<Row> getData(Sheet sheet) throws DataFormatException {
        FormulaEvaluator evaluator = sheet.getWorkbook().getCreationHelper().createFormulaEvaluator();
        Iterator<Row> iterator = sheet.rowIterator();
        boolean noHeader = true;
        List<Row> rows = new ArrayList<Row>();
        // 遍历表格的所有行。
        while (iterator.hasNext()) {
            Row row = iterator.next();
            // 跳过第一列为空的行
            if (row.getCell(0) == null) {
                continue;
            }
            // 在找到数据部分头之后，添加所有第一列中没有“//”的行
            if (!noHeader) {
                if (evaluator.evaluate(row.getCell(0)).formatAsString().compareTo("\"//\"") != 0) {
                    rows.add(row);
                }
            }
            // 如果找不到数据部分头信息，但这一行第一个单元格中有“Date”字段，则标记该头信息已找到
            if (noHeader && evaluator.evaluate(row.getCell(0)).formatAsString().contains("Date")) {
                noHeader = false;
            }
        }
        // 如果找不到头文件，则会抛出异常
        if (noHeader) {
            throw new DataFormatException("\"Date\" header row not found");
        }
        return rows;
    }

    /**
     * 从 XLS 文件参数中的列中获取一个指标。
     *
     * @param clazz    包含文件资源的类
     * @param fileName 文件资源文件的名称
     * @param column   指标值的列编号
     * @param params   指标参数
     * @return 根据参数给定的 XLS 文件计算出的指标<Num>
     * @throws IOException         如果 getSheet 抛出 IOException
     * @throws DataFormatException 如果 getSeries 或 getValues 导致 DataFormatException
     *                             的发生
     */
    public static Indicator<Num> getIndicator(Class<?> clazz, String fileName, int column, NumFactory numFactory,
            Object... params) throws IOException, DataFormatException {
        Sheet sheet = getSheet(clazz, fileName);
        return new MockIndicator(getSeries(sheet, numFactory), getValues(sheet, column, numFactory, params));
    }

    /**
     * 使用已解析的 BarSeries 从 XLS 文件的某列中获取一个指标。
     *
     * @param series   从同一 XLS 文件中解析出的系列
     * @param clazz    包含文件资源的类
     * @param fileName 文件资源文件的名称
     * @param column   指标值的列编号
     * @param params   指标参数
     * @return 根据参数给定的 XLS 文件计算出的指标<Num>
     * @throws IOException         如果 getSheet 抛出 IOException
     * @throws DataFormatException 如果 getValues 引发了 DataFormatException
     */
    public static Indicator<Num> getIndicator(BarSeries series, Class<?> clazz, String fileName, int column,
            NumFactory numFactory, Object... params) throws IOException, DataFormatException {
        Sheet sheet = getSheet(clazz, fileName);
        return new MockIndicator(series, getValues(sheet, column, numFactory, params));
    }

    /**
     * 从给定参数的 XLS 文件中的一列中获取最终指标值。
     *
     * @param clazz    包含文件资源的测试类
     * @param fileName 文件资源文件的名称
     * @param column   计算出的指标值的列号
     * @param params   分析指标参数
     * @return 最终指标值由 XLS 文件根据参数计算得出
     * @throws IOException         如果 getSheet 抛出 IOException
     * @throws DataFormatException 如果 getValues 引发了 DataFormatException
     */
    public static Num getFinalCriterionValue(Class<?> clazz, String fileName, int column, NumFactory numFactory,
            Object... params) throws IOException, DataFormatException {
        Sheet sheet = getSheet(clazz, fileName);
        List<Num> values = getValues(sheet, column, numFactory, params);
        return values.get(values.size() - 1);
    }

    /**
     * 从 XLS 文件中获取交易记录。
     *
     * @param clazz    包含文件资源的测试类
     * @param fileName 文件资源文件的名称
     * @param column   交易记录的列号
     * @return TradingRecord 来自该文件
     * @throws IOException         如果 getSheet 抛出 IOException
     * @throws DataFormatException 如果 getValues 引发了 DataFormatException
     */
    public static TradingRecord getTradingRecord(Class<?> clazz, String fileName, int column, NumFactory numFactory)
            throws IOException, DataFormatException {
        Sheet sheet = getSheet(clazz, fileName);
        return new MockTradingRecord(getValues(sheet, column, numFactory));
    }

}
