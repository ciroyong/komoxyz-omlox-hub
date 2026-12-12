package com.komoxyz.hub.common.model.ops;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.komoxyz.hub.common.enums.HealthSourceType;
import com.komoxyz.hub.common.enums.UpdateType;

import java.time.OffsetDateTime;

/**
 * 规范 {@code HealthSource}：单个数据源的健康度。
 *
 * <p>只有 ISO-24730 才会上报 {@code reconnects} / {@code connection_established} / {@code uptime}，
 * 其余类型这三个字段为 null。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record HealthSource(
        @JsonProperty("id") String id,
        @JsonProperty("type") HealthSourceType type,
        @JsonProperty("number_of_updates") Long numberOfUpdates,
        @JsonProperty("last_update_received") OffsetDateTime lastUpdateReceived,
        @JsonProperty("last_update_type") UpdateType lastUpdateType,
        @JsonProperty("reconnects") Long reconnects,
        @JsonProperty("connection_established") Boolean connectionEstablished,
        @JsonProperty("uptime") Long uptime) {
}
