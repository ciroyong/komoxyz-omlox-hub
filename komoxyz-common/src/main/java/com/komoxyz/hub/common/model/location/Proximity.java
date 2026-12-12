package com.komoxyz.hub.common.model.location;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.enums.ProximityProviderType;

import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 规范 {@code Proximity}：接近型上报（RFID 读到 / iBeacon 邻近），<b>没有坐标</b>。
 *
 * <p>与 {@link Location} 的本质区别：位置由 {@code source} 指向的 zone 的
 * {@code position} + {@code radius} 补全，"读到即在此"，不做仿射变换、不参与择优。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Proximity(
        @JsonProperty("source") @NotNull String source,
        @JsonProperty("provider_type") @NotNull ProximityProviderType providerType,
        @JsonProperty("provider_id") @NotNull String providerId,
        @JsonProperty("timestamp_generated") OffsetDateTime timestampGenerated,
        @JsonProperty("timestamp_sent") OffsetDateTime timestampSent,
        @JsonProperty("accuracy") Double accuracy,
        @JsonProperty("properties") Map<String, Object> properties) {
}
