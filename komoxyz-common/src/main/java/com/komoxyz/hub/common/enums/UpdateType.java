package com.komoxyz.hub.common.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** {@code HealthSource.last_update_type} 的取值：数据是通过哪个通道进来的。 */
public enum UpdateType {
    WS("ws"),
    REST("rest"),
    MQTT("mqtt"),
    ISO_24730("iso-24730"),
    CISCO("cisco"),
    UNKNOWN("unknown");

    private final String wire;

    UpdateType(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static UpdateType from(String value) {
        for (UpdateType type : values()) {
            if (type.wire.equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown update type: " + value);
    }
}
