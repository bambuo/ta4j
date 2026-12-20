/*
 * SPDX-License-Identifier: MIT
 */
/**
 * K 线图指标包括 K 线几何形状、自适应阈值、命名形态学以及调用者所拥有的市场上下文。
 *
 * <p>
 * 构建四个层次的规则：
 * </p>
 * <ol>
 * <li><strong>Geometry</strong>: 使用
 * {@link org.ta4j.core.indicators.candles.CandleBodyIndicator}、{@link org.ta4j.core.indicators.candles.CandleRangeIndicator}、{@link org.ta4j.core.indicators.candles.UpperShadowIndicator}
 * 和 {@link org.ta4j.core.indicators.candles.LowerShadowIndicator}
 * 来推导可重复使用的测量值。</li>
 * <li><strong>自适应阈值</strong>：将这些测量值与前一个窗口的平均值进行比较。</li>
 * <li><strong>命名形态</strong>：当其 K 线形状与预期条件相匹配时，使用命名的形态指标。</li>
 * <li><strong>上下文</strong>：在调用者的 {@link org.ta4j.core.Rule
 * Rule}中明确组合趋势、确认、成交量、风险和交易记录条件。</li>
 * </ol>
 *
 * <h2>几何形状。</h2>
 * 
 * <pre>{@code
 * body = |close - open|
 * bodyTop = max(open, close)
 * bodyBottom = min(open, close)
 * upperShadow = high - bodyTop
 * lowerShadow = bodyBottom - low
 * range = high - low = upperShadow + body + lowerShadow
 * }</pre>
 *
 * <p>
 * Body 极值不需要新的公共特征类型。在需要时直接组合它们即可。
 * </p>
 * 
 * <pre>{@code
 * Indicator<Num> bodyTop = BinaryOperationIndicator.max(new OpenPriceIndicator(series),
 *         new ClosePriceIndicator(series));
 * Indicator<Num> bodyBottom = BinaryOperationIndicator.min(new OpenPriceIndicator(series),
 *         new ClosePriceIndicator(series));
 * }</pre>
 *
 * <h2>自适应阈值终点</h2>
 * <p>
 * 共享阈值配置文件仅根据之前的 K 线来做出每个决策： 当前 K 线从未达到其自身的阈值。其默认平均周期为五根 K 线，而
 * {@link org.ta4j.core.Indicator#getCountOfUnstableBars()
 * getCountOfUnstableBars()}则揭示了因果性升温边界。
 * </p>
 * <table>
 * <caption>共享形态终点</caption>
 * <tr>
 * <th>条件</th>
 * <th>判定阈值</th>
 * </tr>
 * <tr>
 * <td>长实体</td>
 * <td>{@code body > preceding-average body}</td>
 * </tr>
 * <tr>
 * <td>短实体</td>
 * <td>{@code body < 0.5 * preceding-average body}</td>
 * </tr>
 * <tr>
 * <td>十字星</td>
 * <td>{@code body <= rangeFactor * preceding-average range}，其中
 * {@code rangeFactor} 默认为 {@code 0.1}，可单独配置每个
 * {@link org.ta4j.core.indicators.candles.DojiIndicator DojiIndicator}
 * 实例的系数。</td>
 * </tr>
 * <tr>
 * <td>短影线或接近判定</td>
 * <td>{@code measurement <= 0.1 * preceding-average range}（固定）</td>
 * </tr>
 * </table>
 *
 * <p>
 * 特定模式的缺口和反转交叉是严格的。抑制和穿透的终点包括在内。有一个例外是乌鸦：
 * {@link org.ta4j.core.indicators.candles.ThreeBlackCrowsIndicator
 * ThreeBlackCrowsIndicator}要求第二和第三乌鸦的开口必须严格位于前一乌鸦的实体内部，拒绝在边界处开始交易；
 * 第一个收盘价必须严格低于前一根 K 线的高点，因此其开盘价可能高于之前的 K 线形态。
 * </p>
 *
 * <h2>在明确上下文下构建形态学结构</h2>
 * <p>
 * 这些替代模式指标仅描述了形态学特征。它们并非交易信号或传统的预测结论，也不隐藏 ADX、趋势或其他市场背景信息；这些条件需要被明确表述出来。
 * 异常：已弃用的兼容指标 {@link org.ta4j.core.indicators.candles.DarkCloudIndicator
 * DarkCloudIndicator}和
 * {@link org.ta4j.core.indicators.candles.PiercingIndicator
 * PiercingIndicator}仍然将结果分别与 {@code UpTrendIndicator} 和
 * {@code DownTrendIndicator} 进行过滤，因此在使用它们时不应添加重复的趋势过滤器。 对于两根 K 线的
 * {@link org.ta4j.core.indicators.candles.PiercingLineIndicator piercing
 * line}，将上下文向前移动两根 K 线，使其在模式窗口结束之前出现：
 * </p>
 * 
 * <pre>{@code
 * Indicator<Num> close = new ClosePriceIndicator(series);
 * Indicator<Num> closeBeforePattern = new PreviousValueIndicator(close, 2);
 * Indicator<Num> averageBeforePattern = new PreviousValueIndicator(new SMAIndicator(close, 20), 2);
 * Rule priorDowntrend = new UnderIndicatorRule(closeBeforePattern, averageBeforePattern);
 * Rule reversalCandidate = new BooleanIndicatorRule(new PiercingLineIndicator(series)).and(priorDowntrend);
 * }</pre>
 *
 * <p>
 * 两根 K 线的位移意味着两个上下文值都结束于两 K 线模式开始前的那根 K 线的位置。
 * </p>
 * <p>
 * 规则并不强制要求指标的预热过程，因此只有在每个组成部分都稳定的边界或之后，才应评估组合规则的有效性。 不稳定期的 K
 * 线数量的计算是相对于保留的头部而言的：以索引 0 开始的序列中，20 期的平滑线需要 21 条条数，而突破线需要 6 条条数，因此索引低于 21
 * 的条数可以从部分上下文窗口中识别出反转候选。 在评估规则之前，持有有限序列的调用者应在
 * {@code series.getBeginIndex() + Math.max(new PreviousValueIndicator(new SMAIndicator(close, 20), 2).getCountOfUnstableBars(), new PiercingLineIndicator(series).getCountOfUnstableBars())}
 * 处进行门控。
 * </p>
 *
 * <h2>原始自定义形态学</h2>
 * <p>
 * 以下是有意设计的严格配置文件，并非标准的命名模式。它展示了直接组合的方式，而没有引入多余的公共指标：
 * </p>
 * 
 * <pre>{@code
 * Indicator<Num> body = new CandleBodyIndicator(series);
 * Indicator<Num> range = new CandleRangeIndicator(series);
 * Indicator<Num> upperShadow = new UpperShadowIndicator(series);
 * Indicator<Num> lowerShadow = new LowerShadowIndicator(series);
 * Indicator<Num> halfRange = BinaryOperationIndicator.product(range, 0.5);
 * Indicator<Num> tenthRange = BinaryOperationIndicator.product(range, 0.1);
 * Rule customMorphology = new OverIndicatorRule(body, halfRange).and(new UnderIndicatorRule(upperShadow, tenthRange))
 *         .and(new UnderIndicatorRule(lowerShadow, tenthRange));
 * }</pre>
 */
package org.ta4j.core.indicators.candles;
