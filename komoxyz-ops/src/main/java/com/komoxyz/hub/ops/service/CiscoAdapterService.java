package com.komoxyz.hub.ops.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.komoxyz.hub.common.crs.CrsService;
import com.komoxyz.hub.common.enums.ProviderType;
import com.komoxyz.hub.common.error.HubException;
import com.komoxyz.hub.common.model.entity.Zone;
import com.komoxyz.hub.common.model.geo.Point;
import com.komoxyz.hub.ops.domain.NormalizedLocationMessage;
import com.komoxyz.hub.ops.domain.OrderedLocationPublisher;
import com.komoxyz.hub.ops.repository.ZoneRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Cisco CMX → omlox 位置。
 *
 * <p>CMX 给的是<b>楼层平面图坐标</b>（{@code mapCoordinate} + {@code unit}），不是经纬度。
 * 因此必须带 {@code zone_id}：没有 zone 就没有控制点，local 坐标无法反算到 WGS84。
 * 本类把 local → WGS84 的换算放在这里做，复用与 ingest 同源的 {@link CrsService}，
 * 保证同一个楼层点在两条链路上落到同一个位置。
 *
 * <p><b>逐条容错</b>：规范要求适配器整体返回 204，一条坏数据不能让整批失败。
 * 缺 {@code macAddress}/{@code mapCoordinate}、坐标非数字、变换退化，都只跳过该条并记
 * WARN；只有"整批都缺 zone_id"或"zone 不存在"这种请求级错误才 4xx——那种情况下
 * 一条也处理不了，返回 204 等于骗上游"已接收"。
 *
 * <p>投递走 {@link OrderedLocationPublisher}：同一 MAC 的位置必须落在同一条队列上，
 * 否则 geofence 的状态机会看到乱序的进出序列。
 */
@Service
public class CiscoAdapterService {

    /** CMX 的 {@code unit=FEET} 必须转米；METERS 原样。 */
    private static final double FEET_TO_METERS = 0.3048;

    private static final String LOCAL_CRS = "local";
    private static final String UNIT_FEET = "FEET";
    private static final String UNIT_METERS = "METERS";

    private static final Logger log = LoggerFactory.getLogger(CiscoAdapterService.class);

    private final ZoneRepository zones;
    private final CrsService crs;
    private final OrderedLocationPublisher publisher;
    private final Clock clock;

    public CiscoAdapterService(ZoneRepository zones, CrsService crs,
                               OrderedLocationPublisher publisher, Clock clock) {
        this.zones = zones;
        this.crs = crs;
        this.publisher = publisher;
        this.clock = clock;
    }

    /**
     * @param body   CMX 上报体：数组 / {@code {"locations":[...]}} / {@code {"locations":{...}}} / 单条
     * @param zoneId query 或 body 里的 zone 标识；为空即 400
     * @return 接收、成功、跳过的条数（用于日志；控制器仍按规范回 204）
     */
    public Result ingest(JsonNode body, String zoneId) {
        String zoneKey = zoneKey(zoneId, body);
        Zone zone = zones.findById(zoneKey)
                .or(() -> findZoneByForeignId(zoneKey))
                .orElseThrow(() -> HubException.notFound("zone " + zoneKey + " does not exist"));

        List<JsonNode> entries = entries(body);
        Instant now = clock.instant();
        int accepted = 0;
        int skipped = 0;
        for (JsonNode entry : entries) {
            boolean published = convert(entry, zone, zoneKey, now);
            if (published) {
                accepted++;
            } else {
                skipped++;
            }
        }
        log.info("cisco adapter zone {}: received={}, accepted={}, skipped={}",
                zoneKey, entries.size(), accepted, skipped);
        return new Result(entries.size(), accepted, skipped);
    }

    private boolean convert(JsonNode entry, Zone zone, String zoneKey, Instant now) {
        String providerId = text(entry, "macAddress", "mac_address", "mac");
        if (providerId == null) {
            log.warn("cisco entry skipped: macAddress is missing");
            return false;
        }
        JsonNode coordinate = first(entry, "mapCoordinate", "map_coordinate", "coordinate");
        if (coordinate == null || !coordinate.path("x").isNumber() || !coordinate.path("y").isNumber()) {
            log.warn("cisco entry of {} skipped: mapCoordinate.x/y is missing", providerId);
            return false;
        }

        String unit = unit(entry);
        double factor = UNIT_FEET.equals(unit) ? FEET_TO_METERS : 1d;
        double localX = coordinate.path("x").asDouble() * factor;
        double localY = coordinate.path("y").asDouble() * factor;

        Point wgs84;
        try {
            wgs84 = crs.toWgs84(Point.of(localX, localY), LOCAL_CRS, zone, zone.needsTransformation());
        } catch (RuntimeException e) {
            // 变换退化（控制点不足/退化）只影响这一条：跳过并把原因留在日志里
            log.warn("cisco entry of {} skipped: local→wgs84 failed: {}", providerId, e.getMessage());
            return false;
        }
        if (wgs84 == null) {
            log.warn("cisco entry of {} skipped: local→wgs84 produced no position", providerId);
            return false;
        }

        Double accuracy = number(entry, "accuracy");
        NormalizedLocationMessage message = new NormalizedLocationMessage(
                providerId,
                ProviderType.WIFI.wire(),
                // source 是下游 ZoneResolver 的依据：这里写 zone 标识，geofence/history 才认得出归属
                zoneKey,
                zone.id() == null ? null : zone.id().toString(),
                null,
                new double[]{wgs84.x(), wgs84.y()},
                new double[]{localX, localY},
                LOCAL_CRS,
                generated(entry, now),
                now.atOffset(ZoneOffset.UTC),
                accuracy == null ? null : accuracy * factor,
                floor(entry),
                null,
                null,
                properties(unit),
                null,
                NormalizedLocationMessage.DERIVED_LOCATION);
        return publisher.publish(message);
    }

