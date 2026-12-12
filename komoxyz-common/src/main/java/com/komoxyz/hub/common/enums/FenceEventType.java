package com.komoxyz.hub.common.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** {@code FenceEvent.event_type} 的取值。规范只有进入/离开两种，没有 "inside"/"staying"。 */
public enum FenceEventType {
    REGION_ENTRY("region_entry"),
    REGION_EXIT("region_exit");

    private final String wire;

    FenceEventType(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static FenceEventType from(String value) {
        for (FenceEventType type : values()) {
            if (type.wire.equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown fence event type: " + value);
    }
}
