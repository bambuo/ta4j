/*
 * SPDX-License-Identifier: MIT
 */
package org.ta4j.core.indicators.forecast.state;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import org.ta4j.core.criteria.ReturnRepresentation;
import org.ta4j.core.num.Num;

/**
 * 名为“表示绑定特征提取器”，用于回归时刻模型。
 *
 * <p>
 * 数值是原始的，未经缩放。距离和回归消费者仍需负责拟合和应用他们自己的仅训练标准。
 *
 * @since 0.23.1
 */
public final class ForecastFeatureExtractors {

    private ForecastFeatureExtractors() {
    }

    /**
     * 提取自 {@code [mean, volatility]}。
     *
     * @param representation 要求使用的收益率表示方式
     * @param <S>            状态类型
     * @return 双特征提取器
     * @since 0.23.1
     */
    public static <S extends ReturnMomentState> ForecastFeatureExtractor<S> meanVolatility(
            ReturnRepresentation representation) {
        String returnUnit = unit(representation);
        return extractor("return-moments/mean-volatility", representation,
                List.of(new ForecastFeatureSchema.Feature("mean", returnUnit),
                        new ForecastFeatureSchema.Feature("volatility", returnUnit)),
                List.of(ReturnMoments::mean, ReturnMoments::volatility));
    }

    /**
     * 提取自 {@code [drift, volatility]}。
     *
     * @param representation 要求使用的收益率表示方式
     * @param <S>            状态类型
     * @return 双特征提取器
     * @since 0.23.1
     */
    public static <S extends ReturnMomentState> ForecastFeatureExtractor<S> driftVolatility(
            ReturnRepresentation representation) {
        String returnUnit = unit(representation);
        return extractor("return-moments/drift-volatility", representation,
                List.of(new ForecastFeatureSchema.Feature("drift", returnUnit),
                        new ForecastFeatureSchema.Feature("volatility", returnUnit)),
                List.of(ReturnMoments::drift, ReturnMoments::volatility));
    }

    /**
     * 提取 {@code [mean, drift, variance]}，但不复制分散度。
     *
     * @param representation 要求使用的收益率表示方式
     * @param <S>            状态类型
     * @return 三特征提取器
     * @since 0.23.1
     */
    public static <S extends ReturnMomentState> ForecastFeatureExtractor<S> meanDriftVariance(
            ReturnRepresentation representation) {
        String returnUnit = unit(representation);
        return extractor("return-moments/mean-drift-variance", representation,
                List.of(new ForecastFeatureSchema.Feature("mean", returnUnit),
                        new ForecastFeatureSchema.Feature("drift", returnUnit),
                        new ForecastFeatureSchema.Feature("variance", returnUnit + "^2")),
                List.of(ReturnMoments::mean, ReturnMoments::drift, ReturnMoments::variance));
    }

    /**
     * 提取粗波动度的默认形态 {@code [mean, volatility, roughness_hurst, vol_of_vol]}。
     *
     * <p>
     * 收益率位置和波动率使用原始对数收益率单位来表示。Hurst 系数和波动率指标是无量纲的，因为波动率指标是通过对数波动率代理来衡量的。
     *
     * @return 四特征波动率提取器
     * @since 0.23.1
     */
    public static ForecastFeatureExtractor<RoughVolatilityForecastState> roughVolatility() {
        ForecastFeatureSchema schema = new ForecastFeatureSchema("rough-volatility/default", 1,
                ReturnRepresentation.LOG,
                List.of(new ForecastFeatureSchema.Feature("mean", "log-return"),
                        new ForecastFeatureSchema.Feature("volatility", "log-return"),
                        new ForecastFeatureSchema.Feature("roughness_hurst", "dimensionless"),
                        new ForecastFeatureSchema.Feature("vol_of_vol", "dimensionless")));
        return new ForecastFeatureExtractor<>() {
            @Override
            public ForecastFeatureSchema schema() {
                return schema;
            }

            @Override
            public void extractInto(RoughVolatilityForecastState state, double[] target, int offset) {
                RoughVolatilityForecastState value = Objects.requireNonNull(state, "state must not be null");
                double[] destination = Objects.requireNonNull(target, "target must not be null");
                ReturnMoments moments = value.moments();
                if (!moments.isStable() || moments.representation() != ReturnRepresentation.LOG) {
                    throw new IllegalArgumentException("state must contain stable log-return moments");
                }
                if (offset < 0 || offset > destination.length - schema.dimension()) {
                    throw new IndexOutOfBoundsException("target does not have room for the schema at offset");
                }
                destination[offset] = finiteDouble(moments.mean(), "mean");
                destination[offset + 1] = finiteDouble(moments.volatility(), "volatility");
                destination[offset + 2] = finiteDouble(value.roughnessHurst(), "roughness_hurst");
                destination[offset + 3] = finiteDouble(value.volOfVol(), "vol_of_vol");
            }
        };
    }

    /**
     * 提取在线变化点默认形状
     * {@code [mean, volatility, recent_change_probability, most_likely_run_length]}。
     *
     * <p>
     * 收益率位置和波动率使用原始对数收益率单位来表示。最近的变化概率以 {@code [0, 1]} 为单位，而最可能的运行长度则以观测值为单位进行测量。
     *
     * <p>
     * 此便利性与默认的近期变更窗口的五个元素相关联。使用 {@link #changePoint(int)} 可以配置不同的估计器。
     *
     * @return 第五个窗口的四特征在线变化点提取器
     * @since 0.23.1
     */
    public static ForecastFeatureExtractor<OnlineChangePointForecastState> changePoint() {
        return changePoint(5);
    }

