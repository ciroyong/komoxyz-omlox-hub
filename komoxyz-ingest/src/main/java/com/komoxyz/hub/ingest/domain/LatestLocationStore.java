package com.komoxyz.hub.ingest.domain;

import com.komoxyz.hub.common.model.location.Location;

import java.util.Optional;

/**
 * 位置热态存储（Redis）。
 *
 * <p>抽成接口是为了让管线单测不需要真 Redis：幂等、TTL、丢弃不更新 last_ts
 * 这几条语义必须能用内存实现精确断言。
 *
 * <p><b>{@code loc:latest:*} 存的是规范 {@code Location}，不是投递用的
 * {@code NormalizedLocationMessage}</b>：entity 的 {@code GET /providers/locations}
 * 直接把它反序列化成 {@code Location} 再投影给客户端，存成投递 DTO 会让那条链路解析失败。
 * 坐标一律是 WGS84（{@code crs=EPSG:4326}），本地坐标只在投递消息里带。
 */
public interface LatestLocationStore {

    /** 上一次<b>被接受</b>位置的 {@code timestamp_generated}（毫秒）；无记录返回 empty。 */
    Optional<Long> lastTimestampMillis(String providerId);

    /** 记录被接受位置的时间戳。被丢弃的位置绝不能调用它。 */
    void rememberTimestamp(String providerId, long epochMillis, long ttlSeconds);

    /** 写 {@code loc:latest:{providerId}}，ttl 由调用方按 3×fence_timeout 算出。 */
    void saveLatest(String providerId, Location location, long ttlSeconds);

    /** 删除单个 provider 的热态（位置 + 幂等时间戳 + sensors）。 */
    void deleteProvider(String providerId);

    /** 清空全部热态（对应 {@code DELETE /providers/locations}）。 */
    void deleteAll();

    /** sensor 原样透传：一个字节都不解析。 */
    void saveSensors(String providerId, String rawJson, long ttlSeconds);

    /** 读回原始 JSON；不存在返回 null。 */
    String findSensors(String providerId);
}
