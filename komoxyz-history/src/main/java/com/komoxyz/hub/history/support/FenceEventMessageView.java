package com.komoxyz.hub.history.support;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code hub_fence_event} 的消息体（只读视图）。
 *
 * <p>{@code event_type} 收到的是 <b>wire 值</b>（{@code region_entry}/{@code region_exit}），
 * 而 DB 的 CHECK 只认 {@code ENTER}/{@code EXIT}/{@code UPDATE} —— 映射在
 * {@code FenceEventRecordFactory} 里做一次，不要让两种拼法扩散。
 *
 * <p>消息<b>不带坐标、zone、distance</b>：{@code FenceEvent} 规范里就只有
 * fence/provider/trackable 与时间。{@code geom} 列允许为空，事件位置要回查
 * {@code location_history}，本模块不臆造。
 *
 * <p>{@code derived_from} 被 geofence 放在 {@code properties} 里（不新增 schema 字段）。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FenceEventMessageView(
        @JsonProperty("id") UUID id,
        @JsonProperty("fence_id") @JsonAlias("fenceId") UUID fenceId,
        @JsonProperty("event_type") @JsonAlias("eventType") String eventType,
        @JsonProperty("provider_id") @JsonAlias("providerId") String providerId,
        @JsonProperty("trackable_id") @JsonAlias("trackableId") UUID trackableId,
        @JsonProperty("trackables") List<UUID> trackables,
        @JsonProperty("foreign_id") @JsonAlias("foreignId") String foreignId,
        @JsonProperty("entry_time") @JsonAlias("entryTime") OffsetDateTime entryTime,
        @JsonProperty("exit_time") @JsonAlias("exitTime") OffsetDateTime exitTime,
        @JsonProperty("properties") Map<String, Object> properties) {
}
