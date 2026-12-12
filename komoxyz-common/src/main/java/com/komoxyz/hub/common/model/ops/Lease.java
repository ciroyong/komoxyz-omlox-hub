package com.komoxyz.hub.common.model.ops;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 规范 {@code Lease}：租约。{@code lease_end_timestamp} 到了就要重新验签，
 * 过了 {@code grace_period_timestamp} 服务应停止对外。
 *
 * <p>{@code signature} 缺失时不做校验（开发/试用模式），生产必须配。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Lease(
        @JsonProperty("hub_instance_id") @NotNull UUID hubInstanceId,
        @JsonProperty("customer_email") @NotNull String customerEmail,
        @JsonProperty("lease_end_timestamp") @NotNull OffsetDateTime leaseEndTimestamp,
        @JsonProperty("grace_period_timestamp") @NotNull OffsetDateTime gracePeriodTimestamp,
        @JsonProperty("signature") String signature,
        @JsonProperty("is_trial") Boolean isTrial,
        @JsonProperty("trial_end_timestamp") OffsetDateTime trialEndTimestamp,
        @JsonProperty("lease_warning") String leaseWarning,
        @JsonProperty("development_info") String developmentInfo,
        @JsonProperty("custom_info") String customInfo,
        @JsonProperty("map_source") String mapSource,
        @JsonProperty("map_access_token") String mapAccessToken,
        @JsonProperty("map_style") String mapStyle,
        @JsonProperty("send_report") Boolean sendReport) {
}
