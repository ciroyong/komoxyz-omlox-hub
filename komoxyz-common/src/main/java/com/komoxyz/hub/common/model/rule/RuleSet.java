package com.komoxyz.hub.common.model.rule;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Comparator;
import java.util.List;

/**
 * 规范 {@code RuleSet}：一个规则数组（线上形态就是 {@code [...]}，不是 {@code {"rules": [...]}}）。
 *
 * <p>用 {@link JsonValue} 把线格式压平，避免多包一层对象破坏标准客户端；
 * {@link #ordered()} 按 priority 降序排好，<b>排序只做一次</b>，不要在每次求值时重排。
 */
public record RuleSet(List<LocatingRule> rules) {

    public RuleSet {
        rules = rules == null ? List.of() : List.copyOf(rules);
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static RuleSet of(List<LocatingRule> rules) {
        return new RuleSet(rules);
    }

    @JsonValue
    public List<LocatingRule> rules() {
        return rules;
    }

    /** priority 从大到小；同优先级保持声明顺序（稳定排序），保证结果可复现。 */
    public List<LocatingRule> ordered() {
        return rules.stream()
                .sorted(Comparator.comparing(LocatingRule::priority).reversed())
                .toList();
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }
}
