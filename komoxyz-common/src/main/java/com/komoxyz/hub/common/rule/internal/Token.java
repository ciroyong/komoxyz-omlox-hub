package com.komoxyz.hub.common.rule.internal;

/**
 * 词法单元。{@code position} 从 1 开始，报错时直接给用户看"第几个字符"。
 */
record Token(Type type, String text, int position) {

    enum Type {
        IDENT, NUMBER, STRING, BOOL,
        OP, AND, OR, NOT,
        LPAREN, RPAREN, LBRACKET, RBRACKET, COMMA,
        EOF
    }
}
