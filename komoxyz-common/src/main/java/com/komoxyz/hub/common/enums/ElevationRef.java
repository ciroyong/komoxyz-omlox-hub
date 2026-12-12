package com.komoxyz.hub.common.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * {@code Fence.elevation_ref} / {@code Location.elevation_ref} 的取值。
 *
 * <p>规范原文：若存在，只能是 {@code floor} 或 {@code wgs84}。它决定 z 分量的解释方式，
 * 填错会让三维围栏判定整体偏移一个楼层。
 */
public enum ElevationRef {
    FLOOR("floor"),
    WGS84("wgs84");

    private final String wire;

    ElevationRef(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static ElevationRef from(String value) {
        for (ElevationRef ref : values()) {
            if (ref.wire.equals(value)) {
                return ref;
            }
        }
        throw new IllegalArgumentException("unknown elevation ref: " + value);
    }
}
