package com.komoxyz.hub.common.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * {@code JsonPatch.op} 的取值。
 *
 * <p>规范明确只支持三种：{@code add} / {@code remove} / {@code replace}。
 * RFC 6902 的 {@code test} / {@code move} / {@code copy} 在这里是非法的，
 * 不要为了"兼容"悄悄放行 —— 放行等于允许客户端做未经验证的状态迁移。
 */
public enum JsonPatchOp {
    ADD("add"),
    REMOVE("remove"),
    REPLACE("replace");

    private final String wire;

    JsonPatchOp(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static JsonPatchOp from(String value) {
        for (JsonPatchOp op : values()) {
            if (op.wire.equals(value)) {
                return op;
            }
        }
        throw new IllegalArgumentException("unknown json patch op: " + value);
    }
}
