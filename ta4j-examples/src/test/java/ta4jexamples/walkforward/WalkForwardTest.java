/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.walkforward;

import org.junit.jupiter.api.Test;
import ta4jexamples.charting.display.SwingChartDisplayer;

public class WalkForwardTest {

    @Test
    public void test() {
        // 在测试期间禁用图表显示，以防止窗口弹出。
        System.setProperty(SwingChartDisplayer.DISABLE_DISPLAY_PROPERTY, "true");
        try {
            WalkForward.main(null);
        } finally {
            System.clearProperty(SwingChartDisplayer.DISABLE_DISPLAY_PROPERTY);
        }
    }
}
