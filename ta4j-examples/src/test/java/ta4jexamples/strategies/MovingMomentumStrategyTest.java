/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.strategies;

import org.junit.jupiter.api.Test;
import ta4jexamples.charting.display.SwingChartDisplayer;

public class MovingMomentumStrategyTest {

    @Test
    public void test() {
        // 在测试期间禁用图表显示，以防止窗口弹出。这在无头和非无头环境中都有效。
        System.setProperty(SwingChartDisplayer.DISABLE_DISPLAY_PROPERTY, "true");
        try {
            MovingMomentumStrategy.main(null);
        } finally {
            System.clearProperty(SwingChartDisplayer.DISABLE_DISPLAY_PROPERTY);
        }
    }
}
