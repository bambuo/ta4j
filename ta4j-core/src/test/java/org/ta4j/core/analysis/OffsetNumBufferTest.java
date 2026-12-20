/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.analysis;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.ta4j.core.TestUtils.assertNumEquals;

import org.junit.jupiter.api.Test;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.AbstractIndicatorTest;
import org.ta4j.core.num.Num;
import org.ta4j.core.num.NumFactory;

/**
 * {@link OffsetNumBuffer}
 * 的溢出安全范围算术的回归测试要求：终端值索引算术绝不能进入窗口内的虚假位置，且不与窗口相邻的范围必须被忽略。
 */
public class OffsetNumBufferTest extends AbstractIndicatorTest<Indicator<Num>, Num> {

    public OffsetNumBufferTest(NumFactory numFactory) {
        super(numFactory);
    }

    private static final int START = 5;
    private static final int END = 10;

    private OffsetNumBuffer newBuffer() {
        return new OffsetNumBuffer(START, END, numFactory.numOf(10), numFactory.zero());
    }

    @Test
    public void singleIndexOpsRejectTerminalWrappedPositions() {
        OffsetNumBuffer buffer = newBuffer();

        // MIN_VALUE - 在整数运算下，起始值会转换为正整数；缓冲区仍应将这些值视为超出窗口范围，而不是触碰到已超出范围的槽位。
        assertNumEquals(numFactory.zero(), buffer.get(Integer.MIN_VALUE));
        buffer.add(Integer.MIN_VALUE, numFactory.numOf(100));
        buffer.multiply(Integer.MIN_VALUE, numFactory.numOf(2));
        assertNumEquals(numFactory.numOf(10), buffer.get(START));

        for (int i = START; i <= END; i++) {
            assertNumEquals(numFactory.numOf(10), buffer.get(i));
        }
    }

    @Test
    public void addRangeIgnoresDisjointAndInvertedRanges() {
        OffsetNumBuffer below = newBuffer();
        below.addRange(Integer.MIN_VALUE, Integer.MIN_VALUE, numFactory.numOf(100));
        assertWindowUntouched(below);

        OffsetNumBuffer above = newBuffer();
        above.addRange(END + 1, Integer.MAX_VALUE, numFactory.numOf(100));
        assertWindowUntouched(above);

        OffsetNumBuffer inverted = newBuffer();
        inverted.addRange(END, START - 1, numFactory.numOf(100));
        assertWindowUntouched(inverted);
    }

    @Test
    public void multiplyRangeIgnoresDisjointAndInvertedRanges() {
        Num factor = numFactory.numOf(3);

        OffsetNumBuffer below = newBuffer();
        below.multiplyRange(Integer.MIN_VALUE, Integer.MIN_VALUE, factor);
        assertWindowUntouched(below);

        OffsetNumBuffer above = newBuffer();
        above.multiplyRange(END + 1, Integer.MAX_VALUE, factor);
        assertWindowUntouched(above);

        OffsetNumBuffer inverted = newBuffer();
        inverted.multiplyRange(END, START - 1, factor);
        assertWindowUntouched(inverted);
    }

    @Test
    public void addRangeClampsPartialOverlap() {
        OffsetNumBuffer buffer = newBuffer();
        buffer.addRange(0, END - 1, numFactory.one());

        assertNumEquals(numFactory.zero(), buffer.get(START - 1));
        for (int i = START; i <= END - 1; i++) {
            assertNumEquals(numFactory.numOf(11), buffer.get(i));
        }
        assertNumEquals(numFactory.numOf(10), buffer.get(END));
    }

    @Test
    public void rejectsRangesThatCannotBeMaterialized() {
        assertThrows(IllegalArgumentException.class,
                () -> new OffsetNumBuffer(0, Integer.MAX_VALUE, numFactory.one(), numFactory.zero()));
        assertThrows(IllegalArgumentException.class,
                () -> new OffsetNumBuffer(0, Integer.MAX_VALUE - 1, numFactory.one(), numFactory.zero()));
        assertThrows(IllegalArgumentException.class,
                () -> new OffsetNumBuffer(10, 2, numFactory.one(), numFactory.zero()));
        assertThrows(IllegalArgumentException.class,
                () -> new OffsetNumBuffer(10, 9, numFactory.one(), numFactory.zero()));
        assertThrows(IllegalArgumentException.class,
                () -> new OffsetNumBuffer(-2, -3, numFactory.one(), numFactory.zero()));
    }

    private void assertWindowUntouched(OffsetNumBuffer buffer) {
        for (int i = START; i <= END; i++) {
            assertNumEquals(numFactory.numOf(10), buffer.get(i));
        }
    }
}
