package com.komoxyz.hub.common.rule.internal;

import com.komoxyz.hub.common.error.HubException;

import java.util.ArrayList;
import java.util.List;

/**
 * 递归下降解析器。
 *
 * <pre>
 * expr       := or
 * or         := and ( "||" and )*
 * and        := unary ( "&&" unary )*
 * unary      := "!" unary | primary
 * primary    := "(" expr ")" | "true" | "false" | comparison
 * comparison := field op literal | field "in" "[" literal ("," literal)* "]"
 * </pre>
 *
 * <p>类型检查放在解析期：{@code floor == 'x'} 这类"数值字段比字符串"的表达式
 * 直接 400，而不是运行时恒 false —— 后者会让运维以为规则生效了。
 */
final class Parser {

    private final List<Token> tokens;
    private int position;

    private Parser(List<Token> tokens) {
        this.tokens = tokens;
    }

    static Ast parse(String expression) {
        if (expression == null || expression.isBlank()) {
            throw HubException.badRequest("expression must not be blank");
        }
        Parser parser = new Parser(new Lexer(expression).tokenize());
        Ast ast = parser.parseOr();
        parser.expect(Token.Type.EOF, "end of expression");
        return ast;
    }

    private Ast parseOr() {
        Ast left = parseAnd();
        while (peek().type() == Token.Type.OR) {
            next();
            left = new Ast.Or(left, parseAnd());
        }
        return left;
    }

    private Ast parseAnd() {
        Ast left = parseUnary();
        while (peek().type() == Token.Type.AND) {
            next();
            left = new Ast.And(left, parseUnary());
        }
        return left;
    }

    private Ast parseUnary() {
        if (peek().type() == Token.Type.NOT) {
            next();
            return new Ast.Not(parseUnary());
        }
        return parsePrimary();
    }

    private Ast parsePrimary() {
        Token token = peek();
        if (token.type() == Token.Type.LPAREN) {
            next();
            Ast inner = parseOr();
            expect(Token.Type.RPAREN, "')'");
            return inner;
        }
        // 布尔字面量是合法表达式而非合法"比较右值"：兜底规则 {"expression":"true"}
        // 只在 primary 位置出现，因此不接受 accuracy == true 这类写法。
        if (token.type() == Token.Type.BOOL) {
            next();
            return new Ast.Const(Boolean.parseBoolean(token.text()));
        }
        return parseComparison();
    }

    private Ast parseComparison() {
        Token fieldToken = peek();
        if (fieldToken.type() != Token.Type.IDENT) {
            throw invalid(fieldToken, "expected a field name");
        }
        RuleField field = RuleField.of(fieldToken.text());
        if (field == null) {
            throw invalid(fieldToken, "unknown field '" + fieldToken.text()
                    + "' (allowed: accuracy, provider_id, type, source, floor, speed, timestamp_diff)");
        }
        next();

        // 与 AND/OR/NOT 一致，in 也不区分大小写
        if (peek().type() == Token.Type.IDENT && "in".equalsIgnoreCase(peek().text())) {
            return parseIn(field);
        }

        Token opToken = peek();
        if (opToken.type() != Token.Type.OP) {
            throw invalid(opToken, "expected a comparison operator");
        }
        next();
        Literal literal = parseLiteral(field, opToken.text());
        if (!literal.numeric()) {
            if (!"==".equals(opToken.text()) && !"!=".equals(opToken.text())) {
                throw invalid(opToken, "operator '" + opToken.text() + "' is not supported for string field '"
                        + field.wire() + "'");
            }
        }
        return new Ast.Compare(field, opToken.text(), literal);
    }

    private Ast parseIn(RuleField field) {
        Token inToken = next(); // 'in'
        expect(Token.Type.LBRACKET, "'['");
        List<Literal> literals = new ArrayList<>();
        if (peek().type() != Token.Type.RBRACKET) {
            literals.add(parseLiteral(field, inToken.text()));
            while (peek().type() == Token.Type.COMMA) {
                next();
                literals.add(parseLiteral(field, inToken.text()));
            }
        }
        expect(Token.Type.RBRACKET, "']'");
        if (literals.isEmpty()) {
            throw invalid(inToken, "'in' requires at least one value");
        }
        return new Ast.In(field, List.copyOf(literals));
    }

    private Literal parseLiteral(RuleField field, String context) {
        Token token = peek();
        return switch (token.type()) {
            case NUMBER -> {
                next();
                requireNumericField(field, token);
                try {
                    yield Literal.ofNumber(Double.parseDouble(token.text()));
                } catch (NumberFormatException e) {
                    throw invalid(token, "malformed number '" + token.text() + "'");
                }
            }
            case STRING -> {
                next();
                requireStringField(field, token);
                yield Literal.ofString(token.text());
            }
            case BOOL -> throw invalid(token,
                    "boolean literals are only allowed as a standalone expression, not as a value for operator '"
                            + context + "'");
            default -> throw invalid(token, "expected a literal value");
        };
    }

    private void requireNumericField(RuleField field, Token token) {
        if (field.kind() != RuleField.Kind.NUMERIC) {
            throw invalid(token, "field '" + field.wire() + "' is a string field and cannot be compared with a number");
        }
    }

    private void requireStringField(RuleField field, Token token) {
        if (field.kind() != RuleField.Kind.STRING) {
            throw invalid(token, "field '" + field.wire() + "' is a numeric field and cannot be compared with a string");
        }
    }

    private Token peek() {
        return tokens.get(position);
    }

    private Token next() {
        return tokens.get(position++);
    }

    private void expect(Token.Type type, String description) {
        Token token = peek();
        if (token.type() != type) {
            throw invalid(token, "expected " + description + " but found '" + token.text() + "'");
        }
        position++;
    }

    private HubException invalid(Token token, String message) {
        return HubException.badRequest("invalid expression at position " + token.position() + ": " + message);
    }
}
