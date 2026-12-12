package com.komoxyz.hub.stream.support;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * 单测用的 ObjectMapper：与 {@code HubCommonAutoConfiguration#hubJacksonCustomizer} 同一套约定。
 *
 * <p>直接 {@code new ObjectMapper()} 会得到 camelCase + 无 JavaTimeModule 的实例，
 * 于是 {@code timestamp_generated} 解析失败、{@code subscription_id} 读成 null ——
 * 测试会"通过"，但测的是另一个序列化契约。
 */
public final class TestJson {

    private TestJson() {
    }

    public static ObjectMapper mapper() {
        return JsonMapper.builder()
                .addModule(new JavaTimeModule())
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .serializationInclusion(JsonInclude.Include.NON_NULL)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
    }
}
