package com.komoxyz.hub.common.rule.internal;

import com.komoxyz.hub.common.error.HubException;

import java.util.ArrayList;
import java.util.List;

/**
 * 手写词法分析器。
 *
 * <p>为什么不用 {@code ScriptEngine} / SpEL / OGNL：表达式来自 HTTP 请求体，
 * 任何通用求值引擎都是远程代码执行面。这里只认有限 token，且不接受函数调用、
 * 分号、赋值等任何额外语法。
 */
final class Lexer {

    private final String source;
    private int index;

    Lexer(String source) {
        this.source = source;
    }

    List<Token> tokenize() {
        List<Token> tokens = new ArrayList<>();
        while (true) {
            skipWhitespace();
            if (index >= source.length()) {
                tokens.add(new Token(Token.Type.EOF, "", index + 1));
                return tokens;
            }
            int start = index;
            char c = source.charAt(index);
            switch (c) {
                case '(' -> tokens.add(single(Token.Type.LPAREN, start));
                case ')' -> tokens.add(single(Token.Type.RPAREN, start));
                case '[' -> tokens.add(single(Token.Type.LBRACKET, start));
                case ']' -> tokens.add(single(Token.Type.RBRACKET, start));
                case ',' -> tokens.add(single(Token.Type.COMMA, start));
                // 双字符运算符必须消费两个字符：expect() 只前进一步，
                // 如果只调用一次，第二个字符会被下一轮循环再当成新 token（&& 会变成两个 AND）
                case '&' -> {
                    expect('&');
                    expect('&');
                    tokens.add(new Token(Token.Type.AND, "&&", start + 1));
                }
                case '|' -> {
                    expect('|');
                    expect('|');
                    tokens.add(new Token(Token.Type.OR, "||", start + 1));
                }
                case '!' -> {
                    if (peek(1) == '=') {
                        index += 2;
                        tokens.add(new Token(Token.Type.OP, "!=", start + 1));
                    } else {
                        index++;
                        tokens.add(new Token(Token.Type.NOT, "!", start + 1));
                    }
                }
                case '=' -> {
                    // omlox 规范的 LocatingRule 示例是单等号（"type = 'uwb'"），
                    // 一律规范化成 "=="：下游只认一种相等写法，不会出现
                    // "= 与 == 语义不同"这种长期歧义。
                    index++;
                    if (peek(0) == '=') {
                        index++;
                    }
                    tokens.add(new Token(Token.Type.OP, "==", start + 1));
                }
                case '<', '>' -> {
                    index++;
                    if (peek(0) == '=') {
                        index++;
                        tokens.add(new Token(Token.Type.OP, c + "=", start + 1));
                    } else {
                        tokens.add(new Token(Token.Type.OP, String.valueOf(c), start + 1));
                    }
                }
                case '\'', '"' -> tokens.add(string(c, start));
                default -> {
                    if (Character.isDigit(c) || (c == '-' && Character.isDigit(peek(1)))) {
                        tokens.add(number(start));
                    } else if (Character.isLetter(c) || c == '_') {
                        tokens.add(identifier(start));
                    } else {
                        throw error("unexpected character '" + c + "'", start);
                    }
                }
            }
        }
    }

    private void skipWhitespace() {
        while (index < source.length() && Character.isWhitespace(source.charAt(index))) {
            index++;
        }
    }

    private Token single(Token.Type type, int start) {
        index++;
        return new Token(type, String.valueOf(source.charAt(start)), start + 1);
    }

    private void expect(char expected) {
        if (index >= source.length() || source.charAt(index) != expected) {
            throw error("expected '" + expected + "'", index);
        }
        index++;
    }

    private char peek(int offset) {
        int i = index + offset;
        return i < source.length() ? source.charAt(i) : '\0';
    }

    private Token string(char quote, int start) {
        StringBuilder sb = new StringBuilder();
        index++;
        while (index < source.length()) {
            char c = source.charAt(index);
            if (c == '\\' && index + 1 < source.length()) {
                char escaped = source.charAt(++index);
                sb.append(escaped == 'n' ? '\n' : escaped == 't' ? '\t' : escaped);
                index++;
                continue;
            }
            if (c == quote) {
                index++;
                return new Token(Token.Type.STRING, sb.toString(), start + 1);
            }
            sb.append(c);
            index++;
        }
        throw error("unterminated string literal", start);
    }

    private Token number(int start) {
        StringBuilder sb = new StringBuilder();
        if (peek(0) == '-') {
            sb.append('-');
            index++;
        }
        while (index < source.length() && (Character.isDigit(source.charAt(index)) || source.charAt(index) == '.')) {
            sb.append(source.charAt(index++));
        }
        if (index < source.length() && (source.charAt(index) == 'e' || source.charAt(index) == 'E')) {
            sb.append(source.charAt(index++));
            if (index < source.length() && (source.charAt(index) == '+' || source.charAt(index) == '-')) {
                sb.append(source.charAt(index++));
            }
            while (index < source.length() && Character.isDigit(source.charAt(index))) {
                sb.append(source.charAt(index++));
            }
        }
        return new Token(Token.Type.NUMBER, sb.toString(), start + 1);
    }

    private Token identifier(int start) {
        StringBuilder sb = new StringBuilder();
        while (index < source.length()
                && (Character.isLetterOrDigit(source.charAt(index)) || source.charAt(index) == '_')) {
            sb.append(source.charAt(index++));
        }
        String text = sb.toString();
        if ("true".equals(text) || "false".equals(text)) {
            return new Token(Token.Type.BOOL, text, start + 1);
        }
        // 关键字别名：规范和 DeepHub 的示例表达式用大写 AND（"type = 'uwb' AND accuracy < 5"），
        // 设计文档 §3.6 用 &&。两种都接受，否则存量规则集迁入会被 400 拒绝。
        // 关键字不区分大小写；7 个字段名都不与这三个词冲突，不会抢走字段名。
        if ("and".equalsIgnoreCase(text)) {
            return new Token(Token.Type.AND, "&&", start + 1);
        }
        if ("or".equalsIgnoreCase(text)) {
            return new Token(Token.Type.OR, "||", start + 1);
        }
        if ("not".equalsIgnoreCase(text)) {
            return new Token(Token.Type.NOT, "!", start + 1);
        }
        return new Token(Token.Type.IDENT, text, start + 1);
    }

    private HubException error(String message, int position) {
        return HubException.badRequest("invalid expression at position " + (position + 1) + ": " + message);
    }
}
