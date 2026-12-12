package com.komoxyz.hub.history.support;

import com.komoxyz.hub.common.persistence.JsonbTypeHandler;
import com.komoxyz.hub.common.persistence.UuidTypeHandler;
import com.komoxyz.hub.history.domain.FenceEventRecord;
import com.komoxyz.hub.history.domain.LocationRecord;
import com.komoxyz.hub.history.domain.dto.HistoryQuery;
import com.komoxyz.hub.history.repository.LocationHistoryMapper;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.type.TypeHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * T07 §7 的静态断言：SQL 是手写 XML 的产物，不上真库也能验证关键契约。
 *
 * <p>真库（Testcontainers postgis）在本机离线环境跑不起来，所以这里只做
 * "解析 XML + 检查生成的 SQL / 参数映射"，运行期行为由冒烟测试覆盖。
 */
class PersistenceContractTest {

    private static final String LOCATION_NS =
            "com.komoxyz.hub.history.repository.LocationHistoryMapper.";
    private static final String USAGE_NS =
            "com.komoxyz.hub.history.repository.UsageDailyMapper.";
    private static final String FENCE_NS =
            "com.komoxyz.hub.history.repository.FenceEventMapper.";

    private static Configuration configuration;

    @BeforeAll
    static void loadMappers() throws Exception {
        configuration = new Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        for (String resource : List.of(
                "mapper/LocationHistoryMapper.xml",
                "mapper/FenceEventMapper.xml",
                "mapper/UsageDailyMapper.xml",
                "mapper/MaintenanceMapper.xml")) {
            try (InputStream in = PersistenceContractTest.class.getClassLoader().getResourceAsStream(resource)) {
                assertThat(in).as("mapper resource %s", resource).isNotNull();
                new XMLMapperBuilder(in, configuration, resource, configuration.getSqlFragments()).parse();
            }
        }
    }

    private static List<LocationRecord> twoLocations() {
        LocationRecord first = new LocationRecord();
        first.setId(java.util.UUID.randomUUID());
        first.setTs(OffsetDateTime.now());
        first.setProviderId("p1");
        first.setProviderType("uwb");
        first.setSource("zone-1");
        LocationRecord second = new LocationRecord();
        second.setId(java.util.UUID.randomUUID());
        second.setTs(OffsetDateTime.now());
        second.setProviderId("p2");
        second.setProviderType("uwb");
        second.setSource("zone-1");
        return List.of(first, second);
    }

    @Test
    void batchInsertUsesMakePointAndConflictClause() {
        BoundSql bound = configuration
                .getMappedStatement(LOCATION_NS + "batchInsert")
                .getBoundSql(Map.of("list", twoLocations()));

        assertThat(bound.getSql())
                .contains("ST_MakePoint")
                .contains("ST_SetSRID")
                .contains("ON CONFLICT (id, ts) DO NOTHING");

        // jsonb 必须显式指定 handler，否则 PG 报 jsonb vs character varying
        List<TypeHandler<?>> handlers = bound.getParameterMappings().stream()
                .map(ParameterMapping::getTypeHandler)
                .filter(java.util.Objects::nonNull)
                .toList();
        assertThat(handlers).anyMatch(JsonbTypeHandler.class::isInstance);
    }

    @Test
    void selectAlwaysCarriesTimestampRange() {
        OffsetDateTime from = OffsetDateTime.now().minusHours(1);
        OffsetDateTime to = OffsetDateTime.now();
        BoundSql bound = configuration
                .getMappedStatement(LOCATION_NS + "selectByTrackable")
                .getBoundSql(Map.of(
                        "trackableId", java.util.UUID.randomUUID(),
                        "from", from,
                        "to", to,
                        "limit", 10));

        assertThat(bound.getSql())
                .contains("l.ts >=")
                .contains("l.ts <")
                .doesNotContain("1 = 1");
    }

    @Test
    void fenceQueriesSwitchBetweenPolygonAndCirclePredicates() {
        Map<String, Object> polygonParams = Map.of(
                "wkt", "POLYGON((0 0,1 0,1 1,0 0))",
                "lon", 0d,
                "lat", 0d,
                "radius", 0d,
                "from", OffsetDateTime.now().minusHours(1),
                "to", OffsetDateTime.now(),
                "limit", 10);
        assertThat(configuration.getMappedStatement(LOCATION_NS + "selectLatestInFenceByProvider")
                .getBoundSql(polygonParams).getSql())
                .contains("ST_Contains")
                .contains("DISTINCT ON (l.provider_id)");

        java.util.Map<String, Object> circleParams = new java.util.HashMap<>();
        circleParams.put("wkt", null);
        circleParams.put("lon", 11.5d);
        circleParams.put("lat", 48.1d);
        circleParams.put("radius", 5d);
        circleParams.put("from", OffsetDateTime.now().minusHours(1));
        circleParams.put("to", OffsetDateTime.now());
        circleParams.put("limit", 10);
        assertThat(configuration.getMappedStatement(LOCATION_NS + "selectLatestInFenceByProvider")
                .getBoundSql(circleParams).getSql())
                .contains("ST_DWithin")
                .doesNotContain("ST_Contains");
    }

