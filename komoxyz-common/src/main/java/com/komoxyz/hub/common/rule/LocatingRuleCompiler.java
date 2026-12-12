package com.komoxyz.hub.common.rule;

import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.rule.internal.Evaluator;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * {@code LocatingRule.expression} 的编译入口。
 *
 * <p>规范只声明了 7 个可用字段，没有定义语法；语法由本实现定义（见 {@code Parser}），
 * 因此非法表达式一律 400，并带出错字符位置。
 *
 * <p><b>禁止 ScriptEngine / SpEL / OGNL</b>：表达式来自外部输入，通用求值引擎是注入面。
 *
 * <p>缓存策略：按表达式字符串缓存，上限 1000 条，超出直接清空。
 * 不引 Caffeine 是因为规则集总量极小（每租户几十条），简单策略足够。
 */
public final class LocatingRuleCompiler {

    private static final int CACHE_LIMIT = 1000;
    private static final Map<String, Predicate<LocationContext>> CACHE = new ConcurrentHashMap<>();

    private LocatingRuleCompiler() {
    }

    /** 编译为谓词；非法表达式抛 {@code HubException(400)}。 */
    public static Predicate<LocationContext> compile(String expression) {
        if (expression == null || expression.isBlank()) {
            throw HubException.badRequest("expression must not be blank");
        }
        Predicate<LocationContext> cached = CACHE.get(expression);
        if (cached != null) {
            return cached;
        }
        Predicate<LocationContext> compiled = Evaluator.compile(expression);
        if (CACHE.size() >= CACHE_LIMIT) {
            CACHE.clear();
        }
        CACHE.put(expression, compiled);
        return compiled;
    }

    /** 只校验不返回谓词，供 {@code POST /validator/rules/locating} 用。 */
    public static void validate(String expression) {
        compile(expression);
    }

    /** 测试用：清空缓存，避免用例间互相影响。 */
    public static void clearCache() {
        CACHE.clear();
    }
}
