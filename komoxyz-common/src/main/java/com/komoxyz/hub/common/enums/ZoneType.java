package com.komoxyz.hub.common.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * {@code Zone.type} 的取值。
 *
 * <p>与 {@link ProviderType} <b>不可互换</b>：本枚举有 {@code iso-24730} / {@code none}，
 * 没有 {@code gps} / {@code virtual}。合并成一个枚举会直接放行 {@code Zone.type=gps}
 * 这种规范不允许的数据。
 */
public enum ZoneType {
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

    ZoneType(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static ZoneType from(String value) {
        for (ZoneType type : values()) {
            if (type.wire.equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown zone type: " + value);
    }
}
