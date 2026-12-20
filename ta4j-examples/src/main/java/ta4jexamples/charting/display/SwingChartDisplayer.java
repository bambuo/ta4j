/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting.display;

import org.jfree.chart.ChartMouseEvent;
import org.jfree.chart.ChartMouseListener;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.entity.ChartEntity;
import org.jfree.chart.entity.XYItemEntity;
import org.jfree.data.xy.XYDataset;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import ta4jexamples.charting.ChartImageSize;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.HeadlessException;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;

/**
 * 基于波动率的 {@link ChartDisplayer}，以 {@link JFrame} 格式显示图表。
 *
 * <p>
 * 该实现在 Swing 窗口中显示图表，并具备缩放和平移功能。 默认情况下，图表会自动调整为可用显示范围的
 * 80%，同时仍允许调用者为特定显示需求提供明确的偏好尺寸。 每个窗口都独立关闭，使用 {@link JFrame#DISPOSE_ON_CLOSE}
 * 来防止一个窗口的关闭影响到其他窗口。 当所有图表窗口关闭后，程序会自动退出。 窗口也被配置为不可聚焦的，这样在自动化操作中，图表渲染就不会抢走桌面的焦点。
 * </p>
 *
 * @since 0.19
 */
public final class SwingChartDisplayer implements ChartDisplayer {

    /**
     * 用于配置图表显示比例的系统属性键。
     *
     * @since 0.19
     */
    static final String DISPLAY_SCALE_PROPERTY = "ta4j.chart.displayScale";

    /**
     * 鼠标悬停时延迟的系统属性键，以毫秒为单位。
     *
     * @since 0.19
     */
    static final String HOVER_DELAY_PROPERTY = "ta4j.chart.hoverDelay";

    /**
     * 系统属性键，用于禁用图表显示（对自动化测试很有用）。 当设置为“true”时，图表将不会显示，显示方法将立即返回，而不会创建任何窗口。
     *
     * @since 0.19
     */
    public static final String DISABLE_DISPLAY_PROPERTY = "ta4j.chart.disableDisplay";

    /**
     * 默认图表显示比例。
     *
     * @since 0.19
     */
    static final double DEFAULT_DISPLAY_SCALE = 0.80;
    private static final int DEFAULT_DISPLAY_WIDTH = 1920;
    private static final int DEFAULT_DISPLAY_HEIGHT = 1200;
    private static final int MIN_DISPLAY_WIDTH = 800;
    private static final int MIN_DISPLAY_HEIGHT = 600;

    /**
     * 默认的鼠标悬停延迟，以毫秒为单位。
     * <p>
     * 设置为 500 毫秒，以符合用户体验的最佳实践。Nielsen Norman Group 建议为 300-500 毫秒，而 Microsoft 则使用
     * 500 毫秒作为工具提示的持续时间。这样可以避免用户在光标在图表上移动时意外激活工具提示。
     *
     * @since 0.19
     */
    static final int DEFAULT_HOVER_DELAY_MS = 500;

    private static final Logger LOG = LogManager.getLogger(SwingChartDisplayer.class);

    /**
     * 用于跟踪多个图表窗口的窗口位置的静态计数器。
     */
    private static final AtomicInteger windowCounter = new AtomicInteger();
    private static final int CASCADE_OFFSET_X = 30;
    private static final int CASCADE_OFFSET_Y = 30;

    /**
     * 所有打开的图表窗口集合。用于跟踪所有窗口何时关闭，以便程序能够退出。
     */
    private static final Set<JFrame> openWindows = ConcurrentHashMap.newKeySet();

    @Override
    public void display(JFreeChart chart) {
        display(chart, "Ta4j-examples", null);
    }

    @Override
    public void display(JFreeChart chart, String windowTitle) {
        display(chart, windowTitle, null);
    }

