/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.mocks;

import java.util.List;

import org.ta4j.core.BaseTradingRecord;
import org.ta4j.core.num.Num;

public class MockTradingRecord extends BaseTradingRecord {

    private static final long serialVersionUID = 6220278197931451635L;

    /*
     * 构造方法。从一系列状态列表中构建一个 TradingRecord。初始状态值为零。然后在状态值发生变化的每个索引位置，TradingRecord
     * 在该索引处进行操作。
     *
     * @param states 状态值的 List<Num>
     */
    public MockTradingRecord(List<Num> states) {
        double lastState = 0d;
        for (int i = 0; i < states.size(); i++) {
            double state = states.get(i).doubleValue();
            if (state != lastState) {
                this.operate(i);
            }
            lastState = state;
        }
    }
}
