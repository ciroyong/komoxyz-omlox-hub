package com.komoxyz.hub.common.model.patch;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.komoxyz.hub.common.enums.JsonPatchOp;

/**
 * 一条 PATCH 操作。
 *
 * <p><b>这是对规范的有意放宽。</b>规范把 {@code value} 声明为 {@code string}，
 * 但那样 {@code {"op":"replace","path":"/floor","value":3}} 会被反序列化成 {@code "3"}，
 * 写进 Mongo 后 {@code floor} 变成字符串，后续所有数值比较都错。
 * 因此这里用 {@link JsonNode} 保留原始 JSON 类型（数字/布尔/对象/数组）。
 *
 * <p>{@code path} 按 RFC 6901 解析：{@code /a/b/0}，其中 {@code ~1} 转义为 {@code /}、
 * {@code ~0} 转义为 {@code ~}。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record JsonPatch(
        @JsonProperty("op") JsonPatchOp op,
        @JsonProperty("path") String path,
        @JsonProperty("value") JsonNode value) {
}