    @Override
    public void display(JFreeChart chart, String windowTitle, Dimension preferredSize) {
        // 验证输入参数
        if (chart == null) {
            throw new IllegalArgumentException("Chart cannot be null");
        }

        // 通过系统属性检查是否禁用显示功能（对自动化测试非常有用）
        if (isDisplayDisabled()) {
            LOG.debug("Chart display is disabled via system property {}", DISABLE_DISPLAY_PROPERTY);
            return;
        }

        // 序列化与反序列化图表，以创建深度拷贝，防止 ChartPanel 对原始对象进行修改。
        JFreeChart chartClone;
        try {
            chartClone = deepCopyChart(chart);
        } catch (Exception e) {
            LOG.debug("Failed to deep copy chart, falling back to shallow clone", e);
            try {
                chartClone = (JFreeChart) chart.clone();
            } catch (CloneNotSupportedException cloneEx) {
                LOG.debug("Failed to clone chart, using original chart for display", cloneEx);
                chartClone = chart;
            }
        }
        ChartPanel panel = new ChartPanel(chartClone);
        panel.setFillZoomRectangle(true);
        panel.setMouseWheelEnabled(true);
        panel.setDomainZoomable(true);
        panel.setDisplayToolTips(false);
        panel.setPreferredSize(resolveDisplaySize(preferredSize));

        // 为鼠标悬停数据创建信息面板。
        JLabel infoLabel = new JLabel(" ");
        infoLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        infoLabel.setForeground(Color.LIGHT_GRAY);
        infoLabel.setBackground(Color.BLACK);
        infoLabel.setOpaque(true);
        infoLabel.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 8, 4, 8));

        // 创建带有图表和信息标签的容器面板。
        JPanel containerPanel = new JPanel(new BorderLayout());
        containerPanel.add(panel, BorderLayout.CENTER);
        containerPanel.add(infoLabel, BorderLayout.NORTH);

        // 添加鼠标悬停监听器
        int hoverDelay = resolveHoverDelay();
        ChartMouseoverListener mouseoverListener = new ChartMouseoverListener(infoLabel, hoverDelay);
        panel.addChartMouseListener(mouseoverListener);

        // 在组件被移除时，添加祖先监听器以清理计时器。
        panel.addAncestorListener(new AncestorListener() {
            @Override
            public void ancestorAdded(AncestorEvent event) {
                // 无需采取行动
            }

            @Override
            public void ancestorRemoved(AncestorEvent event) {
                mouseoverListener.disposeHoverTimer();
            }

            @Override
            public void ancestorMoved(AncestorEvent event) {
                // 无需采取行动
            }
        });

        String title = windowTitle != null && !windowTitle.trim().isEmpty() ? windowTitle : "Ta4j-examples";
        // 使用 JFrame 而不是 ApplicationFrame，以避免 EXIT_ON_CLOSE 行为 ApplicationFrame 会设置
        // EXIT_ON_CLOSE，这会关闭所有窗口
        JFrame frame = new JFrame(title);
        frame.setContentPane(containerPanel);
        frame.pack();
        frame.setAlwaysOnTop(false);
        frame.setAutoRequestFocus(false);
        frame.setFocusableWindowState(false);
        // 设置为 DISPOSE_ON_CLOSE，以便关闭一个窗口不会关闭所有窗口
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);

        // 跟踪这个窗口，并在所有窗口关闭时添加监听器以触发平仓操作
        openWindows.add(frame);
        frame.addWindowListener(new WindowListener() {
            @Override
            public void windowOpened(WindowEvent e) {
                // 无需采取行动
            }

            @Override
            public void windowClosing(WindowEvent e) {
                // 无需操作 - DISPOSE_ON_CLOSE 负责处理收盘数据
            }

            @Override
            public void windowClosed(WindowEvent e) {
                openWindows.remove(frame);
                // 如果所有窗口都已关闭，则退出程序
                if (openWindows.isEmpty()) {
                    if (isDisplayDisabled()) {
                        LOG.debug("All chart windows closed while display is disabled; skipping System.exit(0)");
                    } else {
                        LOG.debug("All chart windows closed, exiting program");
                        System.exit(0);
                    }
                }
            }

            @Override
            public void windowIconified(WindowEvent e) {
                // 无需采取行动
            }

            @Override
            public void windowDeiconified(WindowEvent e) {
                // 无需采取行动
            }

            @Override
            public void windowActivated(WindowEvent e) {
                // 无需采取行动
            }

            @Override
            public void windowDeactivated(WindowEvent e) {
                // 无需采取行动
            }
        });

        // 通过偏移每个新窗口来排列窗口。
        int windowIndex = windowCounter.getAndIncrement();
        try {
            Rectangle screenBounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            if (screenBounds != null) {
                int x = screenBounds.x + (windowIndex * CASCADE_OFFSET_X);
                int y = screenBounds.y + (windowIndex * CASCADE_OFFSET_Y);
                // 确保窗口在屏幕范围内
                Dimension frameSize = frame.getSize();
                if (x + frameSize.width > screenBounds.width) {
                    x = screenBounds.x + ((windowIndex % 10) * CASCADE_OFFSET_X);
                }
                if (y + frameSize.height > screenBounds.height) {
                    y = screenBounds.y + ((windowIndex % 10) * CASCADE_OFFSET_Y);
                }
                frame.setLocation(x, y);
            }
        } catch (Exception ex) {
            LOG.debug("Unable to set window position for cascading, using default", ex);
        }

        frame.setVisible(true);
    }

    Dimension determineDisplaySize() {
        return resolveDisplaySize(null);
    }

    Dimension resolveDisplaySize(Dimension preferredSize) {
        if (preferredSize != null) {
            if (preferredSize.width <= 0 || preferredSize.height <= 0) {
                throw new IllegalArgumentException("Preferred display size must be positive");
            }
            ChartImageSize.validate(preferredSize.width, preferredSize.height);
            return new Dimension(preferredSize);
        }

        double displayScale = resolveDisplayScale();

        try {
            Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            if (bounds != null && bounds.getWidth() > 0 && bounds.getHeight() > 0) {
                int width = (int) Math.round(bounds.getWidth() * displayScale);
                int height = (int) Math.round(bounds.getHeight() * displayScale);
                width = Math.max(MIN_DISPLAY_WIDTH, width);
                height = Math.max(MIN_DISPLAY_HEIGHT, height);
                return new Dimension(width, height);
            }
        } catch (HeadlessException headlessEx) {
            LOG.debug("Headless environment detected while determining chart display size", headlessEx);
        } catch (Exception ex) {
            LOG.warn("Unable to determine screen bounds for chart display size", ex);
        }

        int fallbackWidth = (int) Math.round(DEFAULT_DISPLAY_WIDTH * displayScale);
        int fallbackHeight = (int) Math.round(DEFAULT_DISPLAY_HEIGHT * displayScale);
        fallbackWidth = Math.max(MIN_DISPLAY_WIDTH, fallbackWidth);
        fallbackHeight = Math.max(MIN_DISPLAY_HEIGHT, fallbackHeight);
        return new Dimension(fallbackWidth, fallbackHeight);
    }

    double resolveDisplayScale() {
        String configuredScale = System.getProperty(DISPLAY_SCALE_PROPERTY);
        if (configuredScale != null) {
            try {
                double parsedValue = Double.parseDouble(configuredScale);
                if (parsedValue > 0.1 && parsedValue <= 1.0) {
                    return parsedValue;
                }
                LOG.debug("Ignoring display scale property {} outside accepted range (0.1, 1.0]: {}",
                        DISPLAY_SCALE_PROPERTY, configuredScale);
            } catch (NumberFormatException numberFormatException) {
                LOG.debug("Unable to parse display scale property {} value: {}", DISPLAY_SCALE_PROPERTY,
                        configuredScale, numberFormatException);
            }
        }
        return DEFAULT_DISPLAY_SCALE;
    }

    int resolveHoverDelay() {
        String configuredDelay = System.getProperty(HOVER_DELAY_PROPERTY);
        if (configuredDelay != null) {
            try {
                int parsedValue = Integer.parseInt(configuredDelay);
                if (parsedValue >= 0) {
                    return parsedValue;
                }
                LOG.debug("Ignoring hover delay property {} with negative value: {}", HOVER_DELAY_PROPERTY,
                        configuredDelay);
            } catch (NumberFormatException numberFormatException) {
                LOG.debug("Unable to parse hover delay property {} value: {}", HOVER_DELAY_PROPERTY, configuredDelay,
                        numberFormatException);
            }
        }
        return DEFAULT_HOVER_DELAY_MS;
    }

    /**
     * 检查系统属性是否禁用了图表显示。
     *
     * @return 如果显示功能已禁用，则为“true”；否则为“false”
     */
    boolean isDisplayDisabled() {
        String disableDisplay = System.getProperty(DISABLE_DISPLAY_PROPERTY);
        return "true".equalsIgnoreCase(disableDisplay);
    }

    JFreeChart deepCopyChart(JFreeChart chart) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeObject(chart);
        }
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(baos.toByteArray()))) {
            ObjectInputFilter filter = ObjectInputFilter.Config
                    .createFilter("org.jfree.**;ta4jexamples.charting.compose.TradingChartFactory$*;"
                            + "ta4jexamples.charting.renderer.**;org.ta4j.core.BaseBarSeries;"
                            + "org.ta4j.core.ConcurrentBarSeries;org.ta4j.core.BaseBar;org.ta4j.core.BaseRealtimeBar;"
                            + "org.ta4j.core.backtest.BacktestExecutionResult$FrozenBarSeries;"
                            + "org.ta4j.core.backtest.BacktestExecutionResult$ImmutableBar;"
                            + "org.ta4j.core.bars.**;org.ta4j.core.num.**;" + "java.base/*;java.desktop/*;!*");
            ObjectInputFilter inheritedFilter = ois.getObjectInputFilter();
            ois.setObjectInputFilter(
                    inheritedFilter == null ? filter : ObjectInputFilter.merge(inheritedFilter, filter));
            return (JFreeChart) ois.readObject();
        }
    }

    /**
     * 一个鼠标监听器，能够在鼠标悬停在图表上时显示 K 线的 OHLC 数据以及指标值。
     *
     * @since 0.19
     */
    static class ChartMouseoverListener implements ChartMouseListener {

        private final JLabel infoLabel;
        private final int hoverDelay;
        private final ChartDataExtractor dataExtractor;
        private Timer hoverTimer;
        private String lastDisplayedText;
        private ChartMouseEvent lastEvent;

        ChartMouseoverListener(JLabel infoLabel, int hoverDelay) {
            this(infoLabel, hoverDelay, new ChartDataExtractor());
        }

        ChartMouseoverListener(JLabel infoLabel, int hoverDelay, ChartDataExtractor dataExtractor) {
            this.infoLabel = infoLabel;
            this.hoverDelay = hoverDelay;
            this.dataExtractor = dataExtractor;
        }

        @Override
        public void chartMouseClicked(ChartMouseEvent event) {
            // 点击无操作
        }

        @Override
        public void chartMouseMoved(ChartMouseEvent event) {
            // 取消任何待处理的计时器
            if (hoverTimer != null) {
                hoverTimer.stop();
                hoverTimer = null;
            }

            // 鼠标移动时立即显示结果
            if (lastDisplayedText != null) {
                infoLabel.setText(" ");
                lastDisplayedText = null;
            }

            // 存储该事件以备后续使用
            lastEvent = event;

            // 开始新的计时器，在延迟后显示数据
            hoverTimer = new Timer(hoverDelay, new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    displayMouseoverData(lastEvent);
                }
            });
            hoverTimer.setRepeats(false);
            hoverTimer.start();
        }

        /**
         * 停止悬停计时器，并清除所有引用，以防止在组件被销毁或监听器被移除时导致内存泄漏。
         */
        void disposeHoverTimer() {
            if (hoverTimer != null) {
                hoverTimer.stop();
                hoverTimer = null;
            }
            lastEvent = null;
            lastDisplayedText = null;
        }

        private void displayMouseoverData(ChartMouseEvent event) {
            try {
                if (event == null) {
                    return;
                }

                ChartEntity entity = event.getEntity();
                if (entity instanceof XYItemEntity xyItemEntity) {
                    XYDataset dataset = xyItemEntity.getDataset();
                    int seriesIndex = xyItemEntity.getSeriesIndex();
                    int itemIndex = xyItemEntity.getItem();

                    String displayText = dataExtractor.extractDataText(dataset, seriesIndex, itemIndex);
                    if (displayText != null && !displayText.isEmpty()) {
                        infoLabel.setText(displayText);
                        lastDisplayedText = displayText;
                    }
                }
            } catch (Exception ex) {
                LOG.debug("Error displaying mouseover data", ex);
            }
        }
    }
}