    /**
     * 提取特定最近变化窗口中的在线变化点形态。 该提取器会拒绝使用不同窗口生成的状态，因此保留下来的特征行无法混合不兼容的概率含义。
     *
     * @param recentChangeWindow 由概率特征表示的包含性运行长度边界。
     * @return 与窗口绑定的四特征在线变化点提取器
     * @since 0.23.1
     */
    public static ForecastFeatureExtractor<OnlineChangePointForecastState> changePoint(int recentChangeWindow) {
        if (recentChangeWindow < 1) {
            throw new IllegalArgumentException("recentChangeWindow must be >= 1");
        }
        String schemaId = recentChangeWindow == 5 ? "change-point/default"
                : "change-point/recent-change/" + recentChangeWindow;
        ForecastFeatureSchema schema = new ForecastFeatureSchema(schemaId, 1, ReturnRepresentation.LOG,
                List.of(new ForecastFeatureSchema.Feature("mean", "log-return"),
                        new ForecastFeatureSchema.Feature("volatility", "log-return"),
                        new ForecastFeatureSchema.Feature("recent_change_probability", "probability"),
                        new ForecastFeatureSchema.Feature("most_likely_run_length", "observations")));
        return new ForecastFeatureExtractor<>() {
            @Override
            public ForecastFeatureSchema schema() {
                return schema;
            }

            @Override
            public void extractInto(OnlineChangePointForecastState state, double[] target, int offset) {
                OnlineChangePointForecastState value = Objects.requireNonNull(state, "state must not be null");
                double[] destination = Objects.requireNonNull(target, "target must not be null");
                ReturnMoments moments = value.moments();
                if (!moments.isStable() || moments.representation() != ReturnRepresentation.LOG) {
                    throw new IllegalArgumentException("state must contain stable log-return moments");
                }
                if (value.recentChangeWindow() != recentChangeWindow) {
                    throw new IllegalArgumentException("state recent-change window must match the feature schema");
                }
                if (offset < 0 || offset > destination.length - schema.dimension()) {
                    throw new IndexOutOfBoundsException("target does not have room for the schema at offset");
                }
                destination[offset] = finiteDouble(moments.mean(), "mean");
                destination[offset + 1] = finiteDouble(moments.volatility(), "volatility");
                destination[offset + 2] = finiteDouble(value.recentChangeProbability(), "recent_change_probability");
                destination[offset + 3] = value.mostLikelyRunLength();
            }
        };
    }

    private static <S extends ReturnMomentState> ForecastFeatureExtractor<S> extractor(String id,
            ReturnRepresentation representation, List<ForecastFeatureSchema.Feature> features,
            List<Function<ReturnMoments, Num>> resolvers) {
        ReturnRepresentation requiredRepresentation = Objects.requireNonNull(representation,
                "representation must not be null");
        ForecastFeatureSchema schema = new ForecastFeatureSchema(id, 1, requiredRepresentation, features);
        List<Function<ReturnMoments, Num>> valueResolvers = List.copyOf(resolvers);
        return new ForecastFeatureExtractor<>() {
            @Override
            public ForecastFeatureSchema schema() {
                return schema;
            }

            @Override
            public void extractInto(S state, double[] target, int offset) {
                S value = Objects.requireNonNull(state, "state must not be null");
                double[] destination = Objects.requireNonNull(target, "target must not be null");
                ReturnMoments moments = value.moments();
                if (moments == null || !moments.isStable()) {
                    throw new IllegalArgumentException("state must be stable");
                }
                if (moments.representation() != requiredRepresentation) {
                    throw new IllegalArgumentException("state representation must match schema representation");
                }
                if (offset < 0 || offset > destination.length - schema.dimension()) {
                    throw new IndexOutOfBoundsException("target does not have room for the schema at offset");
                }
                for (int i = 0; i < valueResolvers.size(); i++) {
                    destination[offset + i] = finiteDouble(valueResolvers.get(i).apply(moments),
                            schema.features().get(i).name());
                }
            }
        };
    }

    private static double finiteDouble(Num value, String fieldName) {
        Num number = Objects.requireNonNull(value, fieldName + " must not be null");
        if (!Num.isFinite(number)) {
            throw new IllegalArgumentException(fieldName + " must be finite");
        }
        double primitive = number.doubleValue();
        if (!Double.isFinite(primitive)) {
            throw new IllegalArgumentException(fieldName + " cannot be represented as a finite double");
        }
        if (primitive == 0d && !number.isZero()) {
            throw new IllegalArgumentException(fieldName + " underflows primitive double precision");
        }
        return primitive;
    }

    private static String unit(ReturnRepresentation representation) {
        return switch (Objects.requireNonNull(representation, "representation must not be null")) {
        case LOG -> "log-return";
        case DECIMAL -> "decimal-return";
        case PERCENTAGE -> "percentage-points";
        case MULTIPLICATIVE -> "multiplicative-return";
        };
    }
}