    private Optional<Zone> findZoneByForeignId(String zoneKey) {
        // CMX 现场常用"楼层别名"而不是 UUID；foreign_id 是它的规范落点
        return zones.findAll().stream()
                .filter(zone -> zoneKey.equals(zone.foreignId()))
                .findFirst();
    }

    /** 请求里必须给出 zone：query 优先，其次 body 的 zone_id / zoneId。 */
    private static String zoneKey(String queryZoneId, JsonNode body) {
        if (queryZoneId != null && !queryZoneId.isBlank()) {
            return queryZoneId.trim();
        }
        String fromBody = text(body, "zone_id", "zoneId");
        if (fromBody != null) {
            return fromBody;
        }
        throw HubException.badRequest("zone_id is required: Cisco coordinates are floor-plan local coordinates "
                + "and cannot be transformed without a zone");
    }

    /**
     * 拆出待处理条目。CMX 的几种上报形态都要接：
     * 裸数组、{@code locations} 为数组、{@code locations} 为单对象、{@code locations} 为
     * 以 MAC 为键的映射（厂商网关的批量形态），以及根节点本身就是单条。
     */
    private static List<JsonNode> entries(JsonNode body) {
        if (body == null || body.isNull() || body.isMissingNode()) {
            throw HubException.badRequest("request body must not be empty");
        }
        List<JsonNode> result = new ArrayList<>();
        if (body.isArray()) {
            body.forEach(result::add);
            return result;
        }
        JsonNode locations = first(body, "locations");
        if (locations == null || locations.isNull()) {
            result.add(body);
            return result;
        }
        if (locations.isArray()) {
            locations.forEach(result::add);
            return result;
        }
        if (locations.isObject() && !hasCoordinate(locations)) {
            // {"locations": {"AA:BB:CC": {...}, "DD:EE:FF": {...}}}
            locations.elements().forEachRemaining(result::add);
            return result;
        }
        result.add(locations);
        return result;
    }

    private static boolean hasCoordinate(JsonNode node) {
        return first(node, "mapCoordinate", "map_coordinate", "coordinate") != null
                || first(node, "macAddress", "mac_address", "mac") != null;
    }

    /** 单位缺省按米处理：CMX 的默认配置就是 METERS。 */
    private static String unit(JsonNode entry) {
        String raw = text(entry, "unit");
        if (raw == null) {
            return UNIT_METERS;
        }
        String upper = raw.trim().toUpperCase();
        return UNIT_FEET.equals(upper) ? UNIT_FEET : UNIT_METERS;
    }

    private static OffsetDateTime generated(JsonNode entry, Instant now) {
        JsonNode node = first(entry, "timestamp", "lastSeenTs", "last_seen_ts");
        if (node == null || node.isNull()) {
            return now.atOffset(ZoneOffset.UTC);
        }
        if (node.isNumber()) {
            return epoch(node.asLong());
        }
        String raw = node.asText(null);
        if (raw == null || raw.isBlank()) {
            return now.atOffset(ZoneOffset.UTC);
        }
        try {
            return OffsetDateTime.parse(raw);
        } catch (DateTimeParseException ignored) {
            // 继续尝试其它格式
        }
        try {
            return Instant.parse(raw).atOffset(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            // 继续
        }
        try {
            return epoch(Long.parseLong(raw.trim()));
        } catch (NumberFormatException e) {
            log.debug("cisco timestamp '{}' is not parseable, falling back to arrival time", raw);
            return now.atOffset(ZoneOffset.UTC);
        }
    }

    /** CMX 的时间戳是毫秒；个别网关给秒，用量级区分。 */
    private static OffsetDateTime epoch(long value) {
        long millis = value < 100_000_000_000L ? value * 1000L : value;
        return Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC);
    }

    /** {@code floor} 可能是 1，也可能是 "Floor 1" / "1F"。 */
    private static Integer floor(JsonNode entry) {
        JsonNode node = first(entry, "floor");
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isInt() || node.isLong()) {
            return node.asInt();
        }
        return floor(node.asText(""));
    }

    static Integer floor(String raw) {
        if (raw == null) {
            return null;
        }
        StringBuilder digits = new StringBuilder();
        boolean negative = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '-' && digits.isEmpty()) {
                negative = true;
            } else if (Character.isDigit(c)) {
                digits.append(c);
            } else if (!digits.isEmpty()) {
                // 已经有数字后再遇到非数字，取第一段连续数字即可："Floor 12 East" → 12
                break;
            }
        }
        if (digits.isEmpty()) {
            return null;
        }
        try {
            int value = Integer.parseInt(digits.toString());
            return negative ? -value : value;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Map<String, Object> properties(String unit) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("unit", unit);
        properties.put("adapter", "cisco-cmx");
        return properties;
    }

    private static Double number(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isNumber() ? value.asDouble() : null;
    }

    private static String text(JsonNode node, String... fields) {
        JsonNode value = first(node, fields);
        if (value == null || value.isNull()) {
            return null;
        }
        String raw = value.asText(null);
        return raw == null || raw.isBlank() ? null : raw.trim();
    }

    private static JsonNode first(JsonNode node, String... fields) {
        if (node == null) {
            return null;
        }
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value != null && !value.isNull()) {
                return value;
            }
        }
        return null;
    }

    /** 接收/成功/跳过计数；控制器不用它拼响应（规范是 204），但日志与测试需要。 */
    public record Result(int received, int accepted, int skipped) {
    }
}
