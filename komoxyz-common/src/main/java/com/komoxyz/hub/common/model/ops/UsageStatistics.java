package com.komoxyz.hub.common.model.ops;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;

import java.util.Map;
import java.util.UUID;

/**
 * 规范 {@code UsageStatistics}：一段时间内的用量汇总。
 *
 * <p><b>字段名是全小写下划线连写</b>（{@code locationupdates_processed}），
 * 不是 {@code location_updates_processed} —— 逐字照抄，别"顺手规范化"。
 *
 * <p>{@code range} 规范声明为 object 但未给结构，用 {@link Map} 透传
 * （实际形如 {@code {"start": "...", "end": "..."}}）。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record UsageStatistics(
        @JsonProperty("id") @NotNull UUID id,
        @JsonProperty("instance_id") @NotNull UUID instanceId,
        @JsonProperty("data_db_id") UUID dataDbId,
        @JsonProperty("stats_db_id") UUID statsDbId,
        @JsonProperty("uptime") @NotNull Long uptime,
        @JsonProperty("range") @NotNull Map<String, Object> range,
        @JsonProperty("locationupdates_processed") @NotNull Long locationupdatesProcessed,
        @JsonProperty("locationupdates_sent") @NotNull Long locationupdatesSent,
        @JsonProperty("locationupdates_geojson_sent") @NotNull Long locationupdatesGeojsonSent,
        @JsonProperty("fenceevents_entry_processed") @NotNull Long fenceeventsEntryProcessed,
        @JsonProperty("fenceevents_entry_sent") @NotNull Long fenceeventsEntrySent,
        @JsonProperty("fenceevents_entry_geojson_sent") @NotNull Long fenceeventsEntryGeojsonSent,
        @JsonProperty("fenceevents_exit_processed") @NotNull Long fenceeventsExitProcessed,
        @JsonProperty("fenceevents_exit_sent") @NotNull Long fenceeventsExitSent,
        @JsonProperty("fenceevents_exit_geojson_sent") @NotNull Long fenceeventsExitGeojsonSent,
        @JsonProperty("proximityupdates_processed") @NotNull Long proximityupdatesProcessed,
        @JsonProperty("trackablemotions_processed") @NotNull Long trackablemotionsProcessed,
        @JsonProperty("trackablemotions_sent") @NotNull Long trackablemotionsSent,
        @JsonProperty("trackablemotions_geojson_sent") @NotNull Long trackablemotionsGeojsonSent,
        @JsonProperty("collisions_start_processed") @NotNull Long collisionsStartProcessed,
        @JsonProperty("collisions_start_sent") @NotNull Long collisionsStartSent,
        @JsonProperty("collisions_colliding_processed") @NotNull Long collisionsCollidingProcessed,
        @JsonProperty("collisions_colliding_sent") @NotNull Long collisionsCollidingSent,
        @JsonProperty("collisions_end_processed") @NotNull Long collisionsEndProcessed,
        @JsonProperty("collisions_end_sent") @NotNull Long collisionsEndSent) {
}
