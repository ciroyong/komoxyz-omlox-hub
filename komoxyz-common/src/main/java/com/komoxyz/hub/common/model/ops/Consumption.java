package com.komoxyz.hub.common.model.ops;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * 规范 {@code Consumption}：一次用量报送（{@code /stats/consumption}）。
 *
 * <p>{@code year} / {@code month} 只有月度报表才有；{@code config} 是上报时的配置快照，
 * 结构由规范外的计费系统决定，透传即。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Consumption(
        @JsonProperty("id") @NotNull UUID id,
        @JsonProperty("timestamp_generated") @NotNull OffsetDateTime timestampGenerated,
        @JsonProperty("year") Integer year,
        @JsonProperty("month") Integer month,
        @JsonProperty("config") @NotNull Map<String, Object> config,
        @JsonProperty("statistics") @NotNull UsageStatistics statistics) {
}
