package com.komoxyz.hub.common.model.ops;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;

/**
 * 规范 {@code LicenseInfo}：当前授权状态。
 *
 * <p>{@code warning} 非空表示即将到期/降级，客户端应提示；{@code info} 是必填的状态描述。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LicenseInfo(
        @JsonProperty("info") @NotNull String info,
        @JsonProperty("warning") String warning,
        @JsonProperty("trial_info") String trialInfo,
        @JsonProperty("development_info") String developmentInfo,
        @JsonProperty("custom_info") String customInfo) {
}
