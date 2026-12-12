package com.komoxyz.hub.common.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * {@code LocationProvider.type} / {@code Location.provider_type} 的取值。
 *
 * <p>注意与 {@link ZoneType} 是<b>两个独立枚举</b>：本枚举有 {@code gps} / {@code virtual}，
 * 没有 {@code iso-24730} / {@code none}。5G 等非标类型按规范填 {@code unknown}，
 * 真实类型写进 {@code properties.vendor_type}。
 */
public enum ProviderType {
    UWB("uwb"),
    GPS("gps"),
    WIFI("wifi"),
    RFID("rfid"),
    IBECON("ibeacon"),
    BLE_AOA("ble-aoa"),
    BLE_MESH("ble-mesh"),
    VIRTUAL("virtual"),
    UNKNOWN("unknown");

    private final String wire;

    ProviderType(String wire) {
        this.wire = wire;
    }

    /** 序列化为规范原样字符串，不能用 {@code ordinal()} 或常量名。 */
    @JsonValue
    public String wire() {
        return wire;
    }

    /**
     * 未知值直接抛异常：规范里 {@code type} 是封闭枚举，静默兜底成 {@code UNKNOWN}
     * 会让上游把拼错的类型当成合法数据写进库。
     */
    @JsonCreator
    public static ProviderType from(String value) {
        for (ProviderType type : values()) {
            if (type.wire.equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown provider type: " + value);
    }
}