    @Test
    void geometryIsReadAsLonLatZNotRawColumn() throws NoSuchFieldException {
        BoundSql bound = configuration
                .getMappedStatement(LOCATION_NS + "selectByTrackable")
                .getBoundSql(Map.of(
                        "trackableId", java.util.UUID.randomUUID(),
                        "from", OffsetDateTime.now().minusHours(1),
                        "to", OffsetDateTime.now(),
                        "limit", 10));

        assertThat(bound.getSql())
                .contains("ST_X(l.geom) AS lon")
                .contains("ST_Y(l.geom) AS lat")
                .contains("ST_Z(l.geom)");

        // 实体里必须是三个 Double，而不是 geometry 字段
        assertThat(LocationRecord.class.getDeclaredFields())
                .extracting(java.lang.reflect.Field::getName)
                .contains("lon", "lat", "z")
                .doesNotContain("geom", "geomWkt");
        assertThat(LocationRecord.class.getDeclaredField("lon").getType()).isEqualTo(Double.class);
        assertThat(LocationRecord.class.getDeclaredField("lat").getType()).isEqualTo(Double.class);
        assertThat(LocationRecord.class.getDeclaredField("z").getType()).isEqualTo(Double.class);
    }

    @Test
    void usageDailyUsesPlusForTrafficAndGreatestForStock() {
        String sql = normalize(configuration
                .getMappedStatement(USAGE_NS + "upsertDaily")
                .getBoundSql(Map.ofEntries(
                        Map.entry("day", java.time.LocalDate.now()),
                        Map.entry("tenantId", "default"),
                        Map.entry("locationUpdates", 1L),
                        Map.entry("fenceEvents", 1L),
                        Map.entry("collisionEvents", 0L),
                        Map.entry("proximityUpdates", 0L),
                        Map.entry("trackableMotions", 0L),
                        Map.entry("zonesNo", 0),
                        Map.entry("fencesNo", 0),
                        Map.entry("trackablesNo", 0),
                        Map.entry("zoneSqm", java.math.BigDecimal.ZERO)))
                .getSql());

        assertThat(sql)
                .contains("usage_daily.locationupdates + EXCLUDED.locationupdates")
                .contains("usage_daily.fenceevents + EXCLUDED.fenceevents")
                .contains("GREATEST(usage_daily.zones_no, EXCLUDED.zones_no)")
                .contains("GREATEST(usage_daily.fences_no, EXCLUDED.fences_no)")
                .contains("GREATEST(usage_daily.trackables_no, EXCLUDED.trackables_no)")
                .contains("GREATEST(usage_daily.zone_sqm, EXCLUDED.zone_sqm)");
    }

    @Test
    void fenceEventInsertIsIdempotentToo() {
        FenceEventRecord record = new FenceEventRecord();
        record.setId(java.util.UUID.randomUUID());
        record.setTs(OffsetDateTime.now());
        record.setFenceId(java.util.UUID.randomUUID());
        record.setEventType("ENTER");
        record.setProviderId("p1");
        String sql = configuration.getMappedStatement(FENCE_NS + "batchInsert")
                .getBoundSql(Map.of("list", List.of(record))).getSql();
        assertThat(sql).contains("ON CONFLICT (id, ts) DO NOTHING");
    }

    @Test
    void timestampsAreOffsetDateTimeEverywhere() throws NoSuchFieldException {
        for (Class<?> type : List.of(LocationRecord.class, FenceEventRecord.class, HistoryQuery.class)) {
            for (var field : type.getDeclaredFields()) {
                assertThat(field.getType())
                        .as("%s.%s must not be LocalDateTime", type.getSimpleName(), field.getName())
                        .isNotEqualTo(LocalDateTime.class);
            }
        }
        assertThat(LocationRecord.class.getDeclaredField("ts").getType()).isEqualTo(OffsetDateTime.class);
        assertThat(LocationRecord.class.getDeclaredField("tsSent").getType()).isEqualTo(OffsetDateTime.class);
        assertThat(LocationRecord.class.getDeclaredField("ingestedAt").getType()).isEqualTo(OffsetDateTime.class);
        assertThat(FenceEventRecord.class.getDeclaredField("ts").getType()).isEqualTo(OffsetDateTime.class);
    }

    @Test
    void uuidColumnsCarryExplicitTypeHandler() {
        // MyBatis 3.5.x 没注册 UUID，少了这个 handler 应用启动时 resultMap 解析就会失败
        var resultMap = configuration.getResultMap(LOCATION_NS + "locationRecord");
        assertThat(resultMap.getIdResultMappings())
                .extracting(org.apache.ibatis.mapping.ResultMapping::getTypeHandler)
                .allSatisfy(handler -> assertThat(handler).isInstanceOf(UuidTypeHandler.class));
        assertThat(resultMap.getResultMappings())
                .filteredOn(mapping -> "trackableId".equals(mapping.getProperty()))
                .singleElement()
                .extracting(org.apache.ibatis.mapping.ResultMapping::getTypeHandler)
                .isInstanceOf(UuidTypeHandler.class);

        FenceEventRecord record = new FenceEventRecord();
        record.setId(java.util.UUID.randomUUID());
        record.setTs(OffsetDateTime.now());
        record.setFenceId(java.util.UUID.randomUUID());
        record.setEventType("ENTER");
        record.setProviderId("p1");
        List<TypeHandler<?>> handlers = configuration.getMappedStatement(FENCE_NS + "batchInsert")
                .getBoundSql(Map.of("list", List.of(record)))
                .getParameterMappings().stream()
                .map(ParameterMapping::getTypeHandler)
                .filter(java.util.Objects::nonNull)
                .toList();
        assertThat(handlers).filteredOn(UuidTypeHandler.class::isInstance).hasSize(3);
    }

    @Test
    void mapperInterfaceIsBoundInTheSameConfiguration() {
        assertThat(configuration.hasMapper(LocationHistoryMapper.class)).isTrue();
    }

    private static String normalize(String sql) {
        return sql.replaceAll("\\s+", " ").trim();
    }
}
