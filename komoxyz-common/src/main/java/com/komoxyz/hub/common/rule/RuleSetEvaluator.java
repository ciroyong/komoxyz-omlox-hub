package com.komoxyz.hub.common.rule;

import com.komoxyz.hub.common.model.rule.LocatingRule;
import com.komoxyz.hub.common.model.rule.RuleSet;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * 规则集求值：priority 从大到小，<b>首条命中即停</b>。
 *
 * <p>这不是"取精度最高"也不是"加权融合"—— hub 只做择优。
 * 命中与不命中都不改变坐标值，只决定这条位置是否被采纳 / 归属哪个 trackable。
 *
 * <p>排序与编译只做一次：{@link RuleSet} 是不可变 record，按内容做缓存键，
 * 运行时只做谓词求值。
 */
public final class RuleSetEvaluator {

    private static final int CACHE_LIMIT = 500;
    private static final Map<RuleSet, List<CompiledRule>> CACHE = new ConcurrentHashMap<>();

    private RuleSetEvaluator() {
    }

    /** 返回第一条命中的规则；都不命中返回 {@code null}。 */
    public static LocatingRule firstMatch(RuleSet rules, LocationContext context) {
        if (rules == null || rules.isEmpty() || context == null) {
            return null;
        }
        List<CompiledRule> compiled = compiled(rules);
        for (CompiledRule rule : compiled) {
            if (rule.predicate().test(context)) {
                return rule.rule();
            }
        }
        return null;
    }

    private static List<CompiledRule> compiled(RuleSet rules) {
        List<CompiledRule> cached = CACHE.get(rules);
        if (cached != null) {
            return cached;
        }
        List<CompiledRule> compiled = rules.ordered().stream()
                .map(rule -> new CompiledRule(rule, LocatingRuleCompiler.compile(rule.expression())))
                .toList();
        if (CACHE.size() >= CACHE_LIMIT) {
            CACHE.clear();
        }
        CACHE.put(rules, compiled);
        return compiled;
    }

    /** 测试用：清空缓存。 */
    public static void clearCache() {
        CACHE.clear();
    }

    private record CompiledRule(LocatingRule rule, Predicate<LocationContext> predicate) {
    }
}
