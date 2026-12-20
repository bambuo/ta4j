/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.research;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.RandomAccess;

/**
 * 内部面向引擎的视图，一个 {@link ParameterDomain}：一个O(1)索引化的规范值列表，加上用于数字维度的可选连续投影边界。
 *
 * <p>
 * 规范值对于每个引擎都是按照相同的规则生成的，因此网格迭代、遗传突变和群体投影都会产生相同的逻辑点的完全相同的规范字符串。
 * </p>
 */
final class DomainSpec {

    /**
     * 当 decimal 域的步长低于范围内最大幅度的 ULP 时，预先枚举的声明位置数上限：超过此限制，则声明域将被拒绝，而不是生成一个巨大的不同值列表。
     */
    private static final int COLLAPSE_VERIFICATION_LIMIT = 100_000;

    private final String name;
    private final List<String> values;
    private final int cardinality;
    private final boolean numeric;
    private final double lowerBound;
    private final double upperBound;
    private final double step;

    /**
     * 在统一的十进制领域中，严格增加不同的双倍值，与 {@link #values} 保持一致；对于其他领域，则采用 {@code null}。
     */
    private final double[] distinctGrid;

    private DomainSpec(String name, List<String> values, int cardinality, boolean numeric, double lowerBound,
            double upperBound, double step, double[] distinctGrid) {
        this.name = name;
        this.values = values;
        this.cardinality = cardinality;
        this.numeric = numeric;
        this.lowerBound = lowerBound;
        this.upperBound = upperBound;
        this.step = step;
        this.distinctGrid = distinctGrid;
    }

