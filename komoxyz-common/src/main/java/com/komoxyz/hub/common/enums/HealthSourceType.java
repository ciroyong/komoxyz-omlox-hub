package com.komoxyz.hub.common.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * {@code HealthSource.type} 的取值，与 {@link ZoneType} 同集（含 {@code iso-24730} / {@code none}）。
 *
 * <p>独立枚举而不是复用 {@code ZoneType}：两者语义不同（一个是标定域类型，一个是数据源类型），
 * 规范将来说不定只改一边，绑死会连带出错。
 */
public enum HealthSourceType {
    UWB("uwb"),
    WIFI("wifi"),
    RFID("rfid"),
    IBECON("ibeacon"),
    BLE_AOA("ble-aoa"),
    BLE_MESH("ble-mesh"),
    ISO_24730("iso-24730"),
    UNKNOWN("unknown"),
    NONE("none");

    private final String wire;

    HealthSourceType(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static HealthSourceType from(String value) {
        for (HealthSourceType type : values()) {
            if (type.wire.equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown health source type: " + value);
    }
}
