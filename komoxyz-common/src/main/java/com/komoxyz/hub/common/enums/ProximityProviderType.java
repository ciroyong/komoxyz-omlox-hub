package com.komoxyz.hub.common.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * {@code Proximity.provider_type} 的取值。
 *
 * <p>是接近型系统的真子集：只有 RFID / iBeacon / virtual / unknown，
 * 没有 UWB / WiFi / BLE-AoA —— 那些系统上报的是带坐标的 {@code Location}，不是 {@code Proximity}。
 */
public enum ProximityProviderType {
    RFID("rfid"),
    IBECON("ibeacon"),
    VIRTUAL("virtual"),
    UNKNOWN("unknown");

    private final String wire;

    ProximityProviderType(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static ProximityProviderType from(String value) {
        for (ProximityProviderType type : values()) {
            if (type.wire.equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown proximity provider type: " + value);
    }
}
