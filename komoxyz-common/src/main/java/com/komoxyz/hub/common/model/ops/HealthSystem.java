package com.komoxyz.hub.common.model.ops;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;

/**
 * 规范 {@code HealthSystem}：hub 自身的运行状态。
 *
 * <p>注意这不是 actuator 的 health —— 这是 omlox 语义的业务健康面。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record HealthSystem(
        @JsonProperty("uptime") Long uptime,
        @JsonProperty("date") OffsetDateTime date,
        @JsonProperty("iso_24730_connections") Integer iso24730Connections,
        @JsonProperty("config") String config) {
}
