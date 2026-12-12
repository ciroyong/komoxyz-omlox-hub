package com.komoxyz.hub.common.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * {@code CollisionEvent.collision_type} 的取值：开始 / 持续 / 结束三态。
 *
 * <p>持续态 {@code colliding} 是周期性重发的，订阅方不能把它当"又开始了一次碰撞"。
 */
public enum CollisionEventType {
    COLLISION_START("collision_start"),
    COLLIDING("colliding"),
    COLLISION_END("collision_end");

    private final String wire;

    CollisionEventType(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static CollisionEventType from(String value) {
        for (CollisionEventType type : values()) {
            if (type.wire.equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown collision event type: " + value);
    }
}
