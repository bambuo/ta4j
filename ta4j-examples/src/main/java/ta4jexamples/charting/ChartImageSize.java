/*
 * SPDX-License-Identifier: MIT
 */
package ta4jexamples.charting;

/**
 * 为渲染的图表图像和显示面板设置边界。
 *
 * <p>
 * 渲染分配了 {@code width * height} 个像素的位图，因此，如果提供的大小如
 * {@code 100000 x 100000}，那么在任何绘图开始之前，该大小就会耗尽内存。大小必须是正的，每边最多为
 * {@value #MAX_DIMENSION} 个像素，总像素数最多为 {@value #MAX_PIXELS} 个像素。
 *
 * @since 0.30.2
 */
public final class ChartImageSize {

    /** 被接受的最大宽度或高度，以像素为单位 */
    public static final int MAX_DIMENSION = 16_384;

    /** 最大接受的像素数（{@code width * height}） */
    public static final long MAX_PIXELS = 50_000_000L;

    private ChartImageSize() {
    }

    /**
     * 验证图表图像或面板的尺寸。
     *
     * @param width  像素宽度
     * @param height 像素高度
     * @throws IllegalArgumentException 如果任何一方都不是正数，或者其规模超过上述限制
     */
    public static void validate(int width, int height) {
        if (width <= 0) {
            throw new IllegalArgumentException("Image width must be positive");
        }
        if (height <= 0) {
            throw new IllegalArgumentException("Image height must be positive");
        }
        if (width > MAX_DIMENSION || height > MAX_DIMENSION) {
            throw new IllegalArgumentException(
                    "Image size " + width + "x" + height + " exceeds the maximum side of " + MAX_DIMENSION + " pixels");
        }
        if ((long) width * height > MAX_PIXELS) {
            throw new IllegalArgumentException(
                    "Image size " + width + "x" + height + " exceeds the maximum of " + MAX_PIXELS + " pixels");
        }
    }
}
