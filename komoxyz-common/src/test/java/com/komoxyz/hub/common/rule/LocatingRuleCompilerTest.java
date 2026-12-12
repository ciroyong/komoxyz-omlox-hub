package com.komoxyz.hub.common.rule;

import com.komoxyz.hub.common.error.HubException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 规则表达式解析与求值：7 个字段的类型检查、null 语义、优先级、安全边界。
 *
 * <p>这里的断言都是「本实现定义的语义」，规范只规定了字段集合没有规定语法，
 * 一旦语义改动必须同步改这组用例与 {@code Evaluator} 的文档。
 */
class LocatingRuleCompilerTest {

    @BeforeEach
    void clearCache() {
        LocatingRuleCompiler.clearCache();
    }

    private static LocationContext ctx(Double accuracy, String providerId, String type, String source,
                                       Integer floor, Double speed, long timestampDiff) {
        return new LocationContext(accuracy, providerId, type, source, floor, speed, timestampDiff);
    }

    private static LocationContext full() {
        return ctx(3.0, "uwb-1", "uwb", "sensor", 1, 1.5, 2000);
    }

    private static boolean test(String expression, LocationContext ctx) {
        return LocatingRuleCompiler.compile(expression).test(ctx);
    }

    @Test
    void allSevenFieldsAreQueryable() {
        LocationContext ctx = full();

        assertThat(test("accuracy < 5", ctx)).isTrue();
        assertThat(test("provider_id == 'uwb-1'", ctx)).isTrue();
        assertThat(test("type == 'uwb'", ctx)).isTrue();
        assertThat(test("source == 'sensor'", ctx)).isTrue();
        assertThat(test("floor == 1", ctx)).isTrue();
        assertThat(test("speed >= 1.5", ctx)).isTrue();
        assertThat(test("timestamp_diff > 1000", ctx)).isTrue();

        // 反例：运算符方向必须真的生效
        assertThat(test("speed > 2", ctx)).isFalse();
        assertThat(test("provider_id != 'uwb-1'", ctx)).isFalse();
    }

    @Test
    void inListMatchesNumbersAndStrings() {
        LocationContext ctx = full();

        assertThat(test("floor in [1, 2, 3]", ctx)).isTrue();
        assertThat(test("floor in [4, 5]", ctx)).isFalse();
        assertThat(test("source in ['uwb', 'sensor']", ctx)).isTrue();
        assertThat(test("source in ['gps']", ctx)).isFalse();
    }

    @Test
    void nullFieldComparesFalseButNegationFlips() {
        LocationContext missing = ctx(null, null, null, null, null, null, 0);

        assertThat(test("accuracy < 5", missing)).isFalse();
        assertThat(test("accuracy != 5", missing)).isFalse();
        assertThat(test("provider_id == 'uwb-1'", missing)).isFalse();
        assertThat(test("floor in [1, 2]", missing)).isFalse();

        // null 参与比较恒 false，取反后为 true —— 这是文档化的语义，不是 bug
        assertThat(test("!(accuracy < 5)", missing)).isTrue();
    }

    @Test
    void andBindsTighterThanOr() {
        // (accuracy < 5 && floor == 1) || speed > 2
        assertThat(test("accuracy < 5 && floor == 1 || speed > 2", ctx(3.0, null, null, null, 2, 5.0, 0))).isTrue();
        assertThat(test("accuracy < 5 && floor == 1 || speed > 2", ctx(9.0, null, null, null, 1, 1.0, 0))).isFalse();
        assertThat(test("accuracy < 5 && (floor == 1 || speed > 2)", ctx(3.0, null, null, null, 2, 5.0, 0))).isTrue();
    }

    @Test
    void blankOrMissingExpressionIsBadRequest() {
        assertThatThrownBy(() -> LocatingRuleCompiler.compile(null))
                .isInstanceOf(HubException.class)
                .satisfies(e -> assertThat(((HubException) e).status()).isEqualTo(400));
        assertThatThrownBy(() -> LocatingRuleCompiler.compile("   "))
                .isInstanceOf(HubException.class);
    }

