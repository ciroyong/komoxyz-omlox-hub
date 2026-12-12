package com.komoxyz.hub.common.model.ops;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;

/**
 * 规范 {@code HealthWs}：WebSocket 订阅面健康度。
 *
 * <p>字段名很长但必须逐字照抄：{@code number_of_subscribers_locations} 这类名字
 * 是规范原文，缩写或驼峰会破坏标准客户端解析。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record HealthWs(
        @JsonProperty("number_of_clients") Long numberOfClients,
        @JsonProperty("number_of_subscribers") Long numberOfSubscribers,
        @JsonProperty("number_of_subscribers_locations") Long numberOfSubscribersLocations,
        @JsonProperty("number_of_subscribers_trackable_motions") Long numberOfSubscribersTrackableMotions,
        @JsonProperty("number_of_subscribers_fence_events") Long numberOfSubscribersFenceEvents,
        @JsonProperty("number_of_subscribers_collision_events") Long numberOfSubscribersCollisionEvents,
        @JsonProperty("last_location_update_sent") OffsetDateTime lastLocationUpdateSent,
        @JsonProperty("last_trackable_motion_update_sent") OffsetDateTime lastTrackableMotionUpdateSent,
        @JsonProperty("last_fence_event_sent") OffsetDateTime lastFenceEventSent,
        @JsonProperty("last_collision_event_sent") OffsetDateTime lastCollisionEventSent) {
}
