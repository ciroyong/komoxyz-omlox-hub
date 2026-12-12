package com.komoxyz.hub.common.rule.internal;

import com.komoxyz.hub.common.rule.LocationContext;

import java.util.function.Predicate;

/**
 * 把 AST 编译成 {@link Predicate}。
 *
 * <p>求值语义（规范未定义，这里是本实现的约定，必须文档化）：
 * <ul>
 *   <li>字段值为 {@code null} → 该比较结果为 {@code false}，不抛异常</li>
 *   <li>{@code !} 正常取反，所以 {@code !(accuracy < 1)} 在 accuracy 为 null 时是 {@code true}</li>
 *   <li>字符串比较区分大小写</li>
 *   <li>类型不匹配在解析期就报 400，不会走到这里</li>
 * </ul>
 */
public final class Evaluator {

    private Evaluator() {
    }

    public static Predicate<LocationContext> compile(String expression) {
        return evaluate(Parser.parse(expression));
    }

    private static Predicate<LocationContext> evaluate(Ast ast) {
        return switch (ast) {
            case Ast.Or or -> evaluate(or.left()).or(evaluate(or.right()));
            case Ast.And and -> evaluate(and.left()).and(evaluate(and.right()));
            case Ast.Not not -> evaluate(not.inner()).negate();
            case Ast.Compare compare -> ctx -> compare(compare, ctx);
            case Ast.In in -> ctx -> in(in, ctx);
            case Ast.Const constant -> ctx -> constant.value();
        };
    }

    private static boolean compare(Ast.Compare node, LocationContext ctx) {
        Object value = node.field().value(ctx);
        if (value == null) {
            return false;
        }
        Literal literal = node.literal();
        if (literal.numeric()) {
            double actual = ((Number) value).doubleValue();
            double expected = literal.asNumber();
            return switch (node.op()) {
                case "==" -> actual == expected;
                case "!=" -> actual != expected;
                case "<" -> actual < expected;
                case "<=" -> actual <= expected;
                case ">" -> actual > expected;
                case ">=" -> actual >= expected;
                default -> false;
            };
        }
        String actual = (String) value;
        return switch (node.op()) {
            case "==" -> actual.equals(literal.asString());
            case "!=" -> !actual.equals(literal.asString());
            default -> false;
        };
    }

    private static boolean in(Ast.In node, LocationContext ctx) {
        Object value = node.field().value(ctx);
        if (value == null) {
            return false;
        }
        for (Literal literal : node.literals()) {
            if (literal.numeric()) {
                if (((Number) value).doubleValue() == literal.asNumber()) {
                    return true;
                }
            } else if (literal.asString().equals(value)) {
                return true;
            }
        }
        return false;
    }
}
