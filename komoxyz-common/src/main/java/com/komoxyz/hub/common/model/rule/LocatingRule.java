package com.komoxyz.hub.common.model.rule;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;

/**
 * 规范 {@code LocatingRule}：一条择优规则。
 *
 * <p><b>hub 只做择优，不做融合。</b>规则里没有 weight / 算法 / 滑窗，
 * 只有 {@code expression} 与 {@code priority}。评估时 priority 从大到小、首条命中即停。
 *
 * <p>{@code expression} 只支持 7 个字段：{@code accuracy} / {@code provider_id} / {@code type} /
 * {@code source} / {@code floor} / {@code speed} / {@code timestamp_diff}。
 * 语法由本实现定义，见 {@code LocatingRuleCompiler}。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LocatingRule(
        @JsonProperty("expression") @NotNull String expression,
        @JsonProperty("priority") @NotNull Integer priority) {
}
