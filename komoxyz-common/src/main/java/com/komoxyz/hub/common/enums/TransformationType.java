package com.komoxyz.hub.common.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * {@code Zone.transformation_type} 的取值。
 *
 * <p>四种取值对应<b>四套不同的数学</b>，不是"配置差异"：
 * {@code gcp} 仿射/最小二乘、{@code benchmark} 投影+旋转+缩放、
 * {@code proximity} 不做变换（读到即在此）、{@code none} 直通。
 */
public enum TransformationType {
    GCP("gcp"),
    PROXIMITY("proximity"),
    BENCHMARK("benchmark"),
    NONE("none");

    private final String wire;

    TransformationType(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static TransformationType from(String value) {
        for (TransformationType type : values()) {
            if (type.wire.equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown transformation type: " + value);
    }
}