    @Test
    void typeMismatchIsRejectedAtParseTime() {
        // 数值字段比字符串 / 字符串字段比数字：都必须 400，不能运行时恒 false
        assertThatThrownBy(() -> LocatingRuleCompiler.compile("floor == 'x'"))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("numeric field")
                .satisfies(e -> assertThat(((HubException) e).status()).isEqualTo(400));

        assertThatThrownBy(() -> LocatingRuleCompiler.compile("type == 1"))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("string field");
    }

    @Test
    void stringFieldSupportsOnlyEqualityOperators() {
        assertThatThrownBy(() -> LocatingRuleCompiler.compile("type > 'a'"))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("not supported for string field");
    }

    @Test
    void unknownFieldIsRejected() {
        assertThatThrownBy(() -> LocatingRuleCompiler.compile("position_type == 'x'"))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("unknown field")
                .hasMessageContaining("allowed:");
    }

    @Test
    void malformedSyntaxIsRejected() {
        assertThatThrownBy(() -> LocatingRuleCompiler.compile("accuracy <"))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("position");
        assertThatThrownBy(() -> LocatingRuleCompiler.compile("(accuracy < 1"))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("')'");
        assertThatThrownBy(() -> LocatingRuleCompiler.compile("floor in []"))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("at least one value");
        // 布尔值只能单独成式，不能当比较右值
        assertThatThrownBy(() -> LocatingRuleCompiler.compile("accuracy == true"))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("standalone expression");
    }

    @Test
    void booleanLiteralIsAcceptedAsStandaloneExpression() {
        // 兜底规则 {"expression":"true","priority":0} 依赖恒真表达式，
        // 连 null 字段的上下文也必须命中
        LocationContext missing = ctx(null, null, null, null, null, null, 0);

        assertThat(test("true", missing)).isTrue();
        assertThat(test("false", missing)).isFalse();
        assertThat(test("!false", missing)).isTrue();
        assertThat(test("accuracy < 5 || true", missing)).isTrue();
        assertThat(test("accuracy < 5 && false", missing)).isFalse();
        assertThat(test("(true)", missing)).isTrue();
    }

    @Test
    void omloxNativeSpellingWithSingleEqualsAndKeywordOperatorsIsAccepted() {
        // docs/spec/deephub_openapi.json 的 LocatingRule.example 就是这种写法。
        // 兼容它 = 存量规则集能直接迁入，不用手改表达式。
        LocationContext ctx = full();

        assertThat(test("type = 'uwb' AND accuracy < 5", ctx)).isTrue();
        assertThat(test("type = 'gps' OR accuracy < 5", ctx)).isTrue();
        assertThat(test("type = 'gps' AND accuracy < 5", ctx)).isFalse();
        assertThat(test("NOT type = 'gps'", ctx)).isTrue();
        assertThat(test("type != 'gps'", ctx)).isTrue();

        // 关键字不区分大小写；两种运算符写法可混用而不改变语义
        assertThat(test("type = 'uwb' and accuracy < 5", ctx)).isTrue();
        assertThat(test("type == 'uwb' AND accuracy < 5", ctx)).isTrue();
        assertThat(test("type = 'gps' or type == 'uwb'", ctx)).isTrue();
    }

    @Test
    void noGeneralPurposeEvaluationSyntaxIsAccepted() {
        // 分号、函数调用、赋值都必须死在词法层，这是禁止 ScriptEngine/SpEL 的落地检查
        assertThatThrownBy(() -> LocatingRuleCompiler.compile("accuracy < 1; Runtime.getRuntime()"))
                .isInstanceOf(HubException.class)
                .hasMessageContaining("unexpected character");
        // 单等号是合法相等运算符（见 omloxNativeSpelling...），但 === 不是
        assertThatThrownBy(() -> LocatingRuleCompiler.compile("accuracy === 1"))
                .isInstanceOf(HubException.class);
        assertThatThrownBy(() -> LocatingRuleCompiler.compile("accuracy < abs(1)"))
                .isInstanceOf(HubException.class);
    }

    @Test
    void compiledPredicateIsCachedByExpression() {
        Predicate<LocationContext> first = LocatingRuleCompiler.compile("speed != 99");
        Predicate<LocationContext> second = LocatingRuleCompiler.compile("speed != 99");

        assertThat(first).isSameAs(second);
    }
}