    static DomainSpec of(ParameterResearch.ParameterDomain domain) {
        if (domain instanceof ParameterResearch.ParameterDomain.IntegerDomain d) {
            long count = ((long) d.to() - d.from()) / d.step() + 1L;
            int cardinality = checkedCardinality(d.name(), count);
            List<String> values = new IndexedValues(cardinality, index -> {
                return String.valueOf(d.from() + (long) index * d.step());
            });
            return new DomainSpec(d.name(), values, cardinality, true, d.from(), d.to(), d.step(), null);
        }
        if (domain instanceof ParameterResearch.ParameterDomain.DecimalDomain d) {
            // 精确的十进制字符串算术：双精度数的除法会在非二进制范围内导致比例计算不准确，并且可能会增加或减少声明的结束位置。BigDecimal.valueOf
            // 通过双精度数的标准十进制字符串进行解析，因此跨度和平移就是精确声明的数值。
            // 小数位数；商是一个二进制有理数，其精确值至少为 2^-107，因此 50 位小数位数绝不会造成舍入误差。
            BigDecimal span = BigDecimal.valueOf(d.to()).subtract(BigDecimal.valueOf(d.from()));
            BigDecimal ratio = span.divide(BigDecimal.valueOf(d.step()), new MathContext(50, RoundingMode.FLOOR));
            // Floor first：非整数比例在持仓数量仍然合法的情况下，可以超过限制（例如，0..2147483646.5，以 1 为步长，正好等于整数
            // MAX_VALUE 的值）。
            BigDecimal floored = ratio.setScale(0, RoundingMode.FLOOR);
            if (floored.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE - 1L)) > 0) {
                throw new IllegalArgumentException("Domain '" + d.name() + "' declares more than " + Integer.MAX_VALUE
                        + " values which exceeds the per-domain limit of " + Integer.MAX_VALUE);
            }
            long count = floored.longValueExact() + 1L;
            int cardinality = checkedCardinality(d.name(), count);
            // 每当该步骤的幅度低于 ULP 时，在范围的最大幅度下，连续申报的持仓可以合并为同一个双数（介于半 ULP 和 1 ULP
            // 之间的步骤仍然可以合并持仓对）。应仔细枚举不同的规范值，以确保报告的基数与可取值相匹配。
            // 实际评估时，要确保搜索空间耗尽的情况得到正确处理。
            if (d.step() < Math.ulp(Math.max(Math.abs(d.from()), Math.abs(d.to())))) {
                if (cardinality > COLLAPSE_VERIFICATION_LIMIT) {
                    throw new IllegalArgumentException("Domain '" + d.name() + "' declares " + cardinality
                            + " values at a step below ULP precision; double arithmetic cannot represent "
                            + "the declared positions distinctly");
                }
                List<String> distinct = new ArrayList<>(cardinality);
                // 以下生成的重复项会保持单调递增，并且重复项会与其规范字符串合并，因此保留的网格会严格递增，并与`distinct`对齐。
                double[] grid = new double[cardinality];
                int gridSize = 0;
                String previous = null;
                for (int index = 0; index < cardinality; index++) {
                    double value = BigDecimal.valueOf(d.from())
                            .add(BigDecimal.valueOf(d.step()).multiply(BigDecimal.valueOf(index)))
                            .doubleValue();
                    String canonical = ParameterResearch.canonicalDecimal(Math.min(value, d.to()));
                    if (!canonical.equals(previous)) {
                        distinct.add(canonical);
                        grid[gridSize++] = value;
                        previous = canonical;
                    }
                }
                return new DomainSpec(d.name(), distinct, distinct.size(), true, d.from(), d.to(), d.step(),
                        Arrays.copyOf(grid, gridSize));
            }
            List<String> values = new IndexedValues(cardinality, index -> {
                double value = BigDecimal.valueOf(d.from())
                        .add(BigDecimal.valueOf(d.step()).multiply(BigDecimal.valueOf(index)))
                        .doubleValue();
                return ParameterResearch.canonicalDecimal(Math.min(value, d.to()));
            });
            return new DomainSpec(d.name(), values, cardinality, true, d.from(), d.to(), d.step(), null);
        }
        if (domain instanceof ParameterResearch.ParameterDomain.BooleanDomain d) {
            return new DomainSpec(d.name(), List.of("false", "true"), 2, false, Double.NaN, Double.NaN, Double.NaN,
                    null);
        }
        if (domain instanceof ParameterResearch.ParameterDomain.CategoricalDomain d) {
            return new DomainSpec(d.name(), d.values(), d.values().size(), false, Double.NaN, Double.NaN, Double.NaN,
                    null);
        }
        throw new IllegalArgumentException("Unsupported parameter domain: " + domain.getClass().getName());
    }

    private static int checkedCardinality(String name, long count) {
        if (count > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Domain '" + name + "' has " + count
                    + " values which exceeds the per-domain limit of " + Integer.MAX_VALUE);
        }
        return (int) count;
    }

    /**
     * @return 参数名
     */
    String name() {
        return name;
    }

    /**
     * @return O(1)索引的规范值列表
     */
    List<String> values() {
        return values;
    }

    /**
     * @return 规范值的数量
     */
    int cardinality() {
        return cardinality;
    }

    /**
     * @param index 价值索引
     * @return 索引处的标准值
     */
    String valueAt(int index) {
        return values.get(index);
    }

    /**
     * @return 这个维度是一个有序的整数域还是小数域
     */
    boolean numeric() {
        return numeric;
    }

    /**
     * @return 连续的下限，或者当不是数字时，表示为 {@code NaN}
     */
    double lowerBound() {
        return lowerBound;
    }

    /**
     * @return 连续的上限，或者当不是数字时表示为 {@code NaN}
     */
    double upperBound() {
        return upperBound;
    }

    /**
     * 返回指定索引值的连续网格点：当域塌陷到 ULP 位置以下时，返回合并后的独立双值；否则返回
     * {@code lowerBound + index * step}。
     *
     * @param index {@code [0, cardinality)} 中的值索引
     * @return 网格点的连续位置。
     */
    double gridPointAt(int index) {
        return distinctGrid != null ? distinctGrid[index] : lowerBound + index * step;
    }

    /**
     * @return 连续的网格步长，或者当不是数字时表示为 {@code NaN}
     */
    double step() {
        return step;
    }

    /**
     * 将连续的位置投影到离散的网格上：即最近的网格点的索引，该索引被限制在特定的范围内。对于那些以十进制表示的领域，其声明的位置会整合为不同的双数，因此投影结果遵循这些整合后的双数值，而不是声明的步长网格，这样群体坐标就能映射到实际被评估的数值上。
     *
     * @param position 连续持仓
     * @return {@code [0, cardinality)} 中的网格索引
     */
    int projectIndex(double position) {
        if (distinctGrid != null) {
            int index = Arrays.binarySearch(distinctGrid, position);
            if (index >= 0) {
                return index;
            }
            index = -index - 1;
            if (index <= 0) {
                return 0;
            }
            if (index >= distinctGrid.length) {
                return distinctGrid.length - 1;
            }
            return position - distinctGrid[index - 1] <= distinctGrid[index] - position ? index - 1 : index;
        }
        // 在缩小为整数之前，先将其偏移量缩到双空格大小：这种类型转换会截断由 Math.round 方法生成的饱和长整数的低 32
        // 位，这对于极端数值来说是必要的，因为这样可以将异常值坐标映射到错误符号的边界索引上。
        double offset = (position - lowerBound) / step;
        if (Double.isNaN(offset) || offset <= 0.0) {
            return 0;
        }
        if (offset >= cardinality - 1L) {
            return cardinality - 1;
        }
        return (int) Math.round(offset);
    }

    /**
     * 对计算出的规范值的O(1)随机访问视图
     */
    private static final class IndexedValues extends AbstractList<String> implements RandomAccess {

        private final int size;
        private final java.util.function.IntFunction<String> generator;

        private IndexedValues(int size, java.util.function.IntFunction<String> generator) {
            this.size = size;
            this.generator = generator;
        }

        @Override
        public String get(int index) {
            if (index < 0 || index >= size) {
                throw new IndexOutOfBoundsException("index out of range: " + index);
            }
            return generator.apply(index);
        }

        @Override
        public int size() {
            return size;
        }
    }
}
