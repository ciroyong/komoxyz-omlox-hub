package com.komoxyz.hub.common.rule.internal;

import com.komoxyz.hub.common.rule.LocationContext;

/**
 * 表达式中允许出现的 7 个字段，以及它们的取值与类型。
 *
 * <p>封闭枚举而不是字符串表：字段名拼错必须在编译期（解析期）就报 400，
 * 不能等到运行时静默返回 false。
 */
public enum RuleField {
    ACCURACY("accuracy", Kind.NUMERIC),
    PROVIDER_ID("provider_id", Kind.STRING),
    TYPE("type", Kind.STRING),
    SOURCE("source", Kind.STRING),
    FLOOR("floor", Kind.NUMERIC),
    SPEED("speed", Kind.NUMERIC),
    TIMESTAMP_DIFF("timestamp_diff", Kind.NUMERIC);

    public enum Kind {
        NUMERIC, STRING
    }

    private final String wire;
    private final Kind kind;

    RuleField(String wire, Kind kind) {
        this.wire = wire;
        this.kind = kind;
    }

    public String wire() {
        return wire;
    }

    public Kind kind() {
        return kind;
    }

    /** 取字段值；缺值为 {@code null}（求值语义见 {@code Evaluator}）。 */
    public Object value(LocationContext ctx) {
        return switch (this) {
            case ACCURACY -> ctx.accuracy();
            case PROVIDER_ID -> ctx.providerId();
            case TYPE -> ctx.type();
            case SOURCE -> ctx.source();
            case FLOOR -> ctx.floor();
            case SPEED -> ctx.speed();
            case TIMESTAMP_DIFF -> ctx.timestampDiff();
        };
    }

    public static RuleField of(String name) {
        for (RuleField field : values()) {
            if (field.wire.equals(name)) {
                return field;
            }
        }
        return null;
    }
}
