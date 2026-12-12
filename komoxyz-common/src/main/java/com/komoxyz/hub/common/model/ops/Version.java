package com.komoxyz.hub.common.model.ops;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 规范 {@code Version}：{@code GET /version} 的响应。
 *
 * <p>{@code api_version} 是实现的 omlox API 版本，不是本服务的业务版本号，
 * 两者混用会让标准客户端误判能力集。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Version(
        @JsonProperty("hub_version") String hubVersion,
        @JsonProperty("vendor") String vendor,
        @JsonProperty("api_version") String apiVersion) {
}
