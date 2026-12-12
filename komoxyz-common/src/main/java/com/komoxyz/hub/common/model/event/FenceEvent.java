package com.komoxyz.hub.common.model.event;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.enums.FenceEventType;

import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 规范 {@code FenceEvent}：围栏进入/离开事件。
 *
 * <p>{@code provider_id} 是 MAC 地址（String），{@code trackable_id} / {@code trackables} 是 UUID。
 * 事件里同时带两者：一个 provider 可能绑定多个 trackable，下游按自己关心的维度消费。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FenceEvent(
        @JsonProperty("id") @NotNull UUID id,
        @JsonProperty("fence_id") @NotNull UUID fenceId,
        @JsonProperty("event_type") @NotNull FenceEventType eventType,
        @JsonProperty("provider_id") String providerId,
        @JsonProperty("trackable_id") UUID trackableId,
        @JsonProperty("trackables") List<UUID> trackables,
        @JsonProperty("foreign_id") String foreignId,
        @JsonProperty("entry_time") OffsetDateTime entryTime,
        @JsonProperty("exit_time") OffsetDateTime exitTime,
        @JsonProperty("properties") Map<String, Object> properties) {
}
