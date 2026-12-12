package com.komoxyz.hub.common.model.entity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.enums.ProviderType;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;

import java.util.Map;

/**
 * 规范 {@code LocationProvider}：定位设备（UWB 标签、GPS 终端、WiFi 客户端……）。
 *
 * <p>{@code id} 是 {@code String}（MAC 地址 / RFID TID），不是 UUID。
 *
 * <p><b>{@code sensors} 是 {@code AnyType}：hub 只透传，不解析、不参与择优、不参与围栏。</b>
 * 所以这里用 {@link JsonNode}，不建模它的结构。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LocationProvider(
        @JsonProperty("id") @NotNull String id,
        @JsonProperty("type") @NotNull ProviderType type,
        @JsonProperty("name") String name,
        @JsonProperty("sensors") JsonNode sensors,
        @JsonProperty("fence_timeout") Double fenceTimeout,
        @JsonProperty("exit_tolerance") Double exitTolerance,
        @JsonProperty("tolerance_timeout") Double toleranceTimeout,
        @JsonProperty("entry_tolerance_timeout") Double entryToleranceTimeout,
        @JsonProperty("exit_delay") Double exitDelay,
        @JsonProperty("entry_delay") Double entryDelay,
        @JsonProperty("properties") Map<String, Object> properties) {
}
