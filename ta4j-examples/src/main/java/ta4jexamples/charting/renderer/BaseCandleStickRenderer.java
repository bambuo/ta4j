/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.renderer;

import org.jfree.chart.renderer.xy.CandlestickRenderer;
import org.jfree.data.xy.OHLCDataset;
import org.jfree.data.xy.XYDataset;

import java.awt.*;

/**
 * 为上升和下降 K 线提供不同颜色的自定义 K 线图渲染器。
 *
 * <p>
 * 这个渲染器扩展了标准 JFreeChart 到 CandlestickRenderer 的功能，根据 K
 * 线代表价格上涨（上升）还是下降（下降）来提供自定义颜色标注。上升的 K 线用绿色表示，下降的 K 线用红色表示。
 * </p>
 *
 * @see CandlestickRenderer
 * @since 0.19
 */
public class BaseCandleStickRenderer extends CandlestickRenderer {

    /**
     * 高于开盘价的 K 线颜色（Close > Open）。与 TradingView 的默认阳线颜色一致。
     *
     * @since 0.19
     */
    public static final Color DEFAULT_UP_COLOR = new Color(0x26A69A);

    /**
     * 对于下跌的 K 线，颜色设置为与 {@literal <} 开盘价相反的颜色。这与 TradingView 默认的下跌 K 线颜色一致。
     *
     * @since 0.19
     */
    public static final Color DEFAULT_DOWN_COLOR = new Color(0xEF5350);

    /**
     * 根据指定项目是上升 K 线还是下降 K 线，返回该项目的颜色。
     *
     * @param row    行（系列）索引
     * @param column 列（项目）索引
     * @return 该物品的颜料颜色
     * @since 0.19
     */
    @Override
    public Paint getItemPaint(int row, int column) {
        XYDataset dataset = getPlot().getDataset();
        if (!(dataset instanceof OHLCDataset highLowData)) {
            return super.getItemPaint(row, column);
        }

        // 检查有效索引
        if (row < 0 || row >= highLowData.getSeriesCount() || column < 0 || column >= highLowData.getItemCount(row)) {
            return new Color(128, 128, 128); // 返回无效索引的中性灰色
        }

        Number yOpen = highLowData.getOpen(row, column);
        Number yClose = highLowData.getClose(row, column);

        if (yOpen == null || yClose == null) {
            return super.getItemPaint(row, column);
        }

        boolean isUpCandle = yClose.doubleValue() > yOpen.doubleValue();

        return isUpCandle ? DEFAULT_UP_COLOR : DEFAULT_DOWN_COLOR;
    }
}
