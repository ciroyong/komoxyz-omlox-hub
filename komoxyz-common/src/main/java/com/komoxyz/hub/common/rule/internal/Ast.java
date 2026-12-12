package com.komoxyz.hub.common.rule.internal;

import java.util.List;

/**
 * 表达式抽象语法树。
 *
 * <p>sealed + 穷尽 switch：新增节点类型时 {@code Evaluator} 必须补齐，
 * 不会出现"新语法静默按 false 处理"。
 */
sealed interface Ast {

    record Or(Ast left, Ast right) implements Ast {
    }

    record And(Ast left, Ast right) implements Ast {
    }

    record Not(Ast inner) implements Ast {
    }

    record Compare(RuleField field, String op, Literal literal) implements Ast {
    }

    record In(RuleField field, List<Literal> literals) implements Ast {
    }

    /**
     * 常量布尔节点，只承载 {@code true} / {@code false} 字面量。
     *
     * <p>存在理由：规则集的兜底条目必须是恒真表达式（{@code mongo-init.js} 种子即
     * {@code {"expression":"true","priority":0}}），否则最后一条兜底规则无法表达，
     * 未命中任何规则的定位会变成"没有 provider"。
     */
    record Const(boolean value) implements Ast {
    }
}

/**
 * 字面量：数值统一存 {@link Double}（字段 floor 是整数也按数值比较），字符串存 {@link String}。
 *
 * <p>{@code numeric} 决定求值时走数值比较还是字符串比较，避免"3"与 3 混用。
 */
record Literal(Object value, boolean numeric) {

    static Literal ofNumber(double value) {
        return new Literal(value, true);
    }

    static Literal ofString(String value) {
        return new Literal(value, false);
    }

    double asNumber() {
        return ((Number) value).doubleValue();
    }

    String asString() {
        return (String) value;
    }
}
