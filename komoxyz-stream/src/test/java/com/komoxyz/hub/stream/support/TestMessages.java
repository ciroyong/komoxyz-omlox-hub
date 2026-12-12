package com.komoxyz.hub.stream.support;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * 单测共用的样例数据。
 *
 * <p>固定成常量而不是每个类各造一份：一条消息的字段写错（比如把 {@code accuracy} 填进
 * {@code speed}）时，只有一个地方会错，排查成本完全不同。
 */
public final class TestMessages {

    public static final String PROVIDER = "zz:stream:a";
    public static final String SOURCE = "stream-site-1";
    public static final String ZONE_ID = "6c6c6c6c-0000-0000-0000-0000000000b1";
    public static final String TRACKABLE = "6c6c6c6c-0000-0000-0000-0000000000a1";
    public static final OffsetDateTime TS = OffsetDateTime.parse("2026-12-11T10:00:00Z");

    private TestMessages() {
    }

    /** local 上报：两条坐标都有（ingest 只在 original_crs=local 时填 local）。 */
    public static LocationMessage withLocal() {
        return new LocationMessage(
                PROVIDER, "uwb", SOURCE, ZONE_ID, TRACKABLE,
                new double[]{12.0005, 51.0005},
                new double[]{100.0, 200.0},
                "local", TS, TS, 0.5, 2, 1.2, 90.0,
                Map.of("tag", "a"), "wgs84", "LOCATION");
    }

    /** EPSG:4326 上报：只有 wgs84，没有回算的 local。 */
    public static LocationMessage withoutLocal() {
        return new LocationMessage(
                PROVIDER, "gps", SOURCE, null, null,
                new double[]{12.0005, 51.0005},
                null,
                "EPSG:4326", TS, TS, 0.5, 1, null, null,
                null, null, "LOCATION");
    }

    public static UUID trackableId() {
        return UUID.fromString(TRACKABLE);
    }
}
