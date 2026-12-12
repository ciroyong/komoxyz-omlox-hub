package com.komoxyz.hub.common.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * {@code Trackable.type} 的取值：只有 {@code omlox} 与 {@code virtual}。
 *
 * <p><b>业务类型（人 / 车 / 资产）放 {@code Trackable.properties}，不要扩展本枚举。</b>
 * {@code virtual} 的语义是"没有物理唯一标识的逻辑身份"，不是"融合结果"。
 */
public enum TrackableType {
    OMLOX("omlox"),
    VIRTUAL("virtual");

    private final String wire;

    TrackableType(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static TrackableType from(String value) {
        for (TrackableType type : values()) {
            if (type.wire.equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown trackable type: " + value);
    }
}
